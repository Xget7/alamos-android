package app.alamos.agent.domain.turn

import kotlin.test.Test
import kotlin.test.assertEquals

class WakeChatTest {
    @Test
    fun `only an explicit prefix starts a fresh conversation`() {
        assertEquals("Explain tides.", newChatRequest("In a new chat, Explain tides."))
        assertEquals("call Peter", newChatRequest("in a new chat call Peter"))
        assertEquals(null, newChatRequest("Call him"))
        assertEquals(null, newChatRequest("Send this in a new chat"))
        assertEquals(null, newChatRequest("In a new chat, "))
    }

    @Test
    fun `a touch opens the chat with either wake setting`() {
        assertEquals(true, opensChat(touched = true, compactWake = true, locked = false))
        assertEquals(true, opensChat(touched = true, compactWake = false, locked = false))
    }

    @Test
    fun `compact wake does not open the chat`() {
        assertEquals(false, opensChat(touched = false, compactWake = true, locked = false))
    }

    @Test
    fun `the user can opt into full chat on wake`() {
        assertEquals(true, opensChat(touched = false, compactWake = false, locked = false))
    }

    @Test
    fun `the lock screen never opens the chat`() {
        for (touched in listOf(true, false)) {
            for (compact in listOf(true, false)) {
                assertEquals(false, opensChat(touched, compact, locked = true))
            }
        }
    }
}
