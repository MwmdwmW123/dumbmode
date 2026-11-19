package app.dumbmode

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.widget.LinearLayout

/** Offers three articles at a time: Select, Not interested, or Read later. */
class ArticlesActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var body: LinearLayout
    private var pool = mutableListOf<Article>()
    private var loading = false
    private var loaded = false
    private var note: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        body = column()
        setScreen(body)
    }

    override fun onResume() {
        super.onResume()
        if (Articles.current(prefs) != null) render()
        else if (!loaded && !loading) load() else render()
    }

    /** While an article is selected, only that one is offered. */
    private fun renderCurrent(a: Article) {
        body.removeAllViews()
        body.add(text("Your article", 26f, bold = true))
        body.add(
            text("It stays selected until you pass its questions or put it back.", 15f, Palette.DIM),
            top = 4,
        )
        body.addDivider(24)
        body.add(text(a.title, 18f, bold = true), top = 18)
        body.add(text(a.source, 13f, Palette.DIM), top = 4)
        val read = prefs.progress(a.id).coerceAtMost(Rules.ARTICLE_READ_MS)
        val line = if (read >= Rules.ARTICLE_READ_MS) "Reading time done. Questions are ready."
        else "Read ${Rules.clock(read)} of ${Rules.clock(Rules.ARTICLE_READ_MS)} so far."
        body.add(text(line, 15f, Palette.ACCENT), top = 10)
        body.add(pill("Continue reading", Palette.ACCENT) { openReader(a) }, top = 16)
        body.add(link("Put it back in read later") {
            Articles.putBack(prefs)
            loaded = false
            load()
        }, top = 4)
        body.addDivider(28)
        body.add(pill("Back") { finish() }, top = 20)
    }

    private fun load() {
        loading = true
        render()
        Net.bg({
            val queued = Articles.eligibleQueue(prefs)
            var problem: String? = null
            val papers = try {
                Articles.feed(prefs)
            } catch (e: Exception) {
                problem = Net.friendly(e)
                emptyList()
            }
            val quanta = if (!prefs.newsEnabled) emptyList() else try {
                Articles.news()
            } catch (e: Exception) {
                emptyList()
            }
            val nature = if (!prefs.natureNewsEnabled) emptyList() else try {
                Articles.natureNews()
            } catch (e: Exception) {
                emptyList()
            }
            val news = quanta + nature
            val skip = prefs.dismissed + prefs.done + queued.map { it.id }
            val p = papers.filter { it.id !in skip }.shuffled()
            val n = news.filter { it.id !in skip }.shuffled()
            // Two papers, then one news piece, and so on.
            val mixed = ArrayList<Article>()
            var pi = 0
            var ni = 0
            while (pi < p.size || ni < n.size) {
                repeat(2) { if (pi < p.size) mixed.add(p[pi++]) }
                if (ni < n.size) mixed.add(n[ni++])
            }
            Triple(queued, mixed, problem)
        }) { r ->
            loading = false
            loaded = true
            r.onSuccess { (queued, feed, problem) ->
                pool = (queued + feed).toMutableList()
                note = if (feed.isEmpty() && queued.isEmpty()) problem else null
            }.onFailure { note = Net.friendly(it) }
            render()
        }
    }

    private fun render() {
        Articles.current(prefs)?.let {
            renderCurrent(it)
            return
        }
        body.removeAllViews()
        pool.removeAll { it.id in prefs.done || it.id in prefs.dismissed }

        body.add(text("Read an article", 26f, bold = true))
        body.add(
            text("Read for ${Rules.ARTICLE_READ_MS / 60_000} minutes, then answer questions to earn ${Rules.REWARD_MINUTES} minutes.", 15f, Palette.DIM),
            top = 4,
        )

        if (loading) {
            body.add(text("Finding articles…", 17f), top = 28)
            return
        }

        val shown = pool.take(3)
        if (shown.isEmpty()) {
            body.add(
                text(note ?: "No more articles for now. Share one from the Google app, or add topics in Setup.", 16f, Palette.WARN),
                top = 28,
            )
            body.add(pill("Look again") { loaded = false; load() }, top = 20)
        }
        for (a in shown) card(a)

        body.addDivider(28)
        body.add(pill("Reading list") {
            startActivity(Intent(this, LibraryActivity::class.java))
        }, top = 20)
        body.add(pill("Back") { finish() }, top = 12)
    }

    private fun card(a: Article) {
        body.addDivider(24)
        body.add(text(a.title, 18f, bold = true), top = 18)
        body.add(text(a.source, 13f, Palette.DIM), top = 4)
        if (a.abstract.isNotEmpty()) {
            body.add(
                text(a.abstract, 14f, Palette.DIM).apply {
                    maxLines = 4
                    ellipsize = TextUtils.TruncateAt.END
                },
                top = 8,
            )
        }
        body.add(pill("Select", Palette.ACCENT) { open(a) }, top = 14)
        val row = body.add(row(), top = 4)
        row.add(link("Not interested") {
            Articles.dismiss(prefs, a.id)
            pool.remove(a)
            render()
        }, width = 0, weight = 1f)
        row.add(link("Read later") {
            Articles.addToQueue(prefs, a)
            pool.remove(a)
            render()
        }, width = 0, weight = 1f)
    }

    private fun open(a: Article) {
        Articles.select(prefs, a)
        openReader(a)
    }

    private fun openReader(a: Article) {
        startActivity(
            Intent(this, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_ARTICLE, a.toJson().toString())
        )
    }
}
