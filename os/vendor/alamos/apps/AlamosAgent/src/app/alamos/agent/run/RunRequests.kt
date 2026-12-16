package app.alamos.agent.run

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import app.alamos.agent.RunService
import app.alamos.agent.domain.orchestrator.UserRequest

internal class RunRequests(private val context: Context, private val refused: (UserRequest) -> Unit) {
    fun send(request: UserRequest) {
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (!(service as RunBinder).ask(request)) refused(request)
                context.unbindService(this)
            }

            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        if (!context.bindService(Intent(context, RunService::class.java), connection, Context.BIND_AUTO_CREATE)) {
            context.unbindService(connection)
            refused(request)
        }
    }
}
