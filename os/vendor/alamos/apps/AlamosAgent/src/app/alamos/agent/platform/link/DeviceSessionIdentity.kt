package app.alamos.agent.platform.link

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec

internal class DeviceSessionIdentity(private val directory: File) {
    fun key(): KeyPair = synchronized(lock) {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        val entry = store.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry
        if (entry != null) KeyPair(entry.certificate.publicKey, entry.privateKey)
        else KeyPairGenerator.getInstance("XDH", STORE).run {
            initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_AGREE_KEY)
                .setAlgorithmParameterSpec(ECGenParameterSpec("x25519")).build())
            generateKeyPair()
        }
    }

    fun next(): Long = synchronized(lock) {
        if (cursor == ceiling) {
            val file = AtomicFile(File(directory, COUNTER))
            val saved = if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists())
                DataInputStream(file.openRead()).use { it.readLong() } else 0L
            require(saved in 0..(MAX_SEQUENCE - BLOCK))
            val stream = file.startWrite()
            try {
                DataOutputStream(stream).writeLong(saved + BLOCK)
                file.finishWrite(stream)
            } catch (error: Exception) {
                file.failWrite(stream)
                throw error
            }
            cursor = saved
            ceiling = saved + BLOCK
        }
        ++cursor
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "alamos-device-x25519"
        const val COUNTER = "alamos-link-sequence"
        const val BLOCK = 64L
        const val MAX_SEQUENCE = 9007199254740991L
        val lock = Any()
        var cursor = 0L
        var ceiling = 0L
    }
}
