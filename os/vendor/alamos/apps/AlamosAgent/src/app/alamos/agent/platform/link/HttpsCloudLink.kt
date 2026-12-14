package app.alamos.agent.platform.link

import app.alamos.agent.domain.link.CallTable
import app.alamos.agent.domain.link.KeySlot
import app.alamos.agent.domain.planner.cloud.CloudLink
import app.alamos.agent.domain.planner.cloud.LinkCall
import app.alamos.agent.domain.planner.cloud.LinkFailure
import app.alamos.agent.domain.planner.cloud.LinkReply
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

internal class HttpsCloudLink(
    private val keys: (KeySlot) -> String?,
    private val endpoints: (KeySlot) -> CloudEndpoint,
    private val sender: HttpsSender,
    private val workers: Executor,
    private val serial: Executor,
) : CloudLink {
    private val calls = CallTable<Any>(MAX_OPEN_CALLS)

    override fun send(key: KeySlot, body: String, done: (LinkReply) -> Unit): LinkCall {
        val call = Call(key, body.toByteArray(Charsets.UTF_8), done)
        if (!calls.open(call.key)) {
            serial.execute { call.end(LinkReply.Failed(LinkFailure.BUSY)) }
            return LinkCall(call::cancel)
        }
        try {
            workers.execute { run(call) }
        } catch (stopped: RejectedExecutionException) {
            if (calls.finish(call.key)) serial.execute { call.end(LinkReply.Failed(LinkFailure.BUSY)) }
        }
        return LinkCall(call::cancel)
    }

    private fun run(call: Call) {
        val result = keys(call.slot)?.let { key -> sender.send(endpoints(call.slot), key, call.body) { stop -> calls.attach(call.key, stop) } }
            ?: SendResult.Failed(LinkFailure.NO_KEY)
        if (!calls.finish(call.key)) return
        when (result) {
            is SendResult.Answered -> {
                val text = String(result.body, Charsets.UTF_8)
                serial.execute { call.end(LinkReply.Answered(result.status, text)) }
            }
            is SendResult.Failed -> serial.execute { call.end(LinkReply.Failed(result.failure)) }
            SendResult.Stopped -> Unit
        }
    }

    private inner class Call(val slot: KeySlot, val body: ByteArray, private val done: (LinkReply) -> Unit) {
        val key = Any()

        @Volatile
        private var cancelled = false

        fun cancel() {
            if (cancelled) return
            cancelled = true
            calls.cancel(key)
        }

        fun end(reply: LinkReply) {
            if (cancelled) return
            done(reply)
        }
    }

    private companion object {
        const val MAX_OPEN_CALLS = 4
    }
}
