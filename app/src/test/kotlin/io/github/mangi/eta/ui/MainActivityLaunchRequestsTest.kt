package io.github.mangi.eta.ui

import android.app.PendingIntent
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import io.github.mangi.eta.agent.terminal.BackgroundCommandNotification
import io.github.mangi.eta.agent.terminal.TerminalJobWakeDispatch
import io.github.mangi.eta.agent.terminal.completedWakeJob
import io.github.mangi.eta.agent.voice.EtaAssistantOverlayService
import io.github.mangi.eta.ui.state.ArchivedConversationRequest
import io.github.mangi.eta.ui.components.ACTION_SPEECH_SETTINGS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class MainActivityLaunchRequestsTest {
    @Test
    fun `重建不重新执行已消费的启动会话`() {
        val originalIntent = Intent(EtaAssistantOverlayService.ACTION_OPEN_CONVERSATION)
            .putExtra(EtaAssistantOverlayService.EXTRA_CONVERSATION_KEY, "old-conversation")
        val pending = MainActivityLaunchRequests.restore(null, originalIntent)
        assertEquals("old-conversation", pending.assistantConversationKey)
        val consumed = pending.copy(assistantConversationKey = null)

        val restored = MainActivityLaunchRequests.restore(savedState(consumed), originalIntent)

        assertEquals(MainActivityLaunchRequests(), restored)
    }

    @Test
    fun `重建保留尚未完成的跳转且不被原始 Intent 覆盖`() {
        val pending = MainActivityLaunchRequests(
            assistantConversationKey = "assistant",
            conversationId = "conversation",
            archivedConversation = ArchivedConversationRequest("source", "archive"),
            speechSettings = true,
            terminal = true,
            mcpServerHost = true,
        )

        val restored = MainActivityLaunchRequests.restore(
            savedState(pending),
            Intent(MainActivity.ACTION_OPEN_CONVERSATION_ID)
                .putExtra(MainActivity.EXTRA_CONVERSATION_ID, "original"),
        )

        assertEquals(pending, restored)
    }

    @Test
    fun `桌面再次进入不产生跳转也不清除尚未完成的请求`() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pending = MainActivityLaunchRequests(conversationId = "conversation")

        assertEquals(MainActivityLaunchRequests(), MainActivityLaunchRequests().accept(launcher))
        assertEquals(pending, pending.accept(launcher))
    }

    @Test
    fun `真正的新 Intent 在恢复后仍能打开目标入口`() {
        val restored = MainActivityLaunchRequests.restore(savedState(MainActivityLaunchRequests()), null)

        assertEquals(
            MainActivityLaunchRequests(terminal = true),
            restored.accept(Intent(MainActivity.ACTION_OPEN_TERMINAL)),
        )
        assertEquals(
            MainActivityLaunchRequests(mcpServerHost = true),
            restored.accept(Intent(MainActivity.ACTION_OPEN_MCP_SERVER_HOST)),
        )
        assertEquals(
            MainActivityLaunchRequests(speechSettings = true),
            restored.accept(Intent(ACTION_SPEECH_SETTINGS)),
        )
        assertEquals(
            MainActivityLaunchRequests(archivedConversation = ArchivedConversationRequest("source", "archive")),
            restored.accept(
                Intent(MainActivity.ACTION_OPEN_ARCHIVED_CONVERSATION)
                    .putExtra(MainActivity.EXTRA_HANDOFF_SOURCE, "source")
                    .putExtra(MainActivity.EXTRA_CONVERSATION_KEY, "archive"),
            ),
        )
    }

    @Test
    fun `无效会话参数不会产生跳转`() {
        assertEquals(
            MainActivityLaunchRequests(),
            MainActivityLaunchRequests().accept(
                Intent(MainActivity.ACTION_OPEN_CONVERSATION_ID)
                    .putExtra(MainActivity.EXTRA_CONVERSATION_ID, " "),
            ),
        )
        assertEquals(
            MainActivityLaunchRequests(),
            MainActivityLaunchRequests().accept(
                Intent(MainActivity.ACTION_OPEN_ARCHIVED_CONVERSATION)
                    .putExtra(MainActivity.EXTRA_HANDOFF_SOURCE, "source"),
            ),
        )
    }

    @Test
    fun `单文件与多文件分享提取去重URI与附带文本且消费后重建不重放`() {
        val fileUri = Uri.parse("content://provider/files/report.pdf")
        val imageUri = Uri.parse("content://provider/images/photo.png")
        val singleShare = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, fileUri)
            putExtra(Intent.EXTRA_TEXT, "帮我总结这份文档")
        }
        val acceptedSingle = MainActivityLaunchRequests.restore(null, singleShare)
        assertEquals(
            IncomingShareRequest(
                uris = listOf(fileUri.toString()),
                mimeType = "application/pdf",
                text = "帮我总结这份文档",
            ),
            acceptedSingle.sharedContent,
        )

        val consumed = acceptedSingle.copy(sharedContent = null)
        assertEquals(
            MainActivityLaunchRequests(),
            MainActivityLaunchRequests.restore(savedState(consumed), singleShare),
        )

        val multiShare = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(fileUri, imageUri))
            clipData = ClipData.newRawUri("shared", fileUri).apply {
                addItem(ClipData.Item(imageUri))
            }
            putExtra(Intent.EXTRA_TEXT, fileUri.toString())
        }
        val acceptedMulti = MainActivityLaunchRequests().accept(multiShare)
        assertEquals(
            IncomingShareRequest(
                uris = listOf(fileUri.toString(), imageUri.toString()),
                mimeType = "*/*",
                text = null,
            ),
            acceptedMulti.sharedContent,
        )
    }

    @Test
    fun `two notification taps survive a parcel round trip and only their own receipt removes them`() {
        val context = RuntimeEnvironment.getApplication()
        val aTask = completedWakeJob("job_abcde001", "conversation-a")
        val bTask = completedWakeJob("job_abcde002", "conversation-b")
        val a = requireNotNull(BackgroundCommandNotification.continueIntent(context, aTask))
        val b = requireNotNull(BackgroundCommandNotification.continueIntent(context, bTask))
        val aRequest = requireNotNull(TerminalJobWakeRequest.fromIntent(a))
        val bRequest = requireNotNull(TerminalJobWakeRequest.fromIntent(b))
        assertFalse(a.filterEquals(b))
        assertNotEquals(PendingIntent.getActivity(context, 0, a, PendingIntent.FLAG_IMMUTABLE),
            PendingIntent.getActivity(context, 0, b, PendingIntent.FLAG_IMMUTABLE))

        val pending = MainActivityLaunchRequests.restore(null, a).accept(b).accept(a)
        assertEquals(listOf(aRequest, bRequest), pending.terminalJobWakes)
        val restored = MainActivityLaunchRequests.restore(savedState(pending), b)
        assertEquals(pending, restored)
        val waitingForB = restored.acknowledgeTerminalJobWake(aRequest)
        assertEquals(listOf(bRequest), waitingForB.terminalJobWakes)
        assertEquals(waitingForB, waitingForB.acknowledgeTerminalJobWake(aRequest))
        val consumed = waitingForB.acknowledgeTerminalJobWake(bRequest)
        assertEquals(MainActivityLaunchRequests(), MainActivityLaunchRequests.restore(savedState(consumed), b))
    }

    @Test
    fun `ordinary notification open and unsigned wake extras do not schedule a continuation`() {
        val task = completedWakeJob("job_abcde001")
        val argumentsOnly = Intent(MainActivity.ACTION_WAKE_AFTER_JOB)
            .putExtra(MainActivity.EXTRA_JOB_ID, task.id)
            .putExtra(MainActivity.EXTRA_CONVERSATION_ID, task.wakeConversationKey)
        assertEquals(MainActivityLaunchRequests(), MainActivityLaunchRequests().accept(argumentsOnly))
        assertEquals(MainActivityLaunchRequests(terminal = true),
            MainActivityLaunchRequests().accept(argumentsOnly.setAction(MainActivity.ACTION_OPEN_TERMINAL)))
        assertNull(BackgroundCommandNotification.continueIntent(RuntimeEnvironment.getApplication(), task.copy(completedAt = null)))
        assertNull(BackgroundCommandNotification.continueIntent(RuntimeEnvironment.getApplication(), task.copy(wakeDispatch = TerminalJobWakeDispatch.Accepted)))
    }

    private fun savedState(requests: MainActivityLaunchRequests): Bundle {
        val state = Bundle().also(requests::saveTo)
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(state)
            parcel.setDataPosition(0)
            requireNotNull(parcel.readBundle(javaClass.classLoader))
        } finally {
            parcel.recycle()
        }
    }
}
