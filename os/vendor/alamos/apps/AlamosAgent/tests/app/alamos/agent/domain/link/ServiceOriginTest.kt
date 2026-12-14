package app.alamos.agent.domain.link

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServiceOriginTest {
    private val token = "ab".repeat(32)

    @Test
    fun `a pairing binds one token to one TLS or loopback origin`() {
        val paired = ServiceOrigin.parse("""{"origin":"https://alamos.example/","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token"}""")
        assertEquals("https://alamos.example", paired?.value)
        assertEquals(token, paired?.token)
        assertEquals("http://127.0.0.1:8787", ServiceOrigin.parse("""{"origin":"http://127.0.0.1:8787/","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token"}""")?.value)
    }

    @Test
    fun `a pairing without a token or with another origin fails closed`() {
        for (bad in listOf("", "{", "{}",
            """{"origin":"http://127.0.0.1:8787"}""",
            """{"origin":"http://127.0.0.1:8787","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":null}""",
            """{"origin":"https://alamos.example","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token","extra":1}""",
            """{"origin":"http://alamos.example","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token"}""",
            """{"origin":"http://localhost:8787","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token"}""",
            """{"origin":"http://127.0.0.1.external","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token"}""",
            """{"origin":"https://user@alamos.example","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token"}""",
            """{"origin":"https://alamos.example/p","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token"}""",
            """{"origin":"https://alamos.example/?q","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token"}""",
            """{"origin":"https://alamos.example/#f","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token"}""",
            """{"origin":"https://alamos.example:65536","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token"}""",
            """{"origin":"https://alamos.example","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"header\nvalue"}""")) {
            assertNull(ServiceOrigin.parse(bad), bad)
        }
    }
}
