package app.alamos.agent

import android.content.Intent
import android.os.RemoteException
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

class AlamosRecognitionService : RecognitionService() {
    override fun onStartListening(intent: Intent?, callback: Callback?) {
        try {
            callback?.error(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)
        } catch (_: RemoteException) {
            return
        }
    }

    override fun onStopListening(callback: Callback?) = Unit

    override fun onCancel(callback: Callback?) = Unit
}
