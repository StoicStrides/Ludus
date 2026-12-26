package app.ludus.core

import java.io.File
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class NewsTest {
    private val real = File("../app/src/main/assets/news.txt").useLines { News.read(it) }

    @Test fun `everybody hears about each version once`() {
        val all = News.read(sequenceOf("# a note", "[9]", "Nine", "", "[8]", "Eight", "Eight again", "[7]", "Seven"))
        assertEquals(listOf(9, 8, 7), all.map { it.build })
        assertEquals(listOf("Eight", "Eight again"), all[1].lines)
        assertEquals(listOf(9), News.since(all, 8, 9).map { it.build })
        // Somebody who missed one hears about both, but never about one that they haven't got.
        assertEquals(listOf(8, 7), News.since(all, 6, 8).map { it.build })
        assertEquals(emptyList<News>(), News.since(all, 9, 9))
        assertEquals(emptyList<News>(), News.since(all, 9, 10))
    }

    @Test fun `the real list can be read`() {
        assertTrue(real.first().build >= 8)
        assertTrue(real.all { n -> n.lines.all { it.length in 10..160 && it.endsWith(".") } })
        assertTrue(real.none { n -> n.lines.any { "—" in it || " -- " in it } })
    }
}
