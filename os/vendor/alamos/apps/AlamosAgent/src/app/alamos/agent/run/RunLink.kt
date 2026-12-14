package app.alamos.agent.run

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import app.alamos.agent.RunService
import app.alamos.agent.ui.session.ConsentHost
import app.alamos.agent.ui.session.TaskLink
import app.alamos.agent.ui.task.AlamosWindow

internal class RunLink(private val context: Context) : TaskLink {
    override fun connect(window: AlamosWindow, host: ConsentHost): AutoCloseable {
        var askingWatch: AutoCloseable? = null
        var consentTaker: AutoCloseable? = null
        fun release() {
            consentTaker?.close()
            consentTaker = null
            askingWatch?.close()
            askingWatch = null
        }
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                val runs = service as RunBinder
                window.link(runs.feed)
                askingWatch = runs.onAsking(host::asking)
                consentTaker = runs.onConsent(host::consent)
            }

            override fun onServiceDisconnected(name: ComponentName) {
                release()
                host.asking(false)
                window.link(null)
            }
        }
        if (!context.bindService(Intent(context, RunService::class.java), connection, Context.BIND_AUTO_CREATE)) {
            window.link(null)
        }
        return AutoCloseable {
            release()
            window.unlink()
            context.unbindService(connection)
        }
    }
}
