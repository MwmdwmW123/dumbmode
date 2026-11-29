package app.dumbmode

/**
 * The rules for getting from dumb mode into smart mode. Pure Kotlin with no
 * Android imports, so it can be unit-tested on a PC.
 */
object Rules {

    /** After the wait finishes, how long you have to use it before it lapses. */
    const val CLAIM_WINDOW_MS = 10 * 60_000L

    const val DEFAULT_PHRASE =
        "I am opening my smart phone on purpose and not out of habit. " +
            "I know what I am here to do and I will stop when it is done."

    const val MIN_PHRASE_LENGTH = 20

    fun isSmart(setupDone: Boolean, smartUntil: Long, now: Long): Boolean =
        !setupDone || now < smartUntil

    // ---- Set hours -------------------------------------------------------

    /** Is [minuteOfDay] inside the daily window? Handles windows that cross midnight. */
    fun inWindow(minuteOfDay: Int, start: Int, end: Int): Boolean = when {
        start == end -> true
        start < end -> minuteOfDay in start until end
        else -> minuteOfDay >= start || minuteOfDay < end
    }

    fun minutesUntilWindow(minuteOfDay: Int, start: Int): Int =
        ((start - minuteOfDay) % 1440 + 1440) % 1440

    // ---- Wait ------------------------------------------------------------

    sealed class Wait {
        object NotStarted : Wait()
        data class Running(val remainingMs: Long) : Wait()
        data class Ready(val expiresInMs: Long) : Wait()
        object Expired : Wait()
    }

    fun waitState(startedAt: Long, now: Long, waitMinutes: Int): Wait {
        if (startedAt <= 0L || startedAt > now) return Wait.NotStarted
        val readyAt = startedAt + waitMinutes * 60_000L
        val expiresAt = readyAt + CLAIM_WINDOW_MS
        return when {
            now < readyAt -> Wait.Running(readyAt - now)
            now < expiresAt -> Wait.Ready(expiresAt - now)
            else -> Wait.Expired
        }
    }

    // ---- Phrase ----------------------------------------------------------

    fun phraseMatches(typed: String, phrase: String): Boolean =
        typed.trim() == phrase.trim()

    /** True while what has been typed so far is a correct start of the phrase. */
    fun phraseOnTrack(typed: String, phrase: String): Boolean =
        phrase.trim().startsWith(typed.trimStart())

    // ---- Daily limit -----------------------------------------------------

    fun underLimit(usedToday: Int, dailyLimit: Int): Boolean = usedToday < dailyLimit

    // ---- Earned time ------------------------------------------------------

    /** Minutes of smart mode earned by one finished task. */
    const val REWARD_MINUTES = 5

    /** Anki cards answered Good or Easy for one reward. */
    const val ANKI_CARDS_PER_REWARD = 15

    const val DEFAULT_DAILY_CAP_MINUTES = 60

    /** How many of [minutes] can still be added without going over the daily cap. */
    fun grantable(minutes: Int, earnedToday: Int, cap: Int): Int =
        minOf(minutes, (cap - earnedToday).coerceAtLeast(0)).coerceAtLeast(0)

    /** Reads AnkiDroid's "Studied 23 cards in 5 minutes today" line. */
    fun studiedToday(text: String): Int? {
        // AnkiDroid can put non-breaking or thin spaces between the words.
        // AnkiDroid 2.25 also wraps each number in invisible direction marks (U+2068 … U+2069).
        val t = text.replace(Regex("[\u200E\u200F\u202A-\u202E\u2066-\u2069]"), "")
            .replace('\u00A0', ' ').replace('\u202F', ' ').replace('\u2009', ' ')
        val m = Regex("""Studied\s+(\d+)\s+cards?""", RegexOption.IGNORE_CASE).find(t)
            ?: Regex("""(\d+)\s+cards?\s+studied""", RegexOption.IGNORE_CASE).find(t)
        return m?.groupValues?.get(1)?.toIntOrNull()
    }

    /** Used when Gemini is out of free quota, so the questions still load. */
    val STANDARD_QUESTIONS = listOf(
        "What question or problem is this article about, and why does it matter?",
        "How did the authors study it? Describe the main approach or data.",
        "What did they find, and what does it mean?",
    )

    /**
     * Marks an answer without Gemini: long enough and clearly about this article
     * (it uses at least 3 of the article's own longer words).
     */
    fun offlineOk(answer: String, articleText: String): Boolean {
        val words = Regex("""[A-Za-z][A-Za-z-]+""").findAll(answer.lowercase()).map { it.value }.toList()
        if (words.size < 15) return false
        val article = Regex("""[A-Za-z][A-Za-z-]{5,}""").findAll(articleText.lowercase()).map { it.value }.toSet()
        return words.filter { it.length >= 6 }.toSet().count { it in article } >= 3
    }

    /**
     * The supervisors named in an advert's PI line, as Europe PMC author names
     * ("Nathalie Feiner & Julien Dutheil" -> ["Feiner Nathalie", "Dutheil Julien"]; full first names avoid mixing up people who share initials). At most 3.
     * Lines with no person in them, such as "Programme (rotations)", give nothing.
     */
    fun piAuthors(pi: String): List<String> {
        val titles = setOf("prof", "professor", "dr", "a/prof", "assoc", "associate", "mr", "ms", "mrs")
        return pi.replace(Regex("""\([^)]*\)"""), " ")
            .split(Regex("""\s*(?:[&;,/+]|\band\b|\bwith\b)\s*"""))
            .mapNotNull { part ->
                val words = part.trim().split(Regex("""\s+"""))
                    .map { it.trim('.', ':') }
                    .dropWhile { it.isEmpty() || it[0].isLowerCase() || it.lowercase() in titles }
                    .filter { it.isNotEmpty() }
                val acronym = words.any { w -> w.length > 1 && w.all { it.isUpperCase() } }
                if (words.size !in 2..4 || acronym || !words.all { it[0].isUpperCase() }) null
                else "${words.last()} ${words.first()}"
            }
            .distinct()
            .take(3)
    }

    /** AnkiDroid's own day, which starts at 4 am, as yyyy-MM-dd. */
    fun ankiDay(now: java.time.LocalDateTime): String = now.minusHours(4).toLocalDate().toString()

    /**
     * New reviews since AnkiDroid's count was last seen. AnkiDroid starts a
     * new day at 4 am by default, so a smaller number means its count reset.
     */
    fun ankiDelta(lastSeen: Int, now: Int): Int = when {
        lastSeen < 0 -> now
        now >= lastSeen -> now - lastSeen
        else -> now
    }

    // ---- Reading ----------------------------------------------------------

    /** Active reading time needed before the questions open. */
    const val ARTICLE_READ_MS = 7 * 60_000L

    /** Reading time stops counting after this long with no touch. */
    const val IDLE_CUTOFF_MS = 60_000L

    fun isActive(lastTouchAt: Long, now: Long): Boolean =
        lastTouchAt > 0 && now - lastTouchAt in 0 until IDLE_CUTOFF_MS

    /** The first web address in some shared text. */
    fun firstUrl(text: String): String? =
        Regex("""https?://[^\s"'<>]+""").find(text)?.value?.trimEnd('.', ',', ')', ';')

    /** Two out of three right (or the same share of any other number) passes. */
    fun passed(ok: Int, total: Int): Boolean = total > 0 && ok * 3 >= total * 2

    // ---- Blocked websites -------------------------------------------------

    /** Includes each site's short-link address. Sub-sites such as m.facebook.com are covered too. */
    val DEFAULT_BLOCKED_SITES = setOf(
        "reddit.com", "redd.it",
        "instagram.com", "instagr.am",
        "facebook.com", "fb.com", "fb.me",
    )

    /** "https://www.Reddit.com/r/x?y" -> "reddit.com" */
    fun hostOf(address: String): String {
        val s = address.trim().lowercase()
        return s.substringAfter("://", s)
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringBefore(':')
            .removePrefix("www.")
    }

    /** Is the address showing in a browser's address bar on a blocked site (or a sub-site of one)? */
    fun siteBlocked(address: String, sites: Set<String>): Boolean {
        val host = hostOf(address)
        if (host.isEmpty() || ' ' in host) return false
        return sites.any {
            val site = hostOf(it)
            site.isNotEmpty() && (host == site || host.endsWith(".$site"))
        }
    }

    // ---- Formatting ------------------------------------------------------

    /** 754000 -> "12:34" */
    fun clock(ms: Long): String {
        val total = (ms.coerceAtLeast(0) + 999) / 1000
        return "%d:%02d".format(total / 60, total % 60)
    }

    /** 1140 -> "19:00" */
    fun hm(minuteOfDay: Int): String = "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

    /** 192 -> "3 h 12 min" */
    fun span(minutes: Int): String = when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0 -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}
