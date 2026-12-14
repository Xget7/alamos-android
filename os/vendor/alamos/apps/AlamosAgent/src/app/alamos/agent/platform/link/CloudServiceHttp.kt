package app.alamos.agent.platform.link

import app.alamos.agent.domain.agent.StreamSignal
import app.alamos.agent.domain.agent.TurnStreamPost
import app.alamos.agent.domain.json.JsonError
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.link.CallTable
import app.alamos.agent.domain.link.LimitedRead
import app.alamos.agent.domain.link.LinkFault
import app.alamos.agent.domain.link.ServiceOrigin
import app.alamos.agent.domain.orchestrator.ServiceEndpoint
import app.alamos.agent.domain.orchestrator.ServiceErrors
import app.alamos.agent.domain.orchestrator.ServiceField
import app.alamos.agent.domain.orchestrator.ServiceMessage
import app.alamos.agent.domain.orchestrator.ServiceMessages
import app.alamos.agent.domain.orchestrator.ServicePost
import app.alamos.agent.domain.orchestrator.ServiceResponse
import app.alamos.agent.domain.planner.read.Planning
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.Executor
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException

internal class CloudServiceHttp(
    private val worker: Executor,
    private val origin: ServiceOrigin?,
    private val messages: ServiceMessages,
    private val transport: RequestTransport,
    private val timing: (String, Long) -> Unit = { _, _ -> },
    private val faults: (LinkFault) -> Unit = {},
) : ServicePost, TurnStreamPost {
    private val calls = CallTable<Any>(MAX_IN_FLIGHT)

    override fun post(endpoint: ServiceEndpoint, body: Map<String, Any?>, done: (ServiceResponse) -> Unit): Planning {
        val call = Any()
        if (!calls.open(call)) {
            done(failed(ServiceMessage.BUSY))
            return Planning {}
        }
        val work = Runnable {
            val response = try {
                val bytes = JsonText.write(body).toByteArray(Charsets.UTF_8)
                try { send(call, endpoint, bytes) } finally { bytes.fill(0) }
            } catch (_: SocketTimeoutException) {
                fault(call, endpoint, LinkFault.Kind.TIMEOUT)
                failed(ServiceMessage.TIMEOUT)
            } catch (error: IOException) {
                fault(call, endpoint, LinkFault.Kind.UNREACHABLE, detail = error.toString())
                failed(ServiceMessage.UNREACHABLE)
            } catch (_: JsonError) {
                fault(call, endpoint, LinkFault.Kind.REQUEST_NOT_WRITTEN)
                failed(ServiceMessage.BAD_RESPONSE)
            }
            if (calls.finish(call) && response != null) done(response)
        }
        try {
            worker.execute(work)
        } catch (_: RejectedExecutionException) {
            if (calls.finish(call)) done(failed(ServiceMessage.BUSY))
        }
        return Planning { calls.cancel(call) }
    }

    override fun stream(body: Map<String, Any?>, signal: (StreamSignal) -> Unit): Planning {
        val call = Any()
        if (!calls.open(call)) {
            signal(StreamSignal.Failed(text(ServiceMessage.BUSY)))
            return Planning {}
        }
        val deadline = deadlines.schedule({
            calls.cancel(call) {
                signal(StreamSignal.Failed(text(ServiceMessage.TIMEOUT)))
            }
        }, TURN_DEADLINE_SECONDS, TimeUnit.SECONDS)
        val work = Runnable {
            val end = try {
                val bytes = JsonText.write(body).toByteArray(Charsets.UTF_8)
                try { read(call, bytes, signal) } finally { bytes.fill(0) }
            } catch (_: SocketTimeoutException) {
                fault(call, ServiceEndpoint.TURN, LinkFault.Kind.TIMEOUT)
                StreamSignal.Failed(text(ServiceMessage.TIMEOUT))
            } catch (error: IOException) {
                fault(call, ServiceEndpoint.TURN, LinkFault.Kind.UNREACHABLE, detail = error.toString())
                StreamSignal.Failed(text(ServiceMessage.UNREACHABLE))
            } catch (_: JsonError) {
                fault(call, ServiceEndpoint.TURN, LinkFault.Kind.REQUEST_NOT_WRITTEN)
                StreamSignal.Failed(text(ServiceMessage.BAD_RESPONSE))
            }
            deadline.cancel(false)
            if (calls.finish(call) && end != null) signal(end)
        }
        try {
            worker.execute(work)
        } catch (_: RejectedExecutionException) {
            deadline.cancel(false)
            if (calls.finish(call)) signal(StreamSignal.Failed(text(ServiceMessage.BUSY)))
        }
        return Planning { deadline.cancel(false); calls.cancel(call) }
    }

    private fun read(call: Any, body: ByteArray, signal: (StreamSignal) -> Unit): StreamSignal? {
        if (body.size > MAX_BODY) return StreamSignal.Failed(text(ServiceMessage.REQUEST_TOO_LARGE))
        if (origin == null) return StreamSignal.Failed(text(ServiceMessage.NOT_PAIRED))
        val prepared = transport.prepare(origin, ServiceEndpoint.TURN.path, body)
        val started = System.nanoTime()
        val connection = connect(origin, ServiceEndpoint.TURN, prepared, EVENT_STREAM_MEDIA_TYPE)
        return try {
            if (!calls.attach(call, connection::disconnect)) return null
            connection.outputStream.use { it.write(prepared.body) }
            val status = connection.responseCode
            val reader = prepared.response(connection)
            if (status !in HTTP_SUCCESS_CODES) {
                val payload = connection.errorStream?.use { LimitedRead.read(it, MAX_ANSWER + 16) }
                    ?: return StreamSignal.Failed(badAnswer(call, ServiceEndpoint.TURN, LinkFault.Kind.ANSWER_WITHOUT_BODY, status).cause)
                val json = json(reader.single(payload))
                    ?: return StreamSignal.Failed(badAnswer(call, ServiceEndpoint.TURN, LinkFault.Kind.ANSWER_NOT_JSON, status, LinkFault.bytes(payload.size)).cause)
                return StreamSignal.Failed(error(call, ServiceEndpoint.TURN, status, json).cause)
            }
            val type = connection.contentType.orEmpty().substringBefore(MEDIA_TYPE_PARAMETER).trim()
            if (!type.equals(EVENT_STREAM_MEDIA_TYPE, ignoreCase = true)) {
                return StreamSignal.Failed(badAnswer(call, ServiceEndpoint.TURN, LinkFault.Kind.ANSWER_NOT_EVENT_STREAM, status, type).cause)
            }
            var index = 0L
            val parser = EventStreamParser((MAX_EVENT + 16) * 4 / 3 + 4) { data ->
                if (calls.isOpen(call)) signal(StreamSignal.Data(reader.event(data, index++)))
            }
            connection.inputStream.use { input ->
                val chunk = ByteArray(READ_CHUNK)
                var total = 0
                while (true) {
                    val count = input.read(chunk)
                    if (count < 0) break
                    total += count
                    if (total > MAX_STREAM || !parser.feed(chunk, count)) {
                        return StreamSignal.Failed(badAnswer(call, ServiceEndpoint.TURN, LinkFault.Kind.STREAM_REFUSED, status, LinkFault.bytes(total)).cause)
                    }
                }
                parser.end()
            }
            StreamSignal.Closed
        } finally {
            connection.disconnect()
            prepared.headers["alamos-sequence"]?.let { timing(it, System.nanoTime() - started) }
        }
    }

    private fun send(call: Any, endpoint: ServiceEndpoint, body: ByteArray): ServiceResponse? {
        if (body.size > MAX_BODY) return failed(ServiceMessage.REQUEST_TOO_LARGE)
        if (origin == null) return failed(ServiceMessage.NOT_PAIRED)
        val prepared = transport.prepare(origin, endpoint.path, body)
        val started = System.nanoTime()
        val connection = connect(origin, endpoint, prepared, null)
        return try {
            if (!calls.attach(call, connection::disconnect)) return null

            connection.outputStream.use { it.write(prepared.body) }
            val status = connection.responseCode
            val reader = prepared.response(connection)
            val success = status in HTTP_SUCCESS_CODES
            val stream = if (success) connection.inputStream else connection.errorStream
            val payload = stream?.use { LimitedRead.read(it, MAX_ANSWER + 16) }
                ?: return badAnswer(call, endpoint, LinkFault.Kind.ANSWER_WITHOUT_BODY, status)
            val json = json(reader.single(payload)) ?: return badAnswer(call, endpoint, LinkFault.Kind.ANSWER_NOT_JSON, status, LinkFault.bytes(payload.size))
            if (success) ServiceResponse.Answer(json) else error(call, endpoint, status, json)
        } finally {
            connection.disconnect()
            prepared.headers["alamos-sequence"]?.let { timing(it, System.nanoTime() - started) }
        }
    }

    private fun connect(origin: ServiceOrigin, endpoint: ServiceEndpoint, prepared: PreparedPost, accept: String?): HttpURLConnection {
        val connection = URL(origin.value + endpoint.path).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        connection.requestMethod = HTTP_POST
        connection.doOutput = true
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = CONNECT_TIMEOUT
        connection.readTimeout = when (endpoint) {
            ServiceEndpoint.VERIFY -> VERIFY_TIMEOUT
            ServiceEndpoint.EXECUTE_STEP, ServiceEndpoint.REPAIR_STEP -> DECISION_TIMEOUT
            ServiceEndpoint.CHECK -> CHECK_TIMEOUT
            else -> PLAN_TIMEOUT
        }
        prepared.headers.forEach(connection::setRequestProperty)
        accept?.let { connection.setRequestProperty(ACCEPT, it) }
        connection.setFixedLengthStreamingMode(prepared.body.size)
        return connection
    }

    private fun json(payload: ByteArray): Map<*, *>? = try {
        JsonText.read(payload.toString(Charsets.UTF_8)) as? Map<*, *>
    } catch (_: JsonError) {
        null
    }

    private fun error(call: Any, endpoint: ServiceEndpoint, status: Int, json: Map<*, *>): ServiceResponse.Failed {
        val code = (json[ServiceField.ERROR] as? Map<*, *>)?.get(ServiceField.CODE) as? String
        fault(call, endpoint, LinkFault.Kind.SERVICE_ERROR, status, LinkFault.code(code))
        return failed(ServiceErrors.message(code))
    }

    private fun badAnswer(call: Any, endpoint: ServiceEndpoint, kind: LinkFault.Kind, status: Int, detail: String? = null): ServiceResponse.Failed {
        fault(call, endpoint, kind, status, detail)
        return failed(ServiceMessage.BAD_RESPONSE)
    }

    private fun fault(call: Any, endpoint: ServiceEndpoint, kind: LinkFault.Kind, status: Int? = null, detail: String? = null) {
        if (calls.isOpen(call)) faults(LinkFault(endpoint.path, kind, status, detail))
    }

    private fun failed(message: ServiceMessage) = ServiceResponse.Failed(text(message))

    private fun text(message: ServiceMessage) = messages.text(message)

    private companion object {
        const val HTTP_POST = "POST"
        const val EVENT_STREAM_MEDIA_TYPE = "text/event-stream"
        const val MEDIA_TYPE_PARAMETER = ';'
        const val ACCEPT = "Accept"
        val HTTP_SUCCESS_CODES = 200..299
        const val MAX_IN_FLIGHT = 4
        const val CONNECT_TIMEOUT = 3_000
        const val PLAN_TIMEOUT = 25_000
        const val TURN_DEADLINE_SECONDS = 30L
        val deadlines = ScheduledThreadPoolExecutor(1) { work -> Thread(work, "AlamosLinkDeadline").apply { isDaemon = true } }.apply { removeOnCancelPolicy = true }
        const val DECISION_TIMEOUT = 10_000
        const val VERIFY_TIMEOUT = 2_000
        const val CHECK_TIMEOUT = 35_000
        const val MAX_BODY = 256 * 1024
        const val MAX_ANSWER = 512 * 1024
        const val MAX_EVENT = 512 * 1024
        const val MAX_STREAM = 8 * 1024 * 1024
        const val READ_CHUNK = 8 * 1024
    }
}
