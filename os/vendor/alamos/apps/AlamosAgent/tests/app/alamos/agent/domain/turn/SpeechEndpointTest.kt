package app.alamos.agent.domain.turn

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpeechEndpointTest {
    @Test
    fun `the turn ends without speech after the limit of live audio`() {
        val endpoint = SpeechEndpoint(noSpeechSamples = 300)
        assertTrue(endpoint.heard(100, segmentCompleted = false, speaking = false))
        assertTrue(endpoint.heard(100, segmentCompleted = false, speaking = false))
        assertFalse(endpoint.heard(100, segmentCompleted = false, speaking = false))
        assertFalse(endpoint.spoke)
    }

    @Test
    fun `the turn ends at the first pause after a completed speech segment`() {
        val endpoint = SpeechEndpoint(noSpeechSamples = 300)
        assertTrue(endpoint.heard(100, segmentCompleted = false, speaking = true))
        assertFalse(endpoint.heard(100, segmentCompleted = true, speaking = false))
        assertTrue(endpoint.spoke)
    }

    @Test
    fun `speech in progress keeps the turn open past the limit`() {
        val endpoint = SpeechEndpoint(noSpeechSamples = 300)
        repeat(5) { assertTrue(endpoint.heard(100, segmentCompleted = false, speaking = true)) }
        assertFalse(endpoint.heard(100, segmentCompleted = false, speaking = false))
        assertFalse(endpoint.spoke)
    }

    @Test
    fun `a new segment that starts in the same chunk keeps the turn open`() {
        val endpoint = SpeechEndpoint(noSpeechSamples = 300)
        assertTrue(endpoint.heard(100, segmentCompleted = true, speaking = true))
        assertFalse(endpoint.heard(100, segmentCompleted = false, speaking = false))
        assertTrue(endpoint.spoke)
    }

    @Test
    fun `audio that ends while the user speaks counts as speech`() {
        val endpoint = SpeechEndpoint(noSpeechSamples = 300)
        assertTrue(endpoint.heard(100, segmentCompleted = false, speaking = true))
        assertTrue(endpoint.spoke)
    }
}
