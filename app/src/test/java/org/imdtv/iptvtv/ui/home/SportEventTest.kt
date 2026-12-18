package org.imdtv.iptvtv.ui.home

import org.imdtv.iptvtv.data.repo.GuideProgramme
import org.junit.Assert.assertEquals
import org.junit.Test

class SportEventTest {
    private fun ev(title: String) = isSportEvent(GuideProgramme(title, null, null, 0, 1), emptyList())

    @Test fun eventsOnly() {
        assertEquals(listOf(true, true, true, true), listOf("Live EFL: West Brom v Sheffield United", "LIVE: Test Cricket", "Arsenal vs Spurs", "Live PDC World Darts").map(::ev))
        assertEquals(listOf(false, false, false, false, false), listOf("Paper Talk", "NFL Fantasy", "1st Test Day 2: SA v ENG Hlts", "Best of ENG v SA Highlights", "Law & Order: SVU").map(::ev))
    }
}
