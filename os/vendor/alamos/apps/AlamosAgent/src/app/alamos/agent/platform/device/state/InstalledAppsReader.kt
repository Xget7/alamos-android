package app.alamos.agent.platform.device.state

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import app.alamos.agent.domain.snapshot.state.InstalledApp
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

internal class InstalledAppsReader(context: Context) {
    private class AppList(val generation: Int, val locale: String, val apps: List<InstalledApp>)

    private val packages = context.packageManager
    private val launcherApps = context.getSystemService(LauncherApps::class.java)

    private val generation = AtomicInteger()

    @Volatile
    private var cached: AppList? = null

    init {
        launcherApps.registerCallback(
            object : LauncherApps.Callback() {
                override fun onPackageRemoved(packageName: String, user: UserHandle) = forget()
                override fun onPackageAdded(packageName: String, user: UserHandle) = forget()
                override fun onPackageChanged(packageName: String, user: UserHandle) = forget()
                override fun onPackagesAvailable(names: Array<String>, user: UserHandle, replacing: Boolean) =
                    forget()
                override fun onPackagesUnavailable(names: Array<String>, user: UserHandle, replacing: Boolean) =
                    forget()
            },
            Handler(Looper.getMainLooper()),
        )
    }

    fun read(locale: String): List<InstalledApp> {
        val current = generation.get()
        cached?.takeIf { it.generation == current && it.locale == locale }?.let { return it.apps }
        val categories = mutableMapOf<String, MutableSet<String>>()
        for (role in listOf("gallery", "email", "maps", "music", "calendar")) {
            val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
                .addCategory("android.intent.category.APP_" + role.uppercase(Locale.ROOT))
            for (activity in packages.queryIntentActivities(intent, 0)) {
                categories.getOrPut(activity.activityInfo.packageName) { mutableSetOf() }.add(role)
            }
        }
        val apps = launcherApps.getActivityList(null, Process.myUserHandle())
            .map { InstalledApp(it.applicationInfo.packageName, it.label.toString(), categories[it.applicationInfo.packageName].orEmpty()) }
            .distinctBy { it.packageName }
        cached = AppList(current, locale, apps)
        return apps
    }

    private fun forget() {
        generation.incrementAndGet()
    }
}
