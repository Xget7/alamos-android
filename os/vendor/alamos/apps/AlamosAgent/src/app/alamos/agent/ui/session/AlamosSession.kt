package app.alamos.agent.ui.session

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.app.assist.AssistStructure
import android.net.Uri
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import app.alamos.agent.domain.agent.WebAddress
import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.agent.ui.bar.BarFeed
import app.alamos.agent.ui.task.AlamosWindow
import app.alamos.agent.ui.task.TaskSurface
import app.alamos.task.AlamosScreen
import app.alamos.task.AlamosTab
import app.alamos.task.AlamosVoice
import app.alamos.task.TaskState
import app.alamos.task.open
import app.alamos.ui.dp
import app.alamos.ui.spring
import app.alamos.ui.tokens.Motion
import app.alamos.ui.motionEnabled

internal class AlamosSession(
    context: Context,
    private val tasks: TaskLink,
    private val access: AccessSwitch,
    private val onScreen: (Long, AssistStructure) -> Unit,
) : VoiceInteractionSession(context) {
    private var content: View? = null
    private var motionGeneration = 0L
    private var enterPending = false
    private var quickEntry = false
    private var entering = false
    private var keyboardAfterEntry = false
    private var exiting = false
    private var handingOff = false
    private var closing = false
    private var showing = false
    private var restoreHome = false
    private var navigationGeneration = 0
    private var screenTurn: Long? = null
    private var touchesAll = false
    private val onState: (TurnDisplay.State) -> Unit = { render() }
    private val onBarLink: () -> Unit = { render() }
    private var view: TurnView? = null
    private var screen: AlamosScreen? = null
    private var link: AutoCloseable? = null
    private var asking = false
    private var composed: SessionScene.Typing? = null
    private var boardBars = false
    private var navigationHidden = false
    private val host = object : ConsentHost {
        override fun asking(asking: Boolean) {
            this@AlamosSession.asking = asking
            render()
        }

        override fun consent(sender: IntentSender) = askConsent(sender)
    }
    private val task = AlamosWindow(object : TaskSurface {
        override fun show(state: TaskState?) = render()

        override fun hide() = close()
    })

    override fun onCreate() {
        super.onCreate()
        link = tasks.connect(task, host)
        val window = window.window ?: return
        window.attributes = window.attributes.apply {
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        window.setDecorFitsSystemWindows(false)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        window.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        window.addFlags(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION or WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        window.decorView.setOnTouchListener { _, event ->
            val outside = event.actionMasked == MotionEvent.ACTION_OUTSIDE
            if (outside) touchedOutside()
            outside
        }
    }

    override fun onDestroy() {
        resetMotion()
        link?.close()
        link = null
        super.onDestroy()
    }

    override fun onCreateContentView(): View {
        val root = FrameLayout(context).apply {
            // Dialog.show() can choose pan when the chat list is hidden. The composer
            // already follows animated IME insets, so the window must stay in place.
            isScrollContainer = true
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) {
                    val host = this@AlamosSession.window.window ?: return
                    host.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                }
                override fun onViewDetachedFromWindow(view: View) = Unit
            })
        }
        // The voice layer sits above the real status bar. Clip the complete render node,
        // including view backgrounds, while the full window still controls bar appearance.
        root.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            val metrics = window.window?.windowManager?.currentWindowMetrics
            val top = metrics?.windowInsets?.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout(),
            )?.top ?: 0
            view.clipBounds = android.graphics.Rect(0, top, view.width, view.height)
        }
        root.addView(TurnView(context).also { view = it }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val board = AlamosScreen(context)
        board.textInput = false
        board.onQuickDismiss = { dismissSession(byUser = true) }
        board.onQuickEdit = {
            quickEntry = false
            render()
        }
        bindChatControls(board, task, access, ::openLink, {
            context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            close()
        }, ::load, { navigationGeneration++; restoreHome = false }, ::opened)
        board.visibility = View.GONE
        root.addView(board, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        board.access(access.on())
        screen = board
        content = root
        if (showing) render()
        return root
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.setEmpty()
        val decor = window.window?.decorView ?: return
        if (touchesAll) {
            val bars = decor.rootWindowInsets?.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout(),
            ) ?: return
            outInsets.touchableRegion.set(bars.left, bars.top, decor.width - bars.right, decor.height - bars.bottom)
        }
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        if (showFlags and SHOW_WITH_ASSIST != 0) {
            screenTurn = args?.takeIf { it.containsKey(WAKE_SCREEN_TURN) }?.getLong(WAKE_SCREEN_TURN)
        }
        if (!showing || exiting) {
            resetMotion()
            enterPending = true
            quickEntry = TurnDisplay.state.phase == TurnDisplay.Phase.TYPING && TurnDisplay.state.keyboard
            restoreHome = TurnDisplay.state.phase == TurnDisplay.Phase.TYPING && !TurnDisplay.state.keyboard
            screen?.showTab(AlamosTab.ASSISTANT)
        }
        if (showFlags and SHOW_SOURCE_ASSIST_GESTURE != 0) {
            if (context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) {
                hide()
                return
            }
            TurnDisplay.compose()
            screen?.showTab(AlamosTab.ASSISTANT)
        }
        if (!TurnDisplay.state.compact) task.reopen()
        showing = true
        TurnDisplay.addListener(onState)
        BarFeed.addLinkListener(onBarLink)
        render()
    }

    private fun enter(root: View) {
        if (!enterPending || !showing) return
        enterPending = false
        if (!motionEnabled()) {
            finishEntry()
            return
        }
        entering = true
        root.alpha = Motion.SESSION_START_ALPHA
        root.translationY = context.dp(Motion.SESSION_RISE.toFloat())
        val generation = motionGeneration
        root.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                if (generation == motionGeneration && !exiting && showing) {
                    root.animate().alpha(1f).translationY(0f).spring(Motion.fade).withEndAction {
                        if (generation == motionGeneration && !exiting && showing) finishEntry()
                    }.start()
                }
                return true
            }
        })
    }

    private fun finishEntry() {
        entering = false
        if (keyboardAfterEntry && TurnDisplay.state.keyboard && TurnDisplay.state.phase == TurnDisplay.Phase.TYPING) screen?.openKeyboard()
        keyboardAfterEntry = false
    }

    override fun onHide() {
        resetMotion()
        enterPending = false
        screenTurn = null
        showing = false
        navigationGeneration++
        restoreHome = false
        TurnDisplay.removeListener(onState)
        BarFeed.removeLinkListener(onBarLink)
        val compact = TurnDisplay.state.compact
        if (!handingOff) TurnDisplay.hidden(byUser = !closing)
        closing = false
        composed = null
        val wasQuick = quickEntry
        quickEntry = false
        BarFeed.front(false)
        bars(board = false)
        if (!wasQuick && !handingOff && !compact) task.dismiss()
        handingOff = false
        view?.show("")
        view?.listen(null)
        super.onHide()
    }

    override fun onHandleAssist(state: AssistState) {
        val turnId = screenTurn ?: return
        if (!state.isFocused) return
        screenTurn = null
        state.assistStructure?.let { onScreen(turnId, it) }
    }

    override fun onBackPressed() {
        if (quickEntry) return dismissSession(byUser = true)
        if (screen?.backToChat() == true) return
        val state = task.state
        if (state != null && (state.showTaskCard || state.status.open)) task.close() else dismissSession(byUser = true)
    }

    private fun scene() = sessionSceneOf(TurnDisplay.state, task.state, task.known, asking)

    private fun render() {
        if (!showing || exiting) return
        if (restoreHome && task.known) {
            restoreHome = false
            if (task.state == null) {
                val generation = navigationGeneration
                task.chats { entries ->
                    if (showing && generation == navigationGeneration && task.state == null) {
                        entries.firstOrNull()?.let { task.open(it.id, ::opened) }
                    }
                }
            }
        }
        val scene = scene()
        if (scene == SessionScene.Closed) return close()
        val board = scene is SessionScene.Task || scene is SessionScene.Typing
        if (board && !context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) {
            if (!handingOff) {
                handingOff = true
                app.alamos.agent.TalkActivity.open(context)
                hide()
            }
            return
        }
        val typing = TurnDisplay.state.phase == TurnDisplay.Phase.TYPING
        if (board && enterPending) keyboardAfterEntry = typing && TurnDisplay.state.keyboard
        // Keep the chat canvas in place while the service restores the current session.
        content?.setBackgroundColor(if (!TurnDisplay.state.keyboard && (board || (typing && scene == SessionScene.Waiting)))
            app.alamos.ui.tokens.AssistantColors.CANVAS else android.graphics.Color.TRANSPARENT)
        focus(scene.takesFocus)
        screen?.let { screen ->
            screen.quickSheet(quickEntry && typing && board)
            screen.visibility = if (board) View.VISIBLE else View.GONE
            val turn = TurnDisplay.state
            screen.textInput = turn.composing || turn.phase == TurnDisplay.Phase.TYPING
            screen.chatsLocked = task.working
            when (scene) {
                is SessionScene.Task -> screen.show(scene.state)
                is SessionScene.Typing -> if (scene != composed) {
                    val wantsKeyboard = turn.keyboard && typing && turn.notice == null && scene.sent.isEmpty()
                    keyboardAfterEntry = wantsKeyboard && (enterPending || entering)
                    screen.compose(scene.sent, openKeyboard = wantsKeyboard && !keyboardAfterEntry, awaitingKeyboard = wantsKeyboard)
                }
                else -> Unit
            }
            composed = scene as? SessionScene.Typing
            screen.showVoice(if (board) voiceOf(turn.phase) else AlamosVoice.NONE)
            screen.notice(noticeOf(turn.notice))
            if (board) TurnDisplay.takeDraft().takeIf { it.isNotEmpty() }?.let(screen::draft)
        }
        bars(board)
        BarFeed.front(board)
        view?.visibility = if (!board && scene != SessionScene.Aside) View.VISIBLE else View.GONE
        view?.show((scene as? SessionScene.Turn)?.scene?.words.orEmpty())
        val current = TurnDisplay.state
        view?.listen(current.phase.takeIf { current.compact && !BarFeed.linked })
        touch(all = board)
        if (board) screen?.let(::enter)
        else if (scene is SessionScene.Turn) content?.let(::enter)
    }

    private fun load(tab: AlamosTab) {
        val board = screen ?: return
        when (tab) {
            AlamosTab.ASSISTANT -> Unit
            AlamosTab.HISTORY -> task.chats(board::chats)
            AlamosTab.TASKS -> {
                board.access(access.on())
                task.tasks(board::tasks)
            }
        }
    }

    private fun opened(shows: Boolean) {
        if (!shows) return
        screen?.showTab(AlamosTab.ASSISTANT)
        render()
    }

    private fun focus(takes: Boolean) {
        val window = window.window ?: return
        if (takes) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        }
    }

    private fun bars(board: Boolean) {
        val controller = window.window?.insetsController ?: return
        if (boardBars != board) {
            boardBars = board
            if (board) controller.show(WindowInsets.Type.statusBars())
            controller.setSystemBarsAppearance(
                if (board) OPAQUE_STATUS_BARS else 0,
                OPAQUE_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
            )
        }
        val hide = board && BarFeed.linked
        if (navigationHidden == hide) return
        navigationHidden = hide
        if (hide) controller.hide(WindowInsets.Type.navigationBars()) else controller.show(WindowInsets.Type.navigationBars())
    }

    private fun touch(all: Boolean) {
        if (touchesAll == all) return
        touchesAll = all
        window.window?.decorView?.requestLayout()
    }

    private fun touchedOutside() {
        if ((scene() as? SessionScene.Turn)?.scene?.closesOnTouch == true) close()
    }

    private fun askConsent(sender: IntentSender) {
        try {
            context.startIntentSender(sender, null, Intent.FLAG_ACTIVITY_NEW_TASK, Intent.FLAG_ACTIVITY_NEW_TASK, 0)
        } catch (_: IntentSender.SendIntentException) {
            task.stop()
        } catch (_: ActivityNotFoundException) {
            task.stop()
        }
    }

    private fun openLink(url: String) {
        if (!WebAddress.allowed(url)) return
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(view)
        } catch (_: ActivityNotFoundException) {
            return
        }
        close()
    }

    private fun close() = dismissSession(byUser = false)

    private fun dismissSession(byUser: Boolean) {
        if (!showing || exiting) return
        closing = !byUser
        exiting = true
        val root = content
        if (root == null || !root.isShown || !motionEnabled()) {
            hide()
            return
        }
        root.animate().cancel()
        if (!TurnDisplay.state.compact) root.windowInsetsController?.hide(WindowInsets.Type.ime())
        root.animate().alpha(0f).translationY(context.dp(Motion.SESSION_LEAVE.toFloat()))
            .spring(Motion.medium).withEndAction { if (exiting && showing) hide() }.start()
    }

    private fun resetMotion() {
        motionGeneration++
        entering = false
        keyboardAfterEntry = false
        screen?.apply {
            animate().cancel()
            alpha = 1f
            translationY = 0f
        }
        exiting = false
        content?.apply {
            animate().cancel()
            alpha = 1f
            translationY = 0f
        }
    }

    companion object {
        // WindowInsetsController.APPEARANCE_OPAQUE_STATUS_BARS in the image framework.
        private const val OPAQUE_STATUS_BARS = 1
        const val WAKE_SCREEN_TURN = "app.alamos.agent.WAKE_SCREEN_TURN"
    }
}
