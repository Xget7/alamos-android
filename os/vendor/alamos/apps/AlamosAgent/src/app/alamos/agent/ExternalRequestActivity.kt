package app.alamos.agent

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Base64
import android.view.WindowManager
import android.widget.Toast
import app.alamos.agent.domain.orchestrator.InputSource
import app.alamos.agent.domain.orchestrator.RequestId
import app.alamos.agent.domain.orchestrator.TaskIntent
import app.alamos.agent.domain.orchestrator.UserRequest
import app.alamos.agent.run.RunBinder
import java.util.UUID

class ExternalRequestActivity : Activity() {
    private var runs: RunBinder? = null
    private var bound = false
    private lateinit var review: AlertDialog
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            runs = service as RunBinder
            review.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
        }

        override fun onServiceDisconnected(name: ComponentName) {
            runs = null
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val request = decodeRequest(intent.getStringExtra(REQUEST_EXTRA))
        if (request == null || Build.TYPE == USER_BUILD || locked()) {
            finish()
            return
        }
        review = AlertDialog.Builder(this)
            .setTitle(R.string.external_request_title)
            .setMessage(request)
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setPositiveButton(R.string.external_request_run) { _, _ ->
                if (!locked()) {
                    val task = UserRequest(RequestId(InputSource.CHAT, UUID.randomUUID().toString()), request, intent = TaskIntent.NEW)
                    if (runs?.ask(task, TaskIntent.NEW) == true) {
                        RunNoticeReceiver.showSession?.invoke()
                    } else {
                        Toast.makeText(this, R.string.external_request_busy, Toast.LENGTH_SHORT).show()
                    }
                }
                finish()
            }
            .setOnCancelListener { finish() }
            .show()
        review.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
        bound = bindService(Intent(this, RunService::class.java), connection, Context.BIND_AUTO_CREATE)
        if (!bound) finish()
    }

    private fun locked() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun decodeRequest(encoded: String?): String? {
        if (encoded == null || encoded.length !in 1..MAX_ENCODED_LENGTH) return null
        return runCatching {
            Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP)
                .decodeToString(throwOnInvalidSequence = true).trim()
                .takeIf { it.length in 1..MAX_REQUEST_LENGTH && it.none { ch -> ch.isISOControl() && ch !in "\n\t" } }
        }.getOrNull()
    }

    override fun onDestroy() {
        if (bound) unbindService(connection)
        if (::review.isInitialized) review.dismiss()
        super.onDestroy()
    }

    private companion object {
        const val REQUEST_EXTRA = "request64"
        const val USER_BUILD = "user"
        const val MAX_ENCODED_LENGTH = 10668
        const val MAX_REQUEST_LENGTH = 2000
    }
}
