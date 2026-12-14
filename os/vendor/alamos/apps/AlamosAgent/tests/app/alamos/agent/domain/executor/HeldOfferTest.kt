package app.alamos.agent.domain.executor

import kotlin.test.Test
import kotlin.test.assertEquals

class HeldOfferTest {
    @Test
    fun `an offer with no taker waits for the next taker, and a withdrawn offer reaches no one`() {
        val offers = HeldOffer<String>()
        val taken = mutableListOf<String>()

        offers.offer("consent")
        offers.attach { taken += "first $it" }
        offers.withdraw()
        offers.attach { taken += "second $it" }

        assertEquals(listOf("first consent"), taken)
    }

    @Test
    fun `only the latest taker gets the offer, and no later taker gets it again`() {
        val offers = HeldOffer<String>()
        val taken = mutableListOf<String>()
        offers.attach { taken += "old $it" }
        val probe = offers.attach { taken += "probe $it" }

        offers.offer("consent")
        probe.close()
        offers.attach { taken += "session $it" }

        assertEquals(listOf("probe consent"), taken)
    }

    @Test
    fun `a taken offer still counts as held until the withdraw`() {
        val offers = HeldOffer<String>()
        val seen = mutableListOf<Boolean>()
        offers.attach { }

        offers.offer("consent")
        offers.watch { seen += it }
        offers.withdraw()

        assertEquals(listOf(true, false), seen)
    }

    @Test
    fun `a watcher gets the held fact on attach and on each change only`() {
        val offers = HeldOffer<String>()
        val seen = mutableListOf<Boolean>()

        offers.offer("consent")
        val watch = offers.watch { seen += it }
        offers.offer("again")
        offers.withdraw()
        offers.withdraw()
        offers.offer("next")
        watch.close()
        offers.withdraw()

        assertEquals(listOf(true, false, true), seen)
    }
}
