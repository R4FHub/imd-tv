package org.imdtv.iptvtv.recording

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.imdtv.iptvtv.data.db.AppDatabase
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.db.ProviderEntity
import org.imdtv.iptvtv.data.repo.GuideProgramme
import org.imdtv.iptvtv.data.search.GuideHit
import java.time.Instant
import java.time.ZoneId

/** Records programmes by itself (#219): a series (title equal to [text]) or a keyword (title has its words). */
@Entity(tableName = "record_rule", indices = [Index("providerId")],
    foreignKeys = [ForeignKey(entity = ProviderEntity::class, parentColumns = ["id"], childColumns = ["providerId"], onDelete = ForeignKey.CASCADE)])
data class RecordRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerId: Long,
    val text: String,
    val keyword: Boolean,
    /** The channel a series was picked on; with [anyChannel] only the first choice among airings at the same time. */
    val channelId: Long?,
    val anyChannel: Boolean,
    /** Category ids, comma-separated; empty = all. */
    val categoryIds: String = "",
) {
    val categories: Set<Long> get() = categoryIds.split(',').mapNotNullTo(HashSet()) { it.toLongOrNull() }
}

/** An episode the user cancelled or deleted: its rule doesn't bring it back. */
@Entity(tableName = "record_seen", primaryKeys = ["ruleId", "episode"],
    foreignKeys = [ForeignKey(entity = RecordRuleEntity::class, parentColumns = ["id"], childColumns = ["ruleId"], onDelete = ForeignKey.CASCADE)])
data class RecordSeenEntity(val ruleId: Long, val episode: String)

@Dao
interface RecordRuleDao {
    @Upsert suspend fun upsert(r: RecordRuleEntity): Long
    @Query("SELECT * FROM record_rule ORDER BY text COLLATE NOCASE") fun observe(): Flow<List<RecordRuleEntity>>
    @Query("SELECT * FROM record_rule ORDER BY id") suspend fun all(): List<RecordRuleEntity>
    @Query("DELETE FROM record_rule WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT episode FROM record_seen WHERE ruleId = :ruleId") suspend fun seen(ruleId: Long): List<String>
    /** Nothing to remember once the rule is gone. */
    @Query("INSERT OR IGNORE INTO record_seen (ruleId, episode) SELECT :ruleId, :episode WHERE EXISTS (SELECT 1 FROM record_rule WHERE id = :ruleId)")
    suspend fun markSeen(ruleId: Long, episode: String)
}

private fun norm(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")

/**
 * Which episode this is: by its number, else its description, else only its start time (so it's never taken for a repeat).
 * [general]: descriptions that say nothing about the episode, see [generalDescriptions].
 */
fun episodeKey(title: String, episodeNum: String?, desc: String?, start: Long, general: Set<String> = emptySet()): String =
    norm(title) + "|" + when {
        episodeNum != null && episodeNum.any { it.isDigit() } -> norm(episodeNum)
        !desc.isNullOrBlank() && norm(desc) !in general -> norm(desc)
        else -> "@$start"
    }

/** Descriptions one title shows on three or more days ("The latest news."): they don't tell its episodes apart. */
fun generalDescriptions(ps: List<GuideProgramme>, zone: ZoneId = ZoneId.systemDefault()): Set<String> =
    ps.filter { !it.desc.isNullOrBlank() }.groupBy { norm(it.title) to norm(it.desc!!) }
        .filterValues { l -> l.distinctBy { Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate() }.size >= 3 }.keys.mapTo(HashSet()) { it.second }

/** The waiting or running recordings that overlap more channels than their login's stream limit allows (null = unknown). */
fun overLimit(rows: List<RecordingEntity>, limit: (providerId: Long) -> Int?): Set<Long> = rows.filter { r ->
    val max = limit(r.providerId) ?: return@filter false
    val over = rows.filter { it.providerId == r.providerId && it.scheduledStart < r.scheduledEnd && it.scheduledEnd > r.scheduledStart }
    over.any { o ->
        val t = maxOf(o.scheduledStart, r.scheduledStart)
        over.filter { it.scheduledStart <= t && it.scheduledEnd > t }.distinctBy { it.channelId }.size > max
    }
}.mapTo(HashSet()) { it.id }

/** Got nothing, or only a part because something went wrong: a later repeat is worth recording. */
private val RecordingEntity.incomplete get() = status == RecStatus.FAILED || status == RecStatus.MISSED || status == RecStatus.SKIPPED ||
    status == RecStatus.STOPPED && statusReason != null

/** Turns the rules into scheduled recordings: after each guide update, at the app's start and when a rule is saved. */
class RecordRules(
    private val db: AppDatabase,
    private val recordings: RecordingRepository,
    private val recordingOn: suspend () -> Boolean,
    /** The guide's coming programmes with all of [RecordRuleEntity.text]'s words in the title, where the rule looks. */
    private val airings: suspend (RecordRuleEntity) -> List<GuideHit>,
    private val programmes: suspend (ChannelEntity, from: Long, to: Long) -> List<GuideProgramme>,
    private val nameOf: suspend (ChannelEntity) -> String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.recordRuleDao()
    private val lock = Mutex()

    fun observe(): Flow<List<RecordRuleEntity>> = dao.observe()

    suspend fun save(r: RecordRuleEntity) {
        lock.withLock {
            // Changed: what it had waiting is worked out again.
            if (r.id != 0L) forgetWaiting(r.id)
            else if (dao.all().any { it.copy(id = 0) == r }) return // the same rule twice
            dao.upsert(r)
        }
        apply()
    }

    suspend fun delete(id: Long) = lock.withLock { forgetWaiting(id); dao.delete(id) }

    private suspend fun forgetWaiting(ruleId: Long) =
        db.recordingDao().withStatus(RecStatus.SCHEDULED).filter { it.ruleId == ruleId }.forEach { recordings.forget(it.id) }

    suspend fun apply() = lock.withLock {
        if (!recordingOn()) return
        followGuide()
        dao.all().forEach { schedule(it) }
    }

    private suspend fun schedule(rule: RecordRuleEntity) {
        val t = now()
        val hits = airings(rule).filter { it.p.start > t && it.p.start < t + AHEAD && (rule.keyword || norm(it.p.title) == norm(rule.text)) }
        if (hits.isEmpty()) return
        val general = generalDescriptions(hits.map { it.p })
        val seen = dao.seen(rule.id).toSet()
        val rows = db.recordingDao().withStatus(*RecStatus.entries.toTypedArray()).toMutableList()
        val taken = rows.filter { !it.incomplete }.mapTo(HashSet()) { it.episode(general) }
        var room = minOf(PER_RULE - rows.count { it.status == RecStatus.SCHEDULED && it.ruleId == rule.id },
            IN_ALL - rows.count { it.status == RecStatus.SCHEDULED && it.ruleId != null })
        val episodes = hits.groupBy { episodeKey(it.p.title, it.p.episodeNum, it.p.desc, it.p.start, general) }
        for ((key, all) in episodes) {
            if (room <= 0) break // shortcut: the rest wait for a later run, which comes with every guide update
            if (key in taken || key in seen) continue
            val options = all.filter { h -> rows.none { it.channelId == h.ch.id && it.programmeStart == h.p.start } }
                .sortedWith(compareBy({ it.p.start }, { it.ch.id != rule.channelId }))
            val waiting = rows.filter { it.status == RecStatus.SCHEDULED || it.status == RecStatus.RECORDING }
            val pick = options.firstOrNull { h -> !recordings.wouldBeOver(h.ch, h.p, waiting) } ?: options.firstOrNull() ?: continue
            rows += recordings.add(pick.ch, nameOf(pick.ch), pick.p, rule.id, key)
            room--
        }
    }

    private fun RecordingEntity.episode(general: Set<String>) = episodeKey ?: episodeKey(title, episodeNum, description, programmeStart ?: scheduledStart, general)

    /** A waiting recording whose programme moved in the guide (same channel and episode, up to 3 hours) moves with it. */
    private suspend fun followGuide() {
        val rows = db.recordingDao().withStatus(RecStatus.SCHEDULED)
        for (r in rows) {
            val at = r.programmeStart ?: continue
            val ch = r.channelId?.let { db.channelDao().get(it) } ?: continue
            val same = programmes(ch, at - MOVED, at + MOVED).filter { it.title == r.title && it.desc == r.description && it.episodeNum == r.episodeNum }
            if (same.isEmpty() || same.any { it.start == at }) continue
            val p = same.filter { it.start > now() && kotlin.math.abs(it.start - at) <= MOVED && rows.none { o -> o.channelId == r.channelId && o.programmeStart == it.start } }
                .minByOrNull { kotlin.math.abs(it.start - at) } ?: continue
            recordings.move(r, p)
        }
    }

    private companion object {
        const val AHEAD = 7 * 86_400_000L
        const val MOVED = 3 * 3_600_000L
        // Android allows an app 500 alarms, and each waiting recording has two.
        const val PER_RULE = 50
        const val IN_ALL = 150
    }
}
