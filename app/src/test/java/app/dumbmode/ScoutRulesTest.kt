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
        val first = ScoutRules.alerts(items, today, emptySet())
        assertEquals(listOf("new:a"), first.map { it.key })
        val again = ScoutRules.alerts(items, today, first.map { it.key }.toSet())
        assertTrue(again.isEmpty())
    }

    @Test
    fun dueAlertsOnlyForInterestedWithinAWeek() {
        val items = listOf(item("soon", "2026-12-05"), item("other", "2026-12-04"), item("later", "2026-12-08"), item("gone", "2026-11-20"))
        val keys = ScoutRules.alerts(items, today, emptySet(), interested = setOf("soon", "later", "gone")).map { it.key }
        assertEquals(listOf("due:soon"), keys)
    }

    @Test
    fun hiddenNeverAlerts() {
        val items = listOf(item("h", "2026-12-01", pressing = true))
        assertTrue(ScoutRules.alerts(items, today, emptySet(), interested = setOf("h"), hidden = setOf("h")).isEmpty())
    }

    @Test
    fun deadlinesListOnlyInterestedSoonestFirst() {
        val items = listOf(item("b", "2027-01-08"), item("a", "2026-12-08"), item("x", "2026-12-01"), item("c", "rolling"), item("gone", "2026-11-01"))
        val ids = ScoutRules.interestedDeadlines(items, setOf("a", "b", "c", "gone"), today).map { it.id }
        assertEquals(listOf("a", "b", "c"), ids)
    }
}
