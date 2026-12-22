package org.imdtv.iptvtv.ui.vod

import org.junit.Assert.assertEquals
import org.junit.Test

class VodTitlesTest {
    @Test fun stripsProviderTags() {
        assertEquals("Big Film (2020)", VodTitles.strip("TOP - Big Film (2020)"))
        assertEquals("Funny Film", VodTitles.strip("NF - Funny Film"))
        assertEquals("Sad Film", VodTitles.strip("UK: Sad Film"))
        assertEquals("Show", VodTitles.strip("EN | Show"))
        assertEquals("Show", VodTitles.strip("|EN| Show"))
        assertEquals("Show", VodTitles.strip("[4K] Show"))
        assertEquals("Film", VodTitles.strip("TOP - NF - Film"))
    }

    @Test fun keepsRealTitles() {
        listOf("TRON: Legacy", "CSI: Miami", "WALL-E", "Avatar", "M3GAN", "Top Gun", "NF").forEach { assertEquals(it, VodTitles.strip(it)) }
    }
}
