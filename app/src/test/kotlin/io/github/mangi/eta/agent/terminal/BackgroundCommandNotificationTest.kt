package io.github.mangi.eta.agent.terminal

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class BackgroundCommandNotificationTest {
    @Test fun runningNameIsNormalizedAndTruncatedWithoutSplittingEmoji() {
        val context = RuntimeEnvironment.getApplication()
        val task = completedWakeJob("job_abcd1234").copy(description = "  检查\n\t" + "📄".repeat(250))
        BackgroundCommandNotification.showRunning(context, task.copy(completedAt = null))
        val notification = context.getSystemService(NotificationManager::class.java).activeNotifications.single().notification
        val expected = "检查 " + "📄".repeat(236) + "…"
        assertEquals(expected, notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(context.resources.getQuantityString(R.plurals.execution_bg_cmd_running, 1, 1),
            notification.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertEquals(0, notification.actions.orEmpty().size)
    }

    @Test fun blankRunningNameFallsBackToRunningStatus() {
        val context = RuntimeEnvironment.getApplication()
        val task = completedWakeJob("job_abcd1234").copy(description = " \n\t ")
        BackgroundCommandNotification.showRunning(context, task.copy(completedAt = null))
        val notification = context.getSystemService(NotificationManager::class.java).activeNotifications.single().notification
        assertEquals(context.resources.getQuantityString(R.plurals.execution_bg_cmd_running, 1, 1),
            notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    @Test fun finishingOneJobClearsOnlyItsRunningNotification() {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(NotificationManager::class.java)
        val first = completedWakeJob("job_abcd1234").copy(description = "生成报告")
        val second = completedWakeJob("job_abcd1235").copy(description = "等待验证")
        BackgroundCommandNotification.showRunning(context, first.copy(completedAt = null))
        BackgroundCommandNotification.showRunning(context, second.copy(completedAt = null))
        assertEquals(2, manager.activeNotifications.size)
        BackgroundCommandNotification.show(context, first)
        val active = manager.activeNotifications.associateBy { it.tag }
        assertEquals(2, manager.activeNotifications.size)
        assertEquals(context.getString(R.string.execution_bg_cmd_completed),
            active.getValue(first.id).notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("等待验证",
            active.getValue(second.id).notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    @Test fun notificationShowsOutcomeAndOpensTerminalWithoutCommandOrLogContents() {
        val context = RuntimeEnvironment.getApplication()
        val task = DetachedTask("notification-job", 42, "token", "echo secret-command", "/private", "user",
            TerminalEnvironment.ANDROID, "/private/log", 1, commandTask = true, description = "生成报告",
            completedAt = 2, exitCode = 0)
        BackgroundCommandNotification.show(context, task)
        val notification = context.getSystemService(NotificationManager::class.java).activeNotifications.single().notification
        assertEquals(
            context.getString(R.string.execution_bg_cmd_completed),
            notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString(),
        )
        assertEquals(context.getString(R.string.execution_bg_cmd_open_hint),
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertFalse(notification.extras.toString().contains("secret-command"))
        assertFalse(notification.extras.toString().contains("/private"))
        assertNull(notification.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertNull(notification.publicVersion.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertEquals(MainActivity.ACTION_OPEN_TERMINAL, shadowOf(notification.contentIntent).savedIntent.action)
    }
}
