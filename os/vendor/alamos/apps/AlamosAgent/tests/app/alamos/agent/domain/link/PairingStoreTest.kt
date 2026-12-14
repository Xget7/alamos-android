package app.alamos.agent.domain.link

import java.io.File
import java.nio.file.Files
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PairingStoreTest {
    private class AesBox : SecretBox {
        private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        var refuse = false

        override fun seal(plain: ByteArray): ByteArray? {
            if (refuse) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            return cipher.iv + cipher.doFinal(plain)
        }

        override fun open(sealed: ByteArray): ByteArray? = try {
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12)) }
                .doFinal(sealed, 12, sealed.size - 12)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private val directory: File = Files.createTempDirectory("alamos-pairing").toFile()
    private val pushed = directory.resolve("alamos-backend.json")
    private val sealed = directory.resolve("alamos-backend.sealed")
    private val box = AesBox()
    private val events = mutableListOf<PairingStore.Event>()
    private val token = "cd".repeat(32)
    private val pairing = """{"origin":"https://alamos.example","device":"dev_000000000001","serviceKey":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","token":"$token"}"""

    private fun store(with: SecretBox = box) = PairingStore(pushed, sealed, with) { events += it }

    @AfterTest
    fun clean() {
        directory.deleteRecursively()
    }

    @Test
    fun `no pairing file and no sealed pairing give no origin`() {
        assertNull(store().load())
        assertEquals(emptyList(), events)
    }

    @Test
    fun `the pushed file moves into sealed storage and the plaintext file is deleted`() {
        pushed.writeText(pairing)

        val first = store().load()

        assertEquals(token, first?.token)
        assertFalse(pushed.exists())
        assertTrue(sealed.exists())
        assertFalse(String(sealed.readBytes(), Charsets.ISO_8859_1).contains(token))
        assertEquals("https://alamos.example", store().load()?.value)
        assertEquals(listOf(PairingStore.Event.IMPORTED), events)
    }

    @Test
    fun `a bad pushed file is deleted and removes the earlier pairing`() {
        pushed.writeText(pairing)
        store().load()
        pushed.writeText("""{"origin":"https://alamos.example"}""")

        assertNull(store().load())
        assertFalse(pushed.exists())
        assertFalse(sealed.exists())
        assertNull(store().load())
        assertEquals(listOf(PairingStore.Event.IMPORTED, PairingStore.Event.REFUSED), events)
    }

    @Test
    fun `a pushed file larger than the limit is refused and deleted`() {
        pushed.writeText("x".repeat(ServiceOrigin.MAX_PAIRING_BYTES + 1))
        assertNull(store().load())
        assertFalse(pushed.exists())
        assertEquals(listOf(PairingStore.Event.REFUSED), events)
    }

    @Test
    fun `a pairing that the box cannot seal is not kept in plaintext`() {
        pushed.writeText(pairing)
        box.refuse = true
        assertNull(store().load())
        assertFalse(pushed.exists())
        assertFalse(sealed.exists())
        assertEquals(listOf(PairingStore.Event.NOT_SEALED), events)
    }

    @Test
    fun `a sealed pairing that another key cannot open gives no origin`() {
        pushed.writeText(pairing)
        store().load()
        assertNull(store(AesBox()).load())
        assertEquals(listOf(PairingStore.Event.IMPORTED, PairingStore.Event.NOT_OPENED), events)
    }
}
