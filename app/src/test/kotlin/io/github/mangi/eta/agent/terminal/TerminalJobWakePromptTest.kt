package io.github.mangi.eta.agent.terminal

import android.app.Application
import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.ui.MainActivity
import java.io.File
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "en-rUS")
class TerminalJobWakePromptTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private var jobStoreBinding: AutoCloseable? = null

    @Before
    fun bindJobStore() {
        jobStoreBinding = bindTerminalJobStoreForTest(context)
    }

    @After
    fun restoreJobStore() {
        jobStoreBinding?.close()
    }

    @Test
    fun `only task ID, status, exit code and instructions for an explicit read are included`() {
        val task = completedWakeJob("job_abcd1234")
        val prompt = TerminalJobWakePrompt.build(context, task)

        assertTrue(prompt.contains("job_id=job_abcd1234"))
        assertTrue(prompt.contains("status=completed"))
        assertTrue(prompt.contains("exit_code=0"))
        assertTrue(prompt.contains("terminal_job"))
        assertTrue(prompt.contains("action=read"))
        listOf(task.description, task.command, task.cwd, task.token, task.logPath, task.wakeConversationKey!!).forEach {
            assertFalse(prompt.contains(it))
        }
        assertFalse(TerminalJobWakePrompt.build(context, task.copy(description = "")).contains(task.command))
    }

    @Test
    fun `Android log content is not read into the wake message even when readable`() {
        val log = File(context.cacheDir, "local-sensitive.log").apply { writeText("secret log output") }
        val task = completedWakeJob("job_abcd1234").copy(logPath = log.path)
        writeTasks(task)
        val wake = requireNotNull(TerminalJobWakePrompt.load(context, task.id, "conv-1", TerminalJobWakePrompt.authorization(task)))

        assertFalse(wake.prompt.contains("secret log output"))
        assertFalse(wake.prompt.contains(log.path))
        assertFalse(wake.prompt.contains("```"))
    }

    @Test
    fun `failed job retains its numeric exit status`() {
        val prompt = TerminalJobWakePrompt.build(context, completedWakeJob("job_abcd1234").copy(exitCode = 2))

        assertTrue(prompt.contains("status=failed"))
        assertTrue(prompt.contains("exit_code=2"))
    }

    @Test
    fun `timed out, stopped and interrupted are distinct and do not fabricate an exit code`() {
        listOf("timed_out", "stopped", "interrupted").forEach { reason ->
            val task = completedWakeJob("job_abcd1234").copy(exitCode = null, endReason = reason)
            val prompt = TerminalJobWakePrompt.build(context, task)
            assertTrue(prompt.contains("status=$reason"))
            assertFalse(prompt.contains("exit_code="))
        }
    }

    @Test
    fun `Linux continuation exposes neither guest nor host log paths and delegates to terminal job read`() {
        val task = completedWakeJob("job_abcd1234").copy(
            environment = TerminalEnvironment.DEBIAN,
            logPath = "/workspace/daemon/guest-sensitive.log",
            hostWorkspace = "/data/local/tmp/host-sensitive-workspace",
        )
        writeTasks(task)
        val wake = requireNotNull(TerminalJobWakePrompt.load(context, task.id, "conv-1", TerminalJobWakePrompt.authorization(task)))

        assertTrue(wake.prompt.contains("terminal_job with action=read"))
        assertFalse(wake.prompt.contains(task.logPath))
        assertFalse(wake.prompt.contains(requireNotNull(task.hostWorkspace)))
        assertFalse(wake.prompt.contains("log is empty"))
    }

    @Test
    fun `missing job, wrong conversation, and unapproved or unfinished tasks are rejected`() {
        val task = completedWakeJob("job_abcd1234")
        val intent = requireNotNull(BackgroundCommandNotification.continueIntent(context, task))
        val proof = requireNotNull(intent.getStringExtra(MainActivity.EXTRA_JOB_WAKE_PROOF))
        writeTasks(task)

        assertNotNull(TerminalJobWakePrompt.load(context, task.id, "conv-1", proof))
        assertNull(TerminalJobWakePrompt.load(context, "job_ffffffff", "conv-1", proof))
        assertNull(TerminalJobWakePrompt.load(context, task.id, "other-conv", proof))
        assertNull(TerminalJobWakePrompt.load(context, task.id, "conv-1", "0".repeat(64)))
        assertNull(TerminalJobWakePrompt.fromTask(context, task.copy(completedAt = null), "conv-1", proof))
        assertNull(TerminalJobWakePrompt.fromTask(context, task.copy(commandTask = false), "conv-1", proof))
        assertNull(TerminalJobWakePrompt.fromTask(context, task.copy(wakeConversationKey = null), "conv-1", proof))

        val replacement = task.copy(startedAt = task.startedAt + 1)
        writeTasks(replacement)
        assertNull(TerminalJobWakePrompt.load(context, task.id, "conv-1", proof))
        assertNotNull(
            TerminalJobWakePrompt.load(context, replacement.id, "conv-1", TerminalJobWakePrompt.authorization(replacement)),
        )
    }

    @Test
    fun `persistent receipt only acknowledges the matching task generation and original conversation`() {
        val a = completedWakeJob("job_abcd1234")
        val b = completedWakeJob("job_abcd1235", "conv-2")
        val file = writeTasks(a, b)
        val supervisor = DetachedTaskSupervisor(AndroidAgentLogger, file)
        val wake = requireNotNull(TerminalJobWakePrompt.fromTask(context, a, "conv-1", TerminalJobWakePrompt.authorization(a)))
        assertFalse(supervisor.updateWakeDispatch(wake.copy(conversationId = "conv-2"), TerminalJobWakeDispatch.InFlight))
        assertFalse(supervisor.updateWakeDispatch(wake.copy(startedAt = a.startedAt + 1), TerminalJobWakeDispatch.InFlight))
        assertTrue(supervisor.updateWakeDispatch(wake, TerminalJobWakeDispatch.InFlight))
        val reopened = DetachedTaskSupervisor(AndroidAgentLogger, file)
        assertEquals(TerminalJobWakeDispatch.InFlight, reopened.wakeDispatch(wake))
        assertFalse(reopened.updateWakeDispatch(wake, TerminalJobWakeDispatch.InFlight))
        assertTrue(reopened.updateWakeDispatch(wake, TerminalJobWakeDispatch.Ready))
        assertTrue(reopened.updateWakeDispatch(wake, TerminalJobWakeDispatch.InFlight))
        assertTrue(reopened.updateWakeDispatch(wake, TerminalJobWakeDispatch.Accepted))
        assertFalse(reopened.updateWakeDispatch(wake, TerminalJobWakeDispatch.Ready))
        assertEquals(TerminalJobWakeDispatch.Accepted, supervisor.wakeDispatch(wake))
        assertEquals(TerminalJobWakeDispatch.Ready, reopened.findTask(b.id, strict = true)?.wakeDispatch)
    }

    @Test
    fun `automatic continuation is explicit and uses the persisted original conversation`() {
        val manual = completedWakeJob("job_abcd1234")
        assertNull(TerminalJobWakePrompt.automaticRequest(manual))
        val legacyRecord = manual.toRecordJson().apply { remove("auto_continue") }
        assertFalse(legacyRecord.toDetachedTask().autoContinue)

        val automatic = manual.copy(autoContinue = true)
        writeTasks(automatic)
        val persisted = requireNotNull(TerminalRuntime.backgroundJobs(context).findWakeTask(automatic.id))
        val request = requireNotNull(TerminalJobWakePrompt.automaticRequest(persisted))
        assertEquals(automatic.id, request.jobId)
        assertEquals(manual.wakeConversationKey, request.conversationId)
        assertNotNull(TerminalJobWakePrompt.load(context, request.jobId, request.conversationId, request.authorization))
    }

    @Test
    fun `automatic continuation skips stopped interrupted unbound and already dispatched jobs`() {
        val task = completedWakeJob("job_abcd1234").copy(autoContinue = true)
        assertNotNull(TerminalJobWakePrompt.automaticRequest(task.copy(exitCode = 1)))
        assertNotNull(TerminalJobWakePrompt.automaticRequest(task.copy(endReason = "timed_out")))
        listOf(
            task.copy(completedAt = null),
            task.copy(commandTask = false),
            task.copy(endReason = "stopped"),
            task.copy(endReason = "interrupted"),
            task.copy(wakeConversationKey = null),
            task.copy(wakeDispatch = TerminalJobWakeDispatch.InFlight),
            task.copy(wakeDispatch = TerminalJobWakeDispatch.Accepted),
        ).forEach { assertNull(TerminalJobWakePrompt.automaticRequest(it)) }
    }

    private fun writeTasks(vararg tasks: DetachedTask): File = DetachedTaskSupervisor.defaultRecordsFile(context).apply {
        writeText(JSONArray().apply { tasks.forEach { put(it.toRecordJson()) } }.toString())
        val jobs = TerminalRuntime.backgroundJobs(context)
        tasks.forEach { assertEquals("Task fixture did not round trip through the Runtime store", it, jobs.findWakeTask(it.id)) }
    }
}

/** Robolectric reuses the sandbox's statics, but each test has a fresh Application and filesDir. */
internal fun bindTerminalJobStoreForTest(context: Context): AutoCloseable = synchronized(TerminalRuntime) {
    val field = TerminalRuntime::class.java.getDeclaredField("backgroundJobs").apply { isAccessible = true }
    val previous = field.get(null)
    field.set(null, null)
    TerminalRuntime.backgroundJobs(context)
    AutoCloseable { synchronized(TerminalRuntime) { field.set(null, previous) } }
}

internal fun completedWakeJob(id: String, conversationId: String = "conv-1"): DetachedTask = DetachedTask(
    id = id,
    pid = 42L,
    token = "owner-token-$id",
    command = "echo sensitive-command",
    cwd = "/private-working-dir",
    identity = "root",
    environment = TerminalEnvironment.ANDROID,
    logPath = "/data/local/tmp/eta/daemon/$id.log",
    startedAt = 1L,
    commandTask = true,
    description = "sensitive description",
    completedAt = 1_000L,
    exitCode = 0,
    completionNotified = true,
    wakeConversationKey = conversationId,
)
