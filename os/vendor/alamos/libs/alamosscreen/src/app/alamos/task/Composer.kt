package app.alamos.task

import app.alamos.ui.tokens.AssistantColors
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosIconButton
import app.alamos.ui.GlassSurface
import app.alamos.ui.LiquidGlass
import app.alamos.ui.tokens.GlassRim
import app.alamos.ui.tokens.GlassStyle
import app.alamos.ui.Timeline
import app.alamos.ui.dp
import app.alamos.ui.motionEnabled
import app.alamos.ui.setRole
import app.alamos.ui.spring
import app.alamos.ui.tokens.Motion
import app.alamos.ui.sp
import app.alamos.ui.tokens.Palette
import app.alamos.ui.tokens.Radius
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole

private const val SWEEP_MS = 760f
private const val MAX_TURN_CHARS = 8_000

internal class Composer(context: Context) : GlassSurface(context) {
    var onSend: (String) -> Unit = {}
    var onMenu: () -> Unit = {}
    var onTalk: () -> Unit = {}
    var onFirstText: () -> Unit = {}
    private var quick = false
    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lightMatrix = Matrix()
    private val lightWidth = context.dp(92f)
    private val edgeWidth = context.dp(1.5f)
    private val light = LinearGradient(-lightWidth, 0f, lightWidth, 0f,
        intArrayOf(0x008397ff, 0xff99aeff.toInt(), 0xffeefaff.toInt(), 0xffa9e4f4.toInt(), 0x00a9e4f4),
        null, Shader.TileMode.CLAMP)
    private var lightPosition = -1f
    private val sweep = Timeline({ elapsed ->
        lightPosition = (elapsed / SWEEP_MS).coerceIn(0f, 1f)
        invalidate()
    }, {
        lightPosition = -1f
        invalidate()
    })
    private val startSweep = Runnable {
        if (isShown && motionEnabled()) sweep.run(0f, SWEEP_MS)
    }
    var onStop: () -> Unit = {}

    private var editorAnchor: Float? = null
    private val row = LinearLayout(context)
    private val input = EditText(context).apply { id = android.view.View.generateViewId() }
    val editorId: Int get() = input.id
    private val button = AlamosIconButton(context, Size.ROUND)
    private var stops = false
    private var canSend = true
    private var replies = false
    private val showStop: Boolean get() = stops && (!replies || input.text.isBlank())
    private var asks = false

    init {
        style = GlassStyle(
            blurDp = 5, saturation = 1.12f,
            tintTop = 0x33deeeff, tintBottom = 0x19f8f1ff,
            scrim = 0x66060810, solid = 0x550a0c18, on = AssistantColors.INK,
            rim = GlassRim(widthDp = 5, bendDp = 3, gain = 1.15f, lift = 0.08f, saturation = 1.1f),
        )
        foreground = LiquidGlass(context.dp(Size.COMPOSER / 2f), 0f)
        cornerDp = Radius.FULL

        input.setRole(TextRole.STATUS, style.on)
        input.background = null
        input.setPadding(0, 0, 0, 0)
        input.hint = context.getString(R.string.task_ask_anything)
        input.setHintTextColor(0xffdedee2.toInt())
        input.highlightColor = Palette.soft(AssistantColors.SECONDARY)
        input.textCursorDrawable = GradientDrawable().apply {
            setColor(AssistantColors.INK)
            setSize(context.dp(Size.STROKE), 0)
        }
        input.maxLines = 1
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        input.filters = arrayOf(InputFilter.LengthFilter(MAX_TURN_CHARS))
        input.imeOptions = EditorInfo.IME_ACTION_SEND
        input.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEND) send()
            action == EditorInfo.IME_ACTION_SEND
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(text: Editable) {
                render()
                if (quick && text.isNotBlank()) onFirstText()
            }
        })
        button.setOnClickListener { if (showStop) onStop() else if (input.text.isBlank()) { leaveText(); onTalk() } else send() }

        row.gravity = Gravity.CENTER_VERTICAL
        val menu = LiquidOrb(context).apply {
            contentDescription = context.getString(R.string.task_open_menu)
            setOnClickListener { onMenu() }
        }
        row.addView(menu, LinearLayout.LayoutParams(context.dp(Size.TOUCH_TARGET), context.dp(Size.TOUCH_TARGET)))
        input.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        input.setPaddingRelative(context.dp(Space.S8), 0, 0, 0)
        row.addView(input, LinearLayout.LayoutParams(0, context.sp(TextRole.BODY.line), 1f))
        row.addView(button)
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        render()
    }

    val hearing = HearRow(context, style.on)
    private var hears = false
    private var morphAt = 0f
    private val morph = Timeline(::place)

    init {
        addView(hearing, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        place(0f)
    }

    fun show(stops: Boolean, replies: Boolean = false, canSend: Boolean = !stops || replies) {
        if (this.stops == stops && this.replies == replies && this.canSend == canSend) return
        this.canSend = canSend
        this.stops = stops
        this.replies = replies
        render()
    }

    fun typing(allowed: Boolean) {
        if (!allowed) asks = false
        if (input.isEnabled == allowed) return
        if (!allowed) input.text.clear()
        input.isEnabled = allowed
        input.isFocusable = allowed
        input.isFocusableInTouchMode = allowed
    }

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        if (lightPosition < 0f) return
        val x = -lightWidth + (width + lightWidth * 2f) * lightPosition
        lightMatrix.setTranslate(x, 0f)
        light.setLocalMatrix(lightMatrix)
        lightPaint.shader = light
        lightPaint.style = Paint.Style.FILL
        lightPaint.alpha = 20
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), cornerPx, cornerPx, lightPaint)
        lightPaint.style = Paint.Style.STROKE
        lightPaint.strokeWidth = edgeWidth
        lightPaint.alpha = 195
        val inset = edgeWidth / 2f
        canvas.drawRoundRect(inset, inset, width - inset, height - inset, cornerPx, cornerPx, lightPaint)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val anchor = editorAnchor ?: return
        editorAnchor = null
        input.translationX = anchor - (input.left + input.paddingLeft)
        input.animate().translationX(0f).spring(Motion.fade)
    }

    fun quickSheet(value: Boolean) {
        removeCallbacks(startSweep)
        sweep.cancel()
        postOnAnimation(startSweep)
        quick = value
        val expanding = !value && isShown && motionEnabled()
        editorAnchor = if (expanding) input.x + input.paddingLeft else null
        input.translationX = 0f
        for (control in listOf(row.getChildAt(0), button)) {
            control.animate().cancel()
            control.visibility = if (value) GONE else VISIBLE
            control.alpha = if (expanding) 0f else 1f
            control.scaleX = if (expanding) 0.9f else 1f
            control.scaleY = control.scaleX
            if (expanding) control.animate().alpha(1f).scaleX(1f).scaleY(1f).spring(Motion.fade)
        }
        input.setPaddingRelative(if (value) context.dp(20) else context.dp(Space.S8), 0, 0, 0)
        notice(null)
    }

    fun ask() {
        asks = true
        keyboard()
    }

    var inConversation = false
        set(value) {
            if (field == value) return
            field = value
            notice(null)
        }

    private val restoreHint = Runnable { notice(null) }

    fun notice(text: String?, temporary: Boolean = false) {
        removeCallbacks(restoreHint)
        val hint = text ?: context.getString(if (quick) R.string.task_quick_prompt else if (inConversation) R.string.task_message_alamos else R.string.task_ask_anything)
        input.animate().cancel()
        input.alpha = 1f
        input.translationY = 0f
        input.hint = hint
        if (temporary) postDelayed(restoreHint, 2400L)
        if (text != null && motionEnabled() && isShown) {
            input.alpha = 0.3f
            input.translationY = context.dp(Space.S4).toFloat()
            input.animate().alpha(1f).translationY(0f).spring(Motion.fade).start()
        }
    }

    fun clearDraft() = input.text.clear()

    fun draft(text: String) {
        if (!input.isEnabled) return
        input.setText(text)
        input.setSelection(input.length())
        ask()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) keyboard()
    }

    private fun keyboard() {
        if (!asks || !hasWindowFocus() || !input.requestFocus()) return
        asks = false
        input.windowInsetsController?.show(WindowInsets.Type.ime())
    }

    private fun send() {
        val text = input.text.toString().trim()
        if (!canSend || text.isEmpty()) return
        input.text.clear()
        onSend(text)
    }

    private fun render() {
        val ready = input.text.isNotBlank()
        button.isEnabled = canSend || showStop
        when {
            showStop -> button.show(AlamosIcon.STOP, AssistantColors.quiet, context.getString(R.string.task_stop))
            ready -> button.show(AlamosIcon.SEND, AssistantColors.primary, context.getString(R.string.task_send))
            else -> button.show(AlamosIcon.MIC, app.alamos.ui.tokens.Tone(0, AssistantColors.INK), context.getString(R.string.task_talk))
        }
    }

    fun hear(on: Boolean) {
        if (hears == on) return
        hears = on
        if (on) {
            asks = false
            leaveText()
        }
        row.visibility = if (on) GONE else VISIBLE
        hearing.hear(on)
        val target = if (on) HearRowMotion.TOTAL_MS else 0f
        morph.cancel()
        if (!on || !isLaidOut || !isShown || !motionEnabled()) return place(target)
        morph.run(morphAt, target)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(restoreHint)
        removeCallbacks(startSweep)
        sweep.cancel()
        morph.end()
        super.onDetachedFromWindow()
    }

    private fun leaveText() {
        if (!input.hasFocus()) return
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
        input.clearFocus()
    }

    private fun place(atMs: Float) {
        morphAt = atMs
        hearing.place(atMs)
    }
}
