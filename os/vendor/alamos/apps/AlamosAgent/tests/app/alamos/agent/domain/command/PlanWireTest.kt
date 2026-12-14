package app.alamos.agent.domain.command

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlanWireTest {
    private val settings = PackageName("com.android.settings")
    private val photos = PackageName("app.alamos.photos")
    private val element = Element(4, Role.ITEM, setOf(Flag.TAP), text = "Network & internet")

    @Test
    fun aStoredNumberBecomesTheLabelThatTheStepHit() {
        val plan = Plan(3, listOf(
            Step.Open(settings),
            Step.Tap(At.Number(2, element), WrittenGoal.Shown(Label("Internet")), StepClass.REVERSIBLE),
        ))

        val stored = PlanWire.storable(plan)

        assertEquals(
            mapOf("do" to "tap", "at" to "Network & internet", "goal" to mapOf("shown" to "Internet"), "class" to "reversible"),
            (stored["steps"] as List<*>)[1],
        )
        assertEquals(At.Named(Label("Network & internet")), (PlanWire.read(stored)?.steps?.get(1) as Step.Tap).at)
    }

    @Test
    fun everyCloudStepThatTheJournalKeepsRoundTrips() {
        val plan = Plan(3, listOf(
            Step.Open(photos),
            Step.WaitCode,
            Step.TypeValue(At.Named(Label("Match amount"))),
            Step.Open(settings),
            Step.ReadValue(At.Named(Label("Amount"))),
            Step.Scroll(ScrollDirection.FORWARD, WrittenGoal.Shown(Label("Advanced"))),
            Step.Type(At.Named(Label("Search")), "hidden text"),
        ))

        assertEquals(plan, PlanWire.read(PlanWire.storable(plan)))
    }

    @Test
    fun receiptStepsRoundTripThroughTheJournal() {
        val plan = Plan(4, listOf(
            Step.ReadRows,
            Step.ReadImages,
            Step.EachMatch,
            Step.TapMatch(MatchSide.ROW, WrittenGoal.Shown(Label("Details")), StepClass.READ),
            Step.TapMatch(MatchSide.IMAGE, WrittenGoal.Shown(Label("Attached")), StepClass.REVERSIBLE),
        ))

        assertEquals(plan, PlanWire.read(PlanWire.storable(plan)))
    }

    @Test
    fun aFormThatThisAppDidNotWriteIsRejected() {
        assertNull(PlanWire.read(null))
        assertNull(PlanWire.read(mapOf("v" to 99, "steps" to emptyList<Any>())))
        assertNull(PlanWire.read(mapOf("v" to 3, "steps" to emptyList<Any>())))
        assertNull(PlanWire.read(mapOf("v" to 3, "steps" to listOf(mapOf("do" to "fly")))))
        assertNull(PlanWire.read(mapOf("v" to 3, "steps" to listOf(mapOf("do" to "open", "app" to "not a package")))))
    }
}
