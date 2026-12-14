package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.RepairTry
import app.alamos.agent.domain.executor.StepRepairRequest
import app.alamos.agent.domain.executor.StepResult
import app.alamos.agent.domain.planner.read.Planning
import kotlin.test.Test
import kotlin.test.assertEquals

class ServiceStepRepairTest {
    private val planned = Step.Tap(At.Named(Label("7")), WrittenGoal.Selected(Label("7")), StepClass.READ)
    private val tried = Step.Tap(At.Named(Label("Switch to text input mode")), WrittenGoal.Shown(Label("hour")), StepClass.READ)
    private val request = StepRepairRequest(
        "id", "clock", "Set an alarm for 7:15 PM", "Set an alarm for 7:15 PM.", planned, "Choose the hour.",
        FailureReason.NOT_FOUND, "<screen>", listOf(
            RepairTry.Ran(tried, StepResult.Failed(FailureReason.TIMEOUT)),
            RepairTry.Rejected(mapOf("do" to "done"), listOf("step: first", "step: second")),
        ),
    )
    private val answer = mapOf("do" to "tap", "at" to 3L, "goal" to mapOf("shown" to "hour"), "class" to "read")

    @Test
    fun `sends the failed step, its cause, the screen and the tried repairs, and gives back the step of the same request`() {
        val repair = ServiceStepRepair(ServicePost { endpoint, body, done ->
            assertEquals("/repair-step", endpoint.path)
            assertEquals(
                mapOf(
                    "requestId" to "id",
                    "goal" to "Set an alarm for 7:15 PM",
                    "task" to "Set an alarm for 7:15 PM.",
                    "step" to mapOf("do" to "tap", "at" to "7", "goal" to mapOf("selected" to "7"), "class" to "read"),
                    "purpose" to "Choose the hour.",
                    "cause" to "not_found",
                    "screen" to "<screen>",
                    "tried" to listOf(mapOf(
                        "step" to mapOf("do" to "tap", "at" to "Switch to text input mode", "goal" to mapOf("shown" to "hour"), "class" to "read"),
                        "result" to "timeout",
                    ), mapOf(
                        "step" to mapOf("do" to "done"),
                        "result" to "rejected",
                        "error" to "step: first step: second",
                    )),
                ),
                body,
            )
            val reply = ServiceResponse.Answer(mapOf("requestId" to "id", "step" to answer))
            done(reply)
            done(reply)
            Planning {}
        }) { it == "clock" }
        val answers = mutableListOf<Any?>()

        repair.repair(request, answers::add)

        assertEquals(listOf<Any?>(answer), answers)
    }

    @Test
    fun `a reach step goes to the service with the cause delegated, its goal, its class and its full purpose`() {
        val reach = Step.Reach(WrittenGoal.Shown(Label("7:30 AM")), StepClass.REVERSIBLE)
        val bodies = mutableListOf<Map<String, Any?>>()
        val repair = ServiceStepRepair(ServicePost { _, body, _ ->
            bodies += body
            Planning {}
        }) { it == "clock" }

        repair.repair(request.copy(step = reach, purpose = "Set an alarm for 7:30 AM on weekdays and save it.", cause = FailureReason.DELEGATED, tried = emptyList())) {}

        val body = bodies.single()
        assertEquals(mapOf("do" to "reach", "goal" to mapOf("shown" to "7:30 AM"), "class" to "reversible"), body["step"])
        assertEquals("delegated", body["cause"])
        assertEquals("Set an alarm for 7:30 AM on weekdays and save it.", body["purpose"])
    }

    @Test
    fun `gives no step for another request, a failed call, or a screen that lost its access`() {
        for ((reply, accessAtReply) in listOf(
            ServiceResponse.Answer(mapOf("requestId" to "another", "step" to answer)) to true,
            ServiceResponse.Failed("timeout") to true,
            ServiceResponse.Answer(mapOf("requestId" to "id", "step" to answer)) to false,
        )) {
            var allowed = true
            val repair = ServiceStepRepair(ServicePost { _, _, done ->
                allowed = accessAtReply
                done(reply)
                Planning {}
            }) { allowed }
            val answers = mutableListOf<Any?>()
            repair.repair(request, answers::add)
            assertEquals(listOf<Any?>(null), answers)
        }
    }

    @Test
    fun `a screen without access sends nothing`() {
        var posts = 0
        val answers = mutableListOf<Any?>()

        ServiceStepRepair(ServicePost { _, _, _ -> posts++; Planning {} }) { false }.repair(request, answers::add)

        assertEquals(0, posts)
        assertEquals(listOf<Any?>(null), answers)
    }

    @Test
    fun `cancel stops the request and drops its late answer`() {
        var cancelled = 0
        lateinit var reply: (ServiceResponse) -> Unit
        val repair = ServiceStepRepair(ServicePost { _, _, done ->
            reply = done
            Planning { cancelled++ }
        }) { true }
        val answers = mutableListOf<Any?>()

        val call = repair.repair(request, answers::add)
        call.cancel()
        call.cancel()
        reply(ServiceResponse.Answer(mapOf("requestId" to "id", "step" to answer)))

        assertEquals(1, cancelled)
        assertEquals(emptyList(), answers)
    }
}
