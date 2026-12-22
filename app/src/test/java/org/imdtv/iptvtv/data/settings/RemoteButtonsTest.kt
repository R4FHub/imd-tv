package org.imdtv.iptvtv.data.settings

import org.imdtv.iptvtv.ui.live.ChannelHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteButtonsTest {
    @Test fun roundTripsAndDropsJunk() {
        val m = mapOf(183 to RemoteAction.LIVE_TV, 229 to RemoteAction.LAST_CHANNEL)
        assertEquals(m, parseRemoteButtons(encodeRemoteButtons(m)))
        assertEquals(mapOf(183 to RemoteAction.RECORD), parseRemoteButtons("183:RECORD,x:LIVE_TV,184:NOPE,,"))
    }

    @Test fun lastChannelFlipsBetweenTheTwoNewest() {
        val h = ChannelHistory<Int> { it }
        assertNull(h.flip())
        h.played(1); h.played(2); h.played(3)
        assertEquals(2, h.flip()); assertEquals(3, h.flip()); assertEquals(2, h.flip())
    }
}
