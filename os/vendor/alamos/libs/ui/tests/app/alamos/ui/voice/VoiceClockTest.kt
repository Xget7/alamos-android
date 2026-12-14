package app.alamos.ui.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceClockTest {
    @Test
    fun `the time of a recording shows minutes and two digits of seconds`() {
        assertEquals("0:00", clock(0))
        assertEquals("0:04", clock(4))
        assertEquals("1:05", clock(65))
        assertEquals("12:00", clock(720))
    }
}
