package app.dumbmode

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** One PhD position from the weekly scout feed (scout/feed.json). */
data class ScoutItem(
    val id: String,
    val section: String,
    val title: String,
    val pi: String,
    val institution: String,
    val country: String,
    val deadline: String,
    val start: String,
    val funding: String,
    val eligibility: String,
    val eligibilityNote: String,
    val fit: String,
    val url: String,
    val pressing: Boolean,
)

/** A programme or cohort deadline from the feed. */
data class ScoutDeadline(val date: String, val name: String, val url: String)

/** A notification to post, keyed so the same thing is never sent twice. */
data class ScoutAlert(val key: String, val title: String, val body: String)

/** The plain rules behind the PhD scouting screen and its notifications (tested in app/src/test). */
object ScoutRules {
    /** Deadlines this close (in days) count as pressing. */
    const val DUE_SOON_DAYS = 7L

    /** Days from [today] to an ISO date (yyyy-MM-dd), or null if the date can't be read. */
    fun daysUntil(date: String, today: LocalDate): Long? =
        try {
            ChronoUnit.DAYS.between(today, LocalDate.parse(date.trim().take(10)))
        } catch (e: Exception) {
            null
        }

    fun dueSoon(date: String, today: LocalDate): Boolean {
        val d = daysUntil(date, today) ?: return false
        return d in 0..DUE_SOON_DAYS
    }

    /** "today", "tomorrow", "in 5 days", "closed" or "". */
    fun whenText(date: String, today: LocalDate): String {
        val d = daysUntil(date, today) ?: return ""
        return when {
            d < 0 -> "closed"
            d == 0L -> "today"
            d == 1L -> "tomorrow"
            else -> "in $d days"
        }
    }

    /** Interested adverts that are still open, soonest deadline first (undated last). */
    fun interestedDeadlines(items: List<ScoutItem>, interested: Set<String>, today: LocalDate): List<ScoutItem> =
        items.filter { it.id in interested && (daysUntil(it.deadline, today) ?: 0) >= 0 }
            .sortedBy { daysUntil(it.deadline, today) ?: Long.MAX_VALUE }

    /**
     * What to notify about: strong new matches the scout flagged as pressing, and
     * Interested adverts whose deadline is within [DUE_SOON_DAYS]. Hidden adverts never
     * alert. Keys in [already] were sent before.
     */
    fun alerts(
        items: List<ScoutItem>,
        today: LocalDate,
        already: Set<String>,
        interested: Set<String> = emptySet(),
        hidden: Set<String> = emptySet(),
    ): List<ScoutAlert> {
        val out = mutableListOf<ScoutAlert>()
        for (i in items) {
            if (i.id in hidden) continue
            if (i.pressing && "new:${i.id}" !in already) {
                out += ScoutAlert("new:${i.id}", "Strong PhD match", "${i.title} · ${i.institution}")
            }
            if (i.id in interested && dueSoon(i.deadline, today) && "due:${i.id}" !in already) {
                out += ScoutAlert("due:${i.id}", "PhD deadline ${whenText(i.deadline, today)}", "${i.title} · ${i.institution}")
            }
        }
        return out
    }
}
