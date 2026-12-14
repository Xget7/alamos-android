package app.alamos.agent.platform.link

import app.alamos.agent.domain.link.KeySlot
import app.alamos.agent.domain.link.RouterUrl
import app.alamos.agent.domain.planner.cloud.LinkFailure
import app.alamos.agent.domain.planner.cloud.LinkReply
import java.net.URI
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HttpsCloudLinkTest {
    private val direct = Executor { it.run() }
    private val keys = mapOf(KeySlot.PLANNER to "planner-secret", KeySlot.JEV to "jev-secret")
    private val replies = mutableListOf<LinkReply>()

    private fun link(server: FakeServer, keys: Map<KeySlot, String> = this.keys) = HttpsCloudLink(
        keys = { keys[it] },
        endpoints = { slot -> CloudEndpoint.of(slot).let { it.at(server.url(URI(it.url).path)) } },
        sender = HttpsSender(),
        workers = direct,
        serial = direct,
    )

    @Test
    fun `a call with the Jev key goes to the System One API with a bearer key`() {
        FakeServer(200, "{\"answers\":{}}").use { server ->
            link(server).send(KeySlot.JEV, "{\"model\":\"jev-latest\"}") { replies += it }

            val call = server.received.single()
            assertEquals("POST", call.method)
            assertEquals("/v1/systemone", call.path)
            assertEquals("Bearer jev-secret", call.headers["authorization"])
            assertEquals("application/json", call.headers["content-type"])
            assertFalse("x-api-key" in call.headers)
            assertEquals("{\"model\":\"jev-latest\"}", call.body)
            assertEquals(LinkReply.Answered(200, "{\"answers\":{}}"), replies.single())
        }
    }

    @Test
    fun `a call with the planner key goes to the Messages API with its key header`() {
        FakeServer(200, "{}").use { server ->
            link(server).send(KeySlot.PLANNER, "{}") { replies += it }

            val call = server.received.single()
            assertEquals("/v1/messages", call.path)
            assertEquals("planner-secret", call.headers["x-api-key"])
            assertEquals("2026-10-21", call.headers["anthropic-version"])
            assertFalse("authorization" in call.headers)
        }
    }

    @Test
    fun `an error status comes back with its body`() {
        FakeServer(422, "{\"detail\":[{\"loc\":[\"body\",\"state\"],\"msg\":\"Field required\",\"type\":\"missing\"}]}").use { server ->
            link(server).send(KeySlot.JEV, "{}") { replies += it }

            assertEquals(422, (replies.single() as LinkReply.Answered).status)
        }
    }

    @Test
    fun `a call whose key is missing fails with no key and sends nothing`() {
        FakeServer(200, "{}").use { server ->
            link(server, keys = mapOf(KeySlot.PLANNER to "planner-secret")).send(KeySlot.JEV, "{}") { replies += it }

            assertEquals(LinkReply.Failed(LinkFailure.NO_KEY), replies.single())
            assertTrue(server.received.isEmpty())
        }
    }

    @Test
    fun `each key slot has the HTTPS endpoint of its service`() {
        assertEquals("https://api.anthropic.com/v1/messages", CloudEndpoint.of(KeySlot.PLANNER).url)
        assertEquals("https://api.typesafe.ai/v1/systemone", CloudEndpoint.of(KeySlot.JEV).url)
    }

    @Test
    fun `the router slot uses the router URL that the setting gives`() {
        val router = checkNotNull(RouterUrl.load("https://router.example/v2/route"))
        assertEquals("https://router.example/v2/route", CloudEndpoint.of(KeySlot.JEV, router).url)
        assertEquals("https://api.anthropic.com/v1/messages", CloudEndpoint.of(KeySlot.PLANNER, router).url)
        assertEquals(listOf("Authorization" to "Bearer k", "content-type" to "application/json"), CloudEndpoint.of(KeySlot.JEV, router).headers("k"))
    }
}
