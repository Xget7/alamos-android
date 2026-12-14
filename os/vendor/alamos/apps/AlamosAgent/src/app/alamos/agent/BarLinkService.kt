package app.alamos.agent

import android.app.Service
import android.content.Intent
import android.os.IBinder
import app.alamos.agent.domain.turn.TurnScript
import app.alamos.agent.platform.log.ActivationLog
import app.alamos.agent.ui.bar.BarFeed

class BarLinkService : Service() {
    override fun onCreate() {
        super.onCreate()
        BarFeed.onDrawn = { turn, frameNanos ->
            if (turn != TurnScript.TURN_ID) ActivationLog.frameCommitted(turn, frameNanos)
        }
    }

    override fun onBind(intent: Intent): IBinder = BarFeed.source
}
