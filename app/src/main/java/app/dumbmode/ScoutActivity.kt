package app.dumbmode

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import java.time.LocalDate

/** PhD scouting: the weekly digest of funded PhD positions. Opens in both modes. */
class ScoutActivity : Activity() {

    private lateinit var prefs: Prefs
    private var status = ""
    private var showHidden = false

    /** Supervisor papers by advert id: null while loading, then the list (or an error line). */
    private val papers = HashMap<String, Result<List<Article>>?>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
    }

    override fun onResume() {
        super.onResume()
        render()
        val stale = System.currentTimeMillis() - prefs.scoutFetchedAt > 60 * 60 * 1000L
        if (prefs.githubToken.isNotBlank() && stale) refresh()
    }

    private fun refresh() {
        status = "Checking for this week's list…"
        render()
        Net.bg({ Scout.fetch(prefs) }) { r ->
            status = r.fold({ "" }, { it.message ?: "Couldn't load the list." })
            Scout.schedule(this)
            render()
        }
    }

    /** The page's scroll view, so a tap on a button doesn't jump back to the top. */
    private fun scroller(): ScrollView? {
        val content = findViewById<ViewGroup>(android.R.id.content) ?: return null
        val root = content.getChildAt(0) as? ViewGroup ?: return null
        return root.getChildAt(0) as? ScrollView
    }

    private fun render() {
        val keepY = scroller()?.scrollY ?: 0
        val today = LocalDate.now()
        val feed = Scout.cached(prefs)
        val page = column()
        page.add(text("PhD scouting", 26f, bold = true))
        page.add(
            text(
                if (feed == null) "Funded PhD positions that fit your work, checked every Thursday."
                else "Week of ${feed.week}. ${feed.summary}",
                15f, Palette.DIM,
            ),
            top = 6,
        )
        if (prefs.githubToken.isBlank()) {
            page.add(text("Needs a read-only GitHub token. Add it in Setup, which opens in smart mode.", 14f, Palette.WARN), top = 10)
        }
        if (status.isNotEmpty()) page.add(text(status, 14f, Palette.WARN), top = 10)

        if (feed != null) {
            val hidden = prefs.scoutHidden
            val shown = feed.items.filter { it.id !in hidden }
            section(page, "Top matches", shown.filter { it.section == "top" }, today)
            section(page, "Broader theory and modelling", shown.filter { it.section != "top" }, today)

            val hiddenItems = feed.items.filter { it.id in hidden }
            if (hiddenItems.isNotEmpty()) {
                page.add(
                    link(if (showHidden) "Hide the ones you're not interested in" else "Show hidden (${hiddenItems.size})") {
                        showHidden = !showHidden
                        render()
                    },
                    top = 18,
                )
                if (showHidden) section(page, "Not interested", hiddenItems, today)
            }

            page.addDivider()
            page.add(heading("Deadlines"), top = 18)
            val mine = ScoutRules.interestedDeadlines(feed.items, prefs.scoutInterested, today)
            if (mine.isEmpty()) {
                page.add(text("Mark adverts Interested and their deadlines will show here.", 14f, Palette.DIM), top = 8)
            }
            for (i in mine) {
                val days = ScoutRules.daysUntil(i.deadline, today)
                val close = days != null && days <= 14
                val whenTxt = ScoutRules.whenText(i.deadline, today)
                val date = if (whenTxt.isEmpty()) i.deadline.ifBlank { "No date" } else "${i.deadline} ($whenTxt)"
                page.add(text("$date · ${i.title}", 15f, if (close) Palette.WARN else Palette.FG), top = 8)
                if (i.url.isNotBlank()) page.add(link("Open advert") { open(i.url, i.title) })
            }
        }

        page.addDivider(28)
        if (prefs.githubToken.isNotBlank()) page.add(pill("Check now") { refresh() }, top = 20)
        page.add(pill("Back") { finish() }, top = 12)
        setScreen(page)
        if (keepY > 0) scroller()?.let { sv -> sv.post { sv.scrollTo(0, keepY) } }
    }

    private fun section(page: LinearLayout, title: String, items: List<ScoutItem>, today: LocalDate) {
        if (items.isEmpty()) return
        page.addDivider()
        page.add(heading(title), top = 18)
        val interested = prefs.scoutInterested
        items.sortedByDescending { it.id in interested }.forEachIndexed { n, i ->
            val star = if (i.id in interested) "★ " else ""
            page.add(text(star + i.title, 18f, bold = true), top = if (n == 0) 10 else 22)
            val who = listOf(i.pi, i.institution, i.country).filter { it.isNotBlank() }.joinToString(" · ")
            if (who.isNotBlank()) page.add(text(who, 14f, Palette.DIM), top = 4)

            val whenTxt = ScoutRules.whenText(i.deadline, today)
            val due = buildString {
                if (i.deadline.isNotBlank()) append("Deadline ${i.deadline}")
                if (whenTxt.isNotEmpty()) append(" ($whenTxt)")
                if (i.start.isNotBlank()) append(" · start ${i.start}")
            }
            if (due.isNotBlank()) {
                page.add(text(due, 15f, if (ScoutRules.dueSoon(i.deadline, today)) Palette.WARN else Palette.FG), top = 6)
            }
            if (i.funding.isNotBlank()) page.add(text(i.funding, 14f, Palette.DIM), top = 4)

            val (label, color) = when (i.eligibility) {
                "eligible" -> "Honours OK" to Palette.ACCENT
                "unclear" -> "Honours unclear" to Palette.WARN
                else -> "Check eligibility" to Palette.DIM
            }
            val note = if (i.eligibilityNote.isNotBlank()) "$label: ${i.eligibilityNote}" else label
            page.add(text(note, 14f, color), top = 4)
            if (i.fit.isNotBlank()) page.add(text(i.fit, 15f), top = 6)
            if (i.url.isNotBlank()) page.add(link("Open advert", color = Palette.ACCENT) { open(i.url, i.title) })
            supervisorPapers(page, i)
            page.add(choiceRow(i.id), top = 8)
        }
    }

    /**
     * "Supervisor's papers": the PI's latest open-access papers from Europe PMC.
     * They read and reward exactly like any other article.
     */
    private fun supervisorPapers(page: LinearLayout, i: ScoutItem) {
        val authors = Rules.piAuthors(i.pi)
        if (authors.isEmpty()) return
        val open = papers.containsKey(i.id)
        page.add(link(if (open) "Hide supervisor's papers" else "Supervisor's papers", color = Palette.ACCENT) {
            if (open) papers.remove(i.id) else loadPapers(i, authors)
            render()
        })
        if (!open) return
        val r = papers[i.id]
        when {
            r == null -> page.add(text("Finding papers by ${authors.joinToString(", ")}…", 14f, Palette.DIM), top = 4)
            r.isFailure -> page.add(text(Net.friendly(r.exceptionOrNull()!!), 14f, Palette.WARN), top = 4)
            r.getOrThrow().isEmpty() -> page.add(text("No open-access papers found for ${authors.joinToString(", ")}.", 14f, Palette.DIM), top = 4)
            else -> for (a in r.getOrThrow()) {
                val done = a.id in prefs.done
                page.add(text(a.title, 15f, if (done) Palette.DIM else Palette.FG), top = 10)
                page.add(text(a.source.replace(" · open full text", ""), 13f, Palette.DIM), top = 2)
                val r2 = row()
                if (done) {
                    r2.add(text("Already read", 14f, Palette.DIM), width = WRAP)
                } else {
                    r2.add(link("Read now", color = Palette.ACCENT) { readNow(a) }, width = WRAP)
                    val queued = Articles.queue(prefs).any { it.id == a.id }
                    r2.add(link(if (queued) "On read later" else "Read later") {
                        if (!queued) {
                            Articles.addToQueue(prefs, a)
                            render()
                        }
                    }, width = WRAP, top = 18)
                }
                page.add(r2)
            }
        }
    }

    private fun loadPapers(i: ScoutItem, authors: List<String>) {
        papers[i.id] = null
        Net.bg({ Articles.byAuthors(authors).map { it.copy(source = "${i.pi.take(40)} · ${it.source}") } }) { r ->
            if (papers.containsKey(i.id)) {
                papers[i.id] = r
                render()
            }
        }
    }

    /** Same path as choosing an article on the Articles screen: it becomes the selected article. */
    private fun readNow(a: Article) {
        Articles.putBack(prefs)
        Articles.removeFromQueue(prefs, a.id)
        Articles.select(prefs, a)
        startActivity(Intent(this, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_ARTICLE, a.toJson().toString()))
    }

    /** "Interested" and "Not interested". Tapping the chosen one again clears it. */
    private fun choiceRow(id: String): LinearLayout {
        val isIn = id in prefs.scoutInterested
        val isOut = id in prefs.scoutHidden
        val r = row()
        r.add(pill(if (isIn) "★ Interested" else "Interested", if (isIn) Palette.ACCENT else Palette.FG) {
            prefs.scoutHidden = prefs.scoutHidden - id
            prefs.scoutInterested = if (isIn) prefs.scoutInterested - id else prefs.scoutInterested + id
            render()
        }, width = WRAP)
        r.add(pill(if (isOut) "Not interested ✓" else "Not interested", if (isOut) Palette.WARN else Palette.DIM) {
            prefs.scoutInterested = prefs.scoutInterested - id
            prefs.scoutHidden = if (isOut) prefs.scoutHidden - id else prefs.scoutHidden + id
            render()
        }, width = WRAP, top = 10)
        return r
    }

    /** Adverts open inside Dumb Mode, so they work in dumb mode too. */
    private fun open(url: String, title: String = "") {
        startActivity(
            Intent(this, PageActivity::class.java)
                .putExtra(PageActivity.EXTRA_URL, url)
                .putExtra(PageActivity.EXTRA_TITLE, title)
        )
    }
}
