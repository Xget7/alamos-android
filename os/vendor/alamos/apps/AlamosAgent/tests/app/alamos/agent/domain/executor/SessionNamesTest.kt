package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.ScreenName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SessionNamesTest {
    @Test
    fun `a session never takes the name of an earlier session of the same screen`() {
        val names = SessionNames()

        val given = List(3) { names.next(ScreenName.MAIN) }

        assertEquals(3, given.toSet().size)
        assertTrue(given.all { "main" in it }, "$given")
    }
}
