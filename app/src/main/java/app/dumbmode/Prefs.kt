package app.dumbmode

import android.content.Context
import android.content.SharedPreferences

const val DEFAULT_TOPICS =
    "genetics, ecology, evolution, mathematical biology, information theory, population dynamics"

/** Everything the app remembers. */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences =
        ctx.applicationContext.getSharedPreferences("dumbmode", Context.MODE_PRIVATE)

    private fun bool(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun int(key: String, def: Int) = sp.getInt(key, def)
    private fun long(key: String, def: Long) = sp.getLong(key, def)
    private fun put(block: SharedPreferences.Editor.() -> Unit) = sp.edit().apply(block).apply()

    /** False until you first press "Lock into dumb mode". Nothing is blocked before that. */
    var setupDone: Boolean
        get() = bool("setupDone", false)
        set(v) = put { putBoolean("setupDone", v) }

    /** True once the starting list of allowed apps has been filled in. */
    var seeded: Boolean
        get() = bool("seeded", false)
        set(v) = put { putBoolean("seeded", v) }

    /** Package names of the apps you can open in dumb mode. */
    var allowed: Set<String>
        get() = sp.getStringSet("allowed", emptySet())?.toSet() ?: emptySet()
        set(v) = put { putStringSet("allowed", v.toSet()) }

    /** Smart mode lasts until this time (ms since 1970). 0 means dumb mode. */
    var smartUntil: Long
        get() = long("smartUntil", 0L)
        set(v) = put { putLong("smartUntil", v) }

    var sessionMinutes: Int
        get() = int("sessionMinutes", 15)
        set(v) = put { putInt("sessionMinutes", v) }

    // ---- Hurdles ---------------------------------------------------------

    var waitEnabled: Boolean
        get() = bool("waitEnabled", true)
        set(v) = put { putBoolean("waitEnabled", v) }

    var waitMinutes: Int
        get() = int("waitMinutes", 10)
        set(v) = put { putInt("waitMinutes", v) }

    /** When the current wait was started. 0 means no wait is running. */
    var waitStartedAt: Long
        get() = long("waitStartedAt", 0L)
        set(v) = put { putLong("waitStartedAt", v) }

    var phraseEnabled: Boolean
        get() = bool("phraseEnabled", true)
        set(v) = put { putBoolean("phraseEnabled", v) }

    var phrase: String
        get() = sp.getString("phrase", null) ?: Rules.DEFAULT_PHRASE
        set(v) = put { putString("phrase", v) }

    var hoursEnabled: Boolean
        get() = bool("hoursEnabled", false)
        set(v) = put { putBoolean("hoursEnabled", v) }

    /** Minutes after midnight. */
    var hoursStart: Int
        get() = int("hoursStart", 19 * 60)
        set(v) = put { putInt("hoursStart", v) }

    var hoursEnd: Int
        get() = int("hoursEnd", 20 * 60)
        set(v) = put { putInt("hoursEnd", v) }

    var limitEnabled: Boolean
        get() = bool("limitEnabled", false)
        set(v) = put { putBoolean("limitEnabled", v) }

    var dailyLimit: Int
        get() = int("dailyLimit", 3)
        set(v) = put { putInt("dailyLimit", v) }

    var unlocksDay: String
        get() = sp.getString("unlocksDay", "") ?: ""
        set(v) = put { putString("unlocksDay", v) }

    var unlocksCount: Int
        get() = int("unlocksCount", 0)
        set(v) = put { putInt("unlocksCount", v) }

    // ---- Earned time -------------------------------------------------------

    /** The day the bank below belongs to. A new day empties it. */
    var bankDay: String
        get() = sp.getString("bankDay", "") ?: ""
        set(v) = put { putString("bankDay", v) }

    /** Earned smart-mode time not yet used, in milliseconds. */
    var bankMs: Long
        get() = long("bankMs", 0L)
        set(v) = put { putLong("bankMs", v) }

    /** Minutes earned so far today, counted against the daily cap. */
    var earnedTodayMin: Int
        get() = int("earnedTodayMin", 0)
        set(v) = put { putInt("earnedTodayMin", v) }

    var dailyCapMin: Int
        get() = int("dailyCapMin", Rules.DEFAULT_DAILY_CAP_MINUTES)
        set(v) = put { putInt("dailyCapMin", v) }

    /** True while the current smart-mode session is running on banked time. */
    var smartOnBank: Boolean
        get() = bool("smartOnBank", false)
        set(v) = put { putBoolean("smartOnBank", v) }

    /** The last "Studied N cards" number read from AnkiDroid. -1 means never seen. */
    var ankiLastSeen: Int
        get() = int("ankiLastSeen", -1)
        set(v) = put { putInt("ankiLastSeen", v) }

    /** AnkiDroid's day (starting 4 am) that [ankiLastSeen] belongs to. */
    var ankiLastSeenDay: String
        get() = sp.getString("ankiLastSeenDay", "") ?: ""
        set(v) = put { putString("ankiLastSeenDay", v) }

    /** Anki cards reviewed today, as counted by Dumb Mode. */
    var ankiToday: Int
        get() = if (sp.getString("ankiDay", "") == bankDay) int("ankiToday", 0) else 0
        set(v) = put { putString("ankiDay", bankDay); putInt("ankiToday", v) }

    /** Anki rewards already given today. */
    var ankiBlocks: Int
        get() = if (sp.getString("ankiDay", "") == bankDay) int("ankiBlocks", 0) else 0
        set(v) = put { putString("ankiDay", bankDay); putInt("ankiBlocks", v) }

    // ---- Articles ----------------------------------------------------------

    /** Typed into the app on the phone. Never leaves the phone except to Google's Gemini API. */
    var geminiKey: String
        get() = sp.getString("geminiKey", "") ?: ""
        set(v) = put { putString("geminiKey", v.trim()) }

    var geminiModel: String
        get() = sp.getString("geminiModel", null) ?: Gemini.DEFAULT_MODEL
        set(v) = put { putString("geminiModel", v.trim()) }

    /** Comma-separated topics for the article feed. */
    var topics: String
        get() = sp.getString("topics", null) ?: DEFAULT_TOPICS
        set(v) = put { putString("topics", v) }

    /** Only take papers from research journals in your fields, which keeps out clinical papers. */
    var journalsOnly: Boolean
        get() = bool("journalsOnly", true)
        set(v) = put { putBoolean("journalsOnly", v) }

    /** Mix in Quanta Magazine news on maths, physics, biology and computer science. */
    var newsEnabled: Boolean
        get() = bool("newsEnabled", true)
        set(v) = put { putBoolean("newsEnabled", v) }

    /** Mix in Nature's science news. */
    var natureNewsEnabled: Boolean
        get() = bool("natureNewsEnabled", true)
        set(v) = put { putBoolean("natureNewsEnabled", v) }

    var queueJson: String
        get() = sp.getString("queueJson", "[]") ?: "[]"
        set(v) = put { putString("queueJson", v) }

    var dismissed: Set<String>
        get() = sp.getStringSet("dismissed", emptySet())?.toSet() ?: emptySet()
        set(v) = put { putStringSet("dismissed", v.toSet()) }

    /** Articles already read and rewarded. */
    var done: Set<String>
        get() = sp.getStringSet("done", emptySet())?.toSet() ?: emptySet()
        set(v) = put { putStringSet("done", v.toSet()) }

    /** Articles you have read and passed, newest first, with their abstracts. */
    var readJson: String
        get() = sp.getString("readJson", "[]") ?: "[]"
        set(v) = put { putString("readJson", v) }

    fun progress(id: String): Long = long("p_$id", 0L)
    fun setProgress(id: String, ms: Long) = put { putLong("p_$id", ms) }

    /** Questions already written for an article (JSON array), so a retry costs no Gemini call. */
    fun quiz(id: String): String = sp.getString("q_$id", "") ?: ""
    fun setQuiz(id: String, json: String) = put { putString("q_$id", json) }

    /** How far down the page you got, so the article reopens where you left it. */
    fun scroll(id: String): Int = int("s_$id", 0)
    fun setScroll(id: String, y: Int) = put { putInt("s_$id", y) }

    /** The article you selected, kept until you finish it or put it back. Empty means none. */
    var currentArticle: String
        get() = sp.getString("currentArticle", "") ?: ""
        set(v) = put { putString("currentArticle", v) }

    // ---- Spanish reading ----------------------------------------------------

    /** The book open in the Spanish reader, or "". */
    var currentBook: String
        get() = sp.getString("currentBook", "") ?: ""
        set(v) = put { putString("currentBook", v) }

    /** Text size in the Spanish reader, in sp. */
    var bookFontSp: Int
        get() = sp.getInt("bookFontSp", 20)
        set(v) = put { putInt("bookFontSp", v) }

    // ---- PhD scouting ------------------------------------------------------

    /** Read-only GitHub token for the private repo holding scout/feed.json. Stays on this phone. */
    var githubToken: String
        get() = sp.getString("githubToken", "") ?: ""
        set(v) = put { putString("githubToken", v.trim()) }

    /** The last PhD feed fetched, as JSON. */
    var scoutFeedJson: String
        get() = sp.getString("scoutFeedJson", "") ?: ""
        set(v) = put { putString("scoutFeedJson", v) }

    var scoutFetchedAt: Long
        get() = long("scoutFetchedAt", 0L)
        set(v) = put { putLong("scoutFetchedAt", v) }

    /** Notifications already sent, so each match or deadline alerts once. */
    var scoutAlerted: Set<String>
        get() = sp.getStringSet("scoutAlerted", emptySet())?.toSet() ?: emptySet()
        set(v) = put { putStringSet("scoutAlerted", v.toSet()) }

    /** PhD adverts marked Interested, by item id. Only these appear under Deadlines. */
    var scoutInterested: Set<String>
        get() = sp.getStringSet("scoutInterested", emptySet())?.toSet() ?: emptySet()
        set(v) = put { putStringSet("scoutInterested", v.toSet()) }

    /** PhD adverts marked Not interested, by item id. Hidden, and never notified about. */
    var scoutHidden: Set<String>
        get() = sp.getStringSet("scoutHidden", emptySet())?.toSet() ?: emptySet()
        set(v) = put { putStringSet("scoutHidden", v.toSet()) }

    // ---- Never, even in smart mode -----------------------------------------

    /** Apps that are sent home in both modes. */
    var neverApps: Set<String>
        get() = sp.getStringSet("neverApps", null)?.toSet() ?: Apps.defaultNever
        set(v) = put { putStringSet("neverApps", v.toSet()) }

    /** Block every web browser in both modes. */
    var blockAllSites: Boolean
        get() = bool("blockAllSites", false)
        set(v) = put { putBoolean("blockAllSites", v) }

    /** Websites that are blocked in any browser, for when browsers are not blocked outright. */
    var blockedSites: Set<String>
        get() = sp.getStringSet("blockedSites", null)?.toSet() ?: Rules.DEFAULT_BLOCKED_SITES
        set(v) = put { putStringSet("blockedSites", v.toSet()) }

    // ---- Other -----------------------------------------------------------

    /** Turn the screen black-and-white in dumb mode. */
    var grayscale: Boolean
        get() = bool("grayscale", true)
        set(v) = put { putBoolean("grayscale", v) }

    /** The phone's Settings app is let through until this time (hotspot, Bluetooth, Wi-Fi shortcuts). */
    var settingsPassUntil: Long
        get() = long("settingsPassUntil", 0L)
        set(v) = put { putLong("settingsPassUntil", v) }
}
