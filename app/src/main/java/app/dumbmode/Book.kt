package app.dumbmode

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.Html
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/** A book you opened in the Spanish reader. It lives only on this phone. */
data class Book(val id: String, val title: String, val kind: String, val chapters: List<String>)

/** Where you are in a book, and where the current reading session began. */
data class BookPos(val ch: Int, val off: Int, val startCh: Int, val startOff: Int)

/** A word or phrase you saved while reading. */
data class SavedWord(val word: String, val meaning: String, val sentence: String, val book: String, val at: Long)

/**
 * Books for the Spanish reader: EPUBs are unpacked to plain text per chapter when
 * you open them. PDFs are kept as they are, and each page's text is read on the
 * phone (like photos in Read this) the first time you turn to it.
 */
object Books {
    private fun root(ctx: Context) = File(ctx.filesDir, "books").apply { mkdirs() }
    private fun dir(ctx: Context, id: String) = File(root(ctx), id)

    fun all(ctx: Context): List<Book> =
        root(ctx).listFiles()?.mapNotNull { load(ctx, it.name) }?.sortedBy { it.title.lowercase() } ?: emptyList()

    fun load(ctx: Context, id: String): Book? = try {
        val o = JSONObject(File(dir(ctx, id), "meta.json").readText())
        val chs = o.getJSONArray("chapters")
        Book(id, o.getString("title"), o.getString("kind"), (0 until chs.length()).map { chs.getString(it) })
    } catch (e: Exception) {
        null
    }

    fun delete(ctx: Context, id: String) {
        dir(ctx, id).deleteRecursively()
    }

    /** Copies the picked file onto the phone and unpacks it. Run off the main thread. */
    fun import(ctx: Context, uri: Uri): Book {
        val cr = ctx.contentResolver
        var name = "Book"
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0) ?: name
        }
        val type = cr.getType(uri).orEmpty()
        val isPdf = type.contains("pdf") || name.lowercase().endsWith(".pdf")
        val isEpub = type.contains("epub") || name.lowercase().endsWith(".epub")
        if (!isPdf && !isEpub) throw IllegalStateException("That isn't an EPUB or PDF file.")

        val id = "b" + Integer.toHexString((name + System.currentTimeMillis()).hashCode())
        val d = dir(ctx, id).apply { mkdirs() }
        val src = File(d, if (isPdf) "book.pdf" else "book.epub")
        try {
            cr.openInputStream(uri)?.use { input -> src.outputStream().use { input.copyTo(it) } }
                ?: throw IllegalStateException("Couldn't open that file.")
            val fallback = name.substringBeforeLast('.').replace('_', ' ').trim().take(120)
            val book = if (isPdf) importPdf(id, src, fallback) else importEpub(id, d, src, fallback)
            val meta = JSONObject().put("title", book.title).put("kind", book.kind)
                .put("chapters", JSONArray(book.chapters))
            File(d, "meta.json").writeText(meta.toString())
            return book
        } catch (e: Exception) {
            d.deleteRecursively()
            throw e
        }
    }

    private fun importEpub(id: String, d: File, src: File, fallback: String): Book {
        val titles = ArrayList<String>()
        var title = fallback
        ZipFile(src).use { zip ->
            fun read(path: String): String? = zip.getEntry(path)?.let { e -> zip.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) } }
            val container = read("META-INF/container.xml") ?: throw IllegalStateException("This EPUB looks damaged.")
            val opfPath = BookRules.opfPath(container) ?: throw IllegalStateException("This EPUB looks damaged.")
            val opf = read(opfPath) ?: throw IllegalStateException("This EPUB looks damaged.")
            if (zip.getEntry("META-INF/encryption.xml") != null && opf.contains("adept", ignoreCase = true)) {
                throw IllegalStateException("This EPUB is locked with DRM, so it can't be read here.")
            }
            title = BookRules.opfTitle(opf).ifBlank { fallback }
            for (path in BookRules.spine(opf, opfPath)) {
                val x = read(path) ?: continue
                @Suppress("DEPRECATION")
                val text = BookRules.tidy(Html.fromHtml(BookRules.bodyOf(x), Html.FROM_HTML_MODE_LEGACY).toString())
                if (text.length < 40) continue
                File(d, "c%04d.txt".format(titles.size)).writeText(text)
                titles += BookRules.heading(x).ifBlank { "Part ${titles.size + 1}" }
            }
        }
        src.delete()
        if (titles.isEmpty()) throw IllegalStateException("No readable text in this EPUB.")
        return Book(id, title, "epub", titles)
    }

    private fun importPdf(id: String, src: File, fallback: String): Book {
        val pages = PdfRenderer(ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY)).use { it.pageCount }
        if (pages == 0) throw IllegalStateException("This PDF has no pages.")
        return Book(id, fallback, "pdf", (1..pages).map { "Page $it" })
    }

    /** A chapter's text, or null if a PDF page hasn't been read yet. */
    fun cachedChapter(ctx: Context, book: Book, ch: Int): String? =
        File(dir(ctx, book.id), "c%04d.txt".format(ch)).takeIf { it.exists() }?.readText()

    /** A chapter's text, reading a PDF page on the phone if needed. Run off the main thread. */
    fun chapter(ctx: Context, book: Book, ch: Int): String {
        cachedChapter(ctx, book, ch)?.let { return it }
        if (book.kind != "pdf") return ""
        val f = File(dir(ctx, book.id), "book.pdf")
        val bmp = PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)).use { r ->
            r.openPage(ch).use { page ->
                val w = 1600
                val h = (w.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(Color.WHITE)
                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
        val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val raw = try {
            Tasks.await(reader.process(InputImage.fromBitmap(bmp, 0)))
        } finally {
            reader.close()
            bmp.recycle()
        }
        // One paragraph per block, with line breaks and end-of-line hyphens joined up.
        val text = raw.textBlocks.joinToString("\n\n") { b ->
            b.lines.joinToString(" ") { it.text.trim() }.replace(Regex("""(\p{L})- (\p{Ll})"""), "$1$2")
        }.trim().ifEmpty { "(No text on this page.)" }
        File(dir(ctx, book.id), "c%04d.txt".format(ch)).writeText(text)
        return text
    }

    // ---- Position --------------------------------------------------------

    fun pos(ctx: Context, id: String): BookPos = try {
        val o = JSONObject(File(dir(ctx, id), "pos.json").readText())
        BookPos(o.optInt("ch"), o.optInt("off"), o.optInt("sCh"), o.optInt("sOff"))
    } catch (e: Exception) {
        BookPos(0, 0, 0, 0)
    }

    fun savePos(ctx: Context, id: String, p: BookPos) {
        try {
            File(dir(ctx, id), "pos.json").writeText(
                JSONObject().put("ch", p.ch).put("off", p.off).put("sCh", p.startCh).put("sOff", p.startOff).toString()
            )
        } catch (e: Exception) {
            // The book was removed.
        }
    }

    /** The id used for a reading session's reward, so each passage counts once. */
    fun sessionId(book: Book, p: BookPos) = "es_${book.id}_${p.startCh}_${p.startOff}"

    /** The text read this session: from where it began to the end of the page you're on. */
    fun passage(ctx: Context, book: Book, p: BookPos, pageEnd: Int): String {
        val sb = StringBuilder()
        for (ch in p.startCh..p.ch) {
            val t = cachedChapter(ctx, book, ch) ?: continue
            val from = if (ch == p.startCh) p.startOff.coerceIn(0, t.length) else 0
            val to = if (ch == p.ch) pageEnd.coerceIn(from, t.length) else t.length
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append(t, from, to)
        }
        // Gemini reads the first part of long texts, so keep the most recent reading.
        return sb.toString().takeLast(Gemini.MAX_ARTICLE_CHARS)
    }

    // ---- Saved words -----------------------------------------------------

    private fun wordsFile(ctx: Context) = File(ctx.filesDir, "spanish_words.json")

    fun words(ctx: Context): List<SavedWord> = try {
        val arr = JSONArray(wordsFile(ctx).readText())
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            SavedWord(o.getString("w"), o.optString("m"), o.optString("s"), o.optString("b"), o.optLong("t"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun saveWords(ctx: Context, list: List<SavedWord>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("w", it.word).put("m", it.meaning).put("s", it.sentence).put("b", it.book).put("t", it.at)) }
        wordsFile(ctx).writeText(arr.toString())
    }

    fun saveWord(ctx: Context, w: SavedWord) {
        saveWords(ctx, listOf(w) + words(ctx).filter { it.word.lowercase() != w.word.lowercase() })
    }

    fun removeWord(ctx: Context, word: String) {
        saveWords(ctx, words(ctx).filter { it.word != word })
    }
}

/** Spanish to English: on the phone with ML Kit, plus Gemini for meaning in context. */
object Translate {
    private var translator: com.google.mlkit.nl.translate.Translator? = null
    private val cache = HashMap<String, String>()

    /** A quick translation, offline once the language pack (about 30 MB) is downloaded. Off the main thread. */
    fun quick(text: String): String {
        cache[text]?.let { return it }
        val t = translator ?: com.google.mlkit.nl.translate.Translation.getClient(
            com.google.mlkit.nl.translate.TranslatorOptions.Builder()
                .setSourceLanguage(com.google.mlkit.nl.translate.TranslateLanguage.SPANISH)
                .setTargetLanguage(com.google.mlkit.nl.translate.TranslateLanguage.ENGLISH)
                .build()
        ).also { translator = it }
        Tasks.await(t.downloadModelIfNeeded())
        return Tasks.await(t.translate(text)).also { cache[text] = it }
    }

    fun contextPrompt(selected: String, sentence: String) = """
        A learner is reading a Spanish book and selected: "$selected"
        It appears in this sentence: "$sentence"
        Explain it briefly for an English speaker. Give the meaning in this context, the dictionary form
        (infinitive for verbs, with the tense and person used here; singular for nouns), and one short note
        on grammar or idiom if useful. Also translate the whole sentence.
        Reply only with JSON in this form:
        {"meaning":"...","base":"...","note":"...","sentence":"..."}
    """.trimIndent()
}
