package app.alamos.agent

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.alamos.agent.run.RunBinder

internal class RunNoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val run = peekService(context, Intent(context, RunService::class.java)) as? RunBinder
        if (run == null) {
            RunNotice.cancelTaskNotices(context.getSystemService(NotificationManager::class.java))
            return
        }
        when (intent.action) {
            OPEN -> showSession?.invoke() ?: Log.w(TAG, "The task notification did not open the task: the assistant is not ready")
            CLEAR -> run.feed.clear()
        }
    }

    companion object {
        const val OPEN = "app.alamos.agent.action.OPEN_TASK"
        const val CLEAR = "app.alamos.agent.action.CLEAR_TASK"
        private const val TAG = "AlamosRunNotice"

        var showSession: (() -> Unit)? = null
    }
}
