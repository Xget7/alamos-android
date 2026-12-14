package app.alamos.bar.host

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.TaskStackListener
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import app.alamos.bar.BarApp
import app.alamos.ui.AppMarks
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

internal class RecentApps(private val context: Context, private val onApps: (List<BarApp>, Boolean) -> Unit) {
    private class Recent(val app: BarApp, val taskId: Int)

    private val main = Handler(Looper.getMainLooper())
    private var worker: ExecutorService? = null
    private var asked = 0
    private var tasks = emptyMap<String, Int>()

    private val listener = object : TaskStackListener() {
        override fun onTaskStackChanged() {
            main.post(::refresh)
        }

        override fun onRecentTaskListUpdated() {
            main.post(::refresh)
        }
    }

    fun start() {
        if (worker != null) return
        worker = Executors.newSingleThreadExecutor()
        try {
            ActivityTaskManager.getService().registerTaskStackListener(listener)
        } catch (e: RemoteException) {
            Log.w(TAG, "The bar does not follow the recent apps", e)
        }
        refresh()
    }

    fun stop() {
        val current = worker ?: return
        worker = null
        asked++
        try {
            ActivityTaskManager.getService().unregisterTaskStackListener(listener)
        } catch (e: RemoteException) {
            Log.w(TAG, "The recent apps listener stays registered", e)
        }
        current.shutdown()
    }

    fun open(id: String) {
        val taskId = tasks[id] ?: return
        try {
            ActivityTaskManager.getService().startActivityFromRecents(taskId, null)
        } catch (e: RemoteException) {
            Log.w(TAG, "The recent app did not open", e)
        }
    }

    private fun refresh() {
        val current = worker ?: return
        val ask = ++asked
        current.execute {
            val top = ActivityTaskManager.getInstance().getTasks(1).firstOrNull()?.topActivity
            val home = top?.packageName == context.packageName
            val found = if (home) load() else emptyList()
            main.post {
                if (ask != asked) return@post
                tasks = found.associate { it.app.id to it.taskId }
                onApps(found.map { it.app }, home)
            }
        }
    }

    private fun load(): List<Recent> {
        val infos = ActivityTaskManager.getInstance()
            .getRecentTasks(SCANNED, ActivityManager.RECENT_IGNORE_UNAVAILABLE, context.userId)
        val seen = HashSet<String>()
        val found = ArrayList<Recent>(SLOTS)
        for (info in infos) {
            if (info.isVisible) continue
            val packageName = info.baseIntent.component?.packageName ?: continue
            if (packageName == context.packageName || !seen.add(packageName)) continue
            val app = appOf(packageName) ?: continue
            found += Recent(app, info.taskId)
            if (found.size == SLOTS) break
        }
        return found
    }

    private fun appOf(packageName: String): BarApp? {
        val packages = context.packageManager
        val info = try {
            packages.getApplicationInfo(packageName, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        val mark = AppMarks.of(packageName)
        val icon = packages.getApplicationIcon(info)
        return BarApp(packageName, mark?.name ?: packages.getApplicationLabel(info), icon)
    }

    private companion object {
        const val TAG = "AlamosBarHost"
        const val SLOTS = 3
        const val SCANNED = 12
    }
}
