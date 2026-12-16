package app.alamos.agent.ui.task

import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.executor.RunOutcome
import app.alamos.agent.domain.orchestrator.CheckResult
import app.alamos.agent.domain.orchestrator.ResultCheck
import app.alamos.agent.domain.orchestrator.TaskIntent
import app.alamos.agent.domain.orchestrator.TurnState
import app.alamos.agent.domain.planner.read.Planning
import app.alamos.task.TaskStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the planner and the user read after a run. The screens come from runs on a phone, with no personal data. */
class RunVerdictTest {
    private val ride = PackageName("com.ubercab")

    private fun screen(vararg labels: String) =
        Screen(ride, labels.mapIndexed { index, label -> Element(index + 1, Role.ITEM, setOf(Flag.TAP), text = label) })

    private val home = screen("Where to?", "Planetario Galileo Galilei", "For you")
    private val fares = screen("Choose a ride", "selected,Comfort,Fare ARS 46,355", "UberX,Fare ARS 42,758", "Choose Comfort")

    private fun reach(label: String, stepClass: StepClass = StepClass.REVERSIBLE) = Step.Reach(WrittenGoal.Shown(Label(label)), stepClass)

    private fun plan(vararg steps: Step) = Plan(Language.SHOW_VERSION, listOf(Step.Open(ride)) + steps)

    /** Reads the screen as the service does: only a fare proves a fare search. */
    private class FareCheck : ResultCheck {
        val outcomes = mutableListOf<RunOutcome>()
        var holds = false
        var cancelled = false
        var gaveScreens = -1
        lateinit var phone: ChatRig.Phone
        private var pending: (() -> Unit)? = null

        override fun check(
            request: app.alamos.agent.domain.orchestrator.UserRequest, plan: Plan, outcome: RunOutcome, screen: Screen?,
            done: (CheckResult) -> Unit,
        ): Planning {
            outcomes += outcome
            gaveScreens = phone.gaveScreens
            val fare = screen?.elements?.firstOrNull { it.text.orEmpty().contains("Fare") }
            val answer = {
                done(if (fare != null) CheckResult.Confirmed("UberX costs ARS 42,758.") else CheckResult.NotConfirmed("The screen shows no fare."))
            }
            if (holds) pending = answer else answer()
            return Planning { cancelled = true }
        }

        fun answer() = checkNotNull(pending)()
    }

    private val check = FareCheck()

    private fun run(screen: Screen, plan: Plan, phone: ChatRig.Phone = ChatRig.Phone(screen)): ChatRig {
        check.phone = phone
        return ChatRig(plan, phone, check).also {
            it.ask("t1", "How much is a ride to the planetarium?", TaskIntent.NEW)
            it.startTask(0)
            given = phone
        }
    }

    private lateinit var given: ChatRig.Phone

    private fun saved(rig: ChatRig) = checkNotNull(rig.ledger.selected()).turns.single()

    @Test
    fun `a destination in the recents does not confirm a fare search that gives its app to the user`() {
        val rig = run(home, plan(reach("Planetario Galileo Galilei"), Step.Show))

        assertEquals(listOf<RunOutcome>(RunOutcome.Done), check.outcomes)
        assertEquals("not_confirmed", rig.resultIn(1)["status"])
        assertEquals("The screen shows no fare.", rig.resultIn(1)["evidence"])
        assertEquals(TaskStatus.INCOMPLETE, rig.state.status)
    }

    @Test
    fun `the user gets the app before the check of its result answers`() {
        val rig = run(fares, plan(reach("Choose a ride"), Step.Show))

        assertEquals(1, check.gaveScreens)
        assertTrue(rig.state.onMainScreen)
        assertEquals("confirmed", rig.resultIn(1)["status"])
        assertEquals("UberX costs ARS 42,758.", rig.resultIn(1)["evidence"])
        assertEquals(1, given.gaveScreens)
        assertEquals(1, rig.closedScreens)
    }

    @Test
    fun `a goal with the wrong words does not fail a result that is on the screen`() {
        val rig = run(fares, plan(reach("Museo MALBA")))

        assertIs<RunOutcome.Failed>(check.outcomes.single())
        assertEquals("confirmed", rig.resultIn(1)["status"])
        assertEquals("UberX costs ARS 42,758.", rig.resultIn(1)["evidence"])
        assertNull(rig.resultIn(1)["reason"])
        assertEquals(TaskStatus.DONE, rig.state.status)
        assertEquals(TurnState.DONE, saved(rig).state)
        assertEquals(CheckResult.Confirmed("UberX costs ARS 42,758."), saved(rig).check)
        assertEquals(1, rig.closedScreens)
    }

    @Test
    fun `a confirmed result of a failed step still gives its app to the user`() {
        check.holds = true
        val rig = run(fares, plan(reach("Museo MALBA"), Step.Show))
        assertEquals(0, rig.closedScreens)
        assertFalse(rig.state.onMainScreen)

        check.answer()
        rig.settle()

        assertEquals("confirmed", rig.resultIn(1)["status"])
        assertEquals(1, given.gaveScreens)
        assertTrue(rig.state.onMainScreen)
        assertEquals(1, rig.closedScreens)
    }

    @Test
    fun `a confirmed result that the phone cannot give to the user fails at the show step`() {
        val phone = ChatRig.Phone(fares).apply { gives = false }
        val rig = run(fares, plan(reach("Museo MALBA"), Step.Show), phone)

        val result = rig.resultIn(1)
        assertEquals("failed", result["status"])
        assertEquals(3, (result["step"] as Number).toInt())
        assertEquals("action_failed", result["reason"])
        assertEquals("UberX costs ARS 42,758.", result["evidence"])
        assertFalse(rig.state.onMainScreen)
        assertEquals(1, rig.closedScreens)
    }

    @Test
    fun `a failed run with no result on the screen stays failed, with its step, its screen and the words of the check`() {
        val rig = run(home, plan(reach("Choose a ride"), Step.Show))

        val result = rig.resultIn(1)
        assertEquals("failed", result["status"])
        assertEquals(2, (result["step"] as Number).toInt())
        assertEquals("delegated", result["reason"])
        assertEquals("The screen shows no fare.", result["evidence"])
        assertTrue("Where to?" in result["screen"] as String)
        assertEquals(TaskStatus.INCOMPLETE, rig.state.status)
        assertEquals(TurnState.FAILED, saved(rig).state)
        assertEquals(0, given.gaveScreens)
        assertEquals(1, rig.closedScreens)
    }

    @Test
    fun `a failed run that left work to do gets no check`() {
        val rig = run(fares, plan(reach("Museo MALBA"), reach("Schedule")))

        assertTrue(check.outcomes.isEmpty())
        assertEquals("failed", rig.resultIn(1)["status"])
    }

    @Test
    fun `a failed run with a step that cannot be undone gets no check`() {
        val order = Step.Tap(At.Named(Label("Choose Comfort")), WrittenGoal.Shown(Label("Choose a ride")), StepClass.IRREVERSIBLE)
        val rig = run(fares, plan(order, reach("Finding your driver")))
        rig.feed.action(RunTaskState.ACCEPT)
        rig.settle()

        assertTrue(check.outcomes.isEmpty())
        assertEquals("failed", rig.resultIn(1)["status"])
    }

    @Test
    fun `Stop during the check of a failed run closes its hidden screen and keeps the failure`() {
        check.holds = true
        val rig = run(fares, plan(reach("Museo MALBA"), Step.Show))

        rig.feed.stop()
        rig.settle()
        check.answer()
        rig.settle()

        assertTrue(check.cancelled)
        assertEquals(1, rig.closedScreens)
        assertEquals(0, given.gaveScreens)
        assertFalse(rig.feed.running)
        assertEquals(TurnState.FAILED, saved(rig).state)
    }

    @Test
    fun `Stop that comes as the run ends starts no check`() {
        val phone = ChatRig.Phone(fares)
        lateinit var rig: ChatRig
        check.phone = phone
        var reads = 0
        phone.afterRead = { if (++reads == 2) rig.feed.stop() }
        rig = ChatRig(plan(reach("Choose a ride")), phone, check)
        rig.ask("t1", "How much is a ride to the planetarium?", TaskIntent.NEW)
        rig.startTask(0)

        assertTrue(check.outcomes.isEmpty())
        assertFalse(rig.feed.running)
        assertEquals(TurnState.DONE, saved(rig).state)
        assertEquals("Final check stopped.", rig.state.step)
    }

    @Test
    fun `a plan that only opens its app for the user gets no check`() {
        val rig = run(home, plan(Step.Show))

        assertTrue(check.outcomes.isEmpty())
        assertTrue(rig.state.onMainScreen)
        assertEquals("confirmed", rig.resultIn(1)["status"])
    }

    @Test
    fun `Stop during the final read keeps the run that ended`() {
        val phone = ChatRig.Phone(fares)
        var reads = 0
        phone.holdsReads = { ++reads > 2 }
        val rig = run(fares, plan(reach("Choose a ride")), phone)
        assertTrue(rig.feed.running)

        rig.feed.stop()
        rig.settle()

        assertFalse(rig.feed.running)
        assertTrue(check.outcomes.isEmpty())
        assertEquals(TurnState.DONE, saved(rig).state)
        assertEquals(TaskStatus.STOPPED, rig.state.status)
        assertEquals("Final check stopped.", rig.state.step)
    }
}
