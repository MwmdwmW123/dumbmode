package app.dumbmode

import java.net.URLDecoder
import java.text.Normalizer

/** The plain rules behind the Spanish book reader (tested in app/src/test). */
object BookRules {
    /** Shorter than this and a session's passage is too little to ask about. */
    const val MIN_PASSAGE_CHARS = 800

    /** The OPF path named in META-INF/container.xml, or null. */
    fun opfPath(containerXml: String): String? =
        Regex("""<rootfile[^>]*full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(containerXml)?.groupValues?.get(1)

    private fun attr(tag: String, name: String): String? =
        Regex("""\b$name\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)

    /** The book's title from its OPF, or "". */
    fun opfTitle(opf: String): String =
        Regex("""<dc:title[^>]*>(.*?)</dc:title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(opf)?.groupValues?.get(1)?.let { unescape(it).trim() }.orEmpty()

    /** The book's reading order: zip paths of its (X)HTML files, resolved against the OPF's folder. */
    fun spine(opf: String, opfPath: String): List<String> {
        val dir = opfPath.substringBeforeLast('/', "")
        val manifest = HashMap<String, Pair<String, String>>()
        for (m in Regex("""<item\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(opf)) {
            val tag = m.value
            val id = attr(tag, "id") ?: continue
            val href = attr(tag, "href") ?: continue
            manifest[id] = href to (attr(tag, "media-type") ?: "")
        }
        return Regex("""<itemref\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(opf).mapNotNull { m ->
            if (attr(m.value, "linear")?.lowercase() == "no") return@mapNotNull null
            val (href, type) = manifest[attr(m.value, "idref")] ?: return@mapNotNull null
            if (!type.contains("html", ignoreCase = true) && !href.contains(".htm", ignoreCase = true)) return@mapNotNull null
            resolve(dir, URLDecoder.decode(href.substringBefore('#'), "UTF-8"))
        }.toList()
    }

    /** "OEBPS" + "../Text/c1.xhtml" -> "Text/c1.xhtml" */
    fun resolve(dir: String, href: String): String {
        val parts = ArrayList<String>()
        if (dir.isNotEmpty()) parts += dir.split('/')
        for (p in href.split('/')) when (p) {
            "", "." -> {}
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
            else -> parts += p
        }
        return parts.joinToString("/")
    }

    /** The first heading in a chapter's XHTML, or "". */
    fun heading(xhtml: String): String =
        Regex("""<h[1-3][^>]*>(.*?)</h[1-3]>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(xhtml)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), " ")?.let { unescape(it) }
            ?.replace(Regex("""\s+"""), " ")?.trim()?.take(80).orEmpty()

    /** Just the body of an XHTML file, without scripts and styles, ready for Html.fromHtml. */
    fun bodyOf(xhtml: String): String {
        val opts = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        val body = Regex("""<body[^>]*>(.*)</body>""", opts).find(xhtml)?.groupValues?.get(1) ?: xhtml
        return body.replace(Regex("""<(script|style)[^>]*>.*?</\1>""", opts), " ")
    }

    /** Tidies text from Html.fromHtml: no image marks, single spaces, one blank line between paragraphs. */
    fun tidy(text: String): String =
        text.replace('￼', ' ')
            .replace(' ', ' ')
            .lines().joinToString("\n") { it.replace(Regex("""[ \t]+"""), " ").trim() }
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ")

    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '’' || c == '-'

    /** The word that covers [offset] in [text], or null if it's a space or punctuation. */
    fun wordAt(text: String, offset: Int): IntRange? {
        if (offset < 0 || offset >= text.length) return null
        var at = offset
        if (!isWordChar(text[at])) {
            if (at > 0 && isWordChar(text[at - 1])) at-- else return null
        }
        var s = at
        var e = at
        while (s > 0 && isWordChar(text[s - 1])) s--
        while (e < text.length - 1 && isWordChar(text[e + 1])) e++
        while (s <= e && !text[s].isLetterOrDigit()) s++
        while (e >= s && !text[e].isLetterOrDigit()) e--
        return if (s <= e) s..e else null
    }

    /** The sentence around [range] in [text], for translating a word in context. */
    fun sentenceAround(text: String, range: IntRange): String {
        val ends = ".!?…\n"
        var s = range.first
        while (s > 0 && text[s - 1] !in ends) s--
        var e = range.last
        while (e < text.length - 1 && text[e] !in ends) e++
        return text.substring(s, e + 1).replace(Regex("""\s+"""), " ").trim().take(400)
    }

    private fun fold(s: String) =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")

    /**
     * Marks a comprehension answer without Gemini: at least 15 words, and at least
     * 2 longer words (or names) that also appear in the passage. Works for answers in
     * English or Spanish, since names and shared words carry across.
     */
    fun offlineOk(answer: String, passage: String): Boolean {
        val words = Regex("""\p{L}[\p{L}'-]*""").findAll(fold(answer)).map { it.value }.toList()
        if (words.size < 15) return false
        val inPassage = Regex("""\p{L}{4,}""").findAll(fold(passage)).map { it.value }.toSet()
        return words.filter { it.length >= 4 }.toSet().count { it in inPassage } >= 2
    }

    val STANDARD_QUESTIONS = listOf(
        "What happens in this part of the book? Describe the main events.",
        "Who are the main characters here, and what do they want or feel?",
        "What was the most interesting moment, and why?",
    )
}
