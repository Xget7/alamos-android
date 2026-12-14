package app.alamos.agent.domain.wake

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WakePhraseTest {
    @Test
    fun `Hey Alamos accepts the spellings that the recognizer writes for it`() {
        val heard = mapOf(
            "Hey Alamos, open the camera." to "open the camera.",
            "Hey, Alamos. What's the weather today?" to "What's the weather today?",
            "Hey Alamo set a timer for five minutes." to "set a timer for five minutes.",
            "Hey, Alamo's turn on the flashlight." to "turn on the flashlight.",
            "Hey Allamos, read my last message." to "read my last message.",
            "Hey Alemos call a taxi." to "call a taxi.",
            "Hey Alamus, turn off the lights." to "turn off the lights.",
            "Hey, Allah Moss, take a photo." to "take a photo.",
            "Hey, Ala Mouse, pause the music." to "pause the music.",
            "Hey Yalamos, open maps." to "open maps.",
            "Hey Alamos." to "",
        )
        heard.forEach { (transcript, command) ->
            assertEquals(command, WakePhrase.HEY_ALAMOS.commandAfter(transcript), transcript)
        }
    }

    @Test
    fun `Hey Alamos refuses other words`() {
        listOf(
            "Hey, almost turn off the lights.",
            "Hey Alex, call Alex.",
            "Hey, let's call a taxi.",
            "Hey famous, set a timer.",
            "Turn off the lights.",
            "",
        ).forEach { assertNull(WakePhrase.HEY_ALAMOS.commandAfter(it), it) }
    }
}
