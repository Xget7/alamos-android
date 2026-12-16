package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.LabelCleaner
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.PlanWire
import app.alamos.agent.domain.executor.RunOutcome
import app.alamos.agent.domain.planner.read.Planning
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServiceResultCheckTest {
    private val messages = ServiceMessages { it.name }
    private val main = Executor { it.run() }
    private val app = PackageName("com.android.settings")
    private val request = UserRequest(RequestId(InputSource.VOICE, "one"), "Open Settings")
    private val plan: Plan get() {
        val raw = mapOf("v" to 1, "task" to "Open Settings", "steps" to listOf(mapOf(
            "do" to "open", "id" to "open", "screen" to "settings", "after" to emptyList<String>(),
            "purpose" to "Show Settings", "app" to app.name,
        )))
        return requireNotNull(PlanWire.read(CloudPlanWire.decode(raw)))
    }

    @Test
    fun sendsOnlyCloudGraphsOnTheUnversionedRoutes() {
        assertEquals(listOf("/verify", "/execute-step", "/repair-step", "/check", "/turn"), ServiceEndpoint.entries.map { it.path })
        val legacy = Plan(1, listOf(Step.Open(app)))
        val check = ServiceResultCheck(ServicePost { _, _, _ -> error("Unexpected HTTP call") }, { false }, main, main, messages)
        var result: CheckResult? = null
        check.check(request, legacy, RunOutcome.Done, Screen(app, emptyList())) { result = it }
        assertTrue(result is CheckResult.Unchecked)
    }

    @Test
    fun postsTheFinalScreenAndSameRequestId() {
        val check = ServiceResultCheck(ServicePost { endpoint, body, done ->
            assertEquals(ServiceEndpoint.CHECK, endpoint)
            assertEquals(request.id.key, body["requestId"])
            assertEquals(request.text, body["request"])
            val wire = body["plan"] as Map<*, *>
            assertEquals(1, wire["v"])
            assertEquals(plan, PlanWire.read(CloudPlanWire.decode(wire)))
            assertEquals(mapOf("outcome" to "done"), body["run"])
            assertTrue((body["screen"] as String).contains("app=\"com.android.settings\""))
            done(ServiceResponse.Answer(mapOf(
                "requestId" to request.id.key,
                "status" to "confirmed",
                "confirmed" to true,
                "summary" to "Settings is open.",
            )))
            Planning {}
        }, { false }, main, main, messages)
        var result: CheckResult? = null
        check.check(request, plan, RunOutcome.Done, Screen(app, emptyList())) { result = it }
        assertEquals(CheckResult.Confirmed("Settings is open."), result)
    }

    @Test
    fun doesNotSendAScreenFromOutsideThePlan() {
        val check = ServiceResultCheck(ServicePost { _, _, _ ->
            error("Only the final screen of a planned app may be sent.")
        }, { false }, main, main, messages)
        val other = Screen(PackageName("com.example.other"), emptyList())
        var result: CheckResult? = null
        check.check(request, plan, RunOutcome.Done, other) { result = it }
        assertEquals(CheckResult.Unchecked(ServiceMessage.FINAL_SCREEN_MISSING.name), result)
    }

    private fun sentScreen(vararg labels: String): String {
        var sent: String? = null
        val check = ServiceResultCheck(ServicePost { _, body, _ ->
            sent = body["screen"] as String
            Planning {}
        }, { false }, main, main, messages)
        check.check(request, plan, RunOutcome.Done, Screen(app, labels.map { Element(1, Role.TXT, emptySet(), text = it) })) {}
        return checkNotNull(sent)
    }

    @Test
    fun `the check reads the whole label of a name that a target label cuts`() {
        val name = "Example Street 100 to Museo de Arte Latinoamericano de Buenos Aires"

        assertTrue("1 txt \"$name\"" in sentScreen(name))
    }

    @Test
    fun `a screen with too much text goes to the check with cut labels`() {
        val article = "word ".repeat(4_000)

        assertTrue("1 txt \"${LabelCleaner.clean(article)}\"\n2 txt \"Saved\"" in sentScreen(article, "Saved"))
    }
}
