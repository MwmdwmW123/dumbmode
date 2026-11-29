package app.dumbmode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookRulesTest {
    private val container = """<?xml version="1.0"?><container><rootfiles>
        <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""

    private val opf = """<package><metadata><dc:title>Un libro &amp; más</dc:title></metadata>
        <manifest>
          <item id="cover" href="Images/cover.jpg" media-type="image/jpeg"/>
          <item id="c1" href="Text/cap%201.xhtml" media-type="application/xhtml+xml"/>
          <item media-type="application/xhtml+xml" href="../extra/c2.xhtml#top" id="c2"/>
          <item id="notes" href="Text/notes.xhtml" media-type="application/xhtml+xml"/>
        </manifest>
        <spine><itemref idref="cover"/><itemref idref="c1"/><itemref idref="c2"/><itemref idref="notes" linear="no"/></spine>
        </package>"""

    @Test
    fun readsEpubStructure() {
        assertEquals("OEBPS/content.opf", BookRules.opfPath(container))
        assertEquals("Un libro & más", BookRules.opfTitle(opf))
        assertEquals(listOf("OEBPS/Text/cap 1.xhtml", "extra/c2.xhtml"), BookRules.spine(opf, "OEBPS/content.opf"))
        assertEquals("c.xhtml", BookRules.resolve("", "./c.xhtml"))
    }

    @Test
    fun chapterHtml() {
        val x = "<html><head><title>No</title><style>p{}</style></head><body><h2 class='t'>Capítulo <b>1</b></h2><p>Hola</p></body></html>"
        assertEquals("Capítulo 1", BookRules.heading(x))
        assertEquals("<h2 class='t'>Capítulo <b>1</b></h2><p>Hola</p>", BookRules.bodyOf(x))
        assertEquals("Uno dos\n\nTres", BookRules.tidy("  Uno   dos ￼\n\n\n\n Tres "))
    }

    @Test
    fun tappedWord() {
        val t = "—¿Qué dijo el señor Dursley? —preguntó."
        assertEquals("Qué", t.substring(BookRules.wordAt(t, 3)!!))
        assertEquals("Dursley", t.substring(BookRules.wordAt(t, 22)!!))
        assertEquals("señor", t.substring(BookRules.wordAt(t, 17)!!))
        assertNull(BookRules.wordAt(t, 0))
        assertEquals("¿Qué dijo el señor Dursley?", BookRules.sentenceAround(t, BookRules.wordAt(t, 22)!!).removePrefix("—"))
    }

    @Test
    fun offlineMarking() {
        val passage = "El señor y la señora Dursley vivían en el número cuatro de Privet Drive y estaban orgullosos de ser normales."
        assertTrue(BookRules.offlineOk("Mr and Mrs Dursley live at number four Privet Drive and they are very proud of being completely normal people", passage))
        assertFalse(BookRules.offlineOk("They live in a house.", passage))
        assertFalse(BookRules.offlineOk("This was a story about some people who did many things that I found quite interesting overall", passage))
    }
}
