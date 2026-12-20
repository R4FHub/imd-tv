package org.imdtv.iptvtv.recording

import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.db.AppDatabase
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.db.ProviderEntity
import org.imdtv.iptvtv.data.db.ProviderType
import org.imdtv.iptvtv.data.source.DispatcharrAccess
import org.imdtv.iptvtv.data.source.DispatcharrApi
import org.imdtv.iptvtv.data.source.DispatcharrHttp
import org.imdtv.iptvtv.data.source.UiMessage
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** The server was asked and couldn't do it: shown as a notice, and nothing is recorded on the box instead. */
class ServerRecordError(override val resId: Int, override val args: List<Any> = emptyList()) : IOException("Dispatcharr recording failed"), UiMessage

/**
 * Recordings of a keyed Dispatcharr playlist's channels are made by the Dispatcharr server. Each one is mirrored in a
 * [RecordingEntity] with [RecordingEntity.serverId], which nothing local records, arms or counts.
 */
class ServerRecorder(private val db: AppDatabase, private val apiFor: (ProviderEntity) -> DispatcharrApi?) {
    private val dao = db.recordingDao()
    /** A key the server refused, or a user without recording rights, by playlist: its channels record on the box. Memory only. */
    private val refused = ConcurrentHashMap<Long, DispatcharrAccess>()
    /** Channel uuid → the API's channel id, by playlist; dropped by [forgetChannels] after a playlist update. */
    private val ids = ConcurrentHashMap<Long, Map<String, Int>>()

    private suspend fun keyed(providerId: Long) = db.providerDao().get(providerId)?.takeIf { it.type == ProviderType.DISPATCHARR && !it.password.isNullOrBlank() }

    suspend fun serves(ch: ChannelEntity): Boolean = keyed(ch.providerId) != null && !refused.containsKey(ch.providerId)

    /** The playlist's channels may have changed on the server: look their ids up again next time. A new key is tried again too. */
    fun forgetChannels(providerId: Long) { ids.remove(providerId); refused.remove(providerId) }

    /** Runs [f] against [p]'s server: null = the box should do it (no key, or the server refused the key). */
    private suspend fun <T> onServer(p: ProviderEntity, f: suspend (DispatcharrApi) -> T): T? {
        val api = apiFor(p) ?: return null
        return try { f(api) } catch (e: DispatcharrHttp) {
            when (e.code) {
                401 -> { refused[p.id] = DispatcharrAccess.KEY_REFUSED; null }
                403 -> { refused[p.id] = DispatcharrAccess.NO_RECORDINGS; null }
                else -> throw ServerRecordError(R.string.dis_unreachable)
            }
        } catch (e: ServerRecordError) { throw e } catch (e: IOException) { throw ServerRecordError(R.string.dis_unreachable) }
    }

    /** The API's id for [ch] (its M3U link ends in the channel's uuid); looked up again once when it isn't known. */
    private suspend fun channelId(p: ProviderEntity, api: DispatcharrApi, ch: ChannelEntity): Int {
        val uuid = ch.streamUrl.trimEnd('/').substringAfterLast('/')
        ids[p.id]?.get(uuid)?.let { return it }
        return api.channelIds().also { ids[p.id] = it }[uuid] ?: throw ServerRecordError(R.string.dis_unreachable)
    }

    /** Schedules [row] on the server and keeps its mirror: null = record it on the box. */
    suspend fun record(row: RecordingEntity, ch: ChannelEntity): RecordingEntity? {
        val p = keyed(ch.providerId)?.takeIf { !refused.containsKey(it.id) } ?: return null
        return onServer(p) { api ->
            val id = api.record(channelId(p, api, ch), row.scheduledStart, row.scheduledEnd)
            val started = row.scheduledStart <= System.currentTimeMillis()
            row.copy(serverId = id, location = api.fileUrl(id), status = if (started) RecStatus.RECORDING else RecStatus.SCHEDULED,
                actualStart = if (started) row.scheduledStart else null).let { it.copy(id = dao.insert(it)) }
        }
    }

    /** Series record on [ch]: a series rule on the server (true), or false = the box keeps the rule. */
    suspend fun seriesRule(ch: ChannelEntity, title: String): Boolean {
        val p = keyed(ch.providerId)?.takeIf { !refused.containsKey(it.id) } ?: return false
        return onServer(p) { api -> api.seriesRule(ch.tvgId.orEmpty(), title, channelId(p, api, ch)); true } ?: false
    }

    suspend fun removeSeriesRule(rule: RecordRuleEntity) {
        val p = keyed(rule.providerId) ?: return
        val ch = rule.channelId?.let { db.channelDao().get(it) } ?: return
        onServer(p) { it.removeSeriesRule(ch.tvgId.orEmpty(), rule.text) }
    }

    /** Cancel or delete: gone on the server, then here. A failed call keeps the row and says why (thrown). */
    suspend fun remove(r: RecordingEntity) {
        val sid = r.serverId ?: return
        val p = keyed(r.providerId)
        if (p != null) try { apiFor(p)?.delete(sid) } catch (e: DispatcharrHttp) {
            if (e.code != 404) throw ServerRecordError(if (e.code == 401) R.string.dis_key_refused else if (e.code == 403) R.string.dis_no_recordings else R.string.dis_unreachable)
        } catch (e: IOException) { throw ServerRecordError(R.string.dis_unreachable) }
        dao.delete(r.id)
    }
}
