package app.dumbmode

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/** Learn to earn smart-mode time. Opens in both modes. */
class LearnActivity : Activity() {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        Bank.rollover(prefs)
        val page = column()
        page.add(text("Learn", 26f, bold = true))
        page.add(
            text("Learning earns smart-mode time. Whatever you don't use is gone at midnight.", 15f, Palette.DIM),
            top = 6,
        )

        page.addDivider()
        page.add(heading("Earned time"), top = 18)
        page.add(text(Rules.clock(prefs.bankMs) + " banked", 28f, Palette.ACCENT), top = 6)
        page.add(
            text("${prefs.earnedTodayMin} of ${prefs.dailyCapMin} minutes earned today.", 15f, Palette.DIM),
            top = 2,
        )

        page.addDivider()
        page.add(heading("Anki"), top = 18)
        page.add(
            text(
                "Every ${Rules.ANKI_CARDS_PER_REWARD} cards reviewed in AnkiDroid earn ${Rules.REWARD_MINUTES} minutes. " +
                    "${prefs.ankiToday} counted today, ${Bank.ankiToNext(prefs)} to the next reward.",
                15f,
                Palette.DIM,
            ),
            top = 6,
        )
        page.add(
            text("When you finish, go back to AnkiDroid's deck list for a moment. That's where Dumb Mode reads the \"Studied … cards today\" count.", 14f, Palette.DIM),
            top = 6,
        )
        page.add(pill("Open AnkiDroid", Palette.ACCENT) {
            if (!Apps.launch(this, Apps.ANKI_PKG)) {
                android.widget.Toast.makeText(this, "AnkiDroid is not installed", android.widget.Toast.LENGTH_SHORT).show()
            }
        }, top = 12)

        page.addDivider()
        page.add(heading("Articles"), top = 18)
        val queued = Articles.eligibleQueue(prefs).size
        page.add(
            text(
                "Read for ${Rules.ARTICLE_READ_MS / 60_000} minutes, then get 2 of 3 questions right for ${Rules.REWARD_MINUTES} minutes. " +
                    "$queued saved for later. Add your own with Read this, or share links and photos to Dumb Mode.",
                15f,
                Palette.DIM,
            ),
            top = 6,
        )
        if (prefs.geminiKey.isBlank()) {
            page.add(text("Needs your free Gemini key. Add it in Setup, which opens in smart mode.", 14f, Palette.WARN), top = 6)
        }
        val current = Articles.current(prefs)
        if (current != null) {
            page.add(text("Selected: ${current.title}", 15f, Palette.FG), top = 10)
        }
        page.add(pill(if (current != null) "Continue your article" else "Read an article", Palette.ACCENT) {
            startActivity(Intent(this, ArticlesActivity::class.java))
        }, top = 12)
        page.add(pill("Reading list (${Articles.eligibleQueue(prefs).size} to read, ${Articles.readList(prefs).size} read)") {
            startActivity(Intent(this, LibraryActivity::class.java))
        }, top = 10)
        page.add(pill("Read this: add a paper, link or photos") {
            startActivity(Intent(this, ReadThisActivity::class.java))
        }, top = 10)

        page.addDivider()
        page.add(heading("PhD scouting"), top = 18)
        val feed = Scout.cached(prefs)
        page.add(
            text(
                if (feed == null) "Funded PhD positions that fit your research, updated every Thursday."
                else "Week of ${feed.week}: ${feed.items.size} positions. ${feed.summary}",
                15f,
                Palette.DIM,
            ),
            top = 6,
        )
        page.add(pill("Open PhD scouting", Palette.ACCENT) {
            startActivity(Intent(this, ScoutActivity::class.java))
        }, top = 12)

        page.addDivider()
        page.add(heading("Spanish reading"), top = 18)
        val book = Books.load(this, prefs.currentBook)
        page.add(
            text(
                "Read a book in Spanish, tapping words to translate them. ${Rules.ARTICLE_READ_MS / 60_000} minutes of reading, " +
                    "then questions, earn ${Rules.REWARD_MINUTES} minutes." + (book?.let { " Reading: ${it.title}." } ?: ""),
                15f,
                Palette.DIM,
            ),
            top = 6,
        )
        if (book != null) {
            page.add(pill("Continue ${book.title.take(40)}", Palette.ACCENT) {
                startActivity(Intent(this, BookActivity::class.java).putExtra(BookActivity.EXTRA_BOOK, book.id))
            }, top = 12)
        }
        page.add(pill("Spanish books and saved words", if (book == null) Palette.ACCENT else Palette.FG) {
            startActivity(Intent(this, SpanishActivity::class.java))
        }, top = 10)

        page.addDivider(28)
        page.add(pill("Back") { finish() }, top = 20)

        setScreen(page)
    }
}
