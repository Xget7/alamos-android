package app.alamos.task

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosIconButton
import app.alamos.ui.dp
import app.alamos.ui.motionEnabled
import app.alamos.ui.spring
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.Tone

class FloatingSearch(
    context: Context,
    backdrop: Bitmap?,
    open: () -> Unit,
    talk: () -> Unit,
    command: () -> Unit,
    level: () -> Float,
    finishVoice: () -> Unit,
    private val send: (String) -> Unit,
) : LinearLayout(context) {
    private val hints = listOf(R.string.task_ask_anything, R.string.task_hint_play, R.string.task_hint_timer)
        .map(context::getString)
    private val pill = SearchLens(context, backdrop)
    private val search = SearchLens(context, backdrop)
    private val row = LinearLayout(context)
    private val orb = LiquidOrb(context, 21f)
    private val microphone = action(AlamosIcon.MIC, R.string.task_dictate, talk)
    private val waveform = ImageButton(context)
    private val primary = action(AlamosIcon.SEARCH, R.string.task_submit_search, ::submit)
    private val listening = LiquidOrb(context, 33f, level)
    private var voice = AlamosVoice.NONE
    private var mode = SearchMode.READY
    private val input = EditText(context).apply {
        background = null
        setPadding(0, 0, 0, 0)
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
        textSize = 16f
        setTextColor(Color.WHITE)
        setHintTextColor(0xf2ffffff.toInt())
        setShadowLayer(context.dp(2f), 0f, context.dp(0.5f), 0x99000000.toInt())
        hint = hints.first()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        filters = arrayOf(InputFilter.LengthFilter(8000))
        imeOptions = EditorInfo.IME_ACTION_SEND
        setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEND) submit()
            action == EditorInfo.IME_ACTION_SEND
        }
    }
    private var prompt = 0
    private var letters = 0
    private var erase = false
    private val typeHint = object : Runnable {
        override fun run() {
            if (!isShown || input.isFocused || input.text.isNotEmpty() || !motionEnabled()) return
            val text = hints[prompt]
            letters += if (erase) -1 else 1
            input.hint = text.take(letters)
            val delay = when {
                letters == text.length -> { erase = true; 2200L }
                letters == 0 -> { erase = false; prompt = (prompt + 1) % hints.size; 400L }
                erase -> 22L
                else -> 72L
            }
            postDelayed(this, delay)
        }
    }

    init {
        gravity = Gravity.CENTER
        clipChildren = false
        clipToPadding = false
        row.apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(context.dp(1), 0, context.dp(4), 0)
        }
        orb.apply {
            contentDescription = context.getString(R.string.task_open_alamos)
            setOnClickListener { open() }
        }
        val full = LayoutParams.MATCH_PARENT
        row.addView(orb, LayoutParams(context.dp(56), full))
        row.addView(input, LayoutParams(0, full, 1f).apply { marginStart = context.dp(8) })
        row.addView(microphone, LayoutParams(context.dp(40), full))
        waveform.apply {
            background = null
            setPadding(0, 0, 0, 0)
            setImageResource(R.drawable.search_waveform)
            contentDescription = context.getString(R.string.task_voice_chat)
            setOnClickListener { command() }
        }
        row.addView(waveform, LayoutParams(context.dp(40), full))
        pill.addView(row)
        listening.apply {
            visibility = GONE
            setOnClickListener { if (voice == AlamosVoice.HEARING) finishVoice() }
        }
        addView(listening, LayoutParams(context.dp(96), context.dp(96)).apply {
            gravity = Gravity.TOP
            bottomMargin = context.dp(Space.S64)
        })
        addView(pill, LayoutParams(0, context.dp(Size.COMPOSER), 1f))
        search.addView(primary)
        addView(search, LayoutParams(context.dp(Size.COMPOSER), context.dp(Size.COMPOSER)).apply { marginStart = context.dp(12) })
        input.setOnFocusChangeListener { _, _ -> updateHint() }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(text: Editable) = render()
        })
    }

    fun showVoice(next: AlamosVoice) {
        voice = next
        render()
    }

    fun draft(text: String) {
        input.setText(text)
        input.setSelection(input.length())
        input.requestFocus()
        input.windowInsetsController?.show(WindowInsets.Type.ime())
    }

    private fun render() {
        val next = searchMode(voice, input.text)
        if (next == mode) return
        mode = next
        val active = voice != AlamosVoice.NONE
        val ready = next == SearchMode.READY
        if (active) {
            removeCallbacks(typeHint)
            input.windowInsetsController?.hide(WindowInsets.Type.ime())
            input.clearFocus()
            if (listening.visibility != VISIBLE) listening.continueFrom(orb)
            listening.processing = next == SearchMode.PROCESSING
        } else if (listening.visibility == VISIBLE) {
            orb.continueFrom(listening)
        }
        orb.visibility = if (ready) VISIBLE else GONE
        input.setPaddingRelative(if (ready) 0 else context.dp(12), 0, 0, 0)
        microphone.visibility = orb.visibility
        waveform.visibility = microphone.visibility
        listening.visibility = if (active) VISIBLE else GONE
        listening.isClickable = next == SearchMode.LISTENING
        pill.visibility = if (active) GONE else VISIBLE
        search.visibility = pill.visibility
        if (!active) {
            val icon = if (ready) AlamosIcon.SEARCH else AlamosIcon.PAPER_PLANE
            val label = if (ready) R.string.task_submit_search else R.string.task_send
            primary.show(icon, Tone(Color.TRANSPARENT, Color.WHITE), context.getString(label), if (ready) Size.ICON else 26)
            if (motionEnabled()) {
                primary.scaleX = 0.65f
                primary.scaleY = 0.65f
                primary.animate().scaleX(1f).scaleY(1f).spring(Motion.fade)
            }
            updateHint()
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) {
            pill.invalidate()
            search.invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!motionEnabled()) return
        search.scaleX = 0.55f
        search.scaleY = 0.55f
        search.animate().scaleX(1f).scaleY(1f).spring(Motion.small)
        pill.alpha = 0f
        pill.scaleX = 0.72f
        pill.animate().alpha(1f).scaleX(1f).spring(Motion.medium)
    }

    private fun action(icon: AlamosIcon, label: Int, click: () -> Unit) =
        AlamosIconButton(context, Size.ROUND).apply {
            show(icon, Tone(Color.TRANSPARENT, Color.WHITE), context.getString(label))
            setOnClickListener { click() }
        }

    private fun submit() {
        if (voice != AlamosVoice.NONE) return
        val text = input.text.toString().trim()
        if (text.isNotEmpty()) send(text)
        else if (input.requestFocus()) input.windowInsetsController?.show(WindowInsets.Type.ime())
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) updateHint() else removeCallbacks(typeHint)
    }

    private fun updateHint() {
        removeCallbacks(typeHint)
        input.hint = hints.first()
        if (voice == AlamosVoice.NONE && !input.isFocused && motionEnabled() && input.text.isEmpty()) {
            prompt = 0
            letters = hints.first().length
            erase = true
            postDelayed(typeHint, 2200L)
        }
    }
}
