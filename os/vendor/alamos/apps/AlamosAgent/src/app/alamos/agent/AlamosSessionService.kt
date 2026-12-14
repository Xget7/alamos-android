package app.alamos.agent

import android.app.assist.AssistStructure
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import app.alamos.agent.run.RunLink
import app.alamos.agent.ui.session.AlamosSession

class AlamosSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        AlamosSession(this, RunLink(this), AllowAllSetting(this)) { turnId, structure -> onScreen?.invoke(turnId, structure) }

    internal companion object {
        var onScreen: ((Long, AssistStructure) -> Unit)? = null
    }
}
