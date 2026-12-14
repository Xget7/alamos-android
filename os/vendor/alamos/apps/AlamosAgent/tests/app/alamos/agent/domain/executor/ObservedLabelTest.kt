package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Evidence
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.Verb
import app.alamos.agent.domain.command.WrittenGoal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ObservedLabelTest {
    private val app = PackageName("app.alamos.expense.mercury")
    private val title = Label("Attach receipt")
    private val button = Element(1, Role.BTN, setOf(Flag.TAP), text = "ATTACH RECEIPT")
    private val detail = Element(2, Role.TXT, emptySet(), text = "LYFT")
    private val current = Screen(app, listOf(button, detail))
    private val shown = WrittenGoal.Shown(title)

    @Test
    fun searchTextAloneCannotProveAResultButASeparateRowCan() {
        val query = Element(3, Role.EDIT, emptySet(), text = title.text)
        val search = Screen(app, listOf(query))
        val result = Screen(app, listOf(query, button.copy(text = title.text)))
        for (observed in listOf(false, true)) {
            assertFalse(ScreenMatch.reach(shown, search, app, observed))
            assertTrue(ScreenMatch.reach(shown, result, app, observed))
        }
    }

    @Test
    fun aBlankOrForeignWindowCannotProveThatADialogClosed() {
        val gone = WrittenGoal.Gone(title)
        for (observed in listOf(false, true)) {
            assertFalse(ScreenMatch.holds(gone, Screen(app, emptyList()), app, observed))
            assertFalse(ScreenMatch.holds(gone, Screen(PackageName("com.other"), listOf(detail)), app, observed))
            assertTrue(ScreenMatch.holds(gone, Screen(app, listOf(detail)), app, observed))
        }
    }

    @Test
    fun wholeLabelCanResolveAVisibleButtonAndItsPostcondition() {
        assertEquals(listOf(button), targets(current))
        assertTrue(ScreenMatch.holds(shown, current, app, true))
        assertFalse(ScreenMatch.holds(WrittenGoal.Gone(title), current, app, true))
        assertFalse(ScreenMatch.holds(shown, current, app))
        assertTrue(ScreenMatch.targets(current, At.Named(title), Verb.TAP).isEmpty())
    }

    @Test
    fun duplicateLabelsStayAmbiguousForTapShownAndGoneEvenIfOneHasExactCase() {
        val both = current.copy(elements = listOf(button, button.copy(handle = 3, text = title.text)))
        assertEquals(2, targets(both).size)
        assertFalse(ScreenMatch.holds(shown, both, app, true))
        assertFalse(ScreenMatch.holds(WrittenGoal.Gone(title), both, app, true))
        assertFalse(ScreenMatch.canVerifyMissingLabel(title, both))
    }

    @Test
    fun differentTextTruncatedLabelsAndDisabledControlsCannotBecomeTapTargets() {
        assertTrue(targets(current, Label("Attach")).isEmpty())
        val cut = Label("Attach…")
        assertTrue(targets(current, cut).isEmpty())
        assertFalse(ScreenMatch.holds(WrittenGoal.Gone(cut), current, app, true))
        assertFalse(ScreenMatch.canVerifyMissingLabel(cut, current))
        assertTrue(targets(current.copy(elements = listOf(button.copy(flags = setOf(Flag.DISABLED, Flag.TAP))))).isEmpty())
        assertTrue(targets(current.copy(elements = listOf(button.copy(role = Role.TXT, flags = emptySet())))).isEmpty())
    }

    @Test
    fun evidenceStillRequiresTheRightAppRoleAndOneAnchor() {
        val goal = WrittenGoal.Shown(title, Evidence(Role.BTN, Label("Lyft")))
        assertTrue(ScreenMatch.holds(goal, current, app, true))
        assertFalse(ScreenMatch.holds(goal, current, PackageName("other.app"), true))
        assertFalse(ScreenMatch.holds(goal, current.copy(elements = listOf(detail, button.copy(role = Role.TXT))), app, true))
        assertFalse(ScreenMatch.holds(goal, current.copy(elements = listOf(button, detail, detail.copy(handle = 4))), app, true))
    }

    private fun targets(screen: Screen, label: Label = title) =
        ScreenMatch.targets(screen, At.Named(label), Verb.TAP, observedLabels = true)
}
