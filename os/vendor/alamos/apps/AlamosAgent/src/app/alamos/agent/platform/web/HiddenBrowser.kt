package app.alamos.agent.platform.web

import android.content.Context
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import app.alamos.agent.domain.agent.HostLookup
import app.alamos.agent.domain.agent.PageBrowser
import app.alamos.agent.domain.agent.PageLink
import app.alamos.agent.domain.agent.PageRead
import app.alamos.agent.domain.agent.PageText
import app.alamos.agent.domain.agent.WebAddress
import app.alamos.agent.domain.json.JsonError
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.planner.read.Planning
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.UnknownHostException

internal class HiddenBrowser(caller: Context) : PageBrowser {
    private class Load(val done: (PageRead) -> Unit)

    private val context = caller.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var view: WebView? = null
    private var load: Load? = null
    private var links: List<PageLink> = emptyList()

    override fun open(url: String, done: (PageRead) -> Unit): Planning = start(done) { url }

    override fun follow(link: Int, done: (PageRead) -> Unit): Planning = start(done) {
        if (view == null) throw Refused(PageText.NO_PAGE)
        links.getOrNull(link - 1)?.url ?: throw Refused(PageText.NO_LINK)
    }

    override fun release() {
        main.post {
            load = null
            main.removeCallbacksAndMessages(DEADLINE)
            links = emptyList()
            drop()
        }
    }

    private class Refused(val reason: String) : RuntimeException()

    private fun start(done: (PageRead) -> Unit, target: () -> String): Planning {
        val next = Load(done)
        main.post {
            if (load != null) return@post done(PageRead.Failed(PageText.BUSY))
            val url = try {
                target()
            } catch (refused: Refused) {
                return@post done(PageRead.Failed(refused.reason))
            }
            load = next
            main.postDelayed({ end(next, PageRead.Failed(PageText.TIMED_OUT)) }, DEADLINE, LOAD_MS)
            try {
                browser().loadUrl(url)
            } catch (_: RuntimeException) {
                end(next, PageRead.Failed(PageText.UNREADABLE))
            }
        }
        return Planning { main.post { end(next, PageRead.Failed(PageText.STOPPED)) } }
    }

    private fun end(ended: Load, read: PageRead) {
        if (load !== ended) return
        load = null
        main.removeCallbacksAndMessages(DEADLINE)
        if (read is PageRead.Page) links = read.links else view?.stopLoading()
        ended.done(read)
    }

    private fun drop() {
        view?.let {
            it.stopLoading()
            it.destroy()
        }
        view = null
    }

    private fun browser(): WebView = view ?: WebView(context).also { made ->
        made.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkImage = true
            mediaPlaybackRequiresUserGesture = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(made, false)
        made.webViewClient = Client()
        made.layout(0, 0, WIDTH_PX, HEIGHT_PX)
        view = made
    }

    private fun read(started: Load, page: WebView) {
        page.evaluateJavascript(READ_SCRIPT) { answer ->
            if (load !== started) return@evaluateJavascript
            end(started, parse(answer))
        }
    }

    private fun parse(answer: String?): PageRead {
        val root = try {
            (JsonText.read(answer.orEmpty()) as? String)?.let(JsonText::read) as? Map<*, *>
        } catch (_: JsonError) {
            null
        } ?: return PageRead.Failed(PageText.UNREADABLE)
        val url = (root[FIELD_URL] as? String)?.takeIf(WebAddress::opens) ?: return PageRead.Failed(PageText.BLOCKED)
        val found = (root[FIELD_LINKS] as? List<*>).orEmpty().mapNotNull { entry ->
            val link = entry as? Map<*, *> ?: return@mapNotNull null
            val target = (link[FIELD_URL] as? String)?.takeIf(WebAddress::opens) ?: return@mapNotNull null
            PageLink((link[FIELD_TEXT] as? String).orEmpty(), target)
        }
        return PageRead.Page((root[FIELD_TITLE] as? String).orEmpty(), url, (root[FIELD_TEXT] as? String).orEmpty(), found.take(PageText.MAX_LINKS))
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(page: WebView, request: WebResourceRequest): Boolean {
            if (WebAddress.opens(request.url.toString())) return false
            if (request.isForMainFrame) load?.let { end(it, PageRead.Failed(PageText.BLOCKED)) }
            return true
        }

        override fun onPageFinished(page: WebView, url: String?) {
            val started = load ?: return
            if (url == null || !WebAddress.opens(url)) return end(started, PageRead.Failed(PageText.BLOCKED))
            read(started, page)
        }

        override fun onReceivedError(page: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) load?.let { end(it, PageRead.Failed(PageText.LOAD_FAILED + error.description)) }
        }

        override fun shouldInterceptRequest(page: WebView, request: WebResourceRequest): WebResourceResponse? =
            if (WebAddress.reaches(request.url.toString(), LOOKUP)) null
            else WebResourceResponse(BLOCKED_TYPE, BLOCKED_ENCODING, BLOCKED_STATUS, BLOCKED_REASON, emptyMap(), ByteArrayInputStream(ByteArray(0)))

        override fun onReceivedHttpError(page: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (!request.isForMainFrame) return
            val read = if (response.reasonPhrase == BLOCKED_REASON) PageRead.Failed(PageText.BLOCKED) else PageRead.Failed(PageText.HTTP_STATUS + response.statusCode)
            load?.let { end(it, read) }
        }

        override fun onReceivedSslError(page: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            load?.let { end(it, PageRead.Failed(PageText.LOAD_FAILED + SSL)) }
        }

        override fun onRenderProcessGone(page: WebView, detail: RenderProcessGoneDetail): Boolean {
            val started = load
            links = emptyList()
            view = null
            page.destroy()
            started?.let { end(it, PageRead.Failed(PageText.UNREADABLE)) }
            return true
        }
    }

    private companion object {
        val DEADLINE = Any()
        val LOOKUP = HostLookup { host ->
            try {
                InetAddress.getAllByName(host).map(InetAddress::getAddress)
            } catch (_: UnknownHostException) {
                null
            } catch (_: SecurityException) {
                null
            }
        }
        const val BLOCKED_TYPE = "text/plain"
        const val BLOCKED_ENCODING = "utf-8"
        const val BLOCKED_STATUS = 403
        const val BLOCKED_REASON = "Blocked by AlamOS"
        const val LOAD_MS = 25_000L
        const val WIDTH_PX = 1080
        const val HEIGHT_PX = 2400
        const val SSL = "certificate error"
        const val FIELD_TITLE = "title"
        const val FIELD_URL = "url"
        const val FIELD_TEXT = "text"
        const val FIELD_LINKS = "links"
        const val READ_SCRIPT =
            "(function(){var l=[],s={},a=document.querySelectorAll('a[href]');" +
                "for(var i=0;i<a.length&&l.length<40;i++){var h=a[i].href," +
                "t=(a[i].innerText||a[i].getAttribute('aria-label')||'').replace(/\\s+/g,' ').trim();" +
                "if(!/^https:/.test(h)||!t||s[h])continue;s[h]=1;l.push({text:t.slice(0,80),url:h});}" +
                "return JSON.stringify({title:document.title||'',url:location.href," +
                "text:(document.body?document.body.innerText:'').slice(0,20000),links:l});})()"
    }
}
