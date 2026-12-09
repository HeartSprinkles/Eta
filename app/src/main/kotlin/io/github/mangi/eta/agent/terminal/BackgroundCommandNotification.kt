package io.github.mangi.eta.agent.terminal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.MainActivity

internal object BackgroundCommandNotification {
    private const val CHANNEL = "eta_background_commands"
    private const val NOTIFICATION_ID = 1124
    private const val MAX_SUMMARY_CODE_POINTS = 240
    private val summaryWhitespace = Regex("[\\p{Z}\\p{Cc}]+")

    fun show(context: Context, task: DetachedTask) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.execution_bg_cmd_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_TERMINAL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = when (task.commandStatus) {
            "completed" -> context.getString(R.string.execution_bg_cmd_completed)
            "timed_out" -> context.getString(R.string.execution_bg_cmd_timed_out)
            "stopped" -> context.getString(R.string.execution_bg_cmd_stopped)
            "interrupted" -> context.getString(R.string.execution_bg_cmd_interrupted)
            else -> context.getString(R.string.execution_bg_cmd_failed)
        }
        val summary = taskSummary(task.description)
            .ifBlank { context.getString(R.string.execution_bg_cmd_open_hint) }
        val publicNotification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .build()
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF4285F4.toInt())
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(Notification.BigTextStyle().bigText(summary))
            .setSubText(task.exitCode?.let { context.getString(R.string.execution_bg_cmd_exit_code, it) })
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
        continueIntent(context, task)?.let { intent ->
            // This action authorizes manual continuation; the notification body still just opens Terminal.
            val wake = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(
                Notification.Action.Builder(
                    null,
                    context.getString(R.string.execution_bg_cmd_continue),
                    wake,
                ).build(),
            )
        }
        val notification = builder.build()
        if (manager.areNotificationsEnabled()) manager.notify(task.id, NOTIFICATION_ID, notification)
    }

    private fun taskSummary(description: String): String {
        val normalized = description.replace(summaryWhitespace, " ").trim()
        if (normalized.codePointCount(0, normalized.length) <= MAX_SUMMARY_CODE_POINTS) return normalized
        val end = normalized.offsetByCodePoints(0, MAX_SUMMARY_CODE_POINTS - 1)
        return normalized.substring(0, end).trimEnd() + "…"
    }

    fun continueIntent(context: Context, task: DetachedTask): Intent? {
        val conversationId = task.wakeConversationKey ?: return null
        if (!task.commandTask || task.completedAt == null || task.wakeDispatch == TerminalJobWakeDispatch.Accepted) return null
        return Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_WAKE_AFTER_JOB)
            // PendingIntent identity ignores extras. Give each task its own identity even if hashes collide.
            .setData(Uri.Builder().scheme("eta-terminal-wake").appendPath(task.id).appendPath(task.startedAt.toString()).build())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_CONVERSATION_ID, conversationId)
            .putExtra(MainActivity.EXTRA_JOB_ID, task.id)
            .putExtra(MainActivity.EXTRA_JOB_WAKE_PROOF, TerminalJobWakePrompt.authorization(task))
    }
}
