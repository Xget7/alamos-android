package app.alamos.agent.domain.wake

data class DetectorManifest(
    val type: String,
    val version: Int,
    val wakeWord: String,
    val model: String,
    val featureStepMs: Int,
    val probabilityCutoff: Float,
    val slidingWindowSize: Int,
)

data class VerifierManifest(
    val type: String,
    val version: Int,
    val model: String,
    val threshold: Float,
    val probabilityCutoff: Float,
    val slidingWindowSize: Int,
)

class WakeSettings private constructor(
    val wakeWord: String,
    val model: String,
    val featureStepMs: Int,
    val probabilityCutoff: Float,
    val slidingWindowSize: Int,
    val verifierModel: String?,
    val verifierThreshold: Float,
) {
    companion object {
        fun requireDetector(type: String, version: Int) {
            check(type == "micro" && version == 2) { "The wake manifest is $type v$version, not micro v2" }
        }

        fun requireVerifier(type: String, version: Int) {
            check(type == "alamos-verifier" && version == 1) {
                "The verifier manifest is $type v$version, not alamos-verifier v1"
            }
        }

        fun from(detector: DetectorManifest, verifier: VerifierManifest?): WakeSettings {
            requireDetector(detector.type, detector.version)
            if (verifier != null) requireVerifier(verifier.type, verifier.version)
            return WakeSettings(
                wakeWord = detector.wakeWord,
                model = detector.model,
                featureStepMs = detector.featureStepMs,
                probabilityCutoff = verifier?.probabilityCutoff ?: detector.probabilityCutoff,
                slidingWindowSize = verifier?.slidingWindowSize ?: detector.slidingWindowSize,
                verifierModel = verifier?.model,
                verifierThreshold = verifier?.threshold ?: Float.NaN,
            )
        }
    }
}
