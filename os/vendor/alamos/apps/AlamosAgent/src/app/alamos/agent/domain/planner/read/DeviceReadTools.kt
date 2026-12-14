package app.alamos.agent.domain.planner.read

import app.alamos.agent.domain.snapshot.text.NotificationsBlock
import app.alamos.agent.domain.snapshot.text.StableBlock
import app.alamos.agent.domain.snapshot.text.UntrustedText
import app.alamos.agent.domain.time.TimeUnits
import java.util.Locale

internal object DeviceReadTools {
    fun all(sources: ReadSources, clock: () -> Long = System::currentTimeMillis) = ReadTools(
        listOf(
            ReadTool(
                name = ReadToolText.READ_NOTIFICATION_TEXT,
                description = ReadToolText.READ_NOTIFICATION_TEXT_DESCRIPTION,
                arguments = listOf(
                    Argument(ReadToolText.IDS, ArgumentType.TEXT_LIST, ReadToolText.IDS_DESCRIPTION),
                    Argument(ReadToolText.APP, ArgumentType.TEXT, ReadToolText.APP_DESCRIPTION),
                    Argument(ReadToolText.TITLE_CONTAINS, ArgumentType.TEXT, ReadToolText.TITLE_CONTAINS_DESCRIPTION),
                    Argument(ReadToolText.SINCE_MINUTES, ArgumentType.WHOLE_NUMBER, ReadToolText.SINCE_MINUTES_DESCRIPTION),
                ),
                example = ReadToolText.READ_NOTIFICATION_TEXT_EXAMPLE,
                maxResultCharacters = ReadToolLimits.NOTIFICATION_TEXT_CHARACTERS,
                whenEmpty = ReadToolText.READ_NOTIFICATION_TEXT_EMPTY,
                whenCut = ReadToolText.READ_NOTIFICATION_TEXT_CUT,
            ) { arguments -> notifications(sources, clock(), arguments) },
            ReadTool(
                name = ReadToolText.GET_FOREGROUND_APP,
                description = ReadToolText.GET_FOREGROUND_APP_DESCRIPTION,
                arguments = emptyList(),
                example = ReadToolText.NO_ARGUMENTS_EXAMPLE,
                maxResultCharacters = ReadToolLimits.FOREGROUND_APP_CHARACTERS,
                whenEmpty = ReadToolText.NONE,
                whenCut = ReadToolText.PLAN_WITHOUT,
            ) { sequenceOf(sources.foreground()?.let(StableBlock::line) ?: ReadToolText.NONE) },
            ReadTool(
                name = ReadToolText.GET_DEFAULT_APPS,
                description = ReadToolText.GET_DEFAULT_APPS_DESCRIPTION,
                arguments = emptyList(),
                example = ReadToolText.NO_ARGUMENTS_EXAMPLE,
                maxResultCharacters = ReadToolLimits.DEFAULT_APPS_CHARACTERS,
                whenEmpty = ReadToolText.NONE,
                whenCut = ReadToolText.PLAN_WITHOUT,
            ) {
                val defaults = sources.defaults()
                sequenceOf(
                    ReadToolText.BROWSER + packageName(defaults.browser),
                    ReadToolText.MESSAGES + packageName(defaults.messages),
                    ReadToolText.PHONE + packageName(defaults.phone),
                    ReadToolText.HOME + packageName(defaults.home),
                )
            },
            ReadTool(
                name = ReadToolText.GET_LAST_LOCATION,
                description = ReadToolText.GET_LAST_LOCATION_DESCRIPTION,
                arguments = emptyList(),
                example = ReadToolText.NO_ARGUMENTS_EXAMPLE,
                maxResultCharacters = ReadToolLimits.LAST_LOCATION_CHARACTERS,
                whenEmpty = ReadToolText.UNKNOWN,
                whenCut = ReadToolText.PLAN_WITHOUT,
            ) { sequenceOf(sources.location()?.let { location(it, clock()) } ?: ReadToolText.UNKNOWN) },
            ReadTool(
                name = ReadToolText.LIST_SAVED_WIFI_NETWORKS,
                description = ReadToolText.LIST_SAVED_WIFI_NETWORKS_DESCRIPTION,
                arguments = emptyList(),
                example = ReadToolText.NO_ARGUMENTS_EXAMPLE,
                maxResultCharacters = ReadToolLimits.SAVED_WIFI_NETWORKS_CHARACTERS,
                whenEmpty = ReadToolText.LIST_SAVED_WIFI_NETWORKS_EMPTY,
                whenCut = ReadToolText.LIST_SAVED_WIFI_NETWORKS_CUT,
            ) { sources.savedWifi().asSequence().map(UntrustedText::quote) },
            ReadTool(
                name = ReadToolText.LIST_ACCOUNTS,
                description = ReadToolText.LIST_ACCOUNTS_DESCRIPTION,
                arguments = emptyList(),
                example = ReadToolText.NO_ARGUMENTS_EXAMPLE,
                maxResultCharacters = ReadToolLimits.ACCOUNTS_CHARACTERS,
                whenEmpty = ReadToolText.LIST_ACCOUNTS_EMPTY,
                whenCut = ReadToolText.LIST_ACCOUNTS_CUT,
            ) {
                sources.accounts().asSequence().map {
                    ReadToolText.ACCOUNT_TYPE + UntrustedText.quote(it.type) + ReadToolText.ACCOUNT_NAME + UntrustedText.quote(it.name)
                }
            },
        ),
    )

    private fun notifications(sources: ReadSources, now: Long, arguments: Arguments): Sequence<String> {
        val ids = arguments.texts(ReadToolText.IDS).toHashSet()
        val app = arguments.text(ReadToolText.APP)
        val title = arguments.text(ReadToolText.TITLE_CONTAINS)
        val oldest = arguments.number(ReadToolText.SINCE_MINUTES)
            ?.let { now - it.coerceAtMost(TimeUnits.MINUTES_IN_A_YEAR) * TimeUnits.MILLIS_IN_A_MINUTE }
        val view = sources.notifications.read()
        val local = sources.region().at(now)
        val matches = view.newestFirst.asSequence()
            .filter { stored ->
                val record = stored.record
                (ids.isEmpty() || stored.indexId in ids) &&
                    (app == null || record.app == app) &&
                    (title == null || record.title.contains(title, ignoreCase = true)) &&
                    (oldest == null || record.postedAtMillis >= oldest)
            }
            .map { NotificationsBlock.fullLine(it, local) }
        return if (view.receiving) matches else sequenceOf(ReadToolText.NOT_RECEIVING) + matches
    }

    private fun location(position: Position, now: Long) = String.format(
        Locale.ROOT, ReadToolText.LOCATION_FORMAT,
        position.latitude, position.longitude, position.accuracyMeters,
        ((now - position.atMillis) / TimeUnits.MILLIS_IN_A_SECOND).coerceAtLeast(0),
    )

    private fun packageName(name: String?) = name?.let(UntrustedText::name) ?: ReadToolText.NONE
}
