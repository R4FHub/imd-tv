package org.imdtv.iptvtv.data.repo

import org.imdtv.iptvtv.data.db.ChannelEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelMergeQualityTest {
    private fun ch(id: Long, name: String) = ChannelEntity(id = id, providerId = 1, categoryId = null, remoteId = "$id", name = name, logo = null,
        number = null, tvgId = null, streamUrl = "http://x/$id")

    // #147: HEVC 1080p ~5000, H264 1080p ~11000, H264 720p ~4500: the 1080p with the higher bitrate, not the 720p.
    @Test fun measuredHeightThenBitrate() {
        val all = listOf(ch(3, "Sport"), ch(1, "Sport"), ch(2, "Sport"))
        val q = mapOf(1L to Quality(1080, 5_000_000), 2L to Quality(1080, 11_000_000), 3L to Quality(720, 4_500_000))
        assertEquals(2L, bestByQuality(all, q).id)
    }

    @Test fun unknownFallsBackToNameTags() = assertEquals(2L, bestByQuality(listOf(ch(1, "UK HD"), ch(2, "UK FHD")), emptyMap()).id)

    @Test fun tieKeepsHead() = assertEquals(1L, bestByQuality(listOf(ch(1, "A"), ch(2, "B")), emptyMap()).id)

    // A measured 720p beats an untagged name, but loses to a name tagged FHD that couldn't be probed.
    @Test fun measuredAndTaggedMix() = assertEquals(2L, bestByQuality(listOf(ch(1, "A"), ch(2, "A FHD")), mapOf(1L to Quality(720, 3_000_000))).id)
}
