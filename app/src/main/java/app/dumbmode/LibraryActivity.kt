package app.dumbmode

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.widget.LinearLayout
import android.widget.Toast
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Your reading list: the article you're on, what's saved to read, and what you've read. */
class LibraryActivity : Activity() {

    private lateinit var prefs: Prefs
    private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
    }

    override fun onResume() {
        super.onResume()
        render()
        Net.bg({ Articles.backfillRead(prefs) }) { r -> if (r.getOrDefault(false)) render() }
    }

    private fun render() {
        val page = column()
        page.add(text("Reading list", 26f, bold = true))

        val current = Articles.current(prefs)
        if (current != null) {
            page.addDivider()
            page.add(heading("Reading now"), top = 18)
            page.add(text(current.title, 17f, bold = true), top = 8)
            page.add(text(current.source, 13f, Palette.DIM), top = 2)
            page.add(pill("Continue reading", Palette.ACCENT) { openReader(current, false) }, top = 12)
        }

        val queue = Articles.eligibleQueue(prefs).filter { it.id != current?.id }
        page.addDivider()
        page.add(heading("To read (${queue.size})"), top = 18)
        if (queue.isEmpty()) {
            page.add(text("Nothing saved. Tap Read later on an article, or share one from the Google app.", 15f, Palette.DIM), top = 8)
        }
        for (a in queue) toReadItem(page, a, current)

        val read = Articles.readList(prefs)
        page.addDivider()
        page.add(heading("Read (${read.size})"), top = 18)
        if (read.isEmpty()) {
            page.add(text("Articles appear here once you pass their questions.", 15f, Palette.DIM), top = 8)
        }
        for (item in read) readItem(page, item)

        page.addDivider(28)
        page.add(pill("Back") { finish() }, top = 20)
        setScreen(page)
    }

    private fun toReadItem(page: LinearLayout, a: Article, current: Article?) {
        page.add(text(a.title, 17f, bold = true), top = 18)
        page.add(text(a.source, 13f, Palette.DIM), top = 2)
        val links = page.add(row())
        links.add(link("Read now", color = Palette.ACCENT) {
            if (current != null) {
                Toast.makeText(this, "Finish or put back the article you're reading first", Toast.LENGTH_LONG).show()
            } else {
                Articles.select(prefs, a)
                openReader(a, false)
            }
        }, width = WRAP)
        links.add(link("Remove") {
            Articles.removeFromQueue(prefs, a.id)
            render()
        }, top = 20, width = WRAP)
    }

    private fun readItem(page: LinearLayout, item: Articles.ReadItem) {
        val a = item.article
        val date = if (item.readAt <= 0) "earlier"
        else dateFormat.format(Instant.ofEpochMilli(item.readAt).atZone(ZoneId.systemDefault()))
        page.add(text(a.title, 17f, bold = true), top = 18)
        page.add(text("${a.source} · read $date", 13f, Palette.DIM), top = 2)

        if (a.abstract.isNotBlank()) {
            val abstract = page.add(text(a.abstract, 15f, Palette.DIM).apply {
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            }, top = 8)
            val links = page.add(row())
            if (a.abstract.length > 180) {
                var open = false
                lateinit var toggle: android.widget.TextView
                toggle = links.add(link("See more…", color = Palette.FG) {
                    open = !open
                    abstract.maxLines = if (open) Int.MAX_VALUE else 3
                    abstract.ellipsize = if (open) null else TextUtils.TruncateAt.END
                    toggle.text = if (open) "See less" else "See more…"
                }, width = WRAP)
            }
            links.add(link("Open article") { openReader(a, true) }, top = 20, width = WRAP)
        } else {
            page.add(link("Open article") { openReader(a, true) })
        }
    }

    private fun openReader(a: Article, review: Boolean) {
        startActivity(
            Intent(this, ReaderActivity::class.java)
                .putExtra(ReaderActivity.EXTRA_ARTICLE, a.toJson().toString())
                .putExtra(ReaderActivity.EXTRA_REVIEW, review)
        )
    }
}
