package app.alamos.task

import app.alamos.ui.tokens.AssistantColors
import android.content.Context
import android.graphics.Canvas
import android.text.format.DateFormat
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import app.alamos.ui.AlamosText
import app.alamos.ui.AlamosColumn
import app.alamos.ui.cardBackground
import app.alamos.ui.AlamosMessage
import app.alamos.ui.StepRow
import app.alamos.ui.StepState
import app.alamos.ui.dp
import app.alamos.ui.enter
import app.alamos.ui.motionEnabled
import app.alamos.ui.sp
import app.alamos.ui.spring
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole
import java.util.Calendar
import java.util.Date
import kotlin.math.max

class AlamosScreen(context: Context) : FrameLayout(context) {
    var onClose: () -> Unit = {}
    var onTalk: () -> Unit = {}
    var onSend: (String) -> Unit = {}
    var onStop: () -> Unit = {}
    var onOpenLink: (String) -> Unit = {}

    var onAction: (String) -> Unit = {}

    var onTab: (AlamosTab) -> Unit = {}
    var onOpenChat: (String) -> Unit = {}
    var onNewChat: () -> Unit = {}
    var onOpenTask: (TaskEntry) -> Unit = {}
    var onAllowAll: (Boolean) -> Unit = {}
    var now: () -> Long = System::currentTimeMillis

    var textInput = true
        set(value) {
            if (field == value) return
            field = value
            shown?.let(::showInput)
        }

    var onDiscard: () -> Unit = {}
    var onReview: () -> Unit = {}
    var onSendVoice: () -> Unit = {}

    var level: () -> Float = { 0f }

    var suggestions: List<Suggestion> = defaultSuggestions(context)
    var userName: String? = null
    var hour: () -> Int = { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }

    private val threadGlass = app.alamos.ui.GlassBackdrop(context).apply { base = AssistantColors.CANVAS }
    private val scroll = ScrollView(context)
    private val column = AlamosColumn(context)
    private val stepRow = StepRow(context)
    private val steps = StepList(context)
    private val history = StepHistory(context)
    private val reply = AlamosMessage(context, false).apply {
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val card = ResultCard(context)
    private val appOptions = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = GONE }
    private var offered = emptyList<AppOption>()
    private val header = FrameLayout(context)
    private val plan = PlanCard(context, { onClose() }, { onTalk() })
    private val composer = Composer(context)
    private val empty = EmptyChat(context)
    private var composing: String? = null
    private var keysOpen = false
    private var awaitingKeyboard = false
    private var notice: VoiceNotice? = null

    private var shown: TaskState? = null
    private val expandedTools = mutableSetOf<String>()
    private val openedWork = mutableSetOf<String>()
    private val shownItems = HashMap<String, Row>()
    private val afterMessage = mutableListOf<View>()
    private val drawer = HistoryDrawer(context)
    private var progress = 0f
    private val slide = app.alamos.ui.SpringValue(Motion.fade, 0f) { placeDrawer(it.coerceIn(0f, 1f)) }
    private val backdrop = android.widget.ImageView(context).apply {
        scaleType = android.widget.ImageView.ScaleType.FIT_XY
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
    }
    private var startedOpen = false
    var onSettings: () -> Unit = {}
    var onSpeechSettings: (() -> Unit)? = null
    private var allowAll = false
    private var swipeX = 0f
    private var swipeY = 0f
    private var canSwipe = false
    private var swiped = false
    private var movingTasks = false
    private var tasksProgress = 0f
    private val tasksSlide = app.alamos.ui.SpringValue(Motion.fade, 0f) { value ->
        tasksProgress = value.coerceIn(0f, 1f)
        pages.translationX = width * (1f - tasksProgress)
        pages.visibility = if (tasksProgress == 0f) GONE else VISIBLE
    }
    private val pages = EntryList(context) { now() }
    private var tab = AlamosTab.ASSISTANT
    private var liveDescription = ""
    private var barsBottom = 0
    private val recipient = AlamosText(context, TextRole.RECEIPT, AssistantColors.SECONDARY).apply {
        setText(R.string.task_recipient)
        visibility = GONE
        labelFor = composer.editorId
        setSingleLine()
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
    }
    private val recipientHeight = context.sp(TextRole.RECEIPT.line) + dp(Space.S8)
    private val sheetLabelHeight: Int get() = if (quick) recipientHeight else 0
    private val ground = FrameLayout(context).apply {
        setBackgroundColor(AssistantColors.CANVAS)
        addView(recipient, LayoutParams(LayoutParams.MATCH_PARENT, recipientHeight))
    }
    private var keyboardMoves = false
    private val follow = EndFollow()
    private var answer: String? = null
    private var followSteps = false
    private var stepsOpen = false
    private var voice = AlamosVoice.NONE

    init {
        setBackgroundColor(AssistantColors.CANVAS)

        column.clipToPadding = false
        column.addView(
            stepRow,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(Space.INSIDE_GROUP) },
        )
        history.onBrowse = { shown?.let(::showTask) }
        stepRow.visibility = GONE
        stepRow.setOnClickListener {
            stepsOpen = !stepsOpen
            followSteps = stepsOpen
            if (stepsOpen) follow.release() else follow.pin()
            shown?.let(::showTask)
        }
        for (part in listOf(reply, history, steps, card)) {
            val wide = if (part === reply) LayoutParams.WRAP_CONTENT else LayoutParams.MATCH_PARENT
            column.addView(
                part,
                LinearLayout.LayoutParams(wide, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(Space.INSIDE_GROUP) },
            )
            part.visibility = GONE
        }
        column.addView(appOptions, LinearLayout.LayoutParams(-1, -2))
        card.actions.onAction = { onAction(it) }
        plan.onAction = { onAction(it) }
        column.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top == oldBottom - oldTop) return@addOnLayoutChangeListener
            if (followSteps) scroll.smoothScrollTo(0, stepRow.top - dp(Space.BETWEEN_GROUPS))
            else if (follow.pinned) scroll.smoothScrollTo(0, follow.target(threadEnd(), answer, answerTop()))
            followSteps = false
        }
        scroll.setOnScrollChangeListener { _, _, y, _, oldY -> follow.scrolled(from = oldY, to = y, end = threadEnd()) }
        val dismissKeyboard = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(event: MotionEvent): Boolean {
                if (rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) {
                    windowInsetsController?.hide(WindowInsets.Type.ime())
                }
                return false
            }
        })
        scroll.setOnTouchListener { _, event ->
            dismissKeyboard.onTouchEvent(event)
            false
        }
        empty.setOnTouchListener { _, event ->
            dismissKeyboard.onTouchEvent(event)
            true
        }
        empty.stack.onPick = { onSend(it.prompt) }
        empty.visibility = GONE
        scroll.clipToPadding = true
        scroll.defaultFocusHighlightEnabled = false
        scroll.setBackgroundColor(AssistantColors.CANVAS)
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        threadGlass.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        threadGlass.addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(threadGlass, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        composer.source = threadGlass

        header.addView(plan, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        header.setBackgroundResource(R.drawable.chat_atmosphere)
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP))

        composer.onFirstText = { onQuickEdit() }
        composer.onSend = { onSend(it) }
        composer.onTalk = { onTalk() }
        composer.onStop = { onStop() }
        addView(ground, LayoutParams(LayoutParams.MATCH_PARENT, 0, Gravity.BOTTOM))
        addView(composer, LayoutParams(LayoutParams.MATCH_PARENT, dp(Size.COMPOSER), Gravity.BOTTOM))

        pages.isClickable = true
        pages.visibility = GONE
        pages.onTask = { onOpenTask(it) }

        addView(pages, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(backdrop, LayoutParams(-1, -1))
        drawer.visibility = GONE
        drawer.isClickable = true
        addView(drawer, LayoutParams(-1, -1))
        plan.onMenu = ::openHistory
        composer.onMenu = ::openHistory
        drawer.onNew = { onNewChat() }
        drawer.onOpen = { onOpenChat(it) }
        drawer.onHome = { showTab(AlamosTab.ASSISTANT) }
        drawer.onMore = { showTab(AlamosTab.TASKS); onTab(AlamosTab.TASKS) }
        drawer.onSettings = ::settings
        plan.onSettings = ::settings

        setWindowInsetsAnimationCallback(object : WindowInsetsAnimation.Callback(DISPATCH_MODE_STOP) {
            override fun onPrepare(animation: WindowInsetsAnimation) {
                if (animation.typeMask and WindowInsets.Type.ime() != 0) keyboardMoves = true
            }

            override fun onProgress(insets: WindowInsets, running: List<WindowInsetsAnimation>): WindowInsets {
                lift(insets)
                return insets
            }

            override fun onEnd(animation: WindowInsetsAnimation) {
                if (animation.typeMask and WindowInsets.Type.ime() == 0) return
                keyboardMoves = false
                rootWindowInsets?.let(::settle)
            }
        })
    }

    init {
        composer.hearing.onDiscard = { onDiscard() }
        composer.hearing.onReview = { onReview() }
        composer.hearing.onSend = { onSendVoice() }
        composer.hearing.level = { level() }
    }

    fun show(state: TaskState) {
        val before = shown
        if (state == before) return
        val typed = composing
        shown = state
        if (state.showTaskCard) pages.progress(state)
        composing = null
        showEmpty()
        showHeader()
        showInput(state)

        if (voice == AlamosVoice.THINKING && answers(before?.thread, state.thread)) {
            voice = AlamosVoice.NONE
            composer.notice(null)
        }
        if (!state.showTaskCard) stepsOpen = false
        val kept = before != null && before.taskId == state.taskId &&
            (!before.showTaskCard || !state.showTaskCard || before.title == state.title)
        val adopted = before == null && adopt(typed, state.thread)
        if (!kept && !adopted) {
            stepsOpen = false
            clearThread()
            follow.pin()
        }
        placeThread(enters = (kept || adopted) && isLaidOut)
        showTask(state)
    }

    fun compose(sent: String, openKeyboard: Boolean = true, awaitingKeyboard: Boolean = openKeyboard) {
        this.awaitingKeyboard = awaitingKeyboard && sent.isEmpty() && !keysOpen
        shown = null
        composing = sent
        stepsOpen = false

        showHeader()
        if (sent.isEmpty()) empty.show(dayPartOf(hour()), userName, suggestions)
        showEmpty()
        clearThread()
        placeThread(enters = isLaidOut)
        history.show(emptyList())
        for (part in listOf(stepRow, reply, history, steps, card)) reveal(part, false)

        composer.show(stops = false, canSend = sent.isEmpty())
        composer.typing(true)
        showComposer(true)
        if (openKeyboard && sent.isEmpty() && tab == AlamosTab.ASSISTANT) composer.ask()
        follow.pin()
    }

    var onQuickEdit: () -> Unit = {}
    var onQuickDismiss: () -> Unit = {}
    private var quick = false

    fun quickSheet(value: Boolean) {
        if (quick == value) return
        quick = value
        recipient.visibility = if (value) VISIBLE else GONE
        rootWindowInsets?.let { onApplyWindowInsets(it) }
        header.visibility = if (value) GONE else VISIBLE
        scroll.visibility = header.visibility
        val expand = !value && isShown && motionEnabled()
        scroll.animate().cancel()
        header.animate().cancel()
        scroll.alpha = if (expand) 0f else 1f
        header.alpha = scroll.alpha
        setBackgroundColor(if (value || expand) 0x44000000 else AssistantColors.CANVAS)
        if (expand) {
            scroll.animate().alpha(1f).spring(Motion.fade).withEndAction {
                if (!quick) setBackgroundColor(AssistantColors.CANVAS)
            }
        }
        ground.background = if (value) android.graphics.drawable.GradientDrawable().apply {
            setColor(AssistantColors.SURFACE)
            val r = context.dp(24f)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        } else android.graphics.drawable.ColorDrawable(AssistantColors.CANVAS)
        if (value) setOnClickListener { onQuickDismiss() } else setOnClickListener(null)
        isClickable = value
        ground.isClickable = value
        composer.source = if (value) null else threadGlass
        composer.quickSheet(value)
        showEmpty()
        if (expand) {
            header.animate().alpha(1f).spring(Motion.fade)
        }
    }

    fun openKeyboard() {
        if (tab == AlamosTab.ASSISTANT && composer.visibility == VISIBLE) composer.ask()
    }

    fun clearDraft() = composer.clearDraft()

    private fun openHistory() {
        windowInsetsController?.hide(WindowInsets.Type.ime())
        onTab(AlamosTab.HISTORY)
        settleDrawer(1f)
    }

    fun closeHistory(): Boolean {
        if (drawer.visibility != VISIBLE) return false
        drawer.resetSearch()
        settleDrawer(0f)
        return true
    }

    fun backToChat(): Boolean {
        if (closeHistory()) return true
        if (tab != AlamosTab.TASKS) return false
        showTab(AlamosTab.ASSISTANT)
        return true
    }

    private fun placeDrawer(value: Float) {
        val open = value > 0f
        if (open && progress == 0f && width > 0 && height > 0) {
            val bitmap = android.graphics.Bitmap.createBitmap(
                (width / 32).coerceAtLeast(1), (height / 32).coerceAtLeast(1),
                android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.scale(bitmap.width.toFloat() / width, bitmap.height.toFloat() / height)
            try {
                draw(canvas)
                backdrop.setImageBitmap(bitmap)
            } catch (_: IllegalArgumentException) {
                backdrop.setImageDrawable(null)
            }
            backdrop.setBackgroundColor(AssistantColors.CANVAS)
            backdrop.visibility = VISIBLE
        } else if (!open && progress != 0f) {
            backdrop.visibility = GONE
            backdrop.setImageDrawable(null)
        }
        if (open != (progress > 0f)) {
            for (part in listOf(scroll, empty, ground, header, composer, pages)) {
                part.importantForAccessibility = if (open) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
            }
        }
        progress = value
        backdrop.alpha = value
        drawer.visibility = if (open) VISIBLE else GONE
        drawer.translationX = -width * (1f - value)
    }

    private fun settleDrawer(target: Float) {
        if (isLaidOut) slide.to(target) else slide.snap(target)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (quick) return super.dispatchTouchEvent(event)
        val dx = event.x - swipeX
        val dy = kotlin.math.abs(event.y - swipeY)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeX = event.x
                swipeY = event.y
                swiped = false
                startedOpen = progress > 0.5f
                canSwipe = voice == AlamosVoice.NONE &&
                    event.y > header.bottom && event.y < composer.y
            }
            MotionEvent.ACTION_MOVE -> if (canSwipe) {
                val travel = if (startedOpen) -dx else if (tab == AlamosTab.TASKS) dx else kotlin.math.abs(dx)
                if (!swiped && dy > dp(12) && dy > kotlin.math.abs(dx)) canSwipe = false
                if (!swiped && travel > dp(12) && travel > dy * 1.5f) {
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    slide.snap(progress)
                    swiped = true
                    movingTasks = !startedOpen && (tab == AlamosTab.TASKS || dx < 0f)
                    if (movingTasks && tab != AlamosTab.TASKS) {
                        pages.show()
                        onTab(AlamosTab.TASKS)
                        windowInsetsController?.hide(WindowInsets.Type.ime())
                    } else if (!startedOpen && !movingTasks) {
                        windowInsetsController?.hide(WindowInsets.Type.ime())
                        onTab(AlamosTab.HISTORY)
                    }
                }
                if (swiped && movingTasks) {
                    tasksSlide.snap(((if (tab == AlamosTab.TASKS) 1f else 0f) - dx / width.coerceAtLeast(1)).coerceIn(0f, 1f))
                } else if (swiped) slide.snap(((if (startedOpen) 1f else 0f) + dx / width.coerceAtLeast(1)).coerceIn(0f, 1f))
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> if (swiped) {
                val crossed = event.actionMasked == MotionEvent.ACTION_UP && kotlin.math.abs(dx) > width * 0.18f
                if (movingTasks) {
                    val toTasks = (tab == AlamosTab.TASKS) != crossed
                    showTab(if (toTasks) AlamosTab.TASKS else AlamosTab.ASSISTANT)
                    return true
                }
                val open = if (crossed) !startedOpen else startedOpen
                if (!open) drawer.resetSearch()
                settleDrawer(if (open) 1f else 0f)
            }
        }
        return swiped || super.dispatchTouchEvent(event)
    }

    fun showTab(next: AlamosTab) {
        if (next == AlamosTab.HISTORY) return openHistory()
        closeHistory()
        tab = next
        val target = if (next == AlamosTab.TASKS) 1f else 0f
        if (isLaidOut) tasksSlide.to(target) else tasksSlide.snap(target)
        if (next == AlamosTab.TASKS) {
            windowInsetsController?.hide(WindowInsets.Type.ime())
            pages.show()
        }
        showHeader()
    }

    fun chats(entries: List<ChatEntry>) = drawer.update(entries)

    /** The shown chat stays open, so the drawer opens no other chat. */
    var chatsLocked: Boolean by drawer::locked

    fun tasks(entries: List<TaskEntry>) = pages.tasks(entries)

    fun access(allowAll: Boolean) { this.allowAll = allowAll }

    private fun settings(anchor: View) {
        android.widget.PopupMenu(context, anchor).apply {
            val access = menu.add(R.string.task_allow_all)
            access.isCheckable = true
            access.isChecked = allowAll
            val speech = onSpeechSettings?.let { menu.add(R.string.task_speech_settings) }
            val system = menu.add(R.string.task_system_settings)
            setOnMenuItemClickListener { item ->
                if (item == access) onAllowAll(!allowAll)
                if (item == system) onSettings()
                if (item == speech) onSpeechSettings?.invoke()
                true
            }
            show()
        }
    }

    private fun showHeader() {
        val state = shown
        val typed = composing
        composer.inConversation = state != null || !typed.isNullOrEmpty()
        when {
            tab == AlamosTab.HISTORY -> plan.show(null, named = context.getString(R.string.task_tab_history))
            tab == AlamosTab.TASKS -> plan.show(null, named = context.getString(R.string.task_tab_tasks))
            state != null -> plan.show(state.takeIf { it.headsScreen })
            else -> plan.show(null, titled = typed?.isNotEmpty() == true)
        }
    }

    fun showVoice(voice: AlamosVoice) {
        if (this.voice == voice) return
        val wasProcessing = this.voice == AlamosVoice.THINKING
        this.voice = voice
        if (voice == AlamosVoice.THINKING) composer.notice(context.getString(R.string.task_thinking))
        else if (wasProcessing) composer.notice(null)
        shown?.let(::showInput)
        composer.hearing.reviews = shown.let { it == null || textInput || it.acceptsTextReply }
        composer.hear(voice == AlamosVoice.HEARING)
        plan.talks(voice == AlamosVoice.NONE)
        placeThread(enters = isLaidOut)
        showEmpty()
    }

    fun notice(next: VoiceNotice?) {
        if (notice == next) return
        notice = next
        composer.notice(next?.let { context.getString(textOf(it)) }, temporary = next == VoiceNotice.NOT_HEARD)
        shown?.let(::showInput)
    }

    fun draft(text: String) = composer.draft(text)

    private fun textOf(notice: VoiceNotice) = when (notice) {
        VoiceNotice.NOT_HEARD -> R.string.task_not_heard
        VoiceNotice.NO_MICROPHONE -> R.string.task_no_microphone
    }

    private fun showEmpty() {
        val shows = !quick && composing?.isEmpty() == true && voice != AlamosVoice.THINKING && !keysOpen && !awaitingKeyboard
        if ((empty.visibility == VISIBLE) == shows) return
        empty.animate().cancel()
        empty.alpha = 1f
        empty.visibility = if (shows) VISIBLE else GONE
        if (!shows || !isLaidOut || !motionEnabled()) return
        empty.alpha = 0f
        empty.animate().alpha(1f).spring(Motion.medium)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        measureChild(header, widthSpec, heightSpec)
        val top = header.measuredHeight
        if (scroll.paddingTop != top) scroll.setPadding(0, top, 0, 0)
        for (panel in arrayOf(empty, pages)) {
            val params = panel.layoutParams as MarginLayoutParams
            if (params.topMargin != top) params.topMargin = top
        }
        super.onMeasure(widthSpec, heightSpec)
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        barsBottom = max(bars.bottom, dp(Space.S16))
        val margin = dp(20)
        header.setPadding(bars.left + margin, bars.top + dp(Space.S4), bars.right + margin, dp(Space.S4))
        (composer.layoutParams as MarginLayoutParams).setMargins(
            bars.left + margin, 0, bars.right + margin, barsBottom + dp(Space.S8),
        )
        composer.requestLayout()
        recipient.setPadding(bars.left + margin + dp(Space.S8), dp(Space.S4), bars.right + margin, 0)
        ground.layoutParams.height = barsBottom + dp(Space.S8) * 2 + dp(Size.COMPOSER) + sheetLabelHeight
        ground.requestLayout()
        (pages.layoutParams as MarginLayoutParams).bottomMargin = barsBottom
        pages.setPadding(bars.left + margin, dp(Space.S16), bars.right + margin, dp(Space.BETWEEN_GROUPS))
        pages.requestLayout()
        if (!keyboardMoves) settle(insets)
        return insets
    }

    private fun showInput(state: TaskState) {
        composer.show(stops = state.stops, replies = state.acceptsTextReply)
        composer.typing(textInput || state.acceptsTextReply || (!state.showTaskCard && state.stops))
        showComposer(state.stops || textInput || state.acceptsTextReply || voice == AlamosVoice.HEARING || notice != null)
    }

    private fun showComposer(shows: Boolean) {
        if ((composer.visibility == VISIBLE) == shows) return
        composer.visibility = if (shows) VISIBLE else GONE
        ground.visibility = composer.visibility
        rootWindowInsets?.let(::settle)
    }

    private val TaskState.waitsForReply: Boolean
        get() = !showTaskCard && status == TaskStatus.RUNNING && step.isNotEmpty()

    private class Row(var view: View, var item: ThreadItem)

    private fun adopt(typed: String?, thread: List<Message>): Boolean {
        val row = shownItems.remove(COMPOSE_KEY) ?: return false
        val index = thread.indexOfLast { it.fromUser }
        val last = thread.getOrNull(index)
        if (typed == null || last == null || last.text != typed || index != 0) {
            shownItems[COMPOSE_KEY] = row
            return false
        }
        val key = last.key.ifEmpty { ThreadKeys.INDEX + index }
        row.item = BubbleItem(key, true, typed)
        shownItems[key] = row
        return true
    }

    private fun clearThread() {
        afterMessage.clear()
        for (row in shownItems.values) column.removeView(row.view)
        shownItems.clear()
        openedWork.clear()
        column.clearLeaving()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (afterMessage.isEmpty()) return
        val pending = afterMessage.toList()
        afterMessage.clear()
        postOnAnimation {
            for (view in pending) if (view.parent === column) view.visibility = VISIBLE
        }
    }

    private fun placeThread(enters: Boolean) {
        val state = shown
        val thread = state?.thread?.let { if (state.status == TaskStatus.RUNNING) steadyEnd(it) else it }
            ?: composing?.takeIf { it.isNotEmpty() }?.let { listOf(Message(fromUser = true, text = it, key = COMPOSE_KEY)) }
            ?: emptyList()
        val wait = state?.takeIf { it.waitsForReply }
        val live = wait?.let { context.getString(R.string.task_live_thinking) }
        liveDescription = wait?.step ?: live.orEmpty()
        val latest = if (state?.status == TaskStatus.DONE && !state.showTaskCard)
            thread.asReversed().asSequence().takeWhile { !it.fromUser }.flatMap { it.tools.asSequence() }
                .firstOrNull { it.kind == ActivityKind.APPS_FIND || it.kind == ActivityKind.TASK_START } else null
        showAppOptions(latest?.candidates.orEmpty())
        val next = threadItems(thread, state?.read, live, openedWork)
        answer = answerStart(next)
        if (!enters) follow.seen(answer)
        val kept = next.mapTo(HashSet()) { it.key }
        val gone = shownItems.keys.filter { it !in kept }
        for (key in gone) shownItems.remove(key)?.let { if (it.item is LiveItem) column.removeView(it.view) else column.leave(it.view) }
        var order = 0
        val outgoing = if (state?.status == TaskStatus.RUNNING) next.indexOfLast { it is BubbleItem && it.fromUser } else -1
        val newMessage = outgoing >= 0 && next[outgoing].key !in shownItems
        next.forEachIndexed { index, item ->
            val top = dp(topOf(item, next.getOrNull(index - 1)))
            val row = shownItems[item.key]
            if (row == null) {
                val view = viewOf(item)
                shownItems[item.key] = Row(view, item)
                column.addView(view, index, paramsOf(item, top))
                if (item is BubbleItem && item.fromUser) {
                    follow.pin()
                } else {
                    if (newMessage && index > outgoing) {
                        view.visibility = INVISIBLE
                        afterMessage += view
                    }
                    if (enters) view.enter(if (rowsBelow(index)) Motion.STAGGER_ITEMS else order++, dropOf(item))
                }
                return@forEachIndexed
            }
            if (row.item != item) {
                update(row, item)
                row.item = item
            }
            if (column.getChildAt(index) !== row.view) {
                column.removeView(row.view)
                column.addView(row.view, index, row.view.layoutParams)
            }
            val params = row.view.layoutParams as LinearLayout.LayoutParams
            if (params.topMargin != top) {
                params.topMargin = top
                row.view.requestLayout()
            }
        }
    }

    private fun toggleWork(key: String) {
        if (!openedWork.add(key)) openedWork.remove(key)
        placeThread(enters = isLaidOut)
    }

    private fun rowsBelow(index: Int) = (index + 1 until column.childCount).any { column.getChildAt(it).visibility == VISIBLE }

    private fun threadEnd() = max(0, column.height - scroll.height + scroll.paddingTop + scroll.paddingBottom)

    private fun answerTop(): Int? =
        shownItems[answer]?.view?.takeIf { stepRow.visibility != VISIBLE }?.let { it.top - dp(Space.S16) }

    private fun showAppOptions(options: List<AppOption>) {
        if (offered == options) return
        offered = options
        appOptions.removeAllViews()
        appOptions.visibility = if (options.isEmpty()) GONE else VISIBLE
        for (app in options) {
            val duplicate = options.count { it.label == app.label } > 1
            val title = if (duplicate) app.label + " · " + app.packageName else app.label
            val option = android.widget.Button(context).apply {
                text = title
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(AssistantColors.INK)
                background = context.cardBackground(fill = AssistantColors.SURFACE)
                setPaddingRelative(dp(14), dp(6), dp(14), dp(6))
                val icon = runCatching { context.packageManager.getApplicationIcon(app.packageName) }.getOrNull()
                icon?.setBounds(0, 0, dp(32), dp(32))
                setCompoundDrawablesRelative(icon, null, null, null)
                compoundDrawablePadding = dp(12)
                setOnClickListener {
                    if (appOptions.visibility == VISIBLE) {
                        appOptions.visibility = GONE
                        onSend(app.label + " (" + app.packageName + ")")
                    }
                }
            }
            appOptions.addView(option, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
    }

    private fun topOf(item: ThreadItem, previous: ThreadItem?): Int = when {
        previous == null -> 0
        item is ReceiptItem -> Space.S4
        item is BubbleItem && item.fromUser -> Space.S24
        previous is WorkItem && (item is ActivityItem || item is BubbleItem && item.inner) -> Space.S4
        item is BubbleItem && item.inner -> 0
        item is BubbleItem -> if (previous is BubbleItem && !previous.fromUser && !previous.inner) Space.S12 else Space.S16
        item is WorkItem -> Space.S16
        previous is WorkItem -> Space.S4
        else -> 0
    }

    private fun paramsOf(item: ThreadItem, top: Int): LinearLayout.LayoutParams {
        val wide = item is WorkItem || item is ActivityItem || item is LiveItem || (item is BubbleItem && !item.fromUser)
        val params = LinearLayout.LayoutParams(if (wide) LayoutParams.MATCH_PARENT else LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        params.topMargin = top
        if (item is ActivityItem || item is BubbleItem && item.inner) params.marginStart = dp(Size.ICON_SMALL + Space.S8)
        params.gravity = if (item is ReceiptItem || (item is BubbleItem && item.fromUser)) Gravity.END else Gravity.START
        return params
    }

    private fun viewOf(item: ThreadItem): View = when (item) {
        is BubbleItem -> bubble(item)
        is WorkItem -> WorkRow(context, { now() }) { toggleWork(it) }.apply { show(item, liveDescription) }
        is ActivityItem ->
            if (item.activity.web != null) WebRow(context, expandedTools) { onOpenLink(it) }.apply { show(item.activity) }
            else ActivityRow(context, expandedTools).apply { show(item.activity) }
        is ReceiptItem -> AlamosText(context, TextRole.RECEIPT, AssistantColors.RECEIPT, tabular = true).apply { text = receiptOf(item) }
        is LiveItem -> ActivityRow(context, expandedTools).apply { think(item.label, liveDescription) }
    }

    private fun bubble(item: BubbleItem): View =
        if (item.inner) TurnLine(context).apply { show(item.text) }
        else if (!item.fromUser && rich(item.text)) VisualAnswer(context) { onOpenLink(it) }.apply { show(item.text) }
        else AlamosMessage(context, item.fromUser).apply { text = item.text }

    private fun update(row: Row, item: ThreadItem) {
        val view = row.view
        when (item) {
            is BubbleItem -> when {
                item.inner != (view is TurnLine) -> replace(row, item)
                view is TurnLine -> view.show(item.text)
                view is VisualAnswer -> view.show(item.text)
                view is AlamosMessage && !item.fromUser && rich(item.text) -> {
                    val index = column.indexOfChild(view)
                    val params = view.layoutParams.apply { width = LayoutParams.MATCH_PARENT }
                    column.removeViewAt(index)
                    row.view = VisualAnswer(context) { onOpenLink(it) }.also {
                        column.addView(it, index, params)
                        it.show(item.text)
                    }
                }
                view is AlamosMessage -> if (item.text.startsWith(view.text.toString())) view.grow(item.text) else view.text = item.text
            }
            is WorkItem -> (view as WorkRow).show(item, liveDescription)
            is ActivityItem -> if (view is WebRow) view.show(item.activity) else (view as ActivityRow).show(item.activity)
            is ReceiptItem -> {
                val label = view as AlamosText
                val arrives = label.text.isEmpty() && item.at != null
                label.text = receiptOf(item)
                if (arrives && isShown) label.enter(dropDp = Motion.RECEIPT_DROP)
            }
            is LiveItem -> (view as ActivityRow).think(item.label, liveDescription)
        }
    }

    private fun replace(row: Row, item: ThreadItem) {
        val index = column.indexOfChild(row.view)
        val params = paramsOf(item, (row.view.layoutParams as LinearLayout.LayoutParams).topMargin)
        column.removeViewAt(index)
        row.view = viewOf(item).also { column.addView(it, index, params) }
    }

    private fun receiptOf(item: ReceiptItem): String {
        val at = item.at ?: return ""
        return context.getString(R.string.task_read, DateFormat.getTimeFormat(context).format(Date(at)))
    }

    private fun dropOf(item: ThreadItem) = if (item is ReceiptItem) Motion.RECEIPT_DROP else Motion.ENTER_DROP

    private fun rich(text: String) = AnswerBlocks.hasStyle(text)

    private fun showTask(state: TaskState) {
        history.show(state.snapshots, state.status == TaskStatus.RUNNING, state.screens)
        val browsing = history.pastStep.takeIf { stepsOpen }
        val answer = replyOf(state)
        if (reply.text != answer.orEmpty()) reply.text = answer.orEmpty()
        val hasClosingMessage = state.thread.lastOrNull()?.let { !it.fromUser && it.text.isNotBlank() } == true
        reveal(reply, answer != null && (stepsOpen || state.steps.isEmpty() || !hasClosingMessage))
        val activeScreens = state.screens.count { it.active != null }
        val concurrent = state.status == TaskStatus.RUNNING && activeScreens > 1
        val text = when {
            !state.showTaskCard && !state.status.open -> ""
            browsing != null -> browsing.status
            !state.status.open && state.result !is RideResult ->
                if (state.steps.isEmpty()) "" else context.getString(R.string.task_steps)
            concurrent -> context.getString(R.string.task_working_screens, activeScreens)
            state.status == TaskStatus.RUNNING && state.steps.isNotEmpty() ->
                state.step.ifEmpty { context.getString(state.status.label) }
            else -> stepTextOf(state)
        }
        val hasStep = text.isNotEmpty() && !state.waitsForReply
        val hasSteps = hasStep && state.steps.isNotEmpty()
        if (hasStep) {
            val count = countOf(state)?.takeIf { browsing == null && state.screens.isEmpty() }?.let { context.getString(R.string.task_count, it.number, it.total) }
            stepRow.show((browsing?.outcome ?: state.status).mark, text, browsing?.status ?: context.getString(state.status.label), count, wraps = !state.status.open)
        }
        stepRow.showOpened(if (hasSteps) stepsOpen else null)
        reveal(stepRow, hasStep)

        reveal(history, (stepsOpen || state.status == TaskStatus.RUNNING) &&
            (state.snapshots.any { it.image != null } || state.screens.isNotEmpty()))

        if (hasSteps && stepsOpen) steps.show(state)
        reveal(steps, hasSteps && stepsOpen)

        val ride = state.result as? RideResult
        if (ride != null) card.show(ride, state.actions)
        reveal(card, ride != null)
    }

    private fun reveal(part: View, shows: Boolean) {
        if ((part.visibility == VISIBLE) == shows) return
        part.animate().cancel()
        part.visibility = if (shows) VISIBLE else GONE
        part.alpha = 1f
        part.translationY = 0f
        if (shows && isLaidOut) part.enter()
    }

    private fun lift(insets: WindowInsets): Int {
        val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
        val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        drawer.insets(safe.top, max(keyboard, barsBottom), safe.left, safe.right)
        val lifted = max(keyboard - barsBottom, 0)
        composer.translationY = -lifted.toFloat()
        ground.translationY = composer.translationY
        if (keysOpen != lifted > 0) {
            keysOpen = lifted > 0
            if (keysOpen) awaitingKeyboard = false
            showEmpty()
        }
        return lifted
    }

    private fun settle(insets: WindowInsets) {
        val lifted = lift(insets)
        val margin = dp(20)
        val input = if (composer.visibility == VISIBLE) lifted + dp(Space.S8) + dp(Size.COMPOSER) + sheetLabelHeight else 0
        pages.setPadding(
            pages.paddingLeft, pages.paddingTop, pages.paddingRight, dp(Space.BETWEEN_GROUPS) + lifted,
        )
        val under = barsBottom + input + dp(Space.BETWEEN_GROUPS)
        val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        column.setPadding(bars.left + margin, dp(Space.BETWEEN_GROUPS) - dp(Space.S8), bars.right + margin, under)
        empty.setPadding(bars.left + margin, 0, bars.right + margin, barsBottom + dp(Space.S8) + dp(Size.COMPOSER) + sheetLabelHeight)
    }

    private val TaskStatus.mark: StepState
        get() = when (this) {
            TaskStatus.RUNNING -> StepState.RUNNING
            TaskStatus.DONE -> StepState.DONE
            TaskStatus.INCOMPLETE -> StepState.INCOMPLETE
            TaskStatus.PROPOSED -> StepState.PLANNED
            TaskStatus.STOPPED, TaskStatus.INTERRUPTED -> StepState.STOPPED
        }

    private fun dp(value: Int) = context.dp(value)

    private companion object {
        const val COMPOSE_KEY = "compose"
    }

    private fun dp(value: Float) = context.dp(value)
}
