package app.alamos.agent.platform.link

import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.link.ServiceOrigin
import java.io.File
import java.security.KeyFactory
import java.security.KeyPair
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails

class SessionEnvelopeTest {
    private fun fixture(name: String) = JsonText.read(File(System.getProperty("alamos.test.service"), "envelope/$name.json").readText()) as Map<*, *>

    @Test
    fun publishedEnvelopeMatchesThePhone() {
        val keys = fixture("rfc9180-auth")
        val sample = fixture("session-v1")
        val keyFactory = KeyFactory.getInstance("XDH")
        fun pair(role: String) = KeyPair(
            keyFactory.generatePublic(X509EncodedKeySpec(SessionEnvelope.hex("302a300506032b656e032100" + keys["pk${role}m"]))),
            keyFactory.generatePrivate(PKCS8EncodedKeySpec(SessionEnvelope.hex("302e020100300506032b656e04220420" + keys["sk${role}m"]))),
        )
        val recipient = SessionEnvelope.hex(keys["pkRm"] as String)
        val origin = requireNotNull(ServiceOrigin.parse(JsonText.write(mapOf(
            "origin" to "https://example.org", "device" to "dev_000000000001", "token" to sample["tokenHex"],
            "serviceKey" to SessionEnvelope.encode(recipient),
        ))))
        val request = SessionEnvelope.seal(origin, recipient, pair("S"), 42, "/check",
            (sample["body"] as String).toByteArray(), pair("E"))
        assertContentEquals(SessionEnvelope.hex(sample["requestHex"] as String), request.body)
        val answer = request.answer(200, sample["responseNonce"] as String)
        val bytes = SessionEnvelope.hex(sample["responseHex"] as String)
        assertEquals(sample["answer"], answer.open(bytes).decodeToString())
        assertFails { answer.open(bytes, 1) }
    }
}
