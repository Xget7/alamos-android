package app.alamos.agent.domain.agent

import app.alamos.agent.domain.planner.read.Planning
import java.net.URI
import java.net.URISyntaxException

internal enum class SearchStatus(val wire: String) {
    STARTED("started"),
    DONE("done"),
    FAILED("failed"),
}

internal data class WebSource(val title: String, val url: String)

internal data class SearchActivity(val id: String, val status: SearchStatus, val query: String = "", val sources: List<WebSource> = emptyList()) {
    fun after(earlier: SearchActivity?): SearchActivity =
        if (earlier == null) this else copy(query = query.ifEmpty { earlier.query }, sources = sources.ifEmpty { earlier.sources })

    fun toWire(): Map<String, Any?> = mapOf(
        ActivityField.KIND to ActivityField.WEB_SEARCH,
        AgentField.ID to id,
        ActivityField.STATUS to status.wire,
        ActivityField.QUERY to query,
        ActivityField.SOURCES to sources.map { mapOf(ActivityField.TITLE to it.title, ActivityField.URL to it.url) },
    )

    companion object {
        fun read(raw: Any?): SearchActivity? {
            val map = raw as? Map<*, *> ?: return null
            if (map[ActivityField.KIND] != ActivityField.WEB_SEARCH) return null
            val id = (map[AgentField.ID] as? String)?.takeIf(String::isNotEmpty) ?: return null
            val status = SearchStatus.entries.firstOrNull { it.wire == map[ActivityField.STATUS] } ?: return null
            val sources = (map[ActivityField.SOURCES] as? List<*>).orEmpty().mapNotNull { entry ->
                val source = entry as? Map<*, *> ?: return@mapNotNull null
                val url = (source[ActivityField.URL] as? String)?.takeIf(WebAddress::allowed) ?: return@mapNotNull null
                WebSource((source[ActivityField.TITLE] as? String).orEmpty().take(ActivityField.MAX_TITLE), url)
            }
            return SearchActivity(id, status, (map[ActivityField.QUERY] as? String).orEmpty().take(ActivityField.MAX_QUERY), sources.take(ActivityField.MAX_SOURCES))
        }
    }
}

internal object ActivityField {
    const val ACTIVITY = "activity"
    const val ACTIVITIES = "activities"
    const val KIND = "kind"
    const val WEB_SEARCH = "web_search"
    const val STATUS = "status"
    const val QUERY = "query"
    const val SOURCES = "sources"
    const val TITLE = "title"
    const val URL = "url"
    const val MAX_TITLE = 200
    const val MAX_QUERY = 300
    const val MAX_SOURCES = 8
}

internal data class PageLink(val text: String, val url: String)

internal sealed interface PageRead {
    data class Page(val title: String, val url: String, val text: String, val links: List<PageLink>) : PageRead

    data class Failed(val reason: String) : PageRead
}

internal interface PageBrowser {
    fun open(url: String, done: (PageRead) -> Unit): Planning

    fun follow(link: Int, done: (PageRead) -> Unit): Planning

    fun release()
}

internal fun interface HostLookup {
    fun addresses(host: String): List<ByteArray>?
}

internal object WebAddress {
    private val SCHEMES = setOf("http", "https")
    private const val SECURE = "https://"
    private const val LOCAL_NAME = "localhost"
    private val LOCAL_SUFFIXES = listOf(".localhost", ".local")
    private const val MAX_CHARS = 2_000
    private const val OPEN_BRACKET = '['
    private const val CLOSE_BRACKET = ']'

    fun allowed(url: String): Boolean {
        val host = checkedHost(url) ?: return false
        return literal(host)?.let(NetAddress::public) ?: publicName(host)
    }

    fun reaches(url: String, lookup: HostLookup): Boolean {
        val host = checkedHost(url) ?: return false
        literal(host)?.let { return NetAddress.public(it) }
        if (!publicName(host)) return false
        val found = lookup.addresses(host) ?: return false
        return found.isNotEmpty() && found.all(NetAddress::public)
    }

    private fun publicName(host: String): Boolean =
        host.first() != OPEN_BRACKET && !NetAddress.endsInNumber(host) &&
            host != LOCAL_NAME && LOCAL_SUFFIXES.none(host::endsWith) && host.contains('.')

    private fun checkedHost(url: String): String? {
        if (url.length > MAX_CHARS) return null
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return null
        }
        if (uri.scheme?.lowercase() !in SCHEMES || uri.userInfo != null) return null
        return uri.host?.lowercase()?.trimEnd('.')?.takeIf(String::isNotEmpty)
    }

    private fun literal(host: String): ByteArray? = when {
        host.first() == OPEN_BRACKET && host.last() == CLOSE_BRACKET -> NetAddress.ipv6(host.substring(1, host.length - 1))
        NetAddress.endsInNumber(host) -> NetAddress.ipv4(host)
        else -> null
    }

    fun opens(url: String): Boolean = url.startsWith(SECURE, ignoreCase = true) && allowed(url)

    fun host(url: String): String = try {
        URI(url).host.orEmpty().removePrefix(WWW)
    } catch (_: URISyntaxException) {
        ""
    }

    private const val WWW = "www."
}

internal object PageText {
    const val TITLE = "Title: "
    const val URL = "URL: "
    const val LINKS = "Links:"
    const val NO_LINKS = "Links: none"
    const val MAX_LINKS = 40
    const val NO_PAGE = "No page is open. Call browser_open first."
    const val NO_LINK = "The page has no link with this number."
    const val NOT_ALLOWED = "The phone opens only public https addresses."
    const val BUSY = "The browser of the phone loads one page at a time. Call again after the result."
    const val STOPPED = "The page load was stopped."
    const val TIMED_OUT = "The page did not load in time."
    const val UNREADABLE = "The phone could not read the page."
    const val BLOCKED = "The page went to an address that the phone does not open."
    const val HTTP_STATUS = "The site answered with HTTP status "
    const val LOAD_FAILED = "The page did not load: "
    private const val MAX_BODY = 3_200
    private const val MAX_TOTAL = 5_600
    private const val MAX_LINK_TEXT = 60
    private const val MAX_LINK_URL = 120
    private const val CUT_MARK = "…"

    fun of(page: PageRead.Page): String {
        val out = StringBuilder()
        out.append(TITLE).append(line(page.title, MAX_LINK_URL)).append('\n')
        out.append(URL).append(page.url.take(MAX_LINK_URL * 2)).append("\n\n")
        out.append(cut(page.text.trim(), MAX_BODY)).append("\n\n")
        if (page.links.isEmpty()) return out.append(NO_LINKS).toString()
        out.append(LINKS)
        page.links.take(MAX_LINKS).forEachIndexed { index, link ->
            val row = "\n${index + 1}. ${line(link.text, MAX_LINK_TEXT)} - ${cut(link.url, MAX_LINK_URL)}"
            if (out.length + row.length > MAX_TOTAL) return out.toString()
            out.append(row)
        }
        return out.toString()
    }

    fun source(text: String): WebSource? {
        val lines = text.lineSequence().take(2).toList()
        val title = lines.getOrNull(0)?.takeIf { it.startsWith(TITLE) }?.removePrefix(TITLE) ?: return null
        val url = lines.getOrNull(1)?.takeIf { it.startsWith(URL) }?.removePrefix(URL)?.takeIf(WebAddress::allowed) ?: return null
        return WebSource(title, url)
    }

    private fun line(text: String, max: Int) = cut(text.replace(Regex("""\s+"""), " ").trim(), max)

    private fun cut(text: String, max: Int) =
        if (text.length <= max) text else text.take(max - 1).dropLastWhile { it.isHighSurrogate() } + CUT_MARK
}
