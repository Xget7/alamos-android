package app.alamos.agent.platform.wake

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.alamos.agent.domain.wake.WakePhrase
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WakeEngineJniTest {
    private fun file(name: String): ByteArray? =
        javaClass.classLoader!!.getResourceAsStream("wake/$name")?.use { it.readBytes() }

    private fun detectorOnly(): WakeModel =
        WakeModel.load(WakePhrase.DEFAULT) { name -> file(name).takeIf { "verifier" !in name } }

    private fun withModelBytes(bytes: ByteBuffer): WakeModel = detectorOnly().let {
        WakeModel(it.phrase, it.wakeWord, bytes, it.featureStepMs, it.probabilityCutoff, it.slidingWindowSize, null)
    }

    private fun silence(samples: Int): ByteBuffer =
        ByteBuffer.allocateDirect(samples * 2).order(ByteOrder.nativeOrder())

    @Test
    fun silenceGivesNoActivationAndFillsThePreRoll() {
        WakeEngine(detectorOnly()).use { engine ->
            val chunk = silence(CHUNK)
            repeat(100) { assertEquals(WakeEngine.NO_ACTIVATION, engine.feed(chunk, CHUNK)) }
            assertEquals(100 * CHUNK, engine.copyPreRoll(silence(WakeEngine.PRE_ROLL_SAMPLES)))
        }
    }

    @Test
    fun feedRefusesABufferThatIsNotDirect() {
        WakeEngine(detectorOnly()).use { engine ->
            assertThrows(IllegalArgumentException::class.java) { engine.feed(ByteBuffer.allocate(CHUNK * 2), CHUNK) }
            assertEquals(WakeEngine.NO_ACTIVATION, engine.feed(silence(CHUNK), CHUNK))
        }
    }

    @Test
    fun feedRefusesASampleCountBeyondTheBuffer() {
        WakeEngine(detectorOnly()).use { engine ->
            assertThrows(IllegalArgumentException::class.java) { engine.feed(silence(CHUNK), CHUNK + 1) }
            assertThrows(IllegalArgumentException::class.java) { engine.feed(silence(CHUNK), Int.MAX_VALUE) }
        }
    }

    @Test
    fun feedRefusesANegativeSampleCount() {
        WakeEngine(detectorOnly()).use { engine ->
            assertThrows(IllegalArgumentException::class.java) { engine.feed(silence(CHUNK), -1) }
        }
    }

    @Test
    fun aClosedEngineRefusesAudioAndASecondCloseDoesNothing() {
        val engine = WakeEngine(detectorOnly())
        engine.close()
        assertThrows(IllegalArgumentException::class.java) { engine.feed(silence(CHUNK), CHUNK) }
        assertThrows(IllegalArgumentException::class.java) { engine.copyPreRoll(silence(CHUNK)) }
        engine.close()
    }

    @Test
    fun copyPreRollRefusesABufferThatIsNotDirect() {
        WakeEngine(detectorOnly()).use { engine ->
            assertThrows(IllegalArgumentException::class.java) { engine.copyPreRoll(ByteBuffer.allocate(64)) }
        }
    }

    @Test
    fun copyPreRollFillsOnlyWholeSamples() {
        WakeEngine(detectorOnly()).use { engine ->
            engine.feed(silence(CHUNK), CHUNK)
            assertEquals(3, engine.copyPreRoll(ByteBuffer.allocateDirect(7).order(ByteOrder.nativeOrder())))
            assertEquals(0, engine.copyPreRoll(ByteBuffer.allocateDirect(1)))
        }
    }

    @Test
    fun aModelThatIsNotDirectIsRefused() {
        val bytes = file("${WakePhrase.DEFAULT.id}.tflite")!!
        assertThrows(IllegalStateException::class.java) { WakeEngine(withModelBytes(ByteBuffer.wrap(bytes))) }
    }

    @Test
    fun aModelThatIsNotAFlatBufferIsRefused() {
        val garbage = ByteBuffer.allocateDirect(4096)
        assertThrows(IllegalStateException::class.java) { WakeEngine(withModelBytes(garbage)) }
    }

    private companion object {
        const val CHUNK = 160
    }
}
