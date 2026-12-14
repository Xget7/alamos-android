package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.command.PlanCheck
import app.alamos.agent.domain.command.PlanCheckResult
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.json.JsonText
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ServicePlanFixtureTest {
    private val fixtures = File(System.getProperty("alamos.test.service", "service/test/fixtures"))
    private val settings = "com.android.settings"

    private fun read(name: String): Map<*, *> = JsonText.read(fixtures.resolve(name).readText()) as Map<*, *>

    @Test
    fun theMockPlanOfTheServicePassesThePlanCheckOfThePhone() {
        val wire = read("plans/open-settings.json")
        val result = PlanCheck({ setOf(settings) }).check(CloudPlanWire.decode(wire))
        val plan = assertIs<PlanCheckResult.Valid>(result, result.toString()).plan
        assertIs<Step.Open>(plan.steps.first())
        assertEquals(CloudPlanWire.VERSION, CloudPlanWire.encode(plan)?.get("v"))
    }

    @Test
    fun thePlanOfTheCheckFixturePassesThePlanCheckOfThePhone() {
        val wire = read("check.json")["plan"]
        val result = PlanCheck({ setOf(settings) }).check(CloudPlanWire.decode(wire as Map<*, *>))
        assertTrue(result is PlanCheckResult.Valid, result.toString())
    }
}
