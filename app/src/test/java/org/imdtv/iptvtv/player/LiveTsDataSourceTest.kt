package org.imdtv.iptvtv.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class LiveTsDataSourceTest {
    /** Each open serves the next response; null = the open fails; a response ending in [STALL] throws mid-read. */
    private class Fake(private val responses: List<ByteArray?>) : DataSource {
        var opens = 0
        private var cur = ByteArray(0); private var pos = 0
        override fun addTransferListener(transferListener: TransferListener) {}
        override fun open(dataSpec: DataSpec): Long {
            val r = responses.getOrNull(opens++) ?: throw IOException("refused")
            cur = r; pos = 0
            return r.size.toLong()
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= cur.size) return C.RESULT_END_OF_INPUT
            val n = minOf(length, cur.size - pos, 7000) // odd chunks, so the join point falls inside a read
            System.arraycopy(cur, pos, buffer, offset, n); pos += n
            return n
        }
        override fun getUri(): Uri? = null
        override fun close() {}
    }

    private fun drain(src: DataSource, max: Int): ByteArray {
        src.open(DataSpec(Uri.parse("http://x/live/1.ts")))
        val out = ByteArrayOutputStream(); val buf = ByteArray(10_000)
        try {
            while (out.size() < max) { val n = src.read(buf, 0, buf.size); if (n == C.RESULT_END_OF_INPUT) break; out.write(buf, 0, n) }
        } catch (_: IOException) {}
        return out.toByteArray()
    }

    private val video = Random(1).nextBytes(400_000)
    private fun part(from: Int, to: Int) = video.copyOfRange(from, to)

    @Test
    fun aClosedConnectionContinuesWithoutRepeatingVideo() {
        // Second connection repeats 100 kB already passed on (the provider's catch-up burst), then carries on.
        val src = LiveTsDataSource(Fake(listOf(part(0, 200_000), part(100_000, 300_000), part(250_000, 400_000))), log = {})
        assertArrayEquals(video, drain(src, video.size))
    }

    @Test
    fun withoutAJoinPointTheNewDataIsPassedOnAsItCame() {
        val other = Random(2).nextBytes(50_000)
        val src = LiveTsDataSource(Fake(listOf(part(0, 100_000), other)), log = {})
        assertArrayEquals(part(0, 100_000) + other, drain(src, 150_000))
    }

    /** Live pause reads ahead of the player, so it meets the provider's end again and again before there is more. */
    @Test
    fun reconnectsWithNothingNewDontEndAPatientStream() {
        val same = listOf(part(0, 100_000)) + List(4) { part(20_000, 100_000) } // the provider's buffer, not the stream from its start
        assertEquals(400_000, drain(LiveTsDataSource(Fake(same + listOf(part(0, 400_000))), retries = 6, log = {}), 400_000).size)
        assertEquals(100_000, drain(LiveTsDataSource(Fake(same + listOf(part(0, 400_000))), log = {}), 400_000).size)
    }

    @Test
    fun aReconnectThatCarriesOnIsNotAFailure() {
        // Every connection ends as soon as it has passed on its little bit more.
        val src = LiveTsDataSource(Fake((1..8).map { part(0, it * 50_000) }), log = {})
        assertArrayEquals(video, drain(src, video.size))
    }

    /** #234: a dead channel served as the same short file on every connection ends, so a merged channel can move on. */
    @Test
    fun theSameFileOnEveryConnectionEnds() {
        val fake = Fake(List(10) { part(0, 100_000) } + listOf(part(0, 400_000)))
        assertEquals(100_000, drain(LiveTsDataSource(fake, retries = 8, log = {}), 400_000).size)
        assertTrue(fake.opens <= 4)
    }

    @Test
    fun givesUpWhenReconnectsKeepFailing() {
        val fake = Fake(listOf(part(0, 10_000), null, null, null, null, null))
        val got = drain(LiveTsDataSource(fake, log = {}), 1_000_000)
        assertEquals(10_000, got.size)
        assertTrue(fake.opens <= 5)
    }

    /** Reddit, 19 Dec: 203 bytes of text on every connection were reconnected to for ever. */
    @Test
    fun aShortTextInsteadOfVideoIsReportedAtOnce() {
        fun error(body: String): Pair<Int, IOException?> {
            val up = Fake(List(9) { body.toByteArray() }); val src = LiveTsDataSource(up, log = {})
            src.open(DataSpec(Uri.parse("http://x/live/1.ts")))
            val e = runCatching { val b = ByteArray(1000); while (true) src.read(b, 0, b.size) }.exceptionOrNull() as? IOException
            return up.opens to e
        }
        val refusal = error("Too many connections for user bob: http://host/live/bob/secret/1.ts?token=abc".padEnd(203))
        assertEquals(1, refusal.first)
        (refusal.second as NotTsException).let { e ->
            assertEquals(false, e.isPlaylist)
            assertEquals(true, "Too many connections" in e.message!!)
            listOf("secret", "abc", "host").forEach { assertEquals(it, false, it in e.message!!) }
        }
        assertEquals(true, (error("#EXTM3U\n#EXTINF:10,\n/hls/1_1.ts\n").second as NotTsException).isPlaylist)
    }

    @Test
    fun aShortVideoReplyIsStillAStream() {
        val ts = ByteArray(188 * 4) { if (it % 188 == 0) 0x47 else 1 }
        val up = Fake(List(20) { ts })
        drain(LiveTsDataSource(up, log = {}), 100_000)
        assertTrue(up.opens > 1)
    }

    /** 19 Dec: switching while the old channel reconnected left it reconnecting, so the login's one connection was taken (409). */
    @Test
    fun aChannelLeftWhileItReconnectsOpensNothingMore() {
        var opens = 0
        val up = object : DataSource by Fake(emptyList()) {
            override fun open(dataSpec: DataSpec): Long { if (++opens == 2) throw java.io.InterruptedIOException("thread interrupted"); return 0 }
            private var sent = false
            override fun read(buffer: ByteArray, offset: Int, length: Int) = if (sent) C.RESULT_END_OF_INPUT else { sent = true; part(0, 8_000).copyInto(buffer, offset); 8_000 }
        }
        assertEquals(8_000, drain(LiveTsDataSource(up, log = {}), 100_000).size)
        assertEquals(2, opens)
    }

    @Test
    fun aReadTimeoutStillReconnects() {
        var opens = 0
        val up = object : DataSource by Fake(emptyList()) {
            private var pos = 0
            override fun open(dataSpec: DataSpec): Long { opens++; pos = 0; return 0 }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (pos >= opens * 8_000) throw java.net.SocketTimeoutException()
                return part(pos, pos + 8_000).copyInto(buffer, offset).let { pos += 8_000; 8_000 }
            }
        }
        assertArrayEquals(part(0, 16_000), drain(LiveTsDataSource(up, log = {}), 16_000))
    }

    @Test
    fun aChannelLeftWhileItsNewConnectionOpensReadsNoneOfIt() {
        lateinit var src: LiveTsDataSource
        var opens = 0; var readsAfterClose = 0
        val up = object : DataSource by Fake(emptyList()) {
            private var sent = false
            override fun open(dataSpec: DataSpec): Long { if (++opens == 2) src.close(); return 0 }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (opens == 2) { readsAfterClose++; return C.RESULT_END_OF_INPUT }
                return if (sent) C.RESULT_END_OF_INPUT else { sent = true; part(0, 8_000).copyInto(buffer, offset); 8_000 }
            }
        }
        src = LiveTsDataSource(up, log = {})
        drain(src, 100_000)
        assertEquals(0, readsAfterClose)
    }

    @Test
    fun theHlsFormOfALink() {
        assertEquals("http://h/live/u/p/7.m3u8", m3u8Link("http://h/live/u/p/7.ts"))
        assertEquals("http://h/a.ts/7.m3u8?t=1|User-Agent=x", m3u8Link("http://h/a.ts/7.ts?t=1|User-Agent=x"))
    }
}
