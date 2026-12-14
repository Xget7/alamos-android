package app.alamos.agent.ui.session

import android.content.IntentSender
import app.alamos.agent.ui.task.AlamosWindow

internal interface ConsentHost {
    fun asking(asking: Boolean)

    fun consent(sender: IntentSender)
}

internal interface AccessSwitch {
    fun on(): Boolean

    fun set(on: Boolean): Boolean
}

internal fun interface TaskLink {
    fun connect(window: AlamosWindow, host: ConsentHost): AutoCloseable
}
