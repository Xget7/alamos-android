package app.alamos.agent.ui.bar

import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteCallbackList
import android.os.RemoteException
import android.system.ErrnoException
import android.util.Log
import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.bar.link.IBarHost
import app.alamos.bar.link.IBarSource
import app.alamos.bar.link.LevelCell
import app.alamos.bar.link.barSnapshot

internal object BarFeed {
    private const val TAG = "AlamosBarFeed"

    private val main = Handler(Looper.getMainLooper())
    private val hosts = object : RemoteCallbackList<IBarHost>() {
        override fun onCallbackDied(callback: IBarHost) {
            main.post(::linkChanged)
        }
    }
    private val linkListeners = LinkedHashSet<() -> Unit>()
    private val cell: LevelCell? = try {
        LevelCell.create()
    } catch (e: ErrnoException) {
        Log.e(TAG, "The bar gets no voice level: the shared memory did not open", e)
        null
    }
    private var following = false
    private var front = false
    private val onState: (TurnDisplay.State) -> Unit = ::send
    private val actions = BarActions { main.post(it) }

    var onDrawn: ((turn: Long, frameNanos: Long) -> Unit)? = null

    val source: IBinder = object : IBarSource.Stub() {
        override fun attach(host: IBarHost) {
            main.post { add(host) }
        }

        override fun detach(host: IBarHost) {
            main.post { if (hosts.unregister(host)) linkChanged() }
        }

        override fun act(action: Int, turn: Long) {
            actions.act(action, turn)
        }

        override fun drawn(turn: Long, frameNanos: Long) {
            main.post { onDrawn?.invoke(turn, frameNanos) }
        }
    }

    @Volatile
    var heard = 0f
        private set

    val linked: Boolean get() = hosts.registeredCallbackCount > 0

    fun addLinkListener(listener: () -> Unit) {
        linkListeners += listener
    }

    fun removeLinkListener(listener: () -> Unit) {
        linkListeners -= listener
    }

    fun front(value: Boolean) {
        if (front == value) return
        front = value
        send(TurnDisplay.state)
    }

    fun level(value: Float) {
        heard = value
        cell?.write(value)
    }

    private fun add(host: IBarHost) {
        if (!following) {
            TurnDisplay.addListener(onState)
            following = true
        }
        if (!hosts.register(host)) return
        try {
            cell?.let { host.attached(it.memory) }
            host.show(snapshotOf(TurnDisplay.state))
        } catch (e: RemoteException) {
            hosts.unregister(host)
        }
        linkChanged()
    }

    private fun linkChanged() {
        for (listener in linkListeners.toList()) listener()
    }

    private fun send(state: TurnDisplay.State) {
        val snapshot = snapshotOf(state)
        val count = hosts.beginBroadcast()
        try {
            for (i in 0 until count) {
                try {
                    hosts.getBroadcastItem(i).show(snapshot)
                } catch (e: RemoteException) {
                    Log.w(TAG, "A bar host did not get the turn state", e)
                }
            }
        } finally {
            hosts.finishBroadcast()
        }
    }

    private fun snapshotOf(state: TurnDisplay.State) = barSnapshot(state.turnId, barModeOf(state.phase), null, state.paused, front)
}
