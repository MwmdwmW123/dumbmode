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

    /**
     * What to notify about: strong new matches the scout flagged as pressing, and
     * anything whose deadline is within [DUE_SOON_DAYS]. Keys in [already] were sent before.
     */
    fun alerts(
        items: List<ScoutItem>,
        deadlines: List<ScoutDeadline>,
        today: LocalDate,
        already: Set<String>,
    ): List<ScoutAlert> {
        val out = mutableListOf<ScoutAlert>()
        for (i in items) {
            if (i.pressing && "new:${i.id}" !in already) {
                out += ScoutAlert("new:${i.id}", "Strong PhD match", "${i.title} · ${i.institution}")
            }
            if (dueSoon(i.deadline, today) && "due:${i.id}" !in already) {
                out += ScoutAlert("due:${i.id}", "PhD deadline ${whenText(i.deadline, today)}", "${i.title} · ${i.institution}")
            }
        }
        val itemDates = items.filter { dueSoon(it.deadline, today) }.map { it.deadline.take(10) }.toSet()
        for (d in deadlines) {
            val key = "due:${d.date}:${d.name}"
            if (dueSoon(d.date, today) && key !in already && d.date.take(10) !in itemDates) {
                out += ScoutAlert(key, "PhD deadline ${whenText(d.date, today)}", d.name)
            }
        }
        return out
    }
}
