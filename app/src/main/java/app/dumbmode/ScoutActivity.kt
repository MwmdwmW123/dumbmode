package app.dumbmode

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import java.time.LocalDate

/** PhD scouting: the weekly digest of funded PhD positions. Opens in both modes. */
class ScoutActivity : Activity() {

    private lateinit var prefs: Prefs
    private var status = ""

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

    private fun render() {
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
            section(page, "Top matches", feed.items.filter { it.section == "top" }, today)
            section(page, "Broader theory and modelling", feed.items.filter { it.section != "top" }, today)

            val upcoming = feed.deadlines.filter { (ScoutRules.daysUntil(it.date, today) ?: -1) >= 0 }
            if (upcoming.isNotEmpty()) {
                page.addDivider()
                page.add(heading("Deadlines"), top = 18)
                for (d in upcoming) {
                    val soon = ScoutRules.dueSoon(d.date, today)
                    page.add(
                        text("${d.date} (${ScoutRules.whenText(d.date, today)}) · ${d.name}", 15f, if (soon) Palette.WARN else Palette.FG),
                        top = 8,
                    )
                    if (d.url.isNotBlank()) page.add(link("Open page") { open(d.url, d.name) })
                }
            }
        }

        page.addDivider(28)
        if (prefs.githubToken.isNotBlank()) page.add(pill("Check now") { refresh() }, top = 20)
        page.add(pill("Back") { finish() }, top = 12)
        setScreen(page)
    }

    private fun section(page: LinearLayout, title: String, items: List<ScoutItem>, today: LocalDate) {
        if (items.isEmpty()) return
        page.addDivider()
        page.add(heading(title), top = 18)
        items.forEachIndexed { n, i ->
            page.add(text(i.title, 18f, bold = true), top = if (n == 0) 10 else 22)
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
        }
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
