package app.dumbmode

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast

/**
 * Opens one web page inside Dumb Mode, for PhD adverts and programme pages.
 * Links on the same site work; links to other sites stay closed, and blocked
 * sites stay blocked. Works in dumb mode, since no browser is involved.
 */
class PageActivity : Activity() {

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
    }

    private lateinit var web: WebView
    private var homeHost = ""

    private fun baseHost(host: String?): String = host.orEmpty().lowercase().removePrefix("www.")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        homeHost = baseHost(Uri.parse(url).host)

        val root = FrameLayout(this)
        root.setBackgroundColor(Palette.BG)
        root.fitsSystemWindows = true
        val page = column()

        val bar = row()
        bar.setPadding(dp(16), dp(8), dp(12), dp(8))
        bar.add(text(intent.getStringExtra(EXTRA_TITLE) ?: homeHost, 14f, Palette.DIM).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, width = 0, weight = 1f)
        bar.add(text("✕", 18f, Palette.DIM).apply {
            setPadding(dp(12), dp(10), dp(8), dp(10))
            isClickable = true
            setOnClickListener { finish() }
        }, width = WRAP)
        page.add(bar)

        web = WebView(this)
        web.setBackgroundColor(Color.WHITE)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = request.url
                val host = baseHost(target.host)
                val sameSite = host == homeHost || host.endsWith(".$homeHost") || homeHost.endsWith(".$host")
                if (sameSite && !Rules.siteBlocked(target.toString(), prefs.blockedSites)) return false
                Toast.makeText(this@PageActivity, "Links to other sites stay closed here", Toast.LENGTH_SHORT).show()
                return true
            }
        }
        page.add(web, height = 0, weight = 1f)
        root.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)

        if (url.isBlank() || Rules.siteBlocked(url, prefs.blockedSites)) {
            Toast.makeText(this, "This page can't be opened", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        web.loadUrl(url)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
