package app.alamos.agent

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import app.alamos.agent.domain.orchestrator.InputSource
import app.alamos.agent.domain.orchestrator.RequestId
import app.alamos.agent.domain.orchestrator.RequestInput
import app.alamos.agent.domain.orchestrator.TaskIntent
import app.alamos.agent.domain.turn.CommandTurn
import app.alamos.agent.domain.turn.PlaybackCommand
import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.agent.domain.turn.TurnScript
import app.alamos.agent.domain.turn.TurnStep
import app.alamos.agent.domain.turn.newChatRequest
import app.alamos.agent.domain.turn.opensChat
import app.alamos.agent.domain.wake.MicrophoneRecovery
import app.alamos.agent.domain.wake.WakeActivation
import app.alamos.agent.domain.wake.VoiceTouch
import app.alamos.agent.domain.wake.WakePhrase
import app.alamos.agent.platform.device.KeyguardLockScreen
import app.alamos.agent.platform.log.ActivationLog
import app.alamos.agent.platform.speech.CommandTranscriber
import app.alamos.agent.platform.speech.SpeechModels
import app.alamos.agent.platform.wake.WakeListener
import app.alamos.agent.platform.wake.WakeModel
import app.alamos.agent.run.RunRequests
import app.alamos.agent.ui.bar.BarFeed
import app.alamos.agent.ui.session.AlamosSession
import java.io.FileDescriptor
import java.io.PrintWriter
import java.util.UUID

class AlamosVoiceInteractionService : VoiceInteractionService() {
    @Volatile
    private var listener: WakeListener? = null
    private var transcriber: CommandTranscriber? = null

    private var turn: CommandTurn? = null
    private var wakeScreen: WakeScreen? = null

    private val main = Handler(Looper.getMainLooper())
    private val lockScreen by lazy { KeyguardLockScreen(this) }
    private val requests = RunRequests(this) { TurnDisplay.returned(it.text) }
    private val recovery = MicrophoneRecovery()
    private var audio: AudioManager? = null
    private var stoppedSession = AudioManager.AUDIO_SESSION_ID_GENERATE

    private val recordings = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            if (recovery.recordingsChanged(otherRecordings(configs))) reopen()
        }
    }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) = routeChanged()
        override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) = routeChanged()
    }

    override fun onReady() {
        super.onReady()
        AlamosSessionService.onScreen = { turnId, structure ->
            wakeScreen?.takeIf { it.turnId == turnId }?.receive(structure)
        }
        RunNoticeReceiver.showSession = { showSession(Bundle(), 0) }
        TurnDisplay.onType = {
            if (lockScreen.shows()) showSession(Bundle(), 0)
            else if (!TalkActivity.resumed) TalkActivity.open(this)
        }
        TurnDisplay.onTalk = ::talk
        TurnDisplay.onTyped = { request(InputSource.CHAT, it, TaskIntent.NEW) }
        TurnDisplay.onReply = { text, taskId -> request(InputSource.CHAT, text, TaskIntent.CONTINUE, taskId) }
        if (listener != null) return
        if (audio == null) {
            audio = getSystemService(AudioManager::class.java).also {
                it.registerAudioRecordingCallback(recordings, main)
                it.registerAudioDeviceCallback(devices, main)
            }
        }
        startListening()
    }

    override fun onShutdown() {
        stopListening()
        Log.i(ActivationLog.TAG, "Stopped listening: the service was shut down")
        super.onShutdown()
    }

    override fun onDestroy() {
        stopListening()
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) transcriber?.releaseIdleModels()
    }

    private fun stopListening() {
        val previous = listener
        listener = null
        previous?.stop()
        main.removeCallbacksAndMessages(null)
        audio?.let {
            it.unregisterAudioRecordingCallback(recordings)
            it.unregisterAudioDeviceCallback(devices)
        }
        audio = null
        recovery.reset()
        cancelTurn()
        TurnDisplay.onDismissed = null
        TurnDisplay.onStopped = null
        TurnDisplay.onPaused = null
        TurnDisplay.onTalk = null
        TurnDisplay.onCommand = null
        TurnDisplay.onPlayback = null
        TurnDisplay.onType = null
        TurnDisplay.onTyped = null
        TurnDisplay.onReply = null
        AlamosSessionService.onScreen = null
        RunNoticeReceiver.showSession = null
        transcriber?.shutdown()
        transcriber = null
    }

    private fun talk(request: VoiceTouch) {
        if (listener == null && audio != null) startListening()
        listener?.talk(request) ?: TurnDisplay.blocked()
    }

    private fun routeChanged() {
        if (recovery.audioRouteChanged()) reopen()
    }

    private fun reopen() {
        val previous = listener
        listener = null
        previous?.stop()
        startListening()
    }

    private fun otherRecordings(configs: List<AudioRecordingConfiguration>): Set<Int> {
        val live = listener?.audioSession
        return configs.mapNotNullTo(HashSet()) { config ->
            config.clientAudioSessionId.takeIf { it != stoppedSession && it != live }
        }
    }

    private fun cancelTurn() {
        turn?.cancel()
        turn = null
        discardScreen()
    }

    private fun discardScreen() {
        wakeScreen?.discard()
        wakeScreen = null
    }

    private fun startListening() {
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            Log.e(ActivationLog.TAG, "Not listening: RECORD_AUDIO is not granted")
            return
        }
        val model = try {
            WakeModel.load(assets, WakePhrase.HEY_ALAMOS)
        } catch (e: Exception) {
            Log.e(ActivationLog.TAG, "Not listening: the wake model did not load", e)
            return
        }
        val manager = audio ?: return
        val hotword = granted(Manifest.permission.CAPTURE_AUDIO_HOTWORD)
        val source = if (hotword) {
            MediaRecorder.AudioSource.HOTWORD
        } else {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        }
        val commands = transcriber ?: CommandTranscriber(applicationContext, BarFeed::level) { heard, step, text ->
            main.post { onStep(heard, step, text) }
        }.also { transcriber = it }
        TurnDisplay.onDismissed = ::cancelTurn
        TurnDisplay.onStopped = { turn?.finish() }
        TurnDisplay.onPaused = { paused -> turn?.let { if (paused) it.pause() else it.resume() } }
        TurnDisplay.onCommand = ::voiceRequest
        TurnDisplay.onPlayback = ::playback
        lateinit var current: WakeListener
        current = WakeListener(model, source, { activation ->
            val started = if (listener === current) {
                commands.begin(activation, model.phrase) { opened ->
                    main.post {
                        if (listener === current && !opened.cancelled) {
                            onActivation(activation, opened)
                        } else {
                            opened.cancel()
                        }
                    }
                }
            } else {
                null
            }
            if (started == null) ActivationLog.ignored(activation)
            started
        }, { stop ->
            main.post {
                if (listener !== current) return@post
                Log.e(ActivationLog.TAG, "Stopped listening: ${stop.reason}")
                turn?.takeIf { it.cancelled }?.let {
                    turn = null
                    discardScreen()
                    TurnDisplay.finished(it.detectedAtNanos, "")
                }
                if (!stop.retryable) {
                    listener = null
                    return@post
                }
                stoppedSession = stop.audioSession
                val others = otherRecordings(manager.activeRecordingConfigurations)
                if (recovery.stopped(stop.heardSound, others)) {
                    Log.i(ActivationLog.TAG, "Opening the microphone again")
                    reopen()
                } else {
                    Log.i(ActivationLog.TAG, "Waiting for an audio change to open the microphone")
                }
            }
        })
        recovery.started(otherRecordings(manager.activeRecordingConfigurations))
        listener = current
        current.start()
    }

    private fun onActivation(activation: WakeActivation, started: CommandTurn) {
        ActivationLog.detected(activation)
        val request = activation.request
        if (request != null && request.mode != VoiceTouch.Mode.CHAT) {
            if (lockScreen.shows() || !TurnDisplay.attachFloating(request, started.detectedAtNanos)) {
                started.cancel()
                TurnDisplay.cancelFloating(request)
                return
            }
            discardScreen()
            turn = started
            return
        }
        discardScreen()
        turn = started
        val locked = lockScreen.shows()
        val compact = !activation.touched && SpeechModels.compactWake(this) && !TalkActivity.resumed
        TurnDisplay.listening(started.detectedAtNanos, opensChat(activation.touched, compact, locked), compact)
        if (TalkActivity.resumed && !locked) return
        if (activation.touched || locked) {
            showSession(Bundle(), 0)
        } else {
            wakeScreen = WakeScreen(started.detectedAtNanos, mainExecutor)
            val args = Bundle().apply { putLong(AlamosSession.WAKE_SCREEN_TURN, started.detectedAtNanos) }
            showSession(args, VoiceInteractionSession.SHOW_WITH_ASSIST)
        }
    }

    private fun onStep(heard: CommandTurn, step: TurnStep, text: String) {
        if (heard !== turn) return
        if (!TurnDisplay.step(heard.detectedAtNanos, step, text)) {
            turn = null
            discardScreen()
        }
    }

    private fun playback(command: PlaybackCommand) {
        discardScreen()
        if (lockScreen.shows()) {
            Toast.makeText(this, "Unlock your phone to control playback.", Toast.LENGTH_SHORT).show()
            return
        }
        val manager = audio ?: return
        val key = when (command) {
            PlaybackCommand.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            PlaybackCommand.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            PlaybackCommand.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            PlaybackCommand.RESUME -> KeyEvent.KEYCODE_MEDIA_PLAY
        }
        try {
            if (command != PlaybackCommand.RESUME && !manager.isMusicActive) {
                Toast.makeText(this, "No music is playing.", Toast.LENGTH_SHORT).show()
                return
            }
            manager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            manager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        } catch (_: SecurityException) {
            Toast.makeText(this, "Playback controls are unavailable.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun voiceRequest(text: String) {
        val screen = wakeScreen?.takeIf { it.turnId == turn?.detectedAtNanos }?.text
        discardScreen()
        val fresh = newChatRequest(text)
        val intent = if (fresh == null) TaskIntent.WAKE else TaskIntent.NEW
        request(InputSource.VOICE, fresh ?: text, intent, screen = screen?.takeUnless { lockScreen.shows() })
    }

    /**
     * Every entry point names its intent: a wake, a new typed command or a reply to a task.
     * A reply carries the task ID that the session showed when the user typed it.
     */
    private fun request(
        source: InputSource,
        text: String,
        intent: TaskIntent,
        taskId: String? = null,
        screen: String? = null,
    ) {
        RequestInput(RequestId(source, UUID.randomUUID().toString()), intent, taskId)
            .submit(text, screen)?.let(requests::send)
    }

    override fun dump(fd: FileDescriptor, writer: PrintWriter, args: Array<String>?) {
        if (Build.TYPE == USER_BUILD || args.isNullOrEmpty() || args[0] != TurnScript.COMMAND) {
            super.dump(fd, writer, args)
            return
        }
        if (turn != null) {
            writer.println(TurnScript.TURN_OPEN)
            return
        }
        val compact = SpeechModels.compactWake(this)
        val result = TurnScript.run(args.drop(1), opensChat(touched = false, compact, lockScreen.shows()), compact, BarFeed::level)
        if (result == TurnScript.Result.SHOW) showSession(Bundle(), 0)
        writer.println(result)
    }

    private fun granted(permission: String) =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val USER_BUILD = "user"
    }
}
