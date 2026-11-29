package app.dumbmode

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/** Spanish reading: your books (kept on this phone only) and the words you saved. */
class SpanishActivity : Activity() {

    companion object {
        private const val PICK_BOOK = 9
    }

    private lateinit var prefs: Prefs
    private var status = ""
    private var showWords = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val page = column()
        page.add(text("Spanish reading", 26f, bold = true))
        page.add(
            text(
                "Read a book in Spanish. Tap a word to translate it, or press and drag over a phrase and choose Translate. " +
                    "Read for ${Rules.ARTICLE_READ_MS / 60_000} minutes, then answer questions about it for ${Rules.REWARD_MINUTES} minutes.",
                15f, Palette.DIM,
            ),
            top = 6,
        )
        if (status.isNotEmpty()) page.add(text(status, 15f, Palette.WARN), top = 10)

        page.addDivider()
        page.add(heading("Your books"), top = 18)
        val books = Books.all(this)
        if (books.isEmpty()) {
            page.add(text("No books yet. Copy a DRM-free EPUB to the phone, then open it here.", 15f, Palette.DIM), top = 8)
        }
        for (b in books.sortedByDescending { it.id == prefs.currentBook }) {
            val p = Books.pos(this, b.id)
            page.add(text(b.title, 18f, bold = true), top = 14)
            val where = if (b.kind == "pdf") "Page ${p.ch + 1} of ${b.chapters.size}"
            else "${b.chapters.getOrElse(p.ch) { "" }} · part ${p.ch + 1} of ${b.chapters.size}"
            page.add(text(where, 14f, Palette.DIM), top = 2)
            val r = page.add(row(), top = 2)
            r.add(link(if (p.ch == 0 && p.off == 0) "Start reading" else "Continue", color = Palette.ACCENT) { open(b) }, width = WRAP)
            r.add(link("Remove") { confirmRemove(b) }, width = WRAP, top = 22)
        }
        page.add(pill("Open a book (EPUB or PDF)", Palette.ACCENT) { pick() }, top = 16)
        page.add(
            text("EPUBs work best. A PDF works too, but each page is read from an image the first time, so it's slower and tapping words is less exact. DRM-locked books (Kindle, Kobo) can't be opened.", 13f, Palette.DIM),
            top = 8,
        )

        page.addDivider()
        val words = Books.words(this)
        page.add(heading("Saved words (${words.size})"), top = 18)
        if (words.isEmpty()) {
            page.add(text("Tap Save word after translating something to keep it here.", 14f, Palette.DIM), top = 8)
        } else {
            page.add(link(if (showWords) "Hide" else "Show", color = Palette.ACCENT) { showWords = !showWords; render() })
            if (showWords) {
                for (w in words) {
                    page.add(text(w.word, 17f, bold = true), top = 12)
                    if (w.meaning.isNotBlank()) page.add(text(w.meaning, 15f, Palette.ACCENT), top = 2)
                    if (w.sentence.isNotBlank()) page.add(text(w.sentence, 14f, Palette.DIM), top = 2)
                    page.add(link("Remove") { Books.removeWord(this, w.word); render() })
                }
                page.add(pill("Share the list") { share(words) }, top = 14)
            }
        }

        page.addDivider(28)
        page.add(pill("Back") { finish() }, top = 20)
        setScreen(page)
    }

    private fun open(b: Book) {
        prefs.currentBook = b.id
        startActivity(Intent(this, BookActivity::class.java).putExtra(BookActivity.EXTRA_BOOK, b.id))
    }

    private fun confirmRemove(b: Book) {
        AlertDialog.Builder(this)
            .setTitle("Remove \"${b.title}\"?")
            .setMessage("It's deleted from Dumb Mode. Your saved words stay.")
            .setPositiveButton("Remove") { _, _ ->
                Books.delete(this, b.id)
                if (prefs.currentBook == b.id) prefs.currentBook = ""
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Tab-separated (word, meaning, sentence), which Anki and spreadsheets can import. */
    private fun share(words: List<SavedWord>) {
        val body = words.joinToString("\n") { listOf(it.word, it.meaning, it.sentence).joinToString("\t") { s -> s.replace('\t', ' ').replace('\n', ' ') } }
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), "Share saved words"))
        } catch (e: Exception) {
            Toast.makeText(this, "Nothing on this phone can take the list", Toast.LENGTH_SHORT).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/epub+zip", "application/pdf", "application/octet-stream"))
        try {
            startActivityForResult(i, PICK_BOOK)
        } catch (e: Exception) {
            Toast.makeText(this, "No file picker on this phone", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != PICK_BOOK || resultCode != RESULT_OK || uri == null) return
        status = "Opening the book…"
        render()
        Net.bg({ Books.import(this, uri) }) { r ->
            r.onSuccess {
                status = ""
                open(it)
            }.onFailure { status = it.message ?: "Couldn't open that book." }
            render()
        }
    }
}
