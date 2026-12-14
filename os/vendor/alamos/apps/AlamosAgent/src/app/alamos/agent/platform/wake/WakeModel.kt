package app.alamos.agent.platform.wake

import android.content.res.AssetManager
import app.alamos.agent.domain.wake.DetectorManifest
import app.alamos.agent.domain.wake.VerifierManifest
import app.alamos.agent.domain.wake.WakePhrase
import app.alamos.agent.domain.wake.WakeSettings
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import org.json.JSONObject

class WakeVerifier(val bytes: ByteBuffer, val threshold: Float)

class WakeModel(
    val phrase: WakePhrase,
    val wakeWord: String,
    val bytes: ByteBuffer,
    val featureStepMs: Int,
    val probabilityCutoff: Float,
    val slidingWindowSize: Int,
    val verifier: WakeVerifier?,
) {
    companion object {
        private const val DIRECTORY = "wake"
        private const val MANIFEST_SUFFIX = ".json"
        private const val VERIFIER_MANIFEST_SUFFIX = "_verifier.json"

        fun load(assets: AssetManager, phrase: WakePhrase): WakeModel = load(phrase) { name ->
            try {
                assets.open("$DIRECTORY/$name").use { it.readBytes() }
            } catch (e: FileNotFoundException) {
                null
            }
        }

        fun load(phrase: WakePhrase, read: (name: String) -> ByteArray?): WakeModel {
            val manifest = JSONObject(required(read, phrase.id + MANIFEST_SUFFIX).decodeToString())
            WakeSettings.requireDetector(manifest.getString("type"), manifest.getInt("version"))
            val micro = manifest.getJSONObject("micro")
            val detector = DetectorManifest(
                type = manifest.getString("type"),
                version = manifest.getInt("version"),
                wakeWord = manifest.getString("wake_word"),
                model = manifest.getString("model"),
                featureStepMs = micro.getInt("feature_step_size"),
                probabilityCutoff = micro.getDouble("probability_cutoff").toFloat(),
                slidingWindowSize = micro.getInt("sliding_window_size"),
            )
            val settings = WakeSettings.from(detector, read(phrase.id + VERIFIER_MANIFEST_SUFFIX)?.let(::verifierManifest))
            return WakeModel(
                phrase = phrase,
                wakeWord = settings.wakeWord,
                bytes = direct(required(read, settings.model)),
                featureStepMs = settings.featureStepMs,
                probabilityCutoff = settings.probabilityCutoff,
                slidingWindowSize = settings.slidingWindowSize,
                verifier = settings.verifierModel?.let {
                    WakeVerifier(direct(required(read, it)), settings.verifierThreshold)
                },
            )
        }

        private fun verifierManifest(bytes: ByteArray): VerifierManifest {
            val verifier = JSONObject(bytes.decodeToString())
            WakeSettings.requireVerifier(verifier.getString("type"), verifier.getInt("version"))
            val detector = verifier.getJSONObject("detector")
            return VerifierManifest(
                type = verifier.getString("type"),
                version = verifier.getInt("version"),
                model = verifier.getString("model"),
                threshold = verifier.getDouble("threshold").toFloat(),
                probabilityCutoff = detector.getDouble("probability_cutoff").toFloat(),
                slidingWindowSize = detector.getInt("sliding_window_size"),
            )
        }

        private fun required(read: (String) -> ByteArray?, name: String): ByteArray =
            checkNotNull(read(name)) { "The wake file $name is missing" }

        private fun direct(bytes: ByteArray): ByteBuffer = ByteBuffer.allocateDirect(bytes.size).put(bytes)
    }
}
