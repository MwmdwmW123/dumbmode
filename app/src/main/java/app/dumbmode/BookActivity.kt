package app.dumbmode

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.style.BackgroundColorSpan
import android.view.ActionMode
import android.view.GestureDetector
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/**
 * The Spanish book reader. Pages fit the screen like an e-reader. Tap a word to
 * translate it, or press and drag over a phrase and choose Translate. Swipe, or
 * tap the edges, to turn the page. Reading time counts like an article's, and
 * the questions are about what you read this session.
 */
class BookActivity : Activity() {

    companion object {
        const val EXTRA_BOOK = "book"
        private const val TRANSLATE_ID = 7001
    }

    private lateinit var prefs: Prefs
    private lateinit var book: Book
    private lateinit var pos: BookPos
    private lateinit var status: TextView
    private lateinit var questions: TextView
    private lateinit var pageView: TextView
    private lateinit var info: TextView
    private lateinit var panel: LinearLayout

    private var chapterText = ""
    private var starts: List<Int> = emptyList()
    private var pageIdx = 0
    private var pageText = ""
    private var loading = false

    private var activeMs = 0L
    private var lastTouch = 0L
    private var resumed = false
    private var ticks = 0
    private var lastMeaning = ""

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            if (resumed && !loading && activeMs < Rules.ARTICLE_READ_MS && Rules.isActive(lastTouch, now)) activeMs += 1000
            if (++ticks % 5 == 0) prefs.setProgress(Books.sessionId(book, pos), activeMs)
            updateStatus(now)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val b = Books.load(this, intent.getStringExtra(EXTRA_BOOK).orEmpty())
        if (b == null) {
            Toast.makeText(this, "That book is no longer on the phone", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        book = b
        prefs.currentBook = book.id
        pos = Books.pos(this, book.id)
        activeMs = prefs.progress(Books.sessionId(book, pos))

        val root = FrameLayout(this)
        root.setBackgroundColor(Palette.BG)
        root.fitsSystemWindows = true
        val page = column()

        val bar = row()
        bar.setPadding(dp(16), dp(6), dp(10), dp(6))
        status = bar.add(text("", 14f, Palette.WARN).apply { maxLines = 1 }, width = 0, weight = 1f)
        questions = bar.add(button("Questions", Palette.ACCENT) { askQuestions() }, width = WRAP)
        bar.add(button("✕", Palette.DIM) { finish() }, width = WRAP)
        page.add(bar)

        pageView = TextView(this).apply {
            textSize = prefs.bookFontSp.toFloat()
            setTextColor(Palette.FG)
            typeface = Typeface.SERIF
            setLineSpacing(0f, 1.3f)
            setPadding(dp(22), dp(8), dp(22), dp(8))
            setTextIsSelectable(true)
            customSelectionActionModeCallback = selectionCallback
        }
        page.add(pageView, height = 0, weight = 1f)

        val foot = row()
        foot.setPadding(dp(8), dp(2), dp(8), dp(6))
        foot.gravity = Gravity.CENTER_VERTICAL
        foot.add(button("‹", Palette.FG) { prev() }, width = WRAP)
        foot.add(button("A−", Palette.DIM) { setFont(-2) }, width = WRAP)
        info = foot.add(text("", 13f, Palette.DIM).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, width = 0, weight = 1f)
        foot.add(button("A+", Palette.DIM) { setFont(2) }, width = WRAP)
        foot.add(button("›", Palette.FG) { next() }, width = WRAP)
        page.add(foot)

        root.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))

        panel = column().apply {
            setBackgroundColor(0xFF161616.toInt())
            setPadding(dp(20), dp(14), dp(20), dp(16))
            visibility = View.GONE
            isClickable = true
        }
        root.addView(panel, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        setContentView(root)

        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (pageView.hasSelection()) return false
                val off = pageView.getOffsetForPosition(e.x, e.y)
                val word = BookRules.wordAt(pageText, off)
                when {
                    word != null && e.x > pageView.width * 0.12f && e.x < pageView.width * 0.88f -> translate(word)
                    e.x < pageView.width * 0.25f -> prev()
                    e.x > pageView.width * 0.75f -> next()
                    word != null -> translate(word)
                    else -> hidePanel()
                }
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = e2.x - (e1?.x ?: e2.x)
                val dy = e2.y - (e1?.y ?: e2.y)
                if (abs(dx) < dp(60) || abs(dx) < abs(dy) * 1.5f || pageView.hasSelection()) return false
                if (dx < 0) next() else prev()
                return true
            }
        })
        pageView.setOnTouchListener { _, ev ->
            gestures.onTouchEvent(ev)
            false
        }
        pageView.addOnLayoutChangeListener { _, l, t, r, b2, ol, ot, or2, ob ->
            if ((r - l != or2 - ol || b2 - t != ob - ot) && chapterText.isNotEmpty()) repaginate(pos.off)
        }

        openChapter(pos.ch, pos.off)
    }

    private fun button(s: String, color: Int, onClick: () -> Unit) = text(s, 16f, color, bold = true).apply {
        setPadding(dp(12), dp(10), dp(12), dp(10))
        isClickable = true
        setOnClickListener { onClick() }
    }

    // ---- Pages ------------------------------------------------------------

    /** Opens chapter [ch] at the page holding [off] (Int.MAX_VALUE for its last page). */
    private fun openChapter(ch: Int, off: Int) {
        val cached = Books.cachedChapter(this, book, ch)
        if (cached != null) {
            showChapter(ch, cached, off)
            return
        }
        loading = true
        pageView.text = if (book.kind == "pdf") "Reading this page…" else ""
        info.text = book.chapters.getOrElse(ch) { "" }
        Net.bg({ Books.chapter(this, book, ch) }) { r ->
            loading = false
            r.onSuccess { showChapter(ch, it, off) }
                .onFailure { pageView.text = "Couldn't read this page: ${it.message ?: "unknown problem"}" }
        }
    }

    private fun showChapter(ch: Int, text: String, off: Int) {
        chapterText = text
        pos = pos.copy(ch = ch)
        if (pageView.width == 0) pageView.post { repaginate(off) } else repaginate(off)
    }

    private fun repaginate(off: Int) {
        val w = pageView.width - pageView.paddingLeft - pageView.paddingRight
        val h = pageView.height - pageView.paddingTop - pageView.paddingBottom
        if (w <= 0 || h <= 0) return
        val list = ArrayList<Int>()
        var s = skipSpace(0)
        while (s < chapterText.length) {
            list += s
            s = skipSpace(fit(s, w, h))
        }
        if (list.isEmpty()) list += 0
        starts = list
        showPage(starts.indexOfLast { it <= off }.coerceAtLeast(0))
    }

    private fun skipSpace(from: Int): Int {
        var i = from
        while (i < chapterText.length && chapterText[i].isWhitespace()) i++
        return i
    }

    /** Where a page starting at [s] ends, so it fills the screen without scrolling. */
    private fun fit(s: Int, w: Int, h: Int): Int {
        val sub = chapterText.substring(s, minOf(chapterText.length, s + 6000))
        val layout = StaticLayout.Builder.obtain(sub, 0, sub.length, pageView.paint, w)
            .setLineSpacing(pageView.lineSpacingExtra, pageView.lineSpacingMultiplier)
            .setIncludePad(pageView.includeFontPadding)
            .build()
        var line = 0
        while (line + 1 < layout.lineCount && layout.getLineBottom(line + 1) <= h) line++
        return s + maxOf(1, layout.getLineEnd(line))
    }

    private fun showPage(i: Int) {
        pageIdx = i.coerceIn(0, starts.size - 1)
        val start = starts[pageIdx]
        val end = pageEnd()
        pageText = chapterText.substring(start, end).trimEnd()
        pageView.text = pageText
        pos = pos.copy(off = start)
        Books.savePos(this, book.id, pos)
        val name = book.chapters.getOrElse(pos.ch) { "" }
        info.text = "$name · ${pageIdx + 1}/${starts.size}"
        hidePanel()
    }

    private fun pageEnd() = starts.getOrNull(pageIdx + 1) ?: chapterText.length

    private fun next() {
        if (loading) return
        when {
            pageIdx < starts.size - 1 -> showPage(pageIdx + 1)
            pos.ch < book.chapters.size - 1 -> openChapter(pos.ch + 1, 0)
            else -> Toast.makeText(this, "The end of the book", Toast.LENGTH_SHORT).show()
        }
    }

    private fun prev() {
        if (loading) return
        when {
            pageIdx > 0 -> showPage(pageIdx - 1)
            pos.ch > 0 -> openChapter(pos.ch - 1, Int.MAX_VALUE)
        }
    }

    private fun setFont(delta: Int) {
        val size = (prefs.bookFontSp + delta).coerceIn(14, 34)
        prefs.bookFontSp = size
        pageView.textSize = size.toFloat()
        pageView.post { if (chapterText.isNotEmpty()) repaginate(pos.off) }
    }

    // ---- Translating ------------------------------------------------------

    private val selectionCallback = object : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            menu.add(0, TRANSLATE_ID, 0, "Translate")
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            if (item.itemId != TRANSLATE_ID) return false
            val s = minOf(pageView.selectionStart, pageView.selectionEnd)
            val e = maxOf(pageView.selectionStart, pageView.selectionEnd)
            mode.finish()
            if (e > s) translate(s until e)
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {}
    }

    private fun translate(range: IntRange) {
        if (range.first < 0 || range.last >= pageText.length) return
        val selected = pageText.substring(range.first, range.last + 1).replace(Regex("""\s+"""), " ").trim()
        if (selected.isEmpty()) return
        val sentence = BookRules.sentenceAround(pageText, range)
        val marked = SpannableString(pageText)
        marked.setSpan(BackgroundColorSpan(0x553FA07A), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        pageView.text = marked

        lastMeaning = ""
        panel.removeAllViews()
        panel.visibility = View.VISIBLE
        panel.add(text(selected, 19f, bold = true))
        val quick = panel.add(text("Translating…", 17f, Palette.ACCENT), top = 6)
        val more = panel.add(text("", 15f, Palette.FG), top = 6)
        more.visibility = View.GONE
        val actions = panel.add(row(), top = 10)
        actions.add(link("In context", color = Palette.ACCENT) { explain(selected, sentence, more) }, width = WRAP)
        actions.add(link("Save word") {
            Books.saveWord(this, SavedWord(selected, lastMeaning, sentence, book.title, System.currentTimeMillis()))
            Toast.makeText(this, "Saved \"$selected\"", Toast.LENGTH_SHORT).show()
        }, width = WRAP, top = 22)
        actions.add(link("Close") { hidePanel() }, width = WRAP, top = 22)

        Net.bg({ Translate.quick(selected) }) { r ->
            r.onSuccess {
                lastMeaning = it
                quick.text = it
            }.onFailure {
                quick.setTextColor(Palette.WARN)
                quick.text = "Couldn't translate on the phone (${it.message ?: "no connection?"}). The first use downloads the Spanish pack, which needs internet."
            }
        }
    }

    private fun explain(selected: String, sentence: String, out: TextView) {
        out.visibility = View.VISIBLE
        if (prefs.geminiKey.isBlank()) {
            out.text = "Needs your Gemini key, added in Setup."
            return
        }
        out.text = "Asking Gemini…"
        Net.bg({ Gemini.json(prefs, Translate.contextPrompt(selected, sentence)) }) { r ->
            r.onSuccess { o ->
                val meaning = o.optString("meaning")
                if (meaning.isNotBlank()) lastMeaning = meaning
                out.text = listOf(
                    meaning,
                    o.optString("base").takeIf { it.isNotBlank() }?.let { "From: $it" },
                    o.optString("note").takeIf { it.isNotBlank() },
                    o.optString("sentence").takeIf { it.isNotBlank() }?.let { "Sentence: $it" },
                ).filterNotNull().filter { it.isNotBlank() }.joinToString("\n\n")
            }.onFailure { out.text = Net.friendly(it) }
        }
    }

    private fun hidePanel() {
        if (panel.visibility == View.VISIBLE) {
            panel.visibility = View.GONE
            pageView.text = pageText
        }
    }

    // ---- Reading time and questions ---------------------------------------

    private fun askQuestions() {
        if (activeMs < Rules.ARTICLE_READ_MS) {
            Toast.makeText(this, "Read for ${Rules.ARTICLE_READ_MS / 60_000} minutes first", Toast.LENGTH_SHORT).show()
            return
        }
        val passage = Books.passage(this, book, pos, pageEnd())
        if (passage.length < BookRules.MIN_PASSAGE_CHARS) {
            Toast.makeText(this, "Read a few more pages first", Toast.LENGTH_SHORT).show()
            return
        }
        val id = Books.sessionId(book, pos)
        Articles.saveText(this, id, passage)
        val name = book.chapters.getOrElse(pos.startCh) { "" }
        val a = Article(id, "${book.title}: $name".take(160), "Spanish reading", "")
        startActivity(Intent(this, QuizActivity::class.java).putExtra(ReaderActivity.EXTRA_ARTICLE, a.toJson().toString()))
    }

    override fun onResume() {
        super.onResume()
        if (!::book.isInitialized) return
        // Passed this session's questions: the next session starts here.
        if (Books.sessionId(book, pos) in prefs.done) {
            pos = pos.copy(startCh = pos.ch, startOff = pos.off)
            Books.savePos(this, book.id, pos)
            activeMs = prefs.progress(Books.sessionId(book, pos))
        }
        resumed = true
        lastTouch = SystemClock.elapsedRealtime()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 1000)
        updateStatus(lastTouch)
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        handler.removeCallbacks(tick)
        if (::book.isInitialized) {
            prefs.setProgress(Books.sessionId(book, pos), activeMs)
            Books.savePos(this, book.id, pos)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        lastTouch = SystemClock.elapsedRealtime()
        return super.dispatchTouchEvent(ev)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (panel.visibility == View.VISIBLE) hidePanel() else super.onBackPressed()
    }

    private fun updateStatus(now: Long) {
        val done = activeMs >= Rules.ARTICLE_READ_MS
        questions.alpha = if (done) 1f else 0.35f
        val goal = Rules.clock(Rules.ARTICLE_READ_MS)
        status.text = when {
            done -> "Reading done"
            !Rules.isActive(lastTouch, now) -> "Paused at ${Rules.clock(activeMs)} of $goal"
            else -> "Reading ${Rules.clock(activeMs)} of $goal"
        }
        status.setTextColor(if (done) Palette.ACCENT else Palette.WARN)
    }
}
