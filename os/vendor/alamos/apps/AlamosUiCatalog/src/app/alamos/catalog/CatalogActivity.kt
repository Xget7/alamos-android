package app.alamos.catalog

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Insets
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewAnimationUtils
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import app.alamos.bar.BarApp
import app.alamos.bar.BarMode
import app.alamos.bar.BarState
import app.alamos.bar.BarThemes
import app.alamos.bar.SystemBar
import app.alamos.catalog.keys.CatalogKeyboard
import app.alamos.task.AlamosScreen
import app.alamos.task.AlamosVoice
import app.alamos.task.Message
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus
import app.alamos.ui.AppMarkGlyphDrawable
import app.alamos.ui.AppMarks
import app.alamos.ui.GlassBackdrop
import app.alamos.ui.LightReveal
import app.alamos.ui.dp
import app.alamos.ui.motionEnabled
import app.alamos.ui.spring
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Tones
import kotlin.math.hypot

class CatalogActivity : Activity() {
    private lateinit var backdrop: GlassBackdrop
    private lateinit var under: View
    private lateinit var frame: View
    private lateinit var screen: AlamosScreen
    private lateinit var bar: SystemBar
    private lateinit var root: FrameLayout
    private lateinit var insets: BarInsets
    private var keyboard: View? = null
    private val wallpaper = Wallpaper()
    private val speech = Speech()
    private val lightApp by lazy { LightApp(resources.displayMetrics.density) }
    private val names = Scenes.all.keys.toList()
    private var at = 0
    private var scene: Scene? = null
    private var reveal: Animator? = null
    private lateinit var rise: LightReveal

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.setBackgroundDrawable(ColorDrawable(Tones.window.fill))
        backdrop = GlassBackdrop(this)
        under = View(this)
        backdrop.addView(under, FrameLayout.LayoutParams(MATCH, MATCH))
        screen = AlamosScreen(this)
        insets = BarInsets(this, dp(Size.BAR)).apply { addView(screen, FrameLayout.LayoutParams(MATCH, MATCH)) }
        frame = insets
        frame.visibility = View.INVISIBLE
        rise = LightReveal(frame)
        backdrop.addView(frame, FrameLayout.LayoutParams(MATCH, MATCH))
        bar = SystemBar(this, backdrop)
        bar.showApps(
            listOf(AppMarks.CAMERA, AppMarks.CONTACTS, AppMarks.PHOTOS, AppMarks.FILES).mapNotNull { id ->
                AppMarks.of(id)?.let { BarApp(id, it.name, AppMarkGlyphDrawable(this, it, BarThemes.dark.item.on)) }
            },
        )
        root = FrameLayout(this)
        root.addView(backdrop, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        setContentView(root)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.navigationBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        bar.onTalk = {
            change { it.copy(bar = it.bar.copy(mode = BarMode.CAPTURE), level = Scenes.VOICE, voice = if (it.open) AlamosVoice.HEARING else AlamosVoice.NONE) }
        }
        bar.onStop = { change { it.copy(bar = it.bar.copy(mode = BarMode.PROCESSING)) } }
        bar.onDiscard = { change { it.copy(bar = BarState(light = it.light), level = 0f) } }
        bar.onPause = { change { it.copy(bar = it.bar.copy(paused = !it.bar.paused), level = if (it.bar.paused) Scenes.VOICE else 0f) } }
        bar.onType = { change { it.copy(bar = BarState(typing = true), compose = if (it.task == null) "" else null, open = true) } }
        bar.onTask = { change { it.copy(bar = BarState(), open = true) } }
        screen.onClose = {
            change { now ->
                val mode = if (now.voice == AlamosVoice.THINKING) BarMode.PROCESSING else BarMode.IDLE
                now.copy(bar = BarState(mode, now.light, now.task?.let(Scenes::pill)), open = false, level = 0f, voice = AlamosVoice.NONE, compose = null)
            }
        }
        screen.onStop = { task { it.copy(status = TaskStatus.STOPPED) } }
        screen.onSend = { text ->
            if (scene?.compose != null) change { it.copy(compose = text) } else task { it.copy(thread = it.thread + Message(true, text) + Scenes.note) }
        }
        screen.onAction = { task { it.copy(thread = it.thread + Scenes.note, actions = emptyList()) } }
        screen.onReview = {
            change { it.copy(bar = it.bar.copy(mode = BarMode.IDLE), level = 0f, voice = AlamosVoice.NONE) }
            screen.draft(Scenes.DRAFT)
        }
        screen.onDiscard = { change { it.copy(bar = it.bar.copy(mode = BarMode.IDLE), level = 0f, voice = AlamosVoice.NONE) } }
        screen.onSendVoice = { change { it.copy(bar = it.bar.copy(mode = BarMode.PROCESSING), level = 0f, voice = AlamosVoice.THINKING) } }

        at = names.indexOf(intent.getStringExtra(STATE)).coerceAtLeast(0)
        show(Scenes.all.getValue(names[at]), moves = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val name = intent.getStringExtra(STATE)?.takeIf { it in Scenes.all } ?: return
        if (name == Scenes.ANSWER && scene?.thinksOnScreen == true) change(::answered) else go(name)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val step = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            KeyEvent.KEYCODE_VOLUME_UP -> -1
            else -> return super.onKeyDown(keyCode, event)
        }
        if (event.repeatCount == 0) go(names[(at + step).mod(names.size)])
        return true
    }

    override fun onDestroy() {
        reveal?.cancel()
        rise.cancel()
        super.onDestroy()
    }

    private fun go(name: String) {
        at = names.indexOf(name)
        show(Scenes.all.getValue(name))
    }

    private fun change(next: (Scene) -> Scene) {
        scene?.let { show(next(it)) }
    }

    private val Scene.thinksOnScreen get() = open && voice == AlamosVoice.THINKING

    private fun answered(now: Scene) = now.copy(
        bar = now.bar.copy(mode = BarMode.IDLE),
        task = now.task?.let { it.copy(thread = it.thread + Scenes.note) },
        voice = AlamosVoice.NONE,
    )

    private fun task(next: (TaskState) -> TaskState) = change { now -> now.copy(task = now.task?.let(next)) }

    private fun show(next: Scene, moves: Boolean = true) {
        val before = scene
        scene = next
        if (before?.light != next.light) {
            under.background = if (next.light) lightApp else wallpaper
            backdrop.base = if (next.light) LightApp.FILL else Tones.window.fill
        }
        val darkIcons = if (next.light && !next.open) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0
        window.insetsController?.setSystemBarsAppearance(darkIcons, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        screen.textInput = next.textInput
        if (next.compose != null) screen.compose(next.compose) else next.task?.let(screen::show)
        screen.level = { speech.level(next.level) }
        screen.showVoice(next.voice)
        bar.level = { speech.level(next.level) }
        bar.show(next.bar.copy(alamosInFront = next.open))
        if ((before?.open == true) != next.open) open(next.open, moves, answers = before?.bar?.mode == BarMode.PROCESSING)
        if (before?.keys !== next.keys) showKeys(next)
    }

    private fun showKeys(next: Scene) {
        keyboard?.let(root::removeView)
        val shown = next.keys?.let { CatalogKeyboard(this, it).view }
        keyboard = shown
        shown?.let { root.addView(it, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM)) }
        insets.keyboard = shown?.covered ?: 0
        insets.requestApplyInsets()
    }

    private fun open(opens: Boolean, moves: Boolean, answers: Boolean) {
        reveal?.cancel()
        reveal = null
        rise.cancel()
        if (!moves || !frame.isLaidOut || !motionEnabled()) {
            frame.visibility = if (opens) View.VISIBLE else View.INVISIBLE
            return
        }
        if (opens && answers) {
            frame.visibility = View.VISIBLE
            rise.start()
            return
        }
        val x = frame.width / 2
        val y = frame.height - bar.height / 2
        val far = hypot(x.toFloat(), y.toFloat())
        frame.visibility = View.VISIBLE
        val circle = ViewAnimationUtils.createCircularReveal(frame, x, y, if (opens) 0f else far, if (opens) far else 0f)
        circle.spring(if (opens) Motion.large else Motion.medium)
        circle.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (scene?.open != true) frame.visibility = View.INVISIBLE
            }
        })
        reveal = circle
        circle.start()
    }

    private class BarInsets(context: Context, private val bar: Int) : FrameLayout(context) {
        var keyboard = 0

        override fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets {
            val type = WindowInsets.Type.navigationBars()
            val system = insets.getInsets(type)
            val withBar = Insets.of(system.left, system.top, system.right, system.bottom + bar)
            val builder = WindowInsets.Builder(insets).setInsets(type, withBar)
            if (keyboard > 0) builder.setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, keyboard))
            super.dispatchApplyWindowInsets(builder.build())
            return insets
        }
    }

    private companion object {
        const val MATCH = FrameLayout.LayoutParams.MATCH_PARENT
        const val WRAP = FrameLayout.LayoutParams.WRAP_CONTENT
        const val STATE = "state"
    }
}
