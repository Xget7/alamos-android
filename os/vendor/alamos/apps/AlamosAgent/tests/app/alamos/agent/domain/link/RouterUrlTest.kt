package app.alamos.agent.domain.link

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RouterUrlTest {
    @Test
    fun `no setting gives the default router URL`() {
        assertEquals("https://api.typesafe.ai/v1/systemone", RouterUrl.load(null)?.value)
        assertEquals(RouterUrl.DEFAULT.value, RouterUrl.load(null)?.value)
    }

    @Test
    fun `a set HTTPS URL replaces the default`() {
        assertEquals("https://router.example/v2/route", RouterUrl.load("https://router.example/v2/route")?.value)
        assertEquals("https://router.example:8443/v1", RouterUrl.load("https://router.example:8443/v1")?.value)
    }

    @Test
    fun `a set value that is not a plain HTTPS URL gives no router`() {
        for (value in listOf(
            "", " ", "not a url", "http://router.example/v1", "https://user:pass@router.example/v1", "https://router.example/v1?key=1",
            "https://router.example/v1#a", "https:///v1", "https://router.example:0/v1", "ftp://router.example/v1", "https://router.example/" + "a".repeat(2_048),
        )) {
            assertNull(RouterUrl.load(value), value)
        }
    }
}
