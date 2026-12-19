package io.github.mangi.eta.ui.state

import android.app.Application
import android.content.Context
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferenceKind
import io.github.mangi.eta.agent.model.AgentFileReferencePromptCodec
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.runtime.archive.AgentRuntimeResultStore
import io.github.mangi.eta.agent.runtime.ipc.AgentRuntimeConnection
import io.github.mangi.eta.agent.runtime.ipc.AgentRuntimeWire
import io.github.mangi.eta.agent.terminal.BackgroundTerminalJobs
import io.github.mangi.eta.agent.terminal.DetachedTask
import io.github.mangi.eta.agent.terminal.DetachedTaskSupervisor
import io.github.mangi.eta.agent.terminal.TerminalJobWakeDispatch
import io.github.mangi.eta.agent.terminal.TerminalJobWakePrompt
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.agent.terminal.completedWakeJob
import io.github.mangi.eta.agent.terminal.toRecordJson
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.eta.data.repository.CharacterRepository
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.ui.TerminalJobWakeRequest
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.MessageEditUiState
import io.github.mangi.eta.ui.model.PendingFileReferenceUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "en-rUS")
@LooperMode(LooperMode.Mode.PAUSED)
class AgentAppStateTerminalJobWakeTest {
    private lateinit var context: Application
    private val terminalJobsField = TerminalRuntime::class.java.getDeclaredField("backgroundJobs").apply { isAccessible = true }
    private val terminalContextField = TerminalRuntime::class.java.getDeclaredField("appContext").apply { isAccessible = true }
    private var previousTerminalJobs: BackgroundTerminalJobs? = null
    private var previousTerminalContext: Context? = null
    private var terminalJobs: BackgroundTerminalJobs? = null
    private var previousSelection: Pair<String?, String?>? = null
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Main.immediate)
    private val starts = mutableListOf<AgentRuntimeWire.RunRequest>()
    private val acknowledgements = mutableListOf<String>()
    private val runtimeQueries = mutableSetOf<Int>()
    private var reply: (AgentRuntimeWire.RunRequest) -> AgentRuntimeWire.RunResult = {
        AgentRuntimeWire.RunResult(it.runId, ok = true, content = "finished")
    }

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        EtaDatabase.closeForTests()
        context.deleteDatabase("eta.db")
        // A plain Application avoids EtaApp's process-wide warmup. Install only the state fixture's dependencies.
        AppStrings.init(context)
        Prefs.initLocal(context)
        SettingsDataStore.init(context)
        ProviderRepository.init(context)
        CharacterRepository.initialize(context)
        // The sandbox can reuse Kotlin objects with a new Application/filesDir.
        synchronized(TerminalRuntime) {
            previousTerminalContext = terminalContextField.get(TerminalRuntime) as Context?
            previousTerminalJobs = terminalJobsField.get(TerminalRuntime) as BackgroundTerminalJobs?
            TerminalRuntime.initialize(context)
            terminalJobsField.set(TerminalRuntime, null)
            terminalJobs = TerminalRuntime.backgroundJobs(context)
        }
        runBlocking {
            previousSelection = SettingsDataStore.settings().let { it.selectedProviderId to it.selectedModelId }
            ProviderRepository.addProvider(OpenAiCompatibleProviderSetting(
                id = PROVIDER_ID, name = "Offline fixture", baseUrl = "https://example.invalid/v1",
                apiKey = "fixture", models = listOf(Model(id = MODEL_ID, modelId = "test", displayName = "test")),
            ))
            SettingsDataStore.setSelection(PROVIDER_ID, MODEL_ID)
        }
        val runtime = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                val replyTo = msg.replyTo
                fun respond(type: Int, body: Bundle) {
                    replyTo.send(Message.obtain(null, type).apply { data = body })
                }
                when (msg.what) {
                    AgentRuntimeWire.MSG_START_RUN -> {
                        val request = AgentRuntimeWire.runRequestFromBundle(msg.data)
                        val id = requireNotNull(request.handoff).payload
                        starts += request
                        val result = reply(request)
                        scope.launch {
                            val saved = AgentConversationStore.hasMessage(context, id, "user-${request.runId}")
                            // Report fixture assertions on the test looper, without blocking it on Room.
                            post {
                                assertTrue("user turn must be in Room before IPC", saved)
                                // Ingestion is not acceptance: the real Runtime also sends this on registry refusal.
                                respond(AgentRuntimeWire.MSG_REQUEST_INGESTED, AgentRuntimeWire.ackBundle(request.runId))
                                if (!result.notAdmitted && result.contextSnapshotRef.isBlank()) {
                                    respond(AgentRuntimeWire.MSG_WAKE_ADMITTED, AgentRuntimeWire.ackBundle(request.runId))
                                }
                                respond(AgentRuntimeWire.MSG_RESULT, AgentRuntimeWire.toBundle(result))
                            }
                        }
                    }
                    AgentRuntimeWire.MSG_QUERY_ACTIVE_RUNS -> {
                        respond(AgentRuntimeWire.MSG_QUERY_ACTIVE_RUNS_RESPONSE, AgentRuntimeWire.activeRunsToBundle(emptyList()))
                        runtimeQueries += msg.what
                    }
                    AgentRuntimeWire.MSG_DRAIN_RESULTS -> {
                        respond(AgentRuntimeWire.MSG_DRAIN_RESULTS_RESPONSE, AgentRuntimeWire.completedRunsToBundle(emptyList()))
                        runtimeQueries += msg.what
                    }
                    AgentRuntimeWire.MSG_ACK_RESULT -> acknowledgements += AgentRuntimeWire.runIdFromBundle(msg.data)
                }
            }
        })
        val runtimeIntent = AgentRuntimeWire.serviceIntent()
        shadowOf(context).apply {
            // Android does not signal a disconnect for an explicit unbind. The shadow defaults to doing so.
            setUnbindServiceCallsOnServiceDisconnected(false)
            setComponentNameAndServiceForBindServiceForIntent(runtimeIntent, requireNotNull(runtimeIntent.component), runtime.binder)
        }
        resetRuntimeBinding()
    }

    @After
    fun tearDown() {
        scope.cancel()
        try {
            // Recovery/persistence can still be leaving IO and need main to finish cancelling.
            awaitCondition("the test scope to finish cancellation") { job.isCompleted }
        } finally {
            try {
                if (::context.isInitialized) {
                    resetRuntimeBinding()
                    DetachedTaskSupervisor.defaultRecordsFile(context).delete()
                    terminalJobs?.close()
                }
                previousSelection?.let { (providerId, modelId) ->
                    runBlocking {
                        SettingsDataStore.setSelection(providerId, modelId)
                        SettingsDataStore.clearSelectedModelIdForProvider(PROVIDER_ID)
                        SettingsDataStore.settings() // Refresh the process-wide cache after restoring the selection.
                    }
                }
            } finally {
                if (terminalJobs != null) synchronized(TerminalRuntime) {
                    terminalJobsField.set(TerminalRuntime, previousTerminalJobs)
                    terminalContextField.set(TerminalRuntime, previousTerminalContext)
                }
                AppStrings.resetForTest()
                EtaDatabase.closeForTests()
                if (::context.isInitialized) shadowOf(Looper.getMainLooper()).idle()
            }
        }
    }

    private fun resetRuntimeBinding() {
        // Clear any cached binder across Robolectric methods using the normal connection-loss path.
        val type = AgentRuntimeConnection::class.java
        val handler = type.getDeclaredField("mainHandler").apply { isAccessible = true }.get(AgentRuntimeConnection) as Handler
        val idleUnbind = type.getDeclaredField("idleUnbind").apply { isAccessible = true }.get(AgentRuntimeConnection) as Runnable
        handler.removeCallbacks(idleUnbind)
        val connection = type.getDeclaredField("serviceConnection").apply { isAccessible = true }
            .get(AgentRuntimeConnection) as ServiceConnection
        connection.onBindingDied(requireNotNull(AgentRuntimeWire.serviceIntent().component))
    }

    @Test
    fun idleContinuationSendsOnlyTextAndPreservesDraftAttachmentsAndEditHistory() {
        val draft = editingDraft()
        seed("original" to draft)
        val state = appState("original" to draft)
        val task = completedWakeJob("job_00000001", "original")
        writeTasks(task)

        assertEquals(TerminalJobWakeOutcome.Submitted, state.submit(task).awaitOutcome())
        assertDraftUnchanged(draft, state.homeState)
        assertEquals(draft.messages, state.homeState.messages.take(draft.messages.size))
        assertWakeMessage("original", task)

        assertEquals(TerminalJobWakeOutcome.Duplicate, state.submit(task).awaitOutcome())
        assertEquals(1, messages("original").count { it.id == task.messageId() })
    }

    @Test
    fun twoJobsAndRepeatedTapDuringCompactionStayRetryableWithoutQueueingAndRunAfterTaskEnds() {
        val draft = editingDraft().copy(isStreaming = true, isCompacting = true)
        seed("original" to draft)
        val state = appState("original" to draft)
        state.registerRun("compact", "original")
        val a = completedWakeJob("job_00000001", "original")
        val b = completedWakeJob("job_00000002", "original")
        writeTasks(a, b)

        val first = state.submit(a)
        val second = state.submit(b)
        var duplicateSeen = false
        val duplicate = state.submit(a) { duplicateSeen = true }
        assertEquals(TerminalJobWakeOutcome.Retry, first.awaitOutcome())
        assertEquals(TerminalJobWakeOutcome.Retry, second.awaitOutcome())
        assertEquals(TerminalJobWakeOutcome.Retry, duplicate.awaitOutcome())
        assertTrue(duplicateSeen)
        assertTrue(state.homeState.queuedMessages.isEmpty())
        assertTrue(starts.isEmpty())
        assertDraftUnchanged(draft, state.homeState)
        assertEquals(TerminalJobWakeDispatch.Ready, wakeDispatch(a))
        assertEquals(TerminalJobWakeDispatch.Ready, wakeDispatch(b))
        assertTrue(messages("original").none { it.id in setOf(a.messageId(), b.messageId()) })

        state.finishCompaction("compact")
        awaitCondition("the compaction run to settle") {
            state.activeRunId("original") == null && !state.homeState.isStreaming && !state.homeState.isCompacting
        }

        assertEquals(TerminalJobWakeOutcome.Submitted, state.submit(a).awaitOutcome())
        awaitCondition("the first wake run to settle") {
            state.activeRunId("original") == null && !state.homeState.isStreaming
        }
        assertEquals(TerminalJobWakeOutcome.Submitted, state.submit(b).awaitOutcome())
        assertEquals(TerminalJobWakeOutcome.Duplicate, state.submit(a).awaitOutcome())
        assertEquals(listOf(a.messageId(), b.messageId()), messages("original").map { it.id }
            .filter { it in setOf(a.messageId(), b.messageId()) })
        assertWakeMessage("original", a)
        assertWakeMessage("original", b)
        assertDraftUnchanged(draft, state.homeState)
    }

    @Test
    fun unloadedTargetDoesNotSwitchOrSendToSelectedConversationAndMissingTargetDoesNotSend() {
        val draft = editingDraft()
        seed("selected" to draft, "unloaded" to conversation("other"))
        val state = appState("selected" to draft)
        val target = completedWakeJob("job_00000001", "unloaded")
        val deleted = completedWakeJob("job_00000002", "deleted")
        writeTasks(target, deleted)

        val selectedId = state.conversationPaneState.selectedConversationId
        var verifiedId: String? = null
        assertEquals(TerminalJobWakeOutcome.Unavailable, state.submit(deleted, onVerified = { verifiedId = it }).awaitOutcome())
        assertEquals(null, verifiedId)
        assertEquals(TerminalJobWakeOutcome.Submitted, state.submit(target, onVerified = { verifiedId = it }).awaitOutcome())
        assertEquals("unloaded", verifiedId)
        assertEquals(selectedId, state.conversationPaneState.selectedConversationId)
        assertDraftUnchanged(draft, state.homeState)
        assertTrue(messages("selected").none { it.id == target.messageId() || it.id == deleted.messageId() })
        assertWakeMessage("unloaded", target)
    }

    @Test
    fun loadingTimeoutLeavesTheNotificationRequestRetryable() {
        seed("selected" to conversation("selected"), "target" to conversation("target"))
        val state = appState()
        val task = completedWakeJob("job_00000001", "target")
        writeTasks(task)
        val lock = AgentAppState::class.java.getDeclaredField("conversationLoadMutex")
            .apply { isAccessible = true }.get(state) as Mutex
        // The unloaded target takes this mutex before joining persistence. Gate that join so the lock
        // itself proves the wake has passed verification, IO preparation and initial recovery.
        val persistenceGate = CompletableDeferred<Unit>()
        AgentAppState::class.java.getDeclaredField("persistenceJob").apply { isAccessible = true }.set(state, persistenceGate)
        try {
            var verified = false
            val attempt = state.submit(task, onVerified = { verified = true })
            awaitCondition("wake to enter the conversation-load mutex") { lock.isLocked || attempt.isCompleted }
            assertTrue(verified)
            assertTrue("wake did not enter the conversation-load mutex", lock.isLocked)
            assertFalse(attempt.isCompleted)
            ShadowLooper.idleMainLooper(16, TimeUnit.SECONDS)
            assertEquals(TerminalJobWakeOutcome.Retry, attempt.awaitOutcome())
            assertFalse("the timed-out load must release its mutex", lock.isLocked)
            assertTrue(messages("target").none { it.id == task.messageId() })
        } finally {
            persistenceGate.complete(Unit)
        }
        assertEquals(TerminalJobWakeOutcome.Submitted, state.submit(task).awaitOutcome())
        assertWakeMessage("target", task)
    }

    @Test
    fun durableMessageOutsideVisibleWindowIsNotAnAdmissionReceiptAndDoesNotReplay() {
        val task = completedWakeJob("job_00000001", "original")
        writeTasks(task)
        val base = conversation("message")
        seed("original" to base.copy(messages = listOf(UserMessageUi(task.messageId(), "existing wake")) +
            (1..140).map { UserMessageUi("later-$it", "later message $it") }))
        val state = appState()
        assertTrue(state.homeState.hasEarlierMessages)
        assertTrue(state.homeState.messages.none { it.id == task.messageId() })

        assertEquals(TerminalJobWakeOutcome.Unknown, state.submit(task).awaitOutcome())
        assertEquals(1, messages("original").count { it.id == task.messageId() })
        assertTrue(starts.isEmpty())
    }

    @Test
    fun verifiedTargetOpensOnlyWhenSafeAndPreviewDoesNotSelectOrTouchDraft() {
        val draft = editingDraft()
        seed("selected" to draft, "original" to conversation("original"))
        val state = appState("selected" to draft)
        assertFalse(state.openTerminalJobWakeConversation("original", composerCanLeave = true))
        assertEquals("selected", state.conversationPaneState.selectedConversationId)
        assertDraftUnchanged(draft, state.homeState)
        assertEquals("prior original", runBlocking {
            state.terminalJobWakePreview("original")?.filterIsInstance<UserMessageUi>()?.single()?.content
        })
        assertEquals("selected", state.conversationPaneState.selectedConversationId)
        assertDraftUnchanged(draft, state.homeState)

        state.createConversation()
        assertFalse(state.openTerminalJobWakeConversation("original", composerCanLeave = false)) // local, unbound text
        assertEquals(null, state.conversationPaneState.selectedConversationId)
        assertTrue(state.openTerminalJobWakeConversation("original", composerCanLeave = true))
        assertEquals("original", state.conversationPaneState.selectedConversationId)
    }

    @Test
    fun verifiedNavigationOccursWhileBusyWithoutQueueingAndDoesNotTakeBackSelection() {
        val original = conversation("prior").copy(isStreaming = true, isCompacting = true)
        seed("selected" to conversation("selected"), "original" to original)
        val state = appState("original" to original)
        state.registerRun("compact", "original")
        val task = completedWakeJob("job_00000001", "original")
        writeTasks(task)

        val attempt = state.submit(task, onVerified = { assertTrue(state.openTerminalJobWakeConversation(it, true)) })
        assertEquals(TerminalJobWakeOutcome.Retry, attempt.awaitOutcome())
        assertEquals("original", state.conversationPaneState.selectedConversationId)
        assertTrue(state.homeState.queuedMessages.isEmpty())
        assertTrue(starts.isEmpty())
        assertEquals(TerminalJobWakeDispatch.Ready, wakeDispatch(task))
        state.selectConversation("selected")
        state.finishCompaction("compact")
        awaitCondition("the compaction run to settle") {
            state.activeRunId("original") == null && !state.homeState.isStreaming && !state.homeState.isCompacting
        }

        assertEquals("selected", state.conversationPaneState.selectedConversationId)
        assertTrue(starts.isEmpty())
        assertTrue(messages("original").none { it.id == task.messageId() })
        assertEquals(TerminalJobWakeOutcome.Submitted, state.submit(task).awaitOutcome())
        assertWakeMessage("original", task)
    }

    @Test
    fun explicitRuntimeRefusalRollsBackTheTurnAndRetriesTheSameStableIdsWithoutAckingRefusal() {
        seed("original" to conversation("prior"))
        val state = appState()
        val task = completedWakeJob("job_00000001", "original")
        writeTasks(task)
        reply = { AgentRuntimeWire.RunResult(it.runId, false, "", "capacity", notAdmitted = true) }

        assertEquals(TerminalJobWakeOutcome.Retry, state.submit(task).awaitOutcome())
        assertEquals(listOf("prior"), messages("original").map { it.id })
        assertFalse(state.homeState.history.any { it.messageId == task.messageId() })
        assertFalse(state.homeState.journal.any { it.messageId == task.messageId() })
        assertEquals(TerminalJobWakeDispatch.Ready, wakeDispatch(task))
        assertTrue(acknowledgements.isEmpty())

        reply = { AgentRuntimeWire.RunResult(it.runId, true, "finished") }
        assertEquals(TerminalJobWakeOutcome.Submitted, state.submit(task).awaitOutcome())
        assertEquals(listOf(task.runId(), task.runId()), starts.map { it.runId })
        assertTrue(starts.all { it.handoff?.payload == "original" && it.images.isEmpty() && it.history.size == 1 })
        assertEquals(TerminalJobWakeDispatch.Accepted, wakeDispatch(task))
        assertWakeMessage("original", task)
    }

    @Test
    fun anUncertainDispatchDoesNotResendEvenWithoutAChatRowAndCanReconcileAnOutboxRecord() {
        seed("original" to conversation("prior"))
        val state = appState()
        val task = completedWakeJob("job_00000001", "original").copy(wakeDispatch = TerminalJobWakeDispatch.InFlight)
        writeTasks(task)

        assertEquals(TerminalJobWakeOutcome.Unknown, state.submit(task).awaitOutcome())
        assertTrue(starts.isEmpty())
        assertEquals(TerminalJobWakeDispatch.InFlight, wakeDispatch(task))

        AgentRuntimeResultStore.add(context, AgentRuntimeWire.CompletedRun(
            AgentRuntimeWire.EntryHandoff(task.runId(), AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE, "original"),
            AgentRuntimeWire.RunResult(task.runId(), true, "finished"), 1_000L,
        ))
        assertEquals(TerminalJobWakeOutcome.Duplicate, state.submit(task).awaitOutcome())
        assertEquals(TerminalJobWakeDispatch.Accepted, wakeDispatch(task))
        assertTrue(starts.isEmpty())
    }

    private fun editingDraft(): AgentChatHomeUiState {
        val image = PendingImageUi("img", "file:///unsent.jpg", "data:image/jpeg;base64,QUJD", "image/jpeg")
        val file = PendingFileReferenceUi("file", AgentFileReference("draft-original.txt", "/sdcard/draft-original.txt",
            AgentFileReferenceKind.File))
        return conversation("edited").copy(
            input = "unsent edited text",
            pendingImages = listOf(image),
            pendingFileReferences = listOf(file),
            messageEdit = MessageEditUiState("edited", "unsent original draft", listOf(image), listOf(file), hasLaterTurns = true),
            inputSyncVersion = 7,
        )
    }

    private fun conversation(id: String): AgentChatHomeUiState {
        val user = UserMessageUi(id, "prior $id")
        val history = listOf(AgentModelClient.ConversationMessage(role = "user", content = user.content, messageId = user.id))
        return AgentChatHomeUiState(listOf(user), history = history, journal = history, input = "", isStreaming = false,
            thinkingEnabled = false)
    }

    private fun assertDraftUnchanged(before: AgentChatHomeUiState, after: AgentChatHomeUiState) {
        assertEquals(before.input, after.input)
        assertEquals(before.pendingImages, after.pendingImages)
        assertEquals(before.pendingFileReferences, after.pendingFileReferences)
        assertSame(before.messageEdit, after.messageEdit)
        assertEquals(before.inputSyncVersion, after.inputSyncVersion)
    }

    private fun assertWakeMessage(conversationId: String, task: DetachedTask) {
        val sent = messages(conversationId).filterIsInstance<UserMessageUi>().single { it.id == task.messageId() }
        assertTrue(sent.images.isEmpty())
        assertTrue(AgentFileReferencePromptCodec.parse(sent.content).references.isEmpty())
        assertEquals(TerminalJobWakePrompt.build(context, task), sent.content)
        assertFalse(sent.content.contains("unsent"))
    }

    private fun DetachedTask.runId(): String = "run-job-wake-$id-$startedAt"
    private fun DetachedTask.messageId(): String = "user-${runId()}"
    private fun wakeDispatch(task: DetachedTask): TerminalJobWakeDispatch? =
        TerminalRuntime.backgroundJobs(context).findWakeTask(task.id)?.wakeDispatch

    private fun AgentAppState.submit(
        task: DetachedTask,
        onVerified: (String) -> Unit = {},
    ): Deferred<TerminalJobWakeOutcome> = scope.async(start = CoroutineStart.UNDISPATCHED) {
        submitTerminalJobWake(TerminalJobWakeRequest(requireNotNull(task.wakeConversationKey), task.id,
            TerminalJobWakePrompt.authorization(task)), onVerified = onVerified)
    }

    private fun AgentAppState.activeRunId(conversationId: String): String? {
        val store = AgentAppState::class.java.getDeclaredField("runStore").apply { isAccessible = true }
            .get(this) as AgentRunStore
        return store.activeRunId(conversationId)
    }

    private fun Deferred<TerminalJobWakeOutcome>.awaitOutcome(): TerminalJobWakeOutcome {
        awaitCondition { isCompleted }
        return runBlocking { await() }
    }

    private fun AgentAppState.registerRun(runId: String, conversationId: String) {
        val store = AgentAppState::class.java.getDeclaredField("runStore").apply { isAccessible = true }.get(this) as AgentRunStore
        check(store.register(runId, conversationId))
    }

    private fun AgentAppState.finishCompaction(runId: String) {
        val result = AgentRuntimeWire.RunResult(runId, ok = true, content = "", operation = AgentRuntimeWire.OP_COMPACT)
        AgentAppState::class.java.getDeclaredMethod("applyRunResult", String::class.java,
            AgentRuntimeWire.RunResult::class.java, Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(this, runId, result, false)
    }

    private fun messages(id: String) = runBlocking { AgentConversationStore.loadAllMessages(context, id) }

    private fun writeTasks(vararg tasks: DetachedTask) {
        DetachedTaskSupervisor.defaultRecordsFile(context).writeText(JSONArray(tasks.map { it.toRecordJson() }).toString())
        tasks.forEach { task ->
            assertEquals("fixture job ${task.id} must be visible to TerminalRuntime", task,
                TerminalRuntime.backgroundJobs(context).findWakeTask(task.id))
        }
    }

    private fun seed(vararg conversations: Pair<String, AgentChatHomeUiState>) = runBlocking {
        val states = linkedMapOf(*conversations)
        AgentConversationStore.save(context, states.keys.first(), states, states.keys.associateWith { it },
            states.keys.associateWith { 1L })
    }

    private fun appState(vararg overrides: Pair<String, AgentChatHomeUiState>): AgentAppState {
        val snapshot = AgentConversationStore.load(context)
        val state = AgentAppState(context, scope, snapshot.copy(conversationsById = snapshot.conversationsById + overrides))
        val recovery = AgentAppState::class.java.getDeclaredField("initialRuntimeRecovery")
            .apply { isAccessible = true }.get(state) as Job
        awaitCondition("initial Runtime recovery and offline model selection") {
            recovery.isCompleted && state.modelPickerState.selectedModel?.id == MODEL_ID
        }
        assertFalse("initial Runtime recovery was cancelled", recovery.isCancelled)
        assertEquals("initial Runtime recovery must get through the fake Messenger binding",
            setOf(AgentRuntimeWire.MSG_DRAIN_RESULTS, AgentRuntimeWire.MSG_QUERY_ACTIVE_RUNS), runtimeQueries)
        return state
    }

    private fun awaitCondition(description: String = "the expected wake state", condition: () -> Boolean) {
        val mainLooper = shadowOf(Looper.getMainLooper())
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition() && System.nanoTime() < deadline) {
            // Run ready callbacks without advancing Handler timeouts; let Room and Runtime IO threads run.
            mainLooper.idle()
            Thread.sleep(1)
        }
        assertTrue("timed out waiting for $description", condition())
    }

    private companion object {
        const val PROVIDER_ID = "wake-test-provider"
        const val MODEL_ID = "wake-test-model"
    }
}
