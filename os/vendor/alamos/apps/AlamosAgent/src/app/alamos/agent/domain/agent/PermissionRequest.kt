package app.alamos.agent.domain.agent

import app.alamos.agent.domain.snapshot.state.InstalledApp

/** Parse only an entire user turn. Tool output, app text and history never enter this parser. */
internal data class PermissionRequest(val app: String, val permission: String, val grant: Boolean) {
    fun resolve(apps: List<InstalledApp>): String? = apps.filter {
        it.label.equals(app, true) || it.packageName.equals(app, true)
    }.map { it.packageName }.distinct().singleOrNull()

    companion object {
        val settings = PermissionRequest("", "", false)
        val clarify = PermissionRequest("", "", true)
        private val allow = Regex("""allow (.+?) to use (?:the |my )?(.+)""", RegexOption.IGNORE_CASE)
        private val bulk = Regex("""(?:grant|give|allow|revoke|remove|dale|concede|otorga|quita|revoca) .*(?:all permissions|todos los permisos).*""", RegexOption.IGNORE_CASE)
        private val commands = listOf(
            Regex("""(?:grant|give) (?:the )?(.+?) (?:permission |access )?to (.+)""", RegexOption.IGNORE_CASE) to true,
            Regex("""(?:revoke|remove) (?:the )?(.+?) (?:permission |access )?from (.+)""", RegexOption.IGNORE_CASE) to false,
            Regex("""(?:dale|d[aá]|concede|conced[eé]le|otorga|otorg[aá]) (?:el )?(?:permiso de |acceso al |acceso a la )?(.+?) a (.+)""", RegexOption.IGNORE_CASE) to true,
            Regex("""(?:quitale|qu[ií]tale|revoc[aá]|quita|sacale) (?:el )?(?:permiso de |acceso al |acceso a la )?(.+?) (?:a|de) (.+)""", RegexOption.IGNORE_CASE) to false,
        )
        private val aliases = mapOf(
            "microphone" to "RECORD_AUDIO", "mic" to "RECORD_AUDIO", "micrófono" to "RECORD_AUDIO", "microfono" to "RECORD_AUDIO",
            "camera" to "CAMERA", "cámara" to "CAMERA", "camara" to "CAMERA",
            "contacts" to "READ_CONTACTS", "contactos" to "READ_CONTACTS",
            "notifications" to "POST_NOTIFICATIONS", "notificaciones" to "POST_NOTIFICATIONS",
            "location" to "ACCESS_COARSE_LOCATION", "ubicación" to "ACCESS_COARSE_LOCATION",
            "precise location" to "ACCESS_FINE_LOCATION", "ubicación precisa" to "ACCESS_FINE_LOCATION",
            "photos" to "READ_MEDIA_IMAGES", "fotos" to "READ_MEDIA_IMAGES",
            "calendar" to "READ_CALENDAR", "calendario" to "READ_CALENDAR",
            "bluetooth" to "BLUETOOTH_CONNECT", "phone calls" to "CALL_PHONE", "llamadas" to "CALL_PHONE",
        )
        private val platform = Regex("""android\.permission\.[A-Z][A-Z0-9_]*""")

        fun parse(text: String): PermissionRequest? {
            if (text.length > 300 || '\n' in text) return null
            val input = text.trim().trimEnd('.', '!').replace(Regex("""\s+"""), " ")
            if (input.lowercase() in setOf("manage app permissions", "gestionar permisos de apps", "administrar permisos de apps")) return settings
            if (bulk.matches(input)) return clarify
            allow.matchEntire(input)?.let { match ->
                val (app, item) = match.destructured
                aliases[item.lowercase()]?.let { return PermissionRequest(app, "android.permission.$it", true) }
            }
            for ((pattern, grant) in commands) {
                val match = pattern.matchEntire(input) ?: continue
                val (name, app) = match.destructured
                val permission = aliases[name.lowercase()]?.let { "android.permission.$it" }
                    ?: name.takeIf(platform::matches) ?: continue
                return PermissionRequest(app, permission, grant)
            }
            return null
        }
    }
}
