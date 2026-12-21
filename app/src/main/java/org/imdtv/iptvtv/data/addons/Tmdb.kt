package org.imdtv.iptvtv.data.addons

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Add-ons › TMDB: a movie's or series' own TMDB score, looked up with the user's own key. */
@Entity(tableName = "tmdb_score")
data class TmdbScoreEntity(
    /** "MOVIE|title|year" (year may be empty). */
    @PrimaryKey val key: String,
    /** null = TMDB has no match or too few votes. */
    val score: Double?,
    val tmdbId: Long?,
    val fetchedAt: Long,
)

@Dao
interface TmdbDao {
    @Query("SELECT * FROM tmdb_score WHERE `key` = :key") suspend fun get(key: String): TmdbScoreEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(row: TmdbScoreEntity)
}

/** What the key check or a lookup says about the key, for the settings status row. */
enum class TmdbStatus { OK, REFUSED, BUSY, OFFLINE }

/** TMDB said no (401 bad key, 429 too many asks): not cached, so the next page open asks again. */
class TmdbRefused(val status: TmdbStatus) : Exception(status.name)

data class TmdbMatch(val score: Double?, val id: Long?)

class TmdbClient(private val http: OkHttpClient, private val base: HttpUrl = "https://api.themoviedb.org/".toHttpUrl()) {
    private val json = Json { ignoreUnknownKeys = true }

    /** The first result's score (one decimal) when it has at least [MIN_VOTES] votes; throws [TmdbRefused] or an IO error. */
    suspend fun search(key: String, series: Boolean, title: String, year: Int?): TmdbMatch {
        val url = base.newBuilder().addPathSegments(if (series) "3/search/tv" else "3/search/movie")
            .addQueryParameter("query", title)
            .apply { if (year != null) addQueryParameter(if (series) "first_air_date_year" else "year", "$year") }.build()
        val first = json.parseToJsonElement(get(key, url)).jsonObject["results"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: return TmdbMatch(null, null)
        val votes = first["vote_count"]?.jsonPrimitive?.longOrNull ?: 0
        val avg = first["vote_average"]?.jsonPrimitive?.doubleOrNull
        return TmdbMatch(avg?.takeIf { votes >= MIN_VOTES }?.let { Math.round(it * 10) / 10.0 }, first["id"]?.jsonPrimitive?.longOrNull)
    }

    /** Whether TMDB takes the key (the settings status row). */
    suspend fun check(key: String): TmdbStatus =
        runCatching { get(key, base.newBuilder().addPathSegments("3/configuration").build()); TmdbStatus.OK }
            .getOrElse { (it as? TmdbRefused)?.status ?: TmdbStatus.OFFLINE }

    private suspend fun get(key: String, url: HttpUrl): String = withContext(Dispatchers.IO) {
        val k = key.trim()
        // A v4 read token is a JWT ("eyJ…"); anything else is a v3 key.
        val req = if (k.startsWith("eyJ")) Request.Builder().url(url).header("Authorization", "Bearer $k")
                  else Request.Builder().url(url.newBuilder().addQueryParameter("api_key", k).build())
        http.newCall(req.header("Accept", "application/json").build()).execute().use { r ->
            when {
                r.code == 401 -> throw TmdbRefused(TmdbStatus.REFUSED)
                r.code == 429 -> throw TmdbRefused(TmdbStatus.BUSY)
                // The message only: the URL holds the key.
                !r.isSuccessful -> throw java.io.IOException("TMDB HTTP ${r.code}")
            }
            r.body?.string().orEmpty()
        }
    }

    companion object { const val MIN_VOTES = 10L }
}

/** Scores with a cache: a score is kept 7 days, a miss 1 day. Never throws; [status] keeps the last answer about the key. */
class TmdbRatings(private val client: TmdbClient, private val dao: TmdbDao, private val now: () -> Long = System::currentTimeMillis) {
    val status = kotlinx.coroutines.flow.MutableStateFlow<TmdbStatus?>(null)
    // A screen of posters asks at once: a few lookups at a time, and none more with a key TMDB has refused.
    private val gate = kotlinx.coroutines.sync.Semaphore(4)
    @Volatile private var refused: String? = null

    suspend fun score(key: String, series: Boolean, name: String, year: Int?): Double? {
        if (key.isBlank()) return null
        val title = org.imdtv.iptvtv.data.source.subtitleQuery(name).ifBlank { return null }
        val y = YEAR.find(name)?.groupValues?.get(1)?.toInt() ?: year
        val k = "${if (series) "SERIES" else "MOVIE"}|${title.lowercase()}|${y ?: ""}"
        suspend fun cached() = dao.get(k)?.takeIf { now() - it.fetchedAt < (if (it.score != null) HIT_MS else MISS_MS) }
        cached()?.let { return it.score }
        if (key == refused) return null
        return gate.withPermit {
            cached()?.let { return@withPermit it.score } // the same title on another row, fetched meanwhile
            runCatching { client.search(key, series, title, y) }
                .onSuccess { m -> status.value = TmdbStatus.OK; dao.put(TmdbScoreEntity(k, m.score, m.id, now())) }
                .onFailure { status.value = (it as? TmdbRefused)?.status ?: TmdbStatus.OFFLINE; if (status.value == TmdbStatus.REFUSED) refused = key
                    android.util.Log.i("IptvTmdb", "No TMDB score: ${it.javaClass.simpleName}") }
                .getOrNull()?.score
        }
    }

    companion object {
        private val YEAR = Regex("[(\\[]((?:19|20)\\d{2})[)\\]]")
        const val HIT_MS = 7 * 86_400_000L
        const val MISS_MS = 86_400_000L
    }
}
