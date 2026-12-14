package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.executor.ImageVerdict
import app.alamos.agent.domain.executor.StepContext
import app.alamos.agent.domain.planner.read.Planning
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServiceImageCheckTest {
    @Test
    fun acceptsOnlyAnAnswerForThisFrame() {
        fun verify(value: String, ownFrame: Boolean = true): ImageVerdict {
            val check = ServiceImageCheck(ServicePost { endpoint, body, done ->
                assertEquals(ServiceEndpoint.VERIFY, endpoint)
                assertEquals("Hotel total", body["goal"])
                assertEquals("jpeg", body["screenshotJpeg"])
                done(ServiceResponse.Answer(mapOf(
                    "requestId" to if (ownFrame) body["requestId"] else "another-frame",
                    "verdict" to value,
                )))
                Planning {}
            })
            lateinit var verdict: ImageVerdict
            check.verify("Hotel total", "jpeg") { verdict = it }
            return verdict
        }
        assertEquals(ImageVerdict.MATCH, verify("match"))
        assertEquals(ImageVerdict.MISMATCH, verify("mismatch"))
        assertEquals(ImageVerdict.UNCERTAIN, verify("uncertain"))
        assertEquals(ImageVerdict.UNCERTAIN, verify("unexpected"))
        assertEquals(ImageVerdict.UNCERTAIN, verify("match", ownFrame = false))
    }

    @Test
    fun `a step with a task sends the contract version and the step context, and another step sends neither`() {
        val bodies = mutableListOf<Map<String, Any?>>()
        val check = ServiceImageCheck(ServicePost { _, body, _ ->
            bodies += body
            Planning {}
        })

        check.verify("Hotel total", "jpeg") {}
        check.verify(
            "Attach receipt", "jpeg",
            StepContext(PackageName("app.alamos.expense.mercury"), "File each receipt", "Open the Lyft transaction"),
        ) {}

        assertEquals(listOf("requestId", "goal", "screenshotJpeg"), bodies[0].keys.toList())
        assertEquals(listOf("requestId", "goal", "contract", "context", "screenshotJpeg"), bodies[1].keys.toList())
        assertEquals(VerifyContract.ID, bodies[1]["contract"])
        assertEquals(
            mapOf("package" to "app.alamos.expense.mercury", "task" to "File each receipt", "purpose" to "Open the Lyft transaction"),
            bodies[1]["context"],
        )
    }

    @Test
    fun cancellationCancelsTheCloudCallAndSuppressesLateResponses() {
        lateinit var reply: (ServiceResponse) -> Unit
        var cancelled = false
        val verifier = ServiceImageCheck(ServicePost { _, _, done ->
            reply = done
            Planning { cancelled = true }
        })
        val call = verifier.verify("Hotel total", "jpeg") { error("Cancelled frame received a verdict.") }
        call.cancel()
        reply(ServiceResponse.Failed("Late reply"))
        assertTrue(cancelled)
    }

    @Test
    fun acceptsOnlyTheFirstResponse() {
        val verdicts = mutableListOf<ImageVerdict>()
        val verifier = ServiceImageCheck(ServicePost { _, _, done ->
            val failure = ServiceResponse.Failed("No response")
            done(failure)
            done(failure)
            Planning {}
        })
        verifier.verify("Hotel total", "jpeg", done = verdicts::add)
        assertEquals(listOf(ImageVerdict.UNCERTAIN), verdicts)
    }
}
