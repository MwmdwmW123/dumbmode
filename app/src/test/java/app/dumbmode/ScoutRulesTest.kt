package app.dumbmode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ScoutRulesTest {
    private val today = LocalDate.of(2026, 11, 29)

    private fun item(id: String, deadline: String, pressing: Boolean = false) = ScoutItem(
        id, "top", "Title $id", "PI", "Uni", "UK", deadline, "", "", "eligible", "", "", "", pressing,
    )

    @Test
    fun daysAndWords() {
        assertEquals(9L, ScoutRules.daysUntil("2026-12-08", today))
        assertEquals("tomorrow", ScoutRules.whenText("2026-11-30", today))
        assertEquals("closed", ScoutRules.whenText("2026-11-01", today))
        assertEquals("", ScoutRules.whenText("December", today))
        assertEquals(null, ScoutRules.daysUntil("not a date", today))
    }

    @Test
    fun pressingMatchAlertsOnce() {
        val items = listOf(item("a", "2027-01-10", pressing = true))
        val first = ScoutRules.alerts(items, emptyList(), today, emptySet())
        assertEquals(listOf("new:a"), first.map { it.key })
        val again = ScoutRules.alerts(items, emptyList(), today, first.map { it.key }.toSet())
        assertTrue(again.isEmpty())
    }

    @Test
    fun dueWithinAWeekOnly() {
        val items = listOf(item("soon", "2026-12-05"), item("later", "2026-12-08"), item("gone", "2026-11-20"))
        val keys = ScoutRules.alerts(items, emptyList(), today, emptySet()).map { it.key }
        assertEquals(listOf("due:soon"), keys)
    }

    @Test
    fun cohortDeadlineNotDoubledWithItem() {
        val items = listOf(item("x", "2026-12-01"))
        val deadlines = listOf(
            ScoutDeadline("2026-12-01", "Same day as item", ""),
            ScoutDeadline("2026-12-02", "E5 DTP", ""),
            ScoutDeadline("2027-01-08", "ISTA", ""),
        )
        val keys = ScoutRules.alerts(items, deadlines, today, emptySet()).map { it.key }
        assertEquals(listOf("due:x", "due:2026-12-02:E5 DTP"), keys)
    }
}
