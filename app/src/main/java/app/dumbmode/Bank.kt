package app.dumbmode

import java.time.LocalDate

/** Earned smart-mode time. It empties at midnight. */
object Bank {

    /** Start a new day with an empty bank if the date has changed. */
    fun rollover(p: Prefs) {
        val today = LocalDate.now().toString()
        if (p.bankDay != today) {
            p.bankDay = today
            p.bankMs = 0L
            p.earnedTodayMin = 0
            p.ankiToday = 0
            p.ankiBlocks = 0
        }
    }

    fun balanceMs(p: Prefs): Long {
        rollover(p)
        return p.bankMs
    }

    /** Add earned minutes, up to the daily cap. Returns how many minutes were actually added. */
    fun earn(p: Prefs, minutes: Int): Int {
        rollover(p)
        val added = Rules.grantable(minutes, p.earnedTodayMin, p.dailyCapMin)
        p.earnedTodayMin += added
        p.bankMs += added * 60_000L
        return added
    }

    fun capLeftMin(p: Prefs): Int {
        rollover(p)
        return (p.dailyCapMin - p.earnedTodayMin).coerceAtLeast(0)
    }

    /**
     * Called with AnkiDroid's "Studied N cards today" number whenever it is on
     * screen. Returns the minutes earned by the new reviews, usually 0.
     */
    fun ankiSeen(p: Prefs, studied: Int): Int {
        rollover(p)
        // A count left over from an earlier Anki day says nothing about today's reviews.
        val day = Rules.ankiDay(java.time.LocalDateTime.now())
        val last = if (p.ankiLastSeenDay == day) p.ankiLastSeen else -1
        val delta = Rules.ankiDelta(last, studied)
        p.ankiLastSeen = studied
        p.ankiLastSeenDay = day
        if (delta <= 0) return 0
        p.ankiToday += delta
        val blocks = p.ankiToday / Rules.ANKI_CARDS_PER_REWARD
        var earned = 0
        while (p.ankiBlocks < blocks) {
            p.ankiBlocks += 1
            earned += earn(p, Rules.REWARD_MINUTES)
        }
        return earned
    }

    fun ankiToNext(p: Prefs): Int {
        rollover(p)
        return Rules.ANKI_CARDS_PER_REWARD - p.ankiToday % Rules.ANKI_CARDS_PER_REWARD
    }
}
