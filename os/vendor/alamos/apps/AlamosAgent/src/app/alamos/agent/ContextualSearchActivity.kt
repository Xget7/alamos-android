package app.alamos.agent

import android.app.Activity
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.Toast
import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.agent.domain.wake.VoiceTouch
import app.alamos.agent.ui.bar.BarFeed
import app.alamos.agent.ui.session.voiceOf
import app.alamos.task.AlamosVoice
import app.alamos.task.FloatingSearch
import app.alamos.ui.dp

class ContextualSearchActivity : Activity() {
    private lateinit var input: FloatingSearch
    private var capture: VoiceTouch? = null
    private val changed: (TurnDisplay.State) -> Unit = ::render
    private val timeout = Runnable {
        val request = capture ?: return@Runnable
        TurnDisplay.cancelFloating(request)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action != "android.app.contextualsearch.action.LAUNCH_CONTEXTUAL_SEARCH" ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            finish()
            return
        }
        val shade = FrameLayout(this).apply {
            setBackgroundColor(0x60000000)
            setOnClickListener { finish() }
            setOnApplyWindowInsetsListener { _, insets ->
                val edges = insets.getInsets(WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                val margin = context.dp(16)
                val bottom = if (insets.isVisible(WindowInsets.Type.ime())) margin else context.dp(32)
                setPadding(edges.left + margin, edges.top, edges.right + margin, edges.bottom + bottom)
                insets
            }
        }
        input = FloatingSearch(
            this, backdrop(),
            open = ::openChat,
            talk = { listen(VoiceTouch.Mode.DICTATE) },
            command = { listen(VoiceTouch.Mode.COMMAND) },
            level = { BarFeed.heard },
            finishVoice = {
                val turn = TurnDisplay.state
                if (capture != null && turn.touch === capture && turn.turnId != 0L) TurnDisplay.stop(turn.turnId)
            },
            send = { text ->
                if (!isFinishing && capture == null) {
                    TurnDisplay.compose()
                    TurnDisplay.typed(text)
                    openChat()
                }
            },
        )
        shade.addView(input, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(shade)
    }

    private fun openChat() {
        TalkActivity.open(this)
        finish()
    }

    override fun onStart() {
        super.onStart()
        if (::input.isInitialized) TurnDisplay.addListener(changed)
    }

    override fun onStop() {
        TurnDisplay.removeListener(changed)
        cancelCapture()
        super.onStop()
    }

    override fun finish() {
        cancelCapture()
        super.finish()
    }

    private fun cancelCapture() {
        val request = capture ?: return
        capture = null
        input.removeCallbacks(timeout)
        TurnDisplay.cancelFloating(request)
        input.showVoice(AlamosVoice.NONE)
    }

    private fun listen(mode: VoiceTouch.Mode) {
        if (capture != null || isFinishing) return
        val request = VoiceTouch(mode)
        capture = request
        if (!TurnDisplay.startFloating(request)) {
            capture = null
            Toast.makeText(this, app.alamos.task.R.string.task_no_microphone, Toast.LENGTH_SHORT).show()
        }
    }

    private fun render(state: TurnDisplay.State) {
        val request = capture
        if (request == null) {
            if (state.phase == TurnDisplay.Phase.LISTENING && state.touch == null) finish()
            return
        }
        input.removeCallbacks(timeout)
        if (state.touch !== request) {
            cancelCapture()
            return
        }
        val voice = voiceOf(state.phase)
        input.showVoice(voice)
        if (voice != AlamosVoice.NONE) {
            input.postDelayed(timeout, if (state.turnId == 0L) 3000L else 35000L)
            return
        }
        capture = null
        when {
            state.notice == TurnDisplay.Notice.NO_MICROPHONE ->
                Toast.makeText(this, app.alamos.task.R.string.task_no_microphone, Toast.LENGTH_SHORT).show()
            state.draft.isNotBlank() -> input.draft(TurnDisplay.takeDraft())
            state.phase == TurnDisplay.Phase.DONE -> openChat()
        }
    }

    private fun backdrop(): Bitmap? {
        if (Settings.Secure.getInt(contentResolver, "assist_screenshot_enabled", 0) != 1) return null
        if (intent.getBooleanExtra("android.app.contextualsearch.extra.FLAG_SECURE_FOUND", true)) return null
        if (intent.getBooleanExtra("android.app.contextualsearch.extra.IS_MANAGED_PROFILE_VISIBLE", true)) return null
        return intent.getParcelableExtra("android.app.contextualsearch.extra.SCREENSHOT", Bitmap::class.java)
    }
}
