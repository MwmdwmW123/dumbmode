package app.dumbmode

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

/**
 * Shows the article as its normal web page, figures and all, inside Dumb Mode.
 * Links to other sites are switched off so this can't be used as a browser.
 * Reading time only counts while the screen is on and you have touched or
 * scrolled within the last minute. The plain text is fetched separately in the
 * background, for the questions.
 */
class ReaderActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var article: Article
    private lateinit var status: TextView
    private lateinit var questions: TextView
    private lateinit var web: WebView
    private lateinit var homeHost: String

    /** Reopening an article already read: no timer, no questions. */
    private var review = false
    private var activeMs = 0L
    private var lastTouch = 0L
    private var pageReady = false
    private var textReady = false
    private var textProblem: String? = null
    private var resumed = false
    private var ticks = 0

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            if (!review && pageReady && resumed && activeMs < Rules.ARTICLE_READ_MS && Rules.isActive(lastTouch, now)) {
                activeMs += 1000
            }
            if (++ticks % 5 == 0) prefs.setProgress(article.id, activeMs)
            updateStatus(now)
            handler.postDelayed(this, 1000)
        }
    }

    /** Papers open on PubMed Central, which shows the full text with figures. */
    private fun pageUrl(a: Article): String =
        if (a.pmcid.isNotEmpty()) "https://pmc.ncbi.nlm.nih.gov/articles/${a.pmcid}/" else a.url

    private fun baseHost(host: String?): String = host.orEmpty().lowercase().removePrefix("www.")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        article = Article.fromJson(JSONObject(intent.getStringExtra(EXTRA_ARTICLE) ?: "{}"))
        review = intent.getBooleanExtra(EXTRA_REVIEW, false)
        activeMs = prefs.progress(article.id)
        val url = pageUrl(article)
        homeHost = baseHost(Uri.parse(url).host)

        val root = FrameLayout(this)
        root.setBackgroundColor(Palette.BG)
        root.fitsSystemWindows = true
        val page = column()

        // A slim bar on top: reading time and the questions button.
        val bar = row()
        bar.setPadding(dp(16), dp(8), dp(12), dp(8))
        status = bar.add(text("", 14f, Palette.WARN), width = 0, weight = 1f)
        questions = bar.add(text("Questions", 15f, Palette.ACCENT, bold = true).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            isClickable = true
            setOnClickListener {
                if (alpha < 1f) return@setOnClickListener
                startActivity(Intent(this@ReaderActivity, QuizActivity::class.java).putExtra(EXTRA_ARTICLE, article.toJson().toString()))
            }
        }, width = WRAP)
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
                Toast.makeText(this@ReaderActivity, "Links to other sites are off while reading", Toast.LENGTH_SHORT).show()
                return true
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (!pageReady) {
                    pageReady = true
                    lastTouch = SystemClock.elapsedRealtime()
                    updateStatus(lastTouch)
                    // Back to where you left off.
                    val y = prefs.scroll(article.id)
                    if (y > 0) view.postDelayed({ view.scrollTo(0, y) }, 800)
                }
            }
        }
        page.add(web, height = 0, weight = 1f)

        root.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
        if (url.isBlank()) {
            // Photos and pasted text have no web page: show their saved text instead.
            val body = android.text.TextUtils.htmlEncode(Articles.cachedText(this, article.id) ?: "")
                .replace("\n\n", "</p><p>").replace("\n", "<br>")
            val html = "<html><head><meta name='viewport' content='width=device-width, initial-scale=1'>" +
                "<style>body{font:18px/1.6 serif;margin:20px;color:#111}</style></head>" +
                "<body><h2>${android.text.TextUtils.htmlEncode(article.title)}</h2><p>$body</p></body></html>"
            web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        } else {
            web.loadUrl(url)
        }

        if (review) {
            questions.visibility = android.view.View.GONE
            return
        }

        // The plain text, for the questions.
        Net.bg({ Articles.loadText(this, article) }) { r ->
            r.onSuccess { textReady = true }.onFailure { textProblem = Net.friendly(it) }
            updateStatus(SystemClock.elapsedRealtime())
        }
    }

    override fun onResume() {
        super.onResume()
        if (!review && article.id in prefs.done) {
            finish()
            return
        }
        resumed = true
        web.onResume()
        lastTouch = SystemClock.elapsedRealtime()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 1000)
        updateStatus(lastTouch)
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        web.onPause()
        handler.removeCallbacks(tick)
        prefs.setProgress(article.id, activeMs)
        if (pageReady) prefs.setScroll(article.id, web.scrollY)
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        lastTouch = SystemClock.elapsedRealtime()
        return super.dispatchTouchEvent(ev)
    }

    private fun updateStatus(now: Long) {
        if (review) {
            status.text = if (pageReady) "Already read" else "Loading…"
            status.setTextColor(Palette.DIM)
            return
        }
        val done = activeMs >= Rules.ARTICLE_READ_MS
        val canAsk = done && textReady
        questions.alpha = if (canAsk) 1f else 0.35f
        val goal = Rules.clock(Rules.ARTICLE_READ_MS)
        status.text = when {
            !pageReady -> "Loading…"
            !done && !Rules.isActive(lastTouch, now) -> "Paused at ${Rules.clock(activeMs)} of $goal"
            !done -> "Reading ${Rules.clock(activeMs)} of $goal"
            textProblem != null -> "No questions for this one: $textProblem"
            !textReady -> "Preparing questions…"
            else -> "Reading done"
        }
        status.setTextColor(if (canAsk) Palette.ACCENT else if (textProblem != null && done) Palette.BAD else Palette.WARN)
    }

    companion object {
        const val EXTRA_ARTICLE = "article"
        const val EXTRA_REVIEW = "review"
    }
}
