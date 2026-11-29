package app.dumbmode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {

    private val minute = 60_000L

    @Test
    fun smartModeBeforeSetupAndDuringSession() {
        assertTrue(Rules.isSmart(setupDone = false, smartUntil = 0, now = 1000))
        assertTrue(Rules.isSmart(setupDone = true, smartUntil = 2000, now = 1000))
        assertFalse(Rules.isSmart(setupDone = true, smartUntil = 2000, now = 2000))
        assertFalse(Rules.isSmart(setupDone = true, smartUntil = 0, now = 1000))
    }

    @Test
    fun hoursWindowSameDay() {
        val start = 19 * 60
        val end = 20 * 60
        assertFalse(Rules.inWindow(start - 1, start, end))
        assertTrue(Rules.inWindow(start, start, end))
        assertTrue(Rules.inWindow(end - 1, start, end))
        assertFalse(Rules.inWindow(end, start, end))
    }

    @Test
    fun hoursWindowAcrossMidnight() {
        val start = 23 * 60
        val end = 1 * 60
        assertTrue(Rules.inWindow(23 * 60 + 30, start, end))
        assertTrue(Rules.inWindow(30, start, end))
        assertFalse(Rules.inWindow(60, start, end))
        assertFalse(Rules.inWindow(12 * 60, start, end))
    }

    @Test
    fun hoursWindowWithSameStartAndEndIsAlwaysOpen() {
        assertTrue(Rules.inWindow(0, 600, 600))
        assertTrue(Rules.inWindow(1439, 600, 600))
    }

    @Test
    fun minutesUntilWindowWrapsToTomorrow() {
        assertEquals(60, Rules.minutesUntilWindow(18 * 60, 19 * 60))
        assertEquals(23 * 60, Rules.minutesUntilWindow(20 * 60, 19 * 60))
        assertEquals(0, Rules.minutesUntilWindow(19 * 60, 19 * 60))
    }

    @Test
    fun waitGoesThroughItsStages() {
        val start = 1_000_000L
        assertEquals(Rules.Wait.NotStarted, Rules.waitState(0, start, 10))
        assertEquals(Rules.Wait.Running(10 * minute), Rules.waitState(start, start, 10))
        assertEquals(Rules.Wait.Running(1), Rules.waitState(start, start + 10 * minute - 1, 10))
        assertEquals(Rules.Wait.Ready(Rules.CLAIM_WINDOW_MS), Rules.waitState(start, start + 10 * minute, 10))
        assertEquals(
            Rules.Wait.Expired,
            Rules.waitState(start, start + 10 * minute + Rules.CLAIM_WINDOW_MS, 10),
        )
    }

    @Test
    fun waitStartedInTheFutureDoesNotCount() {
        // Guards against the clock being moved backwards after a wait started.
        assertEquals(Rules.Wait.NotStarted, Rules.waitState(5000, 1000, 10))
    }

    @Test
    fun phraseMustMatchExactly() {
        val phrase = "I am doing this on purpose."
        assertTrue(Rules.phraseMatches("I am doing this on purpose.", phrase))
        assertTrue(Rules.phraseMatches("  I am doing this on purpose. ", phrase))
        assertFalse(Rules.phraseMatches("i am doing this on purpose.", phrase))
        assertFalse(Rules.phraseMatches("I am doing this on purpose", phrase))
        assertFalse(Rules.phraseMatches("", phrase))
    }

    @Test
    fun phraseOnTrackWhileTyping() {
        val phrase = "I am doing this on purpose."
        assertTrue(Rules.phraseOnTrack("I am do", phrase))
        assertFalse(Rules.phraseOnTrack("I am da", phrase))
    }

    @Test
    fun dailyLimit() {
        assertTrue(Rules.underLimit(2, 3))
        assertFalse(Rules.underLimit(3, 3))
    }

    @Test
    fun earnedTimeIsCappedPerDay() {
        assertEquals(5, Rules.grantable(5, 0, 60))
        assertEquals(5, Rules.grantable(5, 55, 60))
        assertEquals(3, Rules.grantable(5, 57, 60))
        assertEquals(0, Rules.grantable(5, 60, 60))
        assertEquals(0, Rules.grantable(5, 75, 60))
        assertEquals(0, Rules.grantable(0, 0, 60))
    }

    @Test
    fun readsAnkiDroidsStudiedLine() {
        assertEquals(23, Rules.studiedToday("Studied 23 cards in 5 minutes today"))
        assertEquals(1, Rules.studiedToday("Studied 1 card in 1 minute today"))
        assertEquals(0, Rules.studiedToday("studied 0 cards today"))
        assertEquals(null, Rules.studiedToday("Default deck"))
        assertEquals(15, Rules.studiedToday("Studied\u00A015\u00A0cards in 3\u00A0minutes today"))
        assertEquals(15, Rules.studiedToday("15 cards studied in 3 minutes today"))
        // Exactly what AnkiDroid 2.25.3 shows, with its invisible direction marks.
        assertEquals(0, Rules.studiedToday("Studied \u20680\u2069 cards \u2068in \u20680\u2069 seconds\u2069 today (0s/card)"))
        assertEquals(15, Rules.studiedToday("Studied \u206815\u2069 cards \u2068in \u20683\u2069 minutes\u2069 today (12s/card)"))
    }

    @Test
    fun countsOnlyNewAnkiReviews() {
        assertEquals(30, Rules.ankiDelta(-1, 30))
        assertEquals(5, Rules.ankiDelta(30, 35))
        assertEquals(0, Rules.ankiDelta(35, 35))
        // AnkiDroid's day reset at 4 am: 3 reviews since then.
        assertEquals(3, Rules.ankiDelta(35, 3))
    }

    @Test
    fun ankiDayStartsAtFourAm() {
        assertEquals("2026-11-28", Rules.ankiDay(java.time.LocalDateTime.of(2026, 11, 29, 3, 59)))
        assertEquals("2026-11-29", Rules.ankiDay(java.time.LocalDateTime.of(2026, 11, 29, 4, 0)))
    }

    @Test
    fun readingOnlyCountsWhileTouching() {
        assertTrue(Rules.isActive(10_000, 10_000))
        assertTrue(Rules.isActive(10_000, 69_999))
        assertFalse(Rules.isActive(10_000, 70_000))
        assertFalse(Rules.isActive(0, 5_000))
        assertFalse(Rules.isActive(10_000, 5_000))
    }

    @Test
    fun findsTheLinkInSharedText() {
        assertEquals(
            "https://example.org/a?b=1",
            Rules.firstUrl("Plants talk to each other\nhttps://example.org/a?b=1"),
        )
        assertEquals("https://example.org/x", Rules.firstUrl("see (https://example.org/x)."))
        assertEquals(null, Rules.firstUrl("no link here"))
    }

    @Test
    fun twoOutOfThreePasses() {
        assertTrue(Rules.passed(3, 3))
        assertTrue(Rules.passed(2, 3))
        assertFalse(Rules.passed(1, 3))
        assertFalse(Rules.passed(0, 0))
    }

    @Test
    fun blockedSites() {
        val sites = setOf("reddit.com", "redd.it")
        assertTrue(Rules.siteBlocked("reddit.com", sites))
        assertTrue(Rules.siteBlocked("reddit.com/r/android", sites))
        assertTrue(Rules.siteBlocked("https://www.Reddit.com/r/x?y=1", sites))
        assertTrue(Rules.siteBlocked("old.reddit.com", sites))
        assertTrue(Rules.siteBlocked("redd.it/abc", sites))
        assertFalse(Rules.siteBlocked("notreddit.com", sites))
        assertFalse(Rules.siteBlocked("example.com/reddit.com", sites))
        assertFalse(Rules.siteBlocked("reddit.com.example.org", sites))
        assertFalse(Rules.siteBlocked("how to quit reddit.com", sites))
        assertFalse(Rules.siteBlocked("", sites))
        assertFalse(Rules.siteBlocked("reddit.com", emptySet()))
    }

    @Test
    fun formatting() {
        assertEquals("10:00", Rules.clock(10 * minute))
        assertEquals("0:01", Rules.clock(1))
        assertEquals("0:00", Rules.clock(0))
        assertEquals("19:00", Rules.hm(19 * 60))
        assertEquals("07:05", Rules.hm(7 * 60 + 5))
        assertEquals("45 min", Rules.span(45))
        assertEquals("2 h", Rules.span(120))
        assertEquals("3 h 12 min", Rules.span(192))
    }

    @Test
    fun defaultPhraseIsLongEnough() {
        assertTrue(Rules.DEFAULT_PHRASE.length >= Rules.MIN_PHRASE_LENGTH)
    }

    @Test
    fun supervisorNamesFromPiLine() {
        assertEquals(listOf("Feiner Nathalie", "Dutheil Julien"), Rules.piAuthors("Nathalie Feiner & Julien Dutheil"))
        assertEquals(listOf("Jiggins Chris", "North Henry"), Rules.piAuthors("Chris Jiggins; day-to-day Henry North"))
        assertEquals(listOf("Scally Aylwyn"), Rules.piAuthors("Prof. Aylwyn Scally"))
        assertEquals(listOf("Traulsen Arne", "Sieber Michael"), Rules.piAuthors("Arne Traulsen & Michael Sieber (with Jamie Winternitz, Hamburg)"))
        assertEquals(emptyList<String>(), Rules.piAuthors("Programme (rotations)"))
        assertEquals(emptyList<String>(), Rules.piAuthors(""))
        assertEquals(listOf("Potgieter Andries"), Rules.piAuthors("Andries Potgieter (UQ QAAFI); CSIRO Rodent Pest Management"))
    }
}
