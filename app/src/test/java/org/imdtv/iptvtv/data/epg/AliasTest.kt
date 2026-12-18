package org.imdtv.iptvtv.data.epg

import org.junit.Assert.assertEquals
import org.junit.Test

class AliasTest {
    @Test fun skySportsSpellingsMeet() {
        assertEquals("Sky Sports Action", aliased("SkySp Action"))
        assertEquals("Sky Sports +HD", aliased("SkySp+HD"))
        assertEquals("Sky Sports BoxOff", aliased("SkySpBoxOff"))
        assertEquals("Sky Sports MAIN EVENT", aliased("SKY SPORT MAIN EVENT"))
        assertEquals("UK: Sky Sports F1", aliased("UK: Sky Sports F1"))
        assertEquals("SKY SPAIN", aliased("SKY SPAIN"))
        assertEquals("Sky Spotlight", aliased("Sky Spotlight"))
    }
}
