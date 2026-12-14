package app.alamos.agent.platform.device.read

import android.Manifest
import android.accounts.AccountManager
import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.provider.Telephony
import android.telecom.TelecomManager
import app.alamos.agent.domain.planner.read.Account
import app.alamos.agent.domain.planner.read.DefaultApps
import app.alamos.agent.domain.planner.read.Position
import app.alamos.agent.domain.planner.read.ReadSources
import app.alamos.agent.domain.snapshot.notification.NotificationHistory
import app.alamos.agent.domain.snapshot.state.InstalledApp
import app.alamos.agent.platform.device.state.RegionReader

internal class AndroidReadSources(private val context: Context) {
    private val packages = context.packageManager
    private val region = RegionReader(context)

    fun sources(notifications: NotificationHistory) = ReadSources(
        region = region::read,
        notifications = notifications,
        foreground = ::foreground,
        defaults = ::defaults,
        location = ::location,
        savedWifi = ::savedWifi,
        accounts = ::accounts,
    )

    @Suppress("DEPRECATION")
    private fun foreground(): InstalledApp? {
        if (context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return null
        val top = context.getSystemService(ActivityManager::class.java)
            .getRunningTasks(1).firstOrNull()?.topActivity?.packageName ?: return null
        if (top == home()) return null
        return InstalledApp(top, packages.getApplicationLabel(packages.getApplicationInfo(top, 0)).toString())
    }

    private fun defaults() = DefaultApps(
        browser = handler(Intent(Intent.ACTION_VIEW, WEB_PAGE).addCategory(Intent.CATEGORY_BROWSABLE)),
        messages = Telephony.Sms.getDefaultSmsPackage(context),
        phone = context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage,
        home = home(),
    )

    private fun home() = handler(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))

    private fun handler(intent: Intent): String? =
        packages.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            ?.takeUnless { it == CHOOSER_PACKAGE }

    private fun location(): Position? {
        requireLocationAccess()
        val locations = context.getSystemService(LocationManager::class.java)
        return locations.getProviders(true)
            .mapNotNull(locations::getLastKnownLocation)
            .maxByOrNull { it.time }
            ?.let { Position(it.latitude, it.longitude, it.accuracy, it.time) }
    }

    @Suppress("DEPRECATION")
    private fun savedWifi(): List<String> {
        requireLocationAccess()
        return context.getSystemService(WifiManager::class.java).configuredNetworks.orEmpty()
            .mapNotNull { it.SSID?.removeSurrounding(SSID_QUOTE) }
            .distinct()
    }

    private fun requireLocationAccess() {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException()
        }
    }

    private fun accounts(): List<Account> =
        AccountManager.get(context).accounts.map { Account(it.name, it.type) }

    private companion object {
        const val CHOOSER_PACKAGE = "android"
        const val SSID_QUOTE = "\""
        val WEB_PAGE: Uri = Uri.parse("http://")
    }
}
