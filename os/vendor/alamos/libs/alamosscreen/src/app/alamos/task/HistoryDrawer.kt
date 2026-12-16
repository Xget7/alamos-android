package app.alamos.task

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosIconView
import app.alamos.ui.dp

internal class HistoryDrawer(context: Context) : FrameLayout(context) {
    var onNew: () -> Unit = {}
    var onOpen: (String) -> Unit = {}
    var onHome: () -> Unit = {}
    var onMore: () -> Unit = {}
    var onSettings: (View) -> Unit = {}
    private val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context)
    private val titles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val footer = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val create = LinearLayout(context)
    private val search = EditText(context)
    private var entries = emptyList<ChatEntry>()
    private var populated = false
    private var searching = false
    var locked = false
        set(value) {
            if (field == value) return
            field = value
            create.isEnabled = !value
            create.alpha = if (value) 0.5f else 1f
            if (populated) populate()
        }

    init {
        isFocusableInTouchMode = true
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xf01d1d1d.toInt(), 0xd00c0c0c.toInt(), 0xaa000000.toInt()))
        scroll.isVerticalScrollBarEnabled = false
        scroll.isVerticalFadingEdgeEnabled = true
        scroll.setFadingEdgeLength(dp(16))
        scroll.addView(list)
        addView(scroll, LayoutParams(-1, -1))
        val home = context.getString(R.string.drawer_home)
        val more = context.getString(R.string.task_tab_tasks)
        destination(AlamosIcon.HOME, home) { onHome() }
        destination(AlamosIcon.GRID, more) { onMore() }
        val heading = label(context.getString(R.string.drawer_chats), 17)
        heading.isAccessibilityHeading = true
        list.addView(heading, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(28) })
        list.addView(titles)
        search.visibility = GONE
        search.setSingleLine()
        search.setTextColor(Color.WHITE)
        search.setHintTextColor(0xffbcbcbc.toInt())
        search.hint = context.getString(R.string.task_search_chats)
        search.setPadding(dp(16), 0, dp(16), 0)
        search.background = pill(0xff252525.toInt())
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = populate()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        footer.addView(search, LinearLayout.LayoutParams(0, dp(48), 1f))
        create.background = pill(app.alamos.ui.tokens.AssistantColors.BRAND)
        create.gravity = Gravity.CENTER
        create.addView(icon(AlamosIcon.COMPOSE, 20))
        create.addView(label(context.getString(R.string.drawer_new), 16), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        action(create, context.getString(R.string.task_new_chat)) { onNew() }
        footer.addView(create, LinearLayout.LayoutParams(dp(104), dp(48)))
        footer.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        val group = LinearLayout(context)
        group.background = pill(0xff202020.toInt())
        for ((glyph, name) in listOf(AlamosIcon.SEARCH to R.string.task_search_chats, AlamosIcon.SETTINGS to R.string.drawer_settings)) {
            val button = FrameLayout(context)
            button.addView(icon(glyph, 22), LayoutParams(dp(24), dp(24), Gravity.CENTER))
            action(button, context.getString(name)) {
                if (glyph == AlamosIcon.SEARCH) searchMode(!searching) else onSettings(button)
            }
            group.addView(button, LinearLayout.LayoutParams(dp(52), dp(48)))
        }
        footer.addView(group)
        addView(footer, LayoutParams(-1, dp(48), Gravity.BOTTOM))
    }

    private fun dp(value: Int) = context.dp(value)
    private fun label(value: String, size: Int) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private fun icon(glyph: AlamosIcon, size: Int) = AlamosIconView(context, size).apply { show(glyph, Color.WHITE) }
    private fun pill(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(32).toFloat()
        setStroke(dp(1), 0x24ffffff)
    }
    private fun action(view: View, name: String, callback: () -> Unit) {
        view.contentDescription = name
        view.isFocusable = true
        view.setOnClickListener { callback() }
    }
    private fun destination(glyph: AlamosIcon, name: String, callback: () -> Unit) {
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(icon(glyph, 25), LinearLayout.LayoutParams(dp(27), dp(28)))
        row.addView(label(name, 23), LinearLayout.LayoutParams(-2, -1).apply { marginStart = dp(17) })
        action(row, name, callback)
        list.addView(row, LinearLayout.LayoutParams(-1, dp(56)))
    }
    fun update(entries: List<ChatEntry>) {
        if (populated && entries == this.entries) return
        populated = true
        this.entries = entries
        populate()
    }
    private fun populate() {
        titles.removeAllViews()
        val matches = entries.filter { it.title.contains(search.text.toString().trim(), ignoreCase = true) }
        for (entry in matches) {
            val title = label(entry.title, 17)
            action(title, entry.title) { onOpen(entry.id) }
            title.isEnabled = entry.current || !locked
            title.isSelected = entry.current
            titles.addView(title, LinearLayout.LayoutParams(-1, dp(48)))
        }
        if (matches.isEmpty()) titles.addView(label(context.getString(
            if (search.text.isNullOrBlank()) R.string.task_no_chats else R.string.task_no_matches), 17))
    }
    fun resetSearch() { if (searching) searchMode(false) }
    private fun searchMode(on: Boolean) {
        searching = on
        create.visibility = if (on) GONE else VISIBLE
        footer.getChildAt(2).visibility = if (on) GONE else VISIBLE
        search.visibility = if (on) VISIBLE else GONE
        if (on) {
            search.requestFocus()
            search.windowInsetsController?.show(WindowInsets.Type.ime())
        } else {
            search.setText("")
            search.clearFocus()
            windowInsetsController?.hide(WindowInsets.Type.ime())
        }
    }
    fun insets(top: Int, bottom: Int, left: Int, right: Int) {
        scroll.setPadding(left + dp(28), top + dp(32), right + dp(28), dp(8))
        val listParams = scroll.layoutParams as LayoutParams
        val spaceForFooter = bottom + dp(80)
        if (listParams.bottomMargin != spaceForFooter) {
            listParams.bottomMargin = spaceForFooter
            scroll.layoutParams = listParams
        }
        val params = footer.layoutParams as LayoutParams
        val lift = bottom + dp(24)
        if (params.bottomMargin == lift && params.leftMargin == left + dp(38) && params.rightMargin == right + dp(38)) return
        params.setMargins(left + dp(38), 0, right + dp(38), lift)
        footer.layoutParams = params
    }
}
