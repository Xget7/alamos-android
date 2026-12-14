package app.alamos.agent.domain.planner.read

import app.alamos.agent.domain.snapshot.state.InstalledApp
import app.alamos.agent.domain.snapshot.text.UntrustedText

internal class AppResolver(
    apps: () -> List<InstalledApp>,
    private val userText: String,
    private val defaults: () -> DefaultApps? = { null },
    private val allowAll: Boolean = false,
) {
    private val inventory by lazy { apps().toList() }
    private val exact = linkedMapOf<String, InstalledApp>()
    private val candidates = linkedMapOf<String, InstalledApp>()
    fun candidates(): List<InstalledApp> = candidates.values.take(MAX_NAMES)

    private val replacement = REPLACEMENT.find(userText)?.groupValues?.get(1)

    val tool = ReadTool(
        name = ReadToolText.RESOLVE_APPS,
        description = "Find installed apps by exact launcher label or package ID in the user request. " +
            "A default app from get_default_apps resolves when the user names its role: browser, messages, phone or home. " +
            "With Allow All on, each installed app resolves. " +
            "For system controls, resolve Settings. " +
            "Use ride_hailing to list installed ride apps as alternatives. Ask the user before using an alternative.",
        arguments = listOf(
            Argument("names", ArgumentType.TEXT_LIST, "Up to 8 exact launcher labels or package IDs from the user request."),
            Argument("category", ArgumentType.TEXT, "Optional app role: ride_hailing, gallery, email, maps, music or calendar."),
        ),
        example = """{"names":["Uber"],"category":"ride_hailing"}""",
        maxResultCharacters = MAX_RESULT_CHARACTERS,
        whenEmpty = "No installed app matched.",
        whenCut = "Ask for fewer apps.",
        validate = { arguments ->
            val names = arguments.texts("names")
            val category = arguments.text("category")
            require(names.size <= MAX_NAMES && names.none(String::isBlank)) {
                "Provide at most 8 nonempty app names."
            }
            require(category == null || category in CATEGORIES) {
                "Unsupported app category."
            }
            require(names.isNotEmpty() || category != null) {
                "Provide at least one app name or the category."
            }
        },
    ) { arguments ->
        val result = resolve(arguments.texts("names"), arguments.text("category"))
        synchronized(exact) {
            result.exact.forEach { match -> exact[match.packageName] = match }
        }
        result.lines.asSequence()
    }

    fun exactMatches(): List<InstalledApp> = synchronized(exact) {
        exact.values.sortedBy(InstalledApp::packageName)
    }

    private fun resolve(names: List<String>, category: String?): Resolution {
        val lines = names.map(::resolveName).toMutableList()
        if (category != null) {
            val matchedPackages = lines.mapNotNull { it.exact?.packageName }.toSet()
            val alternatives = inventory.asSequence()
                .filter { (category in it.categories || category == RIDE_HAILING && it.packageName in RIDE_PACKAGES) && it.packageName !in matchedPackages }
                .distinctBy(InstalledApp::packageName)
                .sortedBy(InstalledApp::packageName)
                .toList()
            if (alternatives.isEmpty()) lines += Line(if (category == RIDE_HAILING) "No installed ride app alternatives." else "No installed app for this category.")
            for (app in alternatives.take(MAX_NAMES)) {
                if (matchedPackages.isEmpty()) candidates[app.packageName] = app
                val prefix = if (category == RIDE_HAILING) "Alternative ride app: " else "Installed candidate: "
                lines += Line(prefix + appLine(app))
            }
        }
        var characters = 0
        val visible = lines.takeWhile { line ->
            characters += line.text.length + 1
            characters <= MAX_RESULT_CHARACTERS - CUT_LENGTH
        }
        val visibleText = visible.map(Line::text)
        return Resolution(
            visible.mapNotNull(Line::exact),
            if (visible.size == lines.size) visibleText else visibleText + CUT_NOTE,
        )
    }

    private fun resolveName(name: String): Line {
        val quoted = UntrustedText.quote(name)
        val knownPackage = when {
            name.equals("Settings", ignoreCase = true) || name.equals(SETTINGS_PACKAGE, ignoreCase = true) ->
                SETTINGS_PACKAGE
            else -> RIDE_ALIASES.entries.firstOrNull { (alias, _) -> name.equals(alias, ignoreCase = true) }?.value
        }
        val systemControl = knownPackage == SETTINGS_PACKAGE && OS_CONTROL.containsMatchIn(userText)
        val text = if (knownPackage in RIDE_PACKAGES) replacement ?: userText else userText
        if (!systemControl && !allowAll && !mentioned(name, text) && !namedDefault(name)) {
            return Line(NOT_AUTHORIZED + quoted + NOT_AUTHORIZED_ADVICE)
        }
        val candidates = inventory.filter { app ->
            if (knownPackage != null) {
                app.packageName == knownPackage
            } else {
                app.packageName.equals(name, ignoreCase = true) || app.label.equals(name, ignoreCase = true)
            }
        }.distinctBy(InstalledApp::packageName)
        val match = candidates.singleOrNull()
        if (match?.packageName in RIDE_PACKAGES && replacement != null && !mentioned(name, replacement)) {
            return Line("Ride app was superseded by the user clarification: " + quoted)
        }
        return when {
            match != null -> Line("Exact match for " + quoted + ": " + appLine(match), match)
            candidates.isEmpty() -> Line("No installed app matches " + quoted + ".")
            else -> {
                candidates.take(MAX_NAMES).forEach { this.candidates[it.packageName] = it }
                Line("More than one installed app matches " + quoted + ". Show the app choices.")
            }
        }
    }

    private fun namedDefault(name: String): Boolean {
        val held = defaults() ?: return false
        val roles = listOf(held.browser to BROWSER_ROLE, held.messages to MESSAGES_ROLE, held.phone to PHONE_ROLE, held.home to HOME_ROLE)
        return roles.any { (holder, words) ->
            holder != null && words.containsMatchIn(userText) &&
                inventory.any { it.packageName == holder && (it.packageName.equals(name, true) || it.label.equals(name, true)) }
        }
    }

    private fun mentioned(name: String, text: String): Boolean =
        Regex(
            """(?<![\p{L}\p{M}\p{N}_])(?<![\p{L}\p{M}\p{N}_]\.)""" + Regex.escape(name) +
                """(?![\p{L}\p{M}\p{N}_]|\.[\p{L}\p{M}\p{N}_])""",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(text)

    private fun appLine(app: InstalledApp): String =
        UntrustedText.quote(app.packageName) + ' ' + UntrustedText.quote(app.label)

    private data class Line(val text: String, val exact: InstalledApp? = null)

    private data class Resolution(val exact: List<InstalledApp>, val lines: List<String>)

    private companion object {
        const val NOT_AUTHORIZED = "Not authorized: "
        const val NOT_AUTHORIZED_ADVICE = " is not in the user request and is not the default app of a role that the user named. " +
            "Ask the user to name the app or to turn on Allow All in Alamos, Tasks."
        val BROWSER_ROLE = Regex("""\b(browser|navegador|web)\b""", RegexOption.IGNORE_CASE)
        val MESSAGES_ROLE = Regex("""\b(messages?|sms|texts?|mensajes?)\b""", RegexOption.IGNORE_CASE)
        val PHONE_ROLE = Regex("""\b(phone|dialer|calls?|tel[eé]fono|llamadas?)\b""", RegexOption.IGNORE_CASE)
        val HOME_ROLE = Regex("""\b(launcher|home screen|pantalla de inicio)\b""", RegexOption.IGNORE_CASE)
        const val MAX_NAMES = 8
        val CATEGORIES = setOf("ride_hailing", "gallery", "email", "maps", "music", "calendar")
        const val RIDE_HAILING = "ride_hailing"

        const val SETTINGS_PACKAGE = "com.android.settings"
        const val MAX_RESULT_CHARACTERS = 2800
        const val CUT_NOTE = "Some matches are omitted. Ask for fewer apps."
        val CUT_LENGTH = CUT_NOTE.length + 1

        val REPLACEMENT = Regex("""\nUser clarification: Use ([^\r\n]+) instead\z""", RegexOption.IGNORE_CASE)
        val OS_CONTROL = Regex(
            """\b(data saver|battery saver|airplane mode|flight mode|wi[- ]?fi|bluetooth|mobile data|hotspot|do not disturb|dark mode|screen timeout|auto[- ]?rotate)\b""",
            RegexOption.IGNORE_CASE,
        )

        // Rider app IDs from the publishers' Google Play listings.
        val RIDE_ALIASES = mapOf(
            "Uber" to "com.ubercab",
            "DiDi" to "com.didiglobal.passenger",
            "Cabify" to "com.cabify.rider",
            "inDrive" to "sinet.startup.inDriver",
        )
        val RIDE_PACKAGES = RIDE_ALIASES.values.toSet()
    }
}
