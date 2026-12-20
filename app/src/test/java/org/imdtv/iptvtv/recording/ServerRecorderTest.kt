package org.imdtv.iptvtv.recording

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.imdtv.iptvtv.data.db.AppDatabase
import org.imdtv.iptvtv.data.db.CategoryEntity
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.db.ProviderEntity
import org.imdtv.iptvtv.data.db.ProviderType
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.model.StreamFormat
import org.imdtv.iptvtv.data.repo.GuideProgramme
import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.data.source.DispatcharrApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ServerRecorderTest {
    private lateinit var db: AppDatabase
    private val server = MockWebServer()
    private val now = System.currentTimeMillis()
    private val MIN = 60_000L
    private val armed = mutableListOf<Long>(); private val started = mutableListOf<Long>()

    @Before fun setUp() {
        server.start()
        db = androidx.room.Room.inMemoryDatabaseBuilder(androidx.test.core.app.ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
    }
    @After fun tearDown() { db.close(); server.shutdown() }

    private val base get() = server.url("/").toString().trimEnd('/')
    private fun ok(body: String) = server.enqueue(MockResponse().setBody(body))
    private fun code(c: Int) = server.enqueue(MockResponse().setResponseCode(c))
    private val recorder by lazy { ServerRecorder(db) { p -> p.password?.let { DispatcharrApi(p.url, it, OkHttpClient(), Json { ignoreUnknownKeys = true }) } } }

    private fun TestScope.repo() = RecordingRepository(db, settings = { AppSettings(recordingOn = true) }, arm = { armed += it.id }, disarm = {},
        limitOf = { null }, storedLimit = { null }, activeProviderId = { null }, startService = { started += it }, stopService = {}, stopPlayer = {},
        watching = { false }, scope = this, now = { now }, server = recorder)

    private suspend fun channel(key: String? = "k1", uuid: String = "abc-uuid"): ChannelEntity {
        val p = db.providerDao().insert(ProviderEntity(name = "d", type = ProviderType.DISPATCHARR, url = base, username = null, password = key,
            userAgent = null, streamFormat = StreamFormat.TS, epgOverrideUrls = emptyList(), lastSync = null))
        db.categoryDao().upsert(listOf(CategoryEntity(providerId = p, kind = Kind.LIVE, remoteId = "c", name = "c")))
        val cat = db.categoryDao().byRemoteIds(p, Kind.LIVE).single().id
        db.channelDao().upsert(listOf(ChannelEntity(providerId = p, categoryId = cat, remoteId = "1", name = "News 24", logo = null,
            number = 7, tvgId = "news.uk", streamUrl = "$base/proxy/ts/stream/$uuid")))
        return db.channelDao().byProvider(p).single()
    }
    private fun prog(start: Long, stop: Long) = GuideProgramme("Match", "d", null, start, stop)
    private suspend fun rows() = db.recordingDao().withStatus(*RecStatus.entries.toTypedArray()) + db.providerDao().all().flatMap { db.recordingDao().serverRows(it.id) }

    @Test fun recordNowGoesToTheServer() = runTest {
        val r = repo(); val ch = channel()
        ok("""[{"id":12,"uuid":"abc-uuid"}]"""); ok("""{"id":44}""")
        r.recordNow(ch, "News 24", prog(now - 10 * MIN, now + 20 * MIN))
        assertEquals("/api/channels/channels/", server.takeRequest().path)
        val post = server.takeRequest()
        assertEquals("/api/channels/recordings/", post.path); assertTrue(post.body.readUtf8().contains("\"channel\":12"))
        val row = rows().single()
        assertEquals(44, row.serverId); assertEquals("$base/api/channels/recordings/44/file/", row.location)
        assertTrue(armed.isEmpty() && started.isEmpty())
    }

    @Test fun refusedKeyRecordsOnTheBox() = runTest {
        val r = repo(); val ch = channel()
        code(401)
        r.recordNow(ch, "News 24", prog(now - 10 * MIN, now + 20 * MIN))
        val row = rows().single()
        assertNull(row.serverId); assertEquals(listOf(row.id), started)
        assertEquals(false, recorder.serves(ch)) // and the next one goes straight to the box
    }

    @Test fun noKeyRecordsOnTheBox() = runTest {
        val r = repo(); val ch = channel(key = null)
        r.schedule(ch, "News 24", prog(now + 60 * MIN, now + 90 * MIN))
        assertNull(rows().single().serverId); assertEquals(1, armed.size); assertEquals(0, server.requestCount)
    }

    @Test fun unknownChannelGivesNotice() = runTest {
        val r = repo(); val ch = channel(uuid = "gone")
        ok("""[{"id":12,"uuid":"abc-uuid"}]""")
        r.schedule(ch, "News 24", prog(now + 60 * MIN, now + 90 * MIN))
        assertTrue(rows().isEmpty()); assertTrue(armed.isEmpty())
        assertEquals(org.imdtv.iptvtv.R.string.dis_unreachable, (r.prompt.value as Prompt.Notice).res)
    }

    @Test fun cancelDeletesOnTheServer() = runTest {
        val r = repo(); val ch = channel()
        ok("""[{"id":12,"uuid":"abc-uuid"}]"""); ok("""{"id":44}""")
        r.schedule(ch, "News 24", prog(now + 60 * MIN, now + 90 * MIN))
        code(204)
        r.cancel(rows().single().id)
        server.takeRequest(); server.takeRequest()
        val del = server.takeRequest()
        assertEquals("DELETE", del.method); assertEquals("/api/channels/recordings/44/", del.path)
        assertTrue(rows().isEmpty())
    }

    @Test fun failedDeleteKeepsTheRow() = runTest {
        val r = repo(); val ch = channel()
        ok("""[{"id":12,"uuid":"abc-uuid"}]"""); ok("""{"id":44}""")
        r.schedule(ch, "News 24", prog(now + 60 * MIN, now + 90 * MIN))
        code(500)
        r.delete(rows().single().id) { error("no file to delete here") }
        assertEquals(1, rows().size)
        assertEquals(org.imdtv.iptvtv.R.string.dis_unreachable, (r.prompt.value as Prompt.Notice).res)
    }

    @Test fun seriesPickMakesServerRule() = runTest {
        val r = repo(); val ch = channel()
        val rules = RecordRules(db, r, recordingOn = { true }, airings = { emptyList() }, programmes = { _, _, _ -> emptyList() }, nameOf = { it.name })
        ok("""[{"id":12,"uuid":"abc-uuid"}]"""); ok("{}"); ok("{}")
        rules.save(RecordRuleEntity(providerId = ch.providerId, text = "Match", keyword = false, channelId = ch.id, anyChannel = false))
        server.takeRequest()
        assertEquals("/api/channels/series-rules/", server.takeRequest().path)
        assertEquals("/api/channels/series-rules/evaluate/", server.takeRequest().path)
        assertTrue(db.recordRuleDao().all().single().server)
        assertTrue(rows().isEmpty() && armed.isEmpty())
    }
}
