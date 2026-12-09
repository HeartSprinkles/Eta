package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.TerminalJobWakeRequest
import java.security.MessageDigest

/** Only the metadata needed for a text-only submission leaves the terminal task store. */
internal data class TerminalJobWake(
    val jobId: String,
    val conversationId: String,
    val startedAt: Long,
    val prompt: String,
) {
    val runId: String get() = "$RUN_ID_PREFIX$jobId-$startedAt"
    val messageId: String get() = "user-$runId"

    companion object {
        const val RUN_ID_PREFIX = "run-job-wake-"
    }
}

/** InFlight means an attempt may have reached Runtime, not that it is currently active. */
internal enum class TerminalJobWakeDispatch { Ready, InFlight, Accepted }

internal object TerminalJobWakePrompt {
    // MainActivity is exported. Extras with IDs alone do not authorize model calls.
    // Derive an internal capability without putting the process ownership token in the Intent.
    fun authorization(task: DetachedTask): String = MessageDigest.getInstance("SHA-256")
        .digest("eta:job-wake:${task.id}:${task.startedAt}:${task.token}".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    fun load(context: Context, jobId: String, conversationId: String, authorization: String): TerminalJobWake? {
        val task = TerminalRuntime.backgroundJobs(context).findWakeTask(jobId) ?: return null
        return fromTask(context, task, conversationId, authorization)
    }

    fun fromTask(context: Context, task: DetachedTask, conversationId: String, proof: String): TerminalJobWake? {
        val target = task.wakeConversationKey ?: return null
        if (!task.commandTask || task.completedAt == null || target != conversationId ||
            !MessageDigest.isEqual(authorization(task).toByteArray(), proof.toByteArray())
        ) return null
        return TerminalJobWake(task.id, target, task.startedAt, build(context, task))
    }

    fun automaticRequest(task: DetachedTask): TerminalJobWakeRequest? {
        if (!task.autoContinue || !task.commandTask || task.completedAt == null ||
            task.wakeDispatch != TerminalJobWakeDispatch.Ready ||
            task.commandStatus !in setOf("completed", "failed", "timed_out")
        ) return null
        return TerminalJobWakeRequest.fromFields(
            task.wakeConversationKey, task.id, authorization(task),
        )
    }

    fun build(context: Context, task: DetachedTask): String {
        val status = when (val value = task.commandStatus) {
            "completed", "timed_out", "stopped", "interrupted" -> value
            else -> "failed"
        }
        val exit = task.exitCode?.let { ", exit_code=$it" }.orEmpty()
        // Do not read the log here. terminal_job.read uses the task owner's shell and maps Linux log paths to the host.
        return context.getString(R.string.execution_bg_cmd_wake_prompt, task.id, status, exit)
    }
}
