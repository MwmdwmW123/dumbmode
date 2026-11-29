package app.dumbmode

import android.content.Context
import android.text.Html
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder

data class Article(
    val id: String,
    val title: String,
    val source: String,
    val url: String,
    val pmcid: String = "",
    val doi: String = "",
    val abstract: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("source", source).put("url", url)
        .put("pmcid", pmcid).put("doi", doi).put("abstract", abstract)

    companion object {
        fun fromJson(o: JSONObject) = Article(
            o.getString("id"), o.getString("title"), o.optString("source"), o.optString("url"),
            o.optString("pmcid"), o.optString("doi"), o.optString("abstract"),
        )

        fun idForUrl(url: String) = "u_" + Integer.toHexString(url.hashCode())
    }
}

/** The read-later list, the topic feed, and getting the text of an article. */
object Articles {
    private const val EPMC = "https://www.ebi.ac.uk/europepmc/webservices/rest"

    // ---- Read-later list -------------------------------------------------

    fun queue(p: Prefs): List<Article> = try {
        val arr = JSONArray(p.queueJson)
        (0 until arr.length()).map { Article.fromJson(arr.getJSONObject(it)) }
    } catch (e: Exception) {
        emptyList()
    }

    private fun saveQueue(p: Prefs, list: List<Article>) {
        p.queueJson = JSONArray().also { arr -> list.forEach { arr.put(it.toJson()) } }.toString()
    }

    /** Add to the end of the read-later list. An article already there moves to the end. */
    fun addToQueue(p: Prefs, a: Article) {
        saveQueue(p, queue(p).filter { it.id != a.id } + a)
    }

    fun dismiss(p: Prefs, id: String) {
        p.dismissed = p.dismissed + id
        saveQueue(p, queue(p).filter { it.id != id })
    }

    fun removeFromQueue(p: Prefs, id: String) {
        saveQueue(p, queue(p).filter { it.id != id })
    }

    /**
     * Finished: passed its questions. It goes on the Read list. Articles with
     * no abstract keep the start of their text instead.
     */
    fun markDone(p: Prefs, a: Article, text: String = "") {
        val id = a.id
        p.done = p.done + id
        saveQueue(p, queue(p).filter { it.id != id })
        if (current(p)?.id == id) p.currentArticle = ""

        val summary = a.abstract.ifBlank {
            val t = text.trim()
            if (t.length > 900) t.take(900).trimEnd() + "…" else t
        }
        val entry = JSONObject().put("a", a.copy(abstract = summary).toJson()).put("t", System.currentTimeMillis())
        val list = readList(p).filter { it.article.id != id }
        val arr = JSONArray().put(entry)
        list.take(299).forEach { arr.put(JSONObject().put("a", it.article.toJson()).put("t", it.readAt)) }
        p.readJson = arr.toString()
    }

    /**
     * Papers finished before the Read list existed have no details saved.
     * Look them up on Europe PMC and add them to the end of the list.
     * Returns true if anything was added. Run off the main thread.
     */
    fun backfillRead(p: Prefs): Boolean {
        val known = readList(p).map { it.article.id }.toSet()
        val missing = p.done.filter { it.startsWith("epmc_") && it !in known }
        if (missing.isEmpty()) return false
        val arr = JSONArray(p.readJson)
        var added = false
        for (id in missing) {
            val pmcid = id.removePrefix("epmc_")
            try {
                val url = "$EPMC/search?query=${enc("PMCID:$pmcid")}&format=json&resultType=core"
                val res = JSONObject(Net.get(url)).getJSONObject("resultList").optJSONArray("result") ?: continue
                if (res.length() == 0) continue
                val o = res.getJSONObject(0)
                val journal = o.optJSONObject("journalInfo")?.optJSONObject("journal")?.optString("title") ?: ""
                val a = Article(
                    id = id,
                    title = plain(o.optString("title")).trimEnd('.'),
                    source = listOf(journal, o.optString("pubYear")).filter { it.isNotEmpty() }.joinToString(" · ")
                        .ifEmpty { "Europe PMC" },
                    url = "https://europepmc.org/article/PMC/$pmcid",
                    pmcid = pmcid,
                    doi = o.optString("doi"),
                    abstract = plain(o.optString("abstractText")),
                )
                arr.put(JSONObject().put("a", a.toJson()).put("t", 0L))
                added = true
            } catch (e: Exception) {
                // Try again next time the list opens.
            }
        }
        if (added) p.readJson = arr.toString()
        return added
    }

    data class ReadItem(val article: Article, val readAt: Long)

    fun readList(p: Prefs): List<ReadItem> = try {
        val arr = JSONArray(p.readJson)
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            ReadItem(Article.fromJson(o.getJSONObject("a")), o.optLong("t"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    // ---- The selected article ------------------------------------------------

    fun select(p: Prefs, a: Article) {
        p.currentArticle = a.toJson().toString()
    }

    /** The article you are working on, if any. */
    fun current(p: Prefs): Article? = try {
        val s = p.currentArticle
        if (s.isEmpty()) null else Article.fromJson(JSONObject(s)).takeIf { it.id !in p.done }
    } catch (e: Exception) {
        null
    }

    /** Stop working on the selected article. It goes back on the read-later list. */
    fun putBack(p: Prefs) {
        current(p)?.let { addToQueue(p, it) }
        p.currentArticle = ""
    }

    fun eligibleQueue(p: Prefs): List<Article> {
        val skip = p.dismissed + p.done
        return queue(p).filter { it.id !in skip }
    }

    // ---- Topic feed (Europe PMC, open access only) --------------------------

    /** Research journals in genetics, ecology, evolution and mathematical biology. */
    private val JOURNALS = listOf(
        "PLoS Comput Biol", "PLoS Genet", "PLoS Biol", "Genetics", "G3 (Bethesda)",
        "Mol Ecol", "Ecol Lett", "Ecology", "J Anim Ecol", "Evolution", "Am Nat",
        "Proc Biol Sci", "Philos Trans R Soc Lond B Biol Sci", "J R Soc Interface",
        "J Math Biol", "Bull Math Biol", "J Theor Biol", "Theor Popul Biol",
        "Mol Biol Evol", "Genome Biol Evol", "Commun Biol", "Entropy (Basel)",
        "Nature", "Nat Ecol Evol", "Nat Genet",
    )

    fun feed(p: Prefs, count: Int = 40): List<Article> {
        val terms = p.topics.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { DEFAULT_TOPICS.split(", ") }
        val topicQuery = terms.joinToString(" OR ") { "\"$it\"" }
        val journalQuery = if (p.journalsOnly) {
            " AND (" + JOURNALS.joinToString(" OR ") { "JOURNAL:\"$it\"" } + ")"
        } else ""
        val query = "($topicQuery)$journalQuery AND OPEN_ACCESS:y AND HAS_FT:y"
        val url = "$EPMC/search?query=${enc(query)}&format=json&sort=P_PDATE_D%20desc" +
            "&pageSize=$count&resultType=core"
        val arr = JSONObject(Net.get(url)).getJSONObject("resultList").optJSONArray("result")
            ?: return emptyList()
        val out = ArrayList<Article>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val pmcid = o.optString("pmcid")
            if (pmcid.isEmpty()) continue
            val journal = o.optJSONObject("journalInfo")?.optJSONObject("journal")?.optString("title") ?: ""
            val year = o.optString("pubYear")
            out.add(
                Article(
                    id = "epmc_$pmcid",
                    title = plain(o.optString("title")).trimEnd('.'),
                    source = listOf(journal, year).filter { it.isNotEmpty() }.joinToString(" · ")
                        .ifEmpty { "Europe PMC" },
                    url = "https://europepmc.org/article/PMC/$pmcid",
                    pmcid = pmcid,
                    doi = o.optString("doi"),
                    abstract = plain(o.optString("abstractText")),
                )
            )
        }
        return out
    }

    // ---- News (Quanta Magazine: maths, physics, biology, computer science) ----

    private val NEWS_SECTIONS = setOf("Mathematics", "Physics", "Biology", "Computer Science")

    fun news(): List<Article> {
        val rss = Net.get("https://www.quantamagazine.org/feed/")
        val out = ArrayList<Article>()
        for (m in Regex("<item>(.*?)</item>", dot).findAll(rss)) {
            val item = m.groupValues[1]
            fun tag(name: String) = Regex("<$name>(.*?)</$name>", dot).find(item)?.groupValues?.get(1)
                ?.removePrefix("<![CDATA[")?.removeSuffix("]]>")?.trim() ?: ""
            val link = tag("link")
            val section = Regex("<category>(?:<!\\[CDATA\\[)?(.*?)(?:]]>)?</category>").findAll(item)
                .map { it.groupValues[1].trim() }.firstOrNull { it in NEWS_SECTIONS } ?: continue
            if (link.isEmpty()) continue
            out.add(
                Article(
                    id = Article.idForUrl(link),
                    title = plain(tag("title")),
                    source = "Quanta Magazine · $section",
                    url = link,
                    abstract = plain(tag("description")),
                )
            )
        }
        return out
    }

    // ---- News (Nature) ---------------------------------------------------------

    /** Nature news stories about politics, funding and careers are left out. */
    private val NOT_SCIENCE = Regex(
        """\b(students?|supreme court|white house|trump|congress|funding|grants?|budget|policy|""" +
            """visa|careers?|jobs?|universit(y|ies)|sacked|fired|layoffs?|election|lawsuit|editorial)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun natureNews(): List<Article> {
        val rss = Net.get("https://www.nature.com/nature.rss")
        val out = ArrayList<Article>()
        for (m in Regex("<item[ >](.*?)</item>", dot).findAll(rss)) {
            val item = m.groupValues[1]
            fun tag(name: String) = Regex("<$name>(.*?)</$name>", dot).find(item)?.groupValues?.get(1)
                ?.trim()?.removePrefix("<![CDATA[")?.removeSuffix("]]>")?.trim() ?: ""
            val link = tag("link")
            if (!link.contains("/d41586-")) continue // news only; papers come through the paper feed
            val title = plain(tag("title"))
            val summary = plain(tag("content:encoded").substringAfter("</p>"))
            if (NOT_SCIENCE.containsMatchIn(title)) continue
            out.add(Article(Article.idForUrl(link), title, "Nature · News", link, abstract = summary))
        }
        return out
    }

    // ---- Article text ------------------------------------------------------

    private fun cacheFile(ctx: Context, id: String) = File(ctx.cacheDir, "article_$id.txt")

    fun cachedText(ctx: Context, id: String): String? =
        cacheFile(ctx, id).takeIf { it.exists() }?.readText()

    /** Saves text you added yourself (photos or pasted text) as an article's text. */
    fun saveText(ctx: Context, id: String, text: String) {
        cacheFile(ctx, id).writeText(text)
    }

    /**
     * Finds papers by title, DOI or PMID on Europe PMC (any journal). Those with
     * open full text come first, since only they can be read here in full.
     */
    fun search(query: String, count: Int = 8): List<Article> {
        val q = query.trim()
        val epmcQuery = when {
            Regex("""^10\.\d{4,9}/\S+$""").matches(q) -> "DOI:\"$q\""
            Regex("""^\d{6,9}$""").matches(q) -> "EXT_ID:$q"
            Regex("""^PMC\d+$""", RegexOption.IGNORE_CASE).matches(q) -> "PMCID:${q.uppercase()}"
            else -> "TITLE:\"$q\" OR ($q)"
        }
        return queryEpmc(epmcQuery, count).sortedByDescending { it.pmcid.isNotEmpty() }
    }

    /**
     * The latest open-access papers by any of [authors] ("Surname Firstname" form, as
     * from [Rules.piAuthors]), newest first. Run off the main thread.
     */
    fun byAuthors(authors: List<String>, count: Int = 5): List<Article> {
        if (authors.isEmpty()) return emptyList()
        val who = authors.joinToString(" OR ") { "AUTH:\"$it\"" }
        return queryEpmc("($who) AND OPEN_ACCESS:y sort_date:y", count).filter { it.pmcid.isNotEmpty() }
    }

    private fun queryEpmc(epmcQuery: String, count: Int): List<Article> {
        val url = "$EPMC/search?query=${enc(epmcQuery)}&format=json&pageSize=$count&resultType=core"
        val arr = JSONObject(Net.get(url)).getJSONObject("resultList").optJSONArray("result")
            ?: return emptyList()
        val out = ArrayList<Article>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val pmcid = o.optString("pmcid")
            val doi = o.optString("doi")
            val journal = o.optJSONObject("journalInfo")?.optJSONObject("journal")?.optString("title") ?: ""
            val year = o.optString("pubYear")
            val open = pmcid.isNotEmpty() && o.optString("isOpenAccess") == "Y"
            val link = when {
                pmcid.isNotEmpty() -> "https://europepmc.org/article/PMC/$pmcid"
                doi.isNotEmpty() -> "https://doi.org/$doi"
                else -> "https://europepmc.org/article/${o.optString("source")}/${o.optString("id")}"
            }
            out.add(
                Article(
                    id = if (pmcid.isNotEmpty()) "epmc_$pmcid" else Article.idForUrl(link),
                    title = plain(o.optString("title")).trimEnd('.'),
                    source = (listOf(journal, year).filter { it.isNotEmpty() } +
                        if (open) "open full text" else "may be paywalled").joinToString(" · "),
                    url = link,
                    pmcid = if (open) pmcid else "",
                    doi = doi,
                    abstract = plain(o.optString("abstractText")),
                )
            )
        }
        return out
    }

    /** Gets the full text of an article, or throws a readable error. Run off the main thread. */
    fun loadText(ctx: Context, a: Article): String {
        cachedText(ctx, a.id)?.let { return it }

        var text = ""
        if (a.pmcid.isNotEmpty()) {
            text = fullText(a.pmcid, a.abstract)
        } else {
            val html = Net.get(a.url)
            text = cleanHtml(html)
            val doi = a.doi.ifEmpty { doiFromHtml(html) }
            if (text.length < 4000 && doi.isNotEmpty()) {
                val pmcid = pmcidForDoi(doi)
                if (pmcid.isNotEmpty()) text = fullText(pmcid, "")
            }
        }
        if (text.length < 800) {
            throw IOException(
                "Could not get the text of this article. It may be behind a paywall. " +
                    "Try 'Not interested' and pick another."
            )
        }
        cacheFile(ctx, a.id).writeText(text)
        return text
    }

    private fun fullText(pmcid: String, abstract: String): String {
        val xml = Net.get("$EPMC/$pmcid/fullTextXML")
        val body = cleanXml(xml)
        return (if (abstract.isNotEmpty()) abstract + "\n\n" else "") + body
    }

    private fun pmcidForDoi(doi: String): String = try {
        val q = "DOI:\"$doi\" AND HAS_FT:y"
        val arr = JSONObject(Net.get("$EPMC/search?query=${enc(q)}&format=json&resultType=lite"))
            .getJSONObject("resultList").optJSONArray("result")
        if (arr != null && arr.length() > 0) arr.getJSONObject(0).optString("pmcid") else ""
    } catch (e: Exception) {
        ""
    }

    // ---- Cleaning ----------------------------------------------------------

    private val dot = RegexOption.DOT_MATCHES_ALL

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Turns a snippet with tags and entities into plain text. */
    fun plain(s: String): String =
        Html.fromHtml(s.replace(Regex("<[^>]+>"), ""), Html.FROM_HTML_MODE_LEGACY).toString().trim()

    fun cleanXml(xml: String): String {
        var s = Regex("<body[^>]*>(.*)</body>", dot).find(xml)?.groupValues?.get(1) ?: xml
        s = s.replace(Regex("<table-wrap.*?</table-wrap>", dot), "")
            .replace(Regex("<fig[ >].*?</fig>", dot), "")
            .replace(Regex("<xref[^>]*>.*?</xref>", dot), "")
            .replace(Regex("</(title|p|sec)>"), "\n\n")
            .replace(Regex("<[^>]+>"), "")
        return tidy(Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString())
    }

    fun cleanHtml(html: String): String {
        var s = html
        for (tag in listOf("script", "style", "noscript", "nav", "header", "footer", "svg", "form", "aside")) {
            s = s.replace(Regex("<$tag[ >].*?</$tag>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
        }
        s = s.replace(Regex("</(p|div|h[1-6]|li)>", RegexOption.IGNORE_CASE), "\n\n")
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
        return tidy(Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString())
    }

    private fun tidy(s: String): String =
        s.replace(Regex("[ \\t\\u00a0]+"), " ")
            .replace(Regex(" ?\\n ?"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

    private fun doiFromHtml(html: String): String {
        val tag = Regex("<meta[^>]+citation_doi[^>]*>", RegexOption.IGNORE_CASE).find(html)?.value ?: return ""
        return Regex("content=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)
            ?.removePrefix("doi:")?.trim() ?: ""
    }
}
