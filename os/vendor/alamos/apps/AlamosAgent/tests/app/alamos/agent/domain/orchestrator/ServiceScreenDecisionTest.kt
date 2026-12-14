package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.executor.ScreenDecisionRequest
import app.alamos.agent.domain.planner.read.Planning
import kotlin.test.Test
import kotlin.test.assertEquals

class ServiceScreenDecisionTest {
    private val request = ScreenDecisionRequest("id", "Match receipts", "Read rows", "mercury", "BACK", listOf("go_back"))

    @Test
    fun sendsTheCurrentScreenAndAcceptsOneOfferedAction() {
        val decision = ServiceScreenDecision(ServicePost { endpoint, body, done ->
            assertEquals("/execute-step", endpoint.path)
            assertEquals(
                mapOf("requestId" to "id", "task" to "Match receipts", "purpose" to "Read rows",
                    "screen" to "mercury", "observation" to "BACK", "actions" to listOf("go_back"), "supervise" to true, "screenshotJpeg" to "encoded"),
                body,
            )
            val reply = ServiceResponse.Answer(mapOf("requestId" to "id", "action" to "go_back"))
            done(reply)
            done(reply)
            Planning {}
        }) { it == "mercury" }
        val actions = mutableListOf<String?>()
        decision.choose(request.copy(screenshotJpeg = "encoded"), actions::add)
        assertEquals(listOf<String?>("go_back"), actions)
    }

    @Test
    fun rejectsAnotherRequestAnUnlistedActionOrRevokedScreenAccess() {
        for ((id, action, accessAtReply) in listOf(Triple("another", "go_back", true),
            Triple("id", "submit", true), Triple("id", "go_back", false))) {
            var allowed = true
            val decision = ServiceScreenDecision(ServicePost { _, body, done ->
                assertEquals(false, "screenshotJpeg" in body)
                allowed = accessAtReply
                done(ServiceResponse.Answer(mapOf("requestId" to id, "action" to action)))
                Planning {}
            }) { allowed }
            val actions = mutableListOf<String?>()
            decision.choose(request, actions::add)
            assertEquals(listOf<String?>(null), actions)
        }
    }

    @Test
    fun cancelStopsTheActiveRequestAndDropsItsLateAnswer() {
        var cancelled = 0
        lateinit var reply: (ServiceResponse) -> Unit
        val decision = ServiceScreenDecision(ServicePost { _, _, done ->
            reply = done
            Planning { cancelled++ }
        }) { true }
        val actions = mutableListOf<String?>()
        val call = decision.choose(request, actions::add)
        call.cancel()
        call.cancel()
        reply(ServiceResponse.Answer(mapOf("requestId" to "id", "action" to "go_back")))
        assertEquals(1, cancelled)
        assertEquals(emptyList(), actions)
    }

    @Test
    fun anAnswerInsidePostIsDeliveredOnceAndALaterCancelSendsNothing() {
        var cancelled = 0
        val decision = ServiceScreenDecision(ServicePost { _, _, done ->
            done(ServiceResponse.Answer(mapOf("requestId" to "id", "action" to "go_back")))
            Planning { cancelled++ }
        }) { true }
        val actions = mutableListOf<String?>()
        decision.choose(request, actions::add).cancel()
        assertEquals(listOf<String?>("go_back"), actions)
        assertEquals(0, cancelled)
    }

    @Test
    fun deniedScreenAccessMakesNoRequest() {
        val decision = ServiceScreenDecision(ServicePost { _, _, _ -> error("Screen data left the device") }) { false }
        val actions = mutableListOf<String?>()
        decision.choose(request, actions::add)
        assertEquals(listOf<String?>(null), actions)
    }
}
