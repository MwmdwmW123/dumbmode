package app.dumbmode

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.time.LocalDate

/**
 * "Read this": add your own reading. Find a paper by title, DOI or PMID, paste a
 * link or text, or add photos of pages. Everything becomes a normal article, with
 * the same reading time, questions and reward.
 */
class ReadThisActivity : Activity() {

    companion object {
        const val EXTRA_QUERY = "query"
        const val EXTRA_TEXT = "text"
        const val EXTRA_IMAGES = "images"
        private const val PICK_PHOTOS = 7

        /** Shorter than this and there's too little to read or ask about. */
        const val MIN_CHARS = 800
    }

    private lateinit var prefs: Prefs
    private lateinit var body: LinearLayout
    private lateinit var search: EditText
    private var results: List<Article> = emptyList()
    private var status = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        body = column()
        setScreen(body)
        search = input("Article title, DOI or PMID", false)
        render()

        // Arrived from the Share menu.
        intent.getStringExtra(EXTRA_QUERY)?.let { search.setText(it); find() }
        intent.getStringExtra(EXTRA_TEXT)?.let { askTitle("Pasted text") { t -> addText(t, it, "Pasted text") } }
        @Suppress("DEPRECATION")
        intent.getParcelableArrayListExtra<Uri>(EXTRA_IMAGES)?.let { if (it.isNotEmpty()) photos(it) }
    }

    private fun input(hint: String, multi: Boolean) = EditText(this).apply {
        this.hint = hint
        textSize = 16f
        setTextColor(Palette.FG)
        setHintTextColor(Palette.DIM)
        inputType = InputType.TYPE_CLASS_TEXT or
            (if (multi) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0) or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }

    private fun render() {
        body.removeAllViews()
        body.add(text("Read this", 26f, bold = true))
        body.add(
            text("Add your own reading. It counts like any article: read it, answer the questions, earn the time.", 15f, Palette.DIM),
            top = 6,
        )
        if (status.isNotEmpty()) body.add(text(status, 15f, Palette.WARN), top = 10)

        body.addDivider()
        body.add(heading("Find a paper"), top = 18)
        (search.parent as? LinearLayout)?.removeView(search)
        body.add(search, top = 8)
        body.add(pill("Search", Palette.ACCENT) { find() }, top = 10)
        results.forEach { a ->
            body.add(text(a.title, 16f, bold = true), top = 16)
            body.add(text(a.source, 13f, Palette.DIM), top = 2)
            body.add(link("Add to read later", color = Palette.ACCENT) { add(a) })
        }

        body.addDivider()
        body.add(heading("Photos of pages"), top = 18)
        body.add(
            text("Take photos with the Camera app first, then pick them here in page order. The text is read on the phone, so it uses none of your Gemini allowance.", 14f, Palette.DIM),
            top = 6,
        )
        body.add(pill("Pick photos", Palette.ACCENT) { pickPhotos() }, top = 10)

        body.addDivider()
        body.add(heading("Paste a link or text"), top = 18)
        body.add(pill("Paste") { pasteDialog() }, top = 10)

        body.addDivider(28)
        body.add(pill("Back") { finish() }, top = 20)
    }

    private fun find() {
        val q = search.text.toString().trim()
        if (q.length < 3) return
        status = "Searching…"
        render()
        Net.bg({ Articles.search(q) }) { r ->
            r.onSuccess {
                results = it
                status = if (it.isEmpty()) "Nothing found. Try fewer words, or the DOI." else ""
            }.onFailure { status = Net.friendly(it) }
            render()
        }
    }

    private fun add(a: Article) {
        Articles.addToQueue(prefs, a)
        val note = if (a.pmcid.isEmpty()) " If it's paywalled, the text may not load." else ""
        Toast.makeText(this, "Added to read later.$note", Toast.LENGTH_LONG).show()
    }

    private fun pasteDialog() {
        val box = input("A link, or the article's text", true).apply { minLines = 4 }
        AlertDialog.Builder(this)
            .setTitle("Paste")
            .setView(box)
            .setPositiveButton("Add") { _, _ ->
                val s = box.text.toString().trim()
                val url = Rules.firstUrl(s)
                when {
                    url != null && s.length < 400 -> {
                        val title = s.replace(url, "").trim().ifBlank { Rules.hostOf(url) }.take(160)
                        add(Article(Article.idForUrl(url), title, Rules.hostOf(url), url))
                    }
                    s.length >= MIN_CHARS -> askTitle("Pasted text") { t -> addText(t, s, "Pasted text") }
                    else -> {
                        search.setText(s)
                        find()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askTitle(default: String, done: (String) -> Unit) {
        val box = input("Title", false).apply { setText("$default, ${LocalDate.now()}") }
        AlertDialog.Builder(this)
            .setTitle("What is it called?")
            .setView(box)
            .setPositiveButton("Save") { _, _ -> done(box.text.toString().trim().ifBlank { default }) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Saves [text] as a new article on the read-later list. */
    private fun addText(title: String, text: String, source: String) {
        if (text.length < MIN_CHARS) {
            status = "That's only ${text.length} characters. Articles need at least $MIN_CHARS to read and ask about."
            render()
            return
        }
        val id = "own_" + System.currentTimeMillis()
        Articles.saveText(this, id, text)
        Articles.addToQueue(prefs, Article(id, title.take(160), source, ""))
        status = ""
        render()
        Toast.makeText(this, "Added \"$title\" to read later", Toast.LENGTH_SHORT).show()
    }

    @Suppress("DEPRECATION")
    private fun pickPhotos() {
        val i = Intent(Intent.ACTION_GET_CONTENT)
            .setType("image/*")
            .addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            startActivityForResult(Intent.createChooser(i, "Pick photos of the pages"), PICK_PHOTOS)
        } catch (e: Exception) {
            Toast.makeText(this, "No photo picker on this phone", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_PHOTOS || resultCode != RESULT_OK || data == null) return
        val uris = ArrayList<Uri>()
        data.clipData?.let { c -> for (n in 0 until c.itemCount) uris += c.getItemAt(n).uri }
        if (uris.isEmpty()) data.data?.let { uris += it }
        if (uris.isNotEmpty()) photos(uris)
    }

    /** Reads the text in each photo, in order, on the phone, and joins it into one article. */
    private fun photos(uris: List<Uri>) {
        askTitle("Photos") { title ->
            status = "Reading ${uris.size} photo${if (uris.size == 1) "" else "s"}…"
            render()
            Net.bg({
                val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                try {
                    uris.joinToString("\n\n") { uri ->
                        Tasks.await(reader.process(InputImage.fromFilePath(this, uri))).text.trim()
                    }
                } finally {
                    reader.close()
                }
            }) { r ->
                r.onSuccess {
                    addText(title, it, "Photos · ${uris.size} page${if (uris.size == 1) "" else "s"}")
                }.onFailure {
                    status = "Couldn't read the photos: ${it.message ?: "unknown problem"}"
                    render()
                }
            }
        }
    }
}
