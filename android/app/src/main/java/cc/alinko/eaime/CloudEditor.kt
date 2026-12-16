package cc.alinko.eaime

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.*
import android.widget.*
import java.io.ByteArrayInputStream

/** Online management is isolated from the native, offline library. The editor
 * receives no JavaScript interface, local file access, bearer or refresh token. */
class CloudEditor : Activity() {
    private val cloud by lazy { Alinko.from(this) }
    private lateinit var content: FrameLayout
    private val colors by lazy { ShelfColors(this) }
    private var browser: WebView? = null
    private var attempt = 0
    private val accountChanged: () -> Unit = { if (!cloud.state.signedIn) finish() }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        privateContent(line(true).apply {
            setBackgroundColor(colors.surface)
            place(horizontal().apply {
                place(Symbol(context,Mark.BACK,colors.ink,22).apply { press("返回收藏") { finish() } },50,52)
                place(txt("整理收藏",18,colors.ink,true),0,52,1f)
                place(txt("完成",16,colors.primary,true).apply {
                    gravity = Gravity.CENTER
                    press { finish() }
                },68,52)
            },h=54)
            content = FrameLayout(context)
            place(content,h=0,weight=1f)
        },colors.surface)
        cloud.observe(accountChanged)
        if (!isFinishing) open()
    }

    private fun open() {
        val request = ++attempt
        destroyBrowser()
        content.removeAllViews()
        content.addView(ProgressBar(this),FrameLayout.LayoutParams(dp(34),dp(34),Gravity.CENTER))
        cloud.editorLaunch { secret ->
            if (isFinishing || isDestroyed || request != attempt) return@editorLaunch
            if (secret == null) failure()
            else runCatching { showEditor("launch=" + secret) }.onFailure { failure() }
        }
    }

    private fun failure() {
        ++attempt
        destroyBrowser()
        content.removeAllViews()
        content.addView(line(true).apply {
            gravity = Gravity.CENTER
            place(txt("暂时无法打开云端收藏",17,colors.ink,true),-2,44)
            place(txt("请检查网络，或返回查看已缓存的内容",14,colors.quiet),-2,32)
            place(control(Mark.SYNC,"重新连接",colors.cta,Color.WHITE) { open() },158,48,top=16)
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    internal fun showEditor(fragment: String) {
        require(fragment == "demo" || Regex("launch=[0-9a-f]{64}").matches(fragment))
        destroyBrowser()
        content.removeAllViews()
        val request = ++attempt
        val web = WebView(this)
        browser = web
        val progress = ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal)
        web.isSaveEnabled = false
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_NO_CACHE
            setSupportMultipleWindows(true)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false)
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, value: Int) {
                progress.progress = value
                progress.visibility = if (value == 100) View.GONE else View.VISIBLE
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest) =
                !allowed(req.url, true)
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? =
                if (allowed(req.url,req.isForMainFrame)) null
                else WebResourceResponse("text/plain","utf-8",403,"Blocked",emptyMap(),ByteArrayInputStream(byteArrayOf()))
            override fun onReceivedError(view: WebView, req: WebResourceRequest, error: WebResourceError) {
                if (req.isForMainFrame && request == attempt) content.post { if (request == attempt) failure() }
            }
            override fun onReceivedHttpError(view: WebView, req: WebResourceRequest, response: WebResourceResponse) {
                if (req.isForMainFrame && request == attempt) content.post { if (request == attempt) failure() }
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (request == attempt) failure()
                return true
            }
        }
        content.addView(web)
        content.addView(progress,FrameLayout.LayoutParams(-1,dp(3),Gravity.TOP))
        web.loadUrl("https://alinko.cc/favorites#" + fragment)
    }

    private fun allowed(uri: Uri, main: Boolean) =
        uri.scheme == "https" && uri.encodedAuthority == "alinko.cc" &&
            (!main || uri.encodedPath == "/favorites")

    private fun destroyBrowser() {
        browser?.let {
            content.removeView(it)
            it.stopLoading()
            it.destroy()
        }
        browser = null
    }

    override fun onDestroy() {
        ++attempt
        cloud.remove(accountChanged)
        destroyBrowser()
        super.onDestroy()
    }
}
