package app.alamos.agent.platform.link

import app.alamos.agent.domain.link.LimitedRead
import app.alamos.agent.domain.planner.cloud.LinkFailure
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal sealed interface SendResult {
    class Answered(val status: Int, val body: ByteArray) : SendResult

    class Failed(val failure: LinkFailure) : SendResult

    data object Stopped : SendResult
}

internal class HttpsSender {
    fun send(endpoint: CloudEndpoint, key: String, body: ByteArray, attach: (stop: () -> Unit) -> Boolean): SendResult {
        val connection = try {
            URL(endpoint.url).openConnection() as HttpURLConnection
        } catch (failure: IOException) {
            return SendResult.Failed(LinkFailure.NETWORK)
        }
        if (!attach(connection::disconnect)) return SendResult.Stopped
        return try {
            connection.requestMethod = EndpointText.METHOD
            connection.doOutput = true
            connection.useCaches = false
            connection.instanceFollowRedirects = false
            connection.setFixedLengthStreamingMode(body.size)
            endpoint.headers(key).forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            val stream = (if (status >= EndpointText.FIRST_ERROR_STATUS) connection.errorStream else connection.inputStream)
            val answer = stream?.use { LimitedRead.read(it, EndpointText.MAX_ANSWER_BYTES) ?: return SendResult.Failed(LinkFailure.TOO_LARGE) }
            SendResult.Answered(status, answer ?: ByteArray(0))
        } catch (failure: IOException) {
            SendResult.Failed(LinkFailure.NETWORK)
        } finally {
            connection.disconnect()
        }
    }
}
