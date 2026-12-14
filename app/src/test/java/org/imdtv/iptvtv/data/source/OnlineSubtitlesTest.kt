package org.imdtv.iptvtv.data.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineSubtitlesTest {
    @Test fun queryDropsPrefixAndYear() {
        assertEquals("The Matrix", subtitleQuery("EN - The Matrix (1999)"))
        assertEquals("Dune Part Two", subtitleQuery("|UK| Dune Part Two [2024]"))
        assertEquals("Up", subtitleQuery("Up"))
        assertEquals("Alien", subtitleQuery("4K: Alien"))
    }

    @Test fun firstSrtFromZip() {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("readme.txt")); z.write("x".toByteArray()); z.closeEntry()
            z.putNextEntry(java.util.zip.ZipEntry("Film.EN.SRT")); z.write("1\n00:00:01,000 --> 00:00:02,000\nHi\n".toByteArray()); z.closeEntry()
        }
        assertEquals("1\n00:00:01,000 --> 00:00:02,000\nHi\n", String(firstSrt(out.toByteArray())!!))
        assertNull(firstSrt(java.io.ByteArrayOutputStream().also { java.util.zip.ZipOutputStream(it).close() }.toByteArray()))
    }

    @Test fun episodeTagPicksFromSeasonPack() {
        val t = episodeTag(1, 2)
        assertEquals(true, t.containsMatchIn("Breaking.Bad.S01E02.720p.srt"))
        assertEquals(true, t.containsMatchIn("Show 1x02 Title.srt"))
        assertEquals(false, t.containsMatchIn("Breaking.Bad.S01E12.srt"))
        assertEquals(false, t.containsMatchIn("Breaking.Bad.S01E20.srt"))
    }
}
