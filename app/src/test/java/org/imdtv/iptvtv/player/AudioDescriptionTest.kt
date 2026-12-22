package org.imdtv.iptvtv.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioDescriptionTest {
    private fun b(vararg x: Int) = ByteArray(x.size) { x[it].toByte() }

    @Test fun iso639VisuallyImpairedIsAudioDescription() = assertTrue(isAudioDescription(b(0x0A, 4, 'e'.code, 'n'.code, 'g'.code, 0x03)))
    @Test fun mainAudioIsNot() = assertFalse(isAudioDescription(b(0x0A, 4, 'e'.code, 'n'.code, 'g'.code, 0x00)))
    @Test fun supplementaryDescriptorSayingAd() = assertTrue(isAudioDescription(b(0x52, 1, 0x10, 0x7F, 2, 0x06, 0x01 shl 2 or 0x01)))
    @Test fun truncatedOrEmptyIsNot() { assertFalse(isAudioDescription(b())); assertFalse(isAudioDescription(b(0x0A, 9, 1))) }
}
