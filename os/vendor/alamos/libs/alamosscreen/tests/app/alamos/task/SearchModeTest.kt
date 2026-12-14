package app.alamos.task

import kotlin.test.Test
import kotlin.test.assertEquals

class SearchModeTest {
    @Test
    fun `only a nonblank draft replaces the input controls with send`() {
        assertEquals(SearchMode.READY, searchMode(AlamosVoice.NONE, ""))
        assertEquals(SearchMode.TEXT, searchMode(AlamosVoice.NONE, " next song "))
        assertEquals(SearchMode.READY, searchMode(AlamosVoice.NONE, "  "))
    }

    @Test
    fun `active voice hides all actions until processing ends`() {
        for (draft in listOf("", "Hello")) {
            assertEquals(SearchMode.LISTENING, searchMode(AlamosVoice.HEARING, draft))
            assertEquals(SearchMode.PROCESSING, searchMode(AlamosVoice.THINKING, draft))
        }
    }
}
