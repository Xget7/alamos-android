package app.alamos.bar.link

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.os.SharedMemory
import android.system.ErrnoException
import android.util.Log
import app.alamos.bar.BarMode
import app.alamos.bar.BarTask

class BarLinkClient(
    owner: Context,
    private val onShow: (turn: Long, mode: BarMode, task: BarTask?, paused: Boolean, front: Boolean) -> Unit,
) {
    private val context = owner.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var bound = false
    private var source: IBarSource? = null
    private var host: Host? = null
    private var cell: LevelCell? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            drop()
            val next = Host()
            source = IBarSource.Stub.asInterface(binder)
            host = next
            call { it.attach(next) }
        }

        override fun onServiceDisconnected(name: ComponentName) = drop()

        override fun onBindingDied(name: ComponentName) {
            drop()
            context.unbindService(this)
            bound = false
            start()
        }
    }

    fun start() {
        if (bound) return
        bound = context.bindService(BarLink.intent(), connection, Context.BIND_AUTO_CREATE)
        if (bound) return
        context.unbindService(connection)
        Log.w(TAG, "AlamosAgent does not offer the bar service")
    }

    fun stop() {
        host?.let { current -> call { it.detach(current) } }
        drop()
        if (bound) context.unbindService(connection)
        bound = false
    }

    fun level(): Float = cell?.read() ?: 0f

    fun act(action: Int, turn: Long) = call { it.act(action, turn) }

    fun drawn(turn: Long, frameNanos: Long) = call { it.drawn(turn, frameNanos) }

    private fun call(block: (IBarSource) -> Unit) {
        val current = source ?: return
        try {
            block(current)
        } catch (e: RemoteException) {
            Log.w(TAG, "AlamosAgent did not get the call", e)
        }
    }

    private fun drop() {
        val hadSource = source != null
        source = null
        host = null
        cell?.close()
        cell = null
        if (hadSource) onShow(0, BarMode.IDLE, null, false, false)
    }

    private inner class Host : IBarHost.Stub() {
        override fun attached(level: SharedMemory) {
            main.post { if (host === this) open(level) else level.close() }
        }

        override fun show(snapshot: BarSnapshot) {
            main.post {
                if (host === this) {
                    val task = BarWire.task(snapshot.taskStatus, snapshot.taskDone, snapshot.taskTotal, snapshot.taskLabel)
                    onShow(snapshot.turn, BarWire.mode(snapshot.mode), task, snapshot.paused, snapshot.front)
                }
            }
        }
    }

    private fun open(level: SharedMemory) {
        cell?.close()
        cell = try {
            LevelCell.open(level)
        } catch (e: ErrnoException) {
            Log.w(TAG, "The voice level is not readable", e)
            level.close()
            null
        }
    }

    private companion object {
        const val TAG = "AlamosBarLink"
    }
}
