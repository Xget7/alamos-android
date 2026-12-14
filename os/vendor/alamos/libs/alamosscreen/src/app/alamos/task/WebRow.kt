package app.alamos.task

import android.content.Context
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import app.alamos.ui.AlamosText
import app.alamos.ui.ShineLabel
import app.alamos.ui.dp
import app.alamos.ui.enter
import app.alamos.ui.tokens.AssistantColors
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole

internal class WebRow(
    context: Context,
    private val expanded: MutableSet<String>,
    private val onOpen: (String) -> Unit,
) : LinearLayout(context) {
    private val header = ShineLabel(context, TextRole.ACTIVITY, AssistantColors.RECEIPT, AssistantColors.INK)
    private val details = LinearLayout(context).apply { orientation = VERTICAL }
    private var shown: ToolActivity? = null

    init {
        orientation = VERTICAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.minHeight = context.dp(Size.CHIP)
        header.maxLines = 1
        header.ellipsize = TextUtils.TruncateAt.END
        header.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        header.setOnClickListener {
            val id = shown?.id ?: return@setOnClickListener
            if (!expanded.add(id)) expanded.remove(id)
            place()
            if (details.visibility == VISIBLE) details.enter()
        }
        details.setPaddingRelative(0, 0, 0, context.dp(Space.S8))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(details)
    }

    fun show(activity: ToolActivity) {
        val web = activity.web ?: return
        if (activity == shown) return
        shown = activity
        details.removeAllViews()
        if (web.detail.isNotEmpty()) details.addView(detail(web))
        for (link in web.links) details.addView(source(link))
        header.shines = web.state == WebState.RUNNING
        place()
    }

    private fun place() {
        val activity = shown ?: return
        val web = activity.web ?: return
        val opens = details.childCount > 0
        val open = opens && activity.id in expanded
        header.text = context.webLabel(web)
        header.isClickable = opens
        details.visibility = if (open) VISIBLE else GONE
    }

    private fun detail(web: WebActivity) = AlamosText(context, TextRole.ACTIVITY, AssistantColors.SECONDARY).apply {
        text = if (web.kind == WebKind.SEARCH) context.getString(R.string.task_web_query, web.detail) else web.detail
        maxLines = DETAIL_LINES
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun source(link: WebLink) = AlamosText(context, TextRole.ACTIVITY, AssistantColors.INK).apply {
        val host = hostOf(link.url)
        text = when {
            link.title.isEmpty() -> host.ifEmpty { link.url }
            host.isEmpty() -> link.title
            else -> context.getString(R.string.task_web_link, link.title, host)
        }
        contentDescription = context.getString(R.string.task_web_open, text)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
        minHeight = context.dp(Size.TOUCH_TARGET)
        setOnClickListener { onOpen(link.url) }
    }

    private companion object {
        const val DETAIL_LINES = 2
    }
}

internal fun Context.webLabel(web: WebActivity): String = when (web.kind) {
    WebKind.SEARCH -> getString(
        when (web.state) {
            WebState.RUNNING -> R.string.task_web_searching
            WebState.DONE -> R.string.task_web_searched
            WebState.FAILED -> R.string.task_web_search_failed
            WebState.STOPPED -> R.string.task_web_search_stopped
        },
    )
    WebKind.PAGE -> when (web.state) {
        WebState.RUNNING -> getString(R.string.task_page_opening)
        WebState.DONE -> web.links.firstOrNull()?.let { hostOf(it.url) }?.takeIf(String::isNotEmpty)
            ?.let { getString(R.string.task_page_read, it) } ?: getString(R.string.task_page_read_plain)
        WebState.FAILED -> getString(R.string.task_page_failed)
        WebState.STOPPED -> getString(R.string.task_page_stopped)
    }
}

private fun hostOf(url: String) = Uri.parse(url).host.orEmpty().removePrefix(WWW)

private const val WWW = "www."
