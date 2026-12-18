package org.imdtv.iptvtv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Test
import org.imdtv.iptvtv.ui.Tab.*

class TopMenuTest {
    private val defaultKeys = DEFAULT_TOP_ORDER.map { it.name }

    @Test fun emptyMeansDefault() = assertEquals(DEFAULT_TOP_ORDER, topMenuOrder(emptyList()))

    @Test fun resolvesOldAndNewKeys() =
        assertEquals(listOf(SETTINGS, LIVE, MOVIES, SERIES, RECORDINGS, SPORTS, SEARCH), topMenuOrder(listOf("SETTINGS", "GONE", "LIVE")))

    @Test fun missingFirstTabGoesFirst() =
        assertEquals(listOf(LIVE, SETTINGS, MOVIES, SERIES, RECORDINGS, SPORTS, SEARCH), topMenuOrder(listOf("SETTINGS", "MOVIES", "SERIES", "RECORDINGS", "SPORTS", "SEARCH")))

    @Test fun liveAndSettingsNeverHide() =
        assertEquals(listOf(LIVE, SETTINGS), topMenuTabs(emptyList(), Tab.entries.map { it.name }.toSet(), Tab.entries))

    @Test fun featureOffHidesWithoutLosingOrder() {
        val saved = listOf("RECORDINGS", "LIVE", "MOVIES", "SERIES", "SPORTS", "SEARCH", "SETTINGS")
        assertFalse(RECORDINGS in topMenuTabs(saved, emptySet(), Tab.entries - RECORDINGS))
        assertEquals(RECORDINGS, topMenuOrder(saved).first())
    }

    @Test fun moveTabSwapsAndStopsAtEnds() {
        assertEquals(listOf("MOVIES", "LIVE"), moveTab(emptyList(), MOVIES, -1).take(2))
        assertEquals(defaultKeys, moveTab(emptyList(), LIVE, -1))
        assertEquals(defaultKeys, moveTab(emptyList(), SETTINGS, 1))
    }

    @Test fun cleanTabNameRules() {
        assertNull(cleanTabName("  "))
        assertEquals("TV Guide", cleanTabName(" TV Guide "))
        assertEquals(24, cleanTabName("x".repeat(40))!!.length)
        assertEquals("a b", cleanTabName("a\nb"))
    }
}
