package app.alamos.agent.domain.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebActivityTest {
    @Test
    fun `only a public http or https address is allowed and only https opens`() {
        assertTrue(WebAddress.allowed("https://example.com/a?b=1"))
        assertTrue(WebAddress.allowed("http://news.example.org/"))
        assertTrue(WebAddress.allowed("https://8.8.8.8/"))
        assertTrue(WebAddress.opens("HTTPS://example.com/"))
        assertFalse(WebAddress.opens("http://example.com/"))
        for (url in listOf(
            "https://localhost/", "https://router.local/", "https://intranet/", "https://[::1]/", "https://127.0.0.1/", "https://10.0.0.1/",
            "https://172.16.4.1/", "https://192.168.1.1/", "https://169.254.169.254/", "https://100.64.0.1/", "https://0.0.0.0/",
            "https://user:pass@example.com/", "file:///sdcard/a.html", "content://media/1", "javascript:alert(1)", "intent://x#Intent;end", "not a url",
            "https://example.com/" + "a".repeat(2_000),
        )) {
            assertFalse(WebAddress.allowed(url), url)
            assertFalse(WebAddress.opens(url), url)
        }
    }

    @Test
    fun `a numeric host is read as the address that a browser reaches`() {
        for (url in listOf(
            "https://0177.0.0.1/", "https://0x7f.0.0.1/", "https://2130706433/", "https://0x7f000001/", "https://127.1/", "https://012.0.0.1/",
            "https://0300.0250.0.1/", "https://192.168.257/", "https://0xa9.0xfe.0xa9.0xfe/",
        )) {
            assertFalse(WebAddress.allowed(url), url)
        }
        assertTrue(WebAddress.allowed("https://010.8.8.8/"))
        assertTrue(WebAddress.allowed("https://134744072/"))
    }

    @Test
    fun `each non-public range is refused for IPv4 and IPv6, and a public IPv6 literal is allowed`() {
        for (url in listOf(
            "https://192.0.0.1/", "https://192.0.2.1/", "https://198.18.0.1/", "https://198.19.255.255/", "https://198.51.100.7/", "https://203.0.113.9/",
            "https://224.0.0.1/", "https://240.0.0.1/", "https://255.255.255.255/", "https://100.127.255.255/", "https://172.31.0.1/", "https://test.localhost/",
            "https://[::]/", "https://[::1]/", "https://[::ffff:127.0.0.1]/", "https://[::ffff:8.8.8.8]/", "https://[::ffff:7f00:1]/", "https://[::127.0.0.1]/",
            "https://[fe80::1]/", "https://[fe80::1%25eth0]/", "https://[fec0::1]/", "https://[fc00::1]/", "https://[fd12:3456::1]/", "https://[ff02::1]/",
            "https://[64:ff9b::7f00:1]/", "https://[64:ff9b:1::1]/", "https://[100::1]/", "https://[2001::1]/", "https://[2001:db8::1]/", "https://[2002:7f00:1::1]/",
            "https://[3fff::1]/", "https://[5f00::1]/", "https://[1:2:3:4:5:6:7:8:9]/", "https://[1::2::3]/", "https://[12345::1]/",
        )) {
            assertFalse(WebAddress.allowed(url), url)
        }
        for (url in listOf("https://[2606:4700:4700::1111]/", "https://[2001:4860:4860::8888]/", "https://[2a00:1450:4001:80b::200e]/", "https://100.128.0.1/", "https://172.32.0.1/")) {
            assertTrue(WebAddress.allowed(url), url)
        }
    }

    @Test
    fun `a name is reached only when each address that it resolves to is public`() {
        val asked = mutableListOf<String>()
        val answers = mapOf(
            "127.0.0.1.nip.io" to listOf(NetAddress.ipv4("127.0.0.1")!!),
            "example.com" to listOf(NetAddress.ipv4("93.184.215.14")!!),
            "mixed.example" to listOf(NetAddress.ipv4("93.184.215.14")!!, NetAddress.ipv4("192.168.1.1")!!),
            "v6.example" to listOf(NetAddress.ipv6("2606:4700:4700::1111")!!),
            "ula.example" to listOf(NetAddress.ipv6("fd00::1")!!),
            "empty.example" to emptyList(),
        )
        val lookup = HostLookup { host -> asked += host; answers[host] }

        assertFalse(WebAddress.reaches("https://127.0.0.1.nip.io/", lookup))
        assertTrue(WebAddress.reaches("https://Example.com/a", lookup))
        assertFalse(WebAddress.reaches("https://mixed.example/", lookup))
        assertTrue(WebAddress.reaches("https://v6.example/", lookup))
        assertFalse(WebAddress.reaches("https://ula.example/", lookup))
        assertFalse(WebAddress.reaches("https://empty.example/", lookup))
        assertFalse(WebAddress.reaches("https://unknown.example/", lookup))
        asked.clear()
        assertTrue(WebAddress.reaches("https://8.8.8.8/", lookup))
        assertFalse(WebAddress.reaches("https://10.0.0.1/", lookup))
        assertFalse(WebAddress.reaches("https://localhost/", lookup))
        assertEquals(emptyList(), asked)
    }

    @Test
    fun `the host of an address has no www prefix`() {
        assertEquals("example.com", WebAddress.host("https://www.example.com/a"))
        assertEquals("", WebAddress.host("not a url"))
    }

    @Test
    fun `the page text has the title, the address, the body and numbered links`() {
        val page = PageRead.Page(" Top  news ", "https://example.com/news", "  Rain today.  ", listOf(PageLink("More\nnews", "https://example.com/more"), PageLink("", "https://example.com/x")))
        val text = PageText.of(page)
        assertEquals("Title: Top news\nURL: https://example.com/news\n\nRain today.\n\nLinks:\n1. More news - https://example.com/more\n2.  - https://example.com/x", text)
        assertEquals(WebSource("Top news", "https://example.com/news"), PageText.source(text))
    }

    @Test
    fun `a long page is cut and a page without links says so`() {
        val long = PageRead.Page("T", "https://example.com/", "word ".repeat(2_000), List(40) { PageLink("Link $it " + "x".repeat(80), "https://example.com/" + "p".repeat(200) + it) })
        val text = PageText.of(long)
        assertTrue(text.length <= 5_600, text.length.toString())
        assertTrue(text.contains("\n1. "))
        assertTrue(PageText.of(PageRead.Page("T", "https://example.com/", "Body", emptyList())).endsWith("Links: none"))
    }

    @Test
    fun `a failure text has no source`() {
        assertNull(PageText.source(PageText.TIMED_OUT))
        assertNull(PageText.source("Title: A\nURL: https://localhost/"))
    }

    @Test
    fun `a later search event keeps the earlier query and sources and reads back from its wire form`() {
        val started = SearchActivity("s1", SearchStatus.STARTED, "news")
        val done = SearchActivity("s1", SearchStatus.DONE, "", listOf(WebSource("Paper", "https://paper.example/a"))).after(started)
        assertEquals(SearchActivity("s1", SearchStatus.DONE, "news", listOf(WebSource("Paper", "https://paper.example/a"))), done)
        assertEquals(done, SearchActivity.read(done.toWire()))
        assertEquals(done, SearchActivity("s1", SearchStatus.FAILED).after(done).copy(status = SearchStatus.DONE))
    }
}
