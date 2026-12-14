package app.alamos.agent.platform.link

import app.alamos.agent.domain.link.ServiceOrigin
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object SessionEnvelope {
    const val VERSION = "alamos-envelope-v1"
    const val SESSION = "/session"
    const val ENC = "alamos-enc"
    const val SESSION_KEY = "sessionKey"
    const val MEDIA = "application/octet-stream"
    private const val CURVE = "XDH"
    private const val HMAC = "HmacSHA256"
    private const val GCM = "AES/GCM/NoPadding"
    private val spki = hex("302a300506032b656e032100")
    private val kem = "KEM".toByteArray() + hex("0020")
    private val suite = "HPKE".toByteArray() + hex("002000010002")
    private val prefix = "HPKE-v1".toByteArray()
    private val empty = byteArrayOf()

    fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    fun decode(text: String): ByteArray = Base64.getUrlDecoder().decode(text).also { require(encode(it) == text) }
    fun hex(text: String): ByteArray = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun raw(pair: KeyPair): ByteArray {
        val bytes = pair.public.encoded
        require(bytes.size == spki.size + 32 && bytes.copyOf(spki.size).contentEquals(spki))
        return bytes.copyOfRange(spki.size, bytes.size)
    }

    private fun dh(key: PrivateKey, peer: ByteArray): ByteArray {
        require(peer.size == 32)
        val publicKey = KeyFactory.getInstance(CURVE).generatePublic(X509EncodedKeySpec(spki + peer))
        return KeyAgreement.getInstance(CURVE).run {
            init(key)
            doPhase(publicKey, true)
            generateSecret().also { require(it.size == 32 && it.any { byte -> byte != 0.toByte() }) }
        }
    }

    private fun extract(salt: ByteArray, input: ByteArray): ByteArray = Mac.getInstance(HMAC).run {
        init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, HMAC))
        doFinal(input)
    }

    private fun expand(key: ByteArray, info: ByteArray, length: Int) =
        extract(key, info + byteArrayOf(1)).copyOf(length)

    private fun labeledExtract(group: ByteArray, salt: ByteArray, label: String, input: ByteArray) =
        extract(salt, prefix + group + label.toByteArray() + input)

    private fun labeledExpand(group: ByteArray, key: ByteArray, label: String, info: ByteArray, length: Int) =
        expand(key, byteArrayOf(0, length.toByte()) + prefix + group + label.toByteArray() + info, length)

    private fun crypt(mode: Int, key: ByteArray, nonce: ByteArray, aad: String, bytes: ByteArray) =
        Cipher.getInstance(GCM).run {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(aad.toByteArray())
            doFinal(bytes)
        }

    class Request(val headers: Map<String, String>, val body: ByteArray, private val response: (Int, ByteArray) -> Answer) {
        fun answer(status: Int, nonce: String): Answer = response(status, decode(nonce).also { require(it.size == 32) })
    }

    class Answer(private val key: ByteArray, private val nonce: ByteArray, private val aad: String) {
        fun open(bytes: ByteArray, index: Long = 0): ByteArray {
            val counter = ByteBuffer.allocate(12).putInt(0).putLong(index).array()
            for (i in counter.indices) counter[i] = (counter[i].toInt() xor nonce[i].toInt()).toByte()
            return crypt(Cipher.DECRYPT_MODE, key, counter, aad, bytes)
        }
    }

    fun seal(origin: ServiceOrigin, recipient: ByteArray, identity: KeyPair, sequence: Long, path: String, payload: ByteArray,
             ephemeral: KeyPair = KeyPairGenerator.getInstance("X25519").generateKeyPair()): Request {
        val sender = raw(identity)
        val enc = raw(ephemeral)
        val input = dh(ephemeral.private, recipient) + dh(identity.private, recipient)
        val shared = labeledExpand(kem, labeledExtract(kem, empty, "eae_prk", input), "shared_secret", enc + recipient + sender, 32)
        val context = byteArrayOf(2) + labeledExtract(suite, empty, "psk_id_hash", empty) +
            labeledExtract(suite, empty, "info_hash", VERSION.toByteArray())
        val secret = labeledExtract(suite, shared, "secret", empty)
        val key = labeledExpand(suite, secret, "key", context, 32)
        val nonce = labeledExpand(suite, secret, "base_nonce", context, 12)
        val exporter = labeledExpand(suite, secret, "exp", context, 32)
        val exported = labeledExpand(suite, exporter, "sec", "$VERSION answer key".toByteArray(), 32)
        val binding = "${origin.device}\n$path\n$sequence"
        val plaintext = hex(origin.token) + payload
        val body = try { crypt(Cipher.ENCRYPT_MODE, key, nonce, "$VERSION request\n$binding", plaintext) }
            finally { plaintext.fill(0) }
        val headers = mapOf("alamos-device" to origin.device, "alamos-device-key" to encode(sender),
            "alamos-sequence" to sequence.toString(), ENC to encode(enc))
        return Request(headers, body) { status, responseNonce ->
            val prk = extract(enc + responseNonce, exported)
            Answer(expand(prk, "key".toByteArray(), 32), expand(prk, "nonce".toByteArray(), 12), "$VERSION answer\n$binding\n$status")
        }
    }
}
