package org.imdtv.iptvtv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.imdtv.iptvtv.data.source.uiText
import org.imdtv.iptvtv.R
import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.imdtv.iptvtv.IptvApp
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import org.imdtv.iptvtv.data.catalogue.displayName
import org.imdtv.iptvtv.data.catalogue.parseStripList
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.db.ProviderEntity
import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.data.db.ProviderType
import org.imdtv.iptvtv.data.model.StreamFormat
import org.imdtv.iptvtv.data.source.XtreamAuthException
import org.imdtv.iptvtv.ui.vod.VodItem
import org.imdtv.iptvtv.ui.vod.item
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.work.EpgRefreshWorker

sealed interface Screen {
    data object Loading : Screen
    /** Add a playlist, or edit [editId]. */
    data class Setup(val editId: Long? = null) : Screen
    data class Settings(val group: org.imdtv.iptvtv.ui.settings.SettingsGroup = org.imdtv.iptvtv.ui.settings.SettingsGroup.PLAYLISTS) : Screen
    data object Live : Screen
    /** 1.3: the glass themes' Home tab. */
    data object Home : Screen
    data object Vod : Screen
    data object Search : Screen
    data class Detail(val item: VodItem) : Screen
    /** [recordingId]: a recording is playing; its position is saved on Back. */
    data class Player(val title: String, val live: Boolean, val recordingId: Long? = null) : Screen
    data object Recordings : Screen
    data object Sports : Screen
    data class SportsMatch(val game: org.imdtv.iptvtv.data.sports.Game) : Screen
    /** #65: up to four live channels at once (AppViewModel.multi). */
    data object MultiWatch : Screen
}

enum class RootBack { FOCUS_MENU, SHOW_HINT, EXIT }

/**
 * Back at a root screen: first press jumps to the top menu, the next shows the exit prompt, the one after exits.
 * With [confirmExit] off, Back at a root exits at once.
 */
fun rootBack(top: Screen, menuFocused: Boolean, hintShowing: Boolean, confirmExit: Boolean) = when {
    !confirmExit || (top != Screen.Live && top != Screen.Home && top != Screen.Vod && top != Screen.Search && top != Screen.Recordings && top != Screen.Sports) -> RootBack.EXIT
    !menuFocused -> RootBack.FOCUS_MENU
    !hintShowing -> RootBack.SHOW_HINT
    else -> RootBack.EXIT
}

/** The screens at launch; the Player's title is filled in once the channel has loaded. */
fun startStack(hasProvider: Boolean, s: AppSettings, lastChannelExists: Boolean): List<Screen> = when {
    !hasProvider -> listOf(Screen.Setup())
    s.lastChannelOnStart && s.lastLiveChannelId != null && lastChannelExists -> listOf(Screen.Live, Screen.Player("", live = true))
    s.homePage -> listOf(Screen.Home)
    else -> listOf(Screen.Live)
}

/** What the loading screen is for. */
enum class FormJob { ADD, EDIT, RESTORE, FOLLOW }

/**
 * The add / edit playlist form: [load] while it imports ([busy]), then [countries] to show and [popular] channels to pick favourites from (adding),
 * then [result]. These say what is being imported themselves: the form may have been left and opened for another playlist.
 */
data class FormState(
    val busy: Boolean = false, val error: String? = null, val load: LoadState? = null, val result: org.imdtv.iptvtv.data.repo.SyncResult? = null,
    val countries: List<org.imdtv.iptvtv.data.db.CountryCount>? = null,
    val popular: List<org.imdtv.iptvtv.data.catalogue.PopularCountry>? = null, val favourites: Int = 0,
    val job: FormJob = FormJob.ADD, val notice: String? = null, val name: String = "", val m3u: Boolean = false, val guide: Boolean = true, val providerId: Long? = null,
    /** The Dispatcharr key check failed ([error] says why): the form offers Save anyway. */
    val keyAnyway: Boolean = false,
)

/** Navigation stack, provider setup form and the shared player. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val c = (app as IptvApp).container
    private fun str(@androidx.annotation.StringRes id: Int, vararg a: Any): String = getApplication<Application>().getString(id, *a)
    val player get() = c.playerManager

    val stack = MutableStateFlow<List<Screen>>(listOf(Screen.Loading))
    val tab = MutableStateFlow(Tab.LIVE)
    val form = MutableStateFlow(FormState())
    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    /** Set once at launch when the app opens full screen on the last channel; the activity hands it to LiveViewModel. */
    val startChannel = MutableStateFlow<ChannelEntity?>(null)
    private var hasProvider = false

    init {
        // EPG schedule follows the interval setting (re-enqueued with UPDATE when it changes).
        viewModelScope.launch {
            c.settings.settings.map { it.epgUpdateIntervalHours }.distinctUntilChanged()
                .collect { EpgRefreshWorker.schedule(getApplication(), it) }
        }
        viewModelScope.launch {
            // One periodic run at the shorter interval; each playlist or server is synced only once its own interval is up.
            c.settings.settings.map { minOf(it.playlistUpdateHours, it.serverUpdateHours) }.distinctUntilChanged()
                .collect { org.imdtv.iptvtv.work.CatalogueSyncWorker.schedule(getApplication(), it) }
        }
        viewModelScope.launch {
            // Off: still collapse a backlog of queued runs left by 0.5.1 and older.
            EpgRefreshWorker.runNow(getApplication(), automatic = true, backlogOnly = !c.settings.settings.first().epgUpdateOnStart)
        }
        viewModelScope.launch {
            c.watchNext
            val link = homeCard.also { homeCard = null }
            val active = c.providerRepository.activeProviderId.first()
            hasProvider = active != null
            // A home screen card (#67): its channel plays, whatever Last channel on start says.
            val s = c.settings.settings.first().let { if (link == org.imdtv.iptvtv.home.WatchNext.LIVE) it.copy(lastChannelOnStart = true) else it }
            // Must belong to the active playlist: the id may be left over from one since switched or deleted.
            val last = s.lastLiveChannelId?.let { c.db.channelDao().get(it) }?.takeIf { it.providerId == active }
            val start = startStack(hasProvider, s, last != null)
            if (start.last() is Screen.Player && last != null) {
                startChannel.value = last
                stack.value = listOf(Screen.Live, Screen.Player(last.displayName(org.imdtv.iptvtv.data.catalogue.channelStrip(c.db.providerDao().get(last.providerId)?.nameStrip, s.removeNameSymbols, s.capitaliseNames)), live = true))
            } else {
                if (start == listOf(Screen.Home)) tab.value = Tab.HOME
                stack.value = start
            }
            val (kind, id) = org.imdtv.iptvtv.home.WatchNext.vodTarget(link) ?: return@launch
            val item = (if (kind == Kind.MOVIE) c.db.movieDao().byIds(listOf(id)).firstOrNull()?.item() else c.db.seriesDao().byIds(listOf(id)).firstOrNull()?.item())
            if (item != null && hasProvider) { tab.value = if (kind == Kind.MOVIE) Tab.MOVIES else Tab.SERIES; stack.value = listOf(Screen.Vod, Screen.Detail(item)) }
        }
    }

    /** #228: back after a while away (the TV switched off) on the guide or Home: "Last channel on start" plays it full screen, as a fresh start would. */
    fun lastChannelAfterAway() {
        val top = stack.value.last()
        if (top != Screen.Live && top != Screen.Home) return
        viewModelScope.launch {
            val s = c.settings.settings.first()
            if (!s.lastChannelOnStart) return@launch
            val last = s.lastLiveChannelId?.let { c.db.channelDao().get(it) }?.takeIf { it.providerId == c.providerRepository.activeProviderId.first() } ?: return@launch
            if (stack.value.last() != top) return@launch
            startChannel.value = last
            stack.value = stack.value + Screen.Player(last.displayName(org.imdtv.iptvtv.data.catalogue.channelStrip(c.db.providerDao().get(last.providerId)?.nameStrip, s.removeNameSymbols, s.capitaliseNames)), live = true)
        }
    }

    companion object {
        /** The home screen card the app was opened from, set by MainActivity before this is created. */
        @Volatile var homeCard: String? = null
    }

    private fun push(s: Screen) {
        // #142 Lock settings: the PIN first, remembered like a locked channel's (Ask for the PIN).
        if (s is Screen.Settings && settings.value.let { it.lockSettings && it.parentalOn && it.parentalPin != null }) viewModelScope.launch {
            if (c.parental.allow(true, "settings", 0, ask = true)) stack.value = stack.value + s
        } else stack.value = stack.value + s
    }

    fun selectTab(t: Tab) {
        if (pickingMulti && t != Tab.LIVE) { pickingMulti = false; dropTiles() } // gave up adding: the hidden tiles stop
        if (t == Tab.SETTINGS) { push(Screen.Settings()); return }
        // The live preview shouldn't keep playing behind Movies/Series (Home shows it too); Celestial Q shows it in its left column on every page (Sky Q).
        if (t != Tab.LIVE && t != Tab.HOME && settings.value.theme != org.imdtv.iptvtv.data.settings.ThemeId.CELESTIAL_Q) player.stop()
        tab.value = t
        stack.value = listOf(when (t) { Tab.HOME -> Screen.Home; Tab.LIVE -> Screen.Live; Tab.SEARCH -> Screen.Search; Tab.RECORDINGS -> Screen.Recordings; Tab.SPORTS -> Screen.Sports; else -> Screen.Vod })
    }

    fun addPlaylist() { resetForm(); push(Screen.Setup()) }

    /** An import left running in the background (an edit) keeps its progress. */
    private fun resetForm() { if (!form.value.busy) form.value = FormState() }

    fun editPlaylist(id: Long) { resetForm(); push(Screen.Setup(id)) }

    suspend fun provider(id: Long): ProviderEntity? = c.db.providerDao().get(id)

    fun open(item: VodItem) = push(Screen.Detail(item))

    /** Gamestation: an XMB Settings item opens Settings on that group. */
    fun openSettings(group: org.imdtv.iptvtv.ui.settings.SettingsGroup) = push(Screen.Settings(group))

    fun playFullScreen(title: String, live: Boolean) = push(Screen.Player(title, live))

    /** #71: the next episode took over the full-screen player. */
    fun retitlePlayer(title: String) { (stack.value.last() as? Screen.Player)?.let { stack.value = stack.value.dropLast(1) + it.copy(title = title) } }

    fun openMatch(g: org.imdtv.iptvtv.data.sports.Game) = push(Screen.SportsMatch(g))
    /** #144: channel search over the match page, so Back returns to it. */
    fun openSearch() = push(Screen.Search)

    /** A finished (or stopped) recording, from where it was left. */
    fun playRecording(r: org.imdtv.iptvtv.recording.RecordingEntity) {
        val location = r.location ?: return
        if (r.serverId == null) player.playRecording(location, r.positionMs)
        else viewModelScope.launch { player.playRecording(location, r.positionMs, org.imdtv.iptvtv.recording.recordingHeaders(r, c.db.providerDao().get(r.providerId)?.password)) }
        push(Screen.Player(r.title, live = false, recordingId = r.id))
    }

    /** #65 Multi-Watch's channels, kept until the app closes so more can be added from the player menu or SportsHub. */
    val multi = MutableStateFlow<List<org.imdtv.iptvtv.data.db.ChannelEntity>>(emptyList())

    /** #138 Multi-Watch tiles' players by channel: they outlive the screen while a channel is picked to add, so the others don't reconnect. */
    private val tiles = HashMap<Long, org.imdtv.iptvtv.player.PlayerManager>()
    fun tilePlayer(id: Long, make: () -> org.imdtv.iptvtv.player.PlayerManager) = tiles.getOrPut(id, make)
    /** Releases the tile players of channels not in [keep]. */
    fun dropTiles(keep: Set<Long> = emptySet()) { tiles.keys.filter { it !in keep }.forEach { tiles.remove(it)?.release() } }
    override fun onCleared() = dropTiles()

    /** Adds [ch] (a fifth replaces the last) and opens Multi-Watch; the main player lets go of its stream until it closes. */
    fun addToMulti(ch: org.imdtv.iptvtv.data.db.ChannelEntity) {
        multi.value = withMulti(multi.value, ch)
        dropTiles(multi.value.mapTo(HashSet()) { it.id })
        if (stack.value.last() != Screen.MultiWatch) { player.toBackground(); push(Screen.MultiWatch) }
    }

    fun removeFromMulti(ch: org.imdtv.iptvtv.data.db.ChannelEntity) {
        multi.value = multi.value.filter { it.id != ch.id }
        dropTiles(multi.value.mapTo(HashSet()) { it.id })
        if (multi.value.isEmpty() && stack.value.last() == Screen.MultiWatch && !multiPickerOpen) back() // the panel open: still choosing
    }

    /** #81: [ch] takes the main picture. */
    fun makeMultiMain(ch: org.imdtv.iptvtv.data.db.ChannelEntity) { multi.value = listOf(ch) + multi.value.filter { it.id != ch.id } }

    fun setMultiFrame(on: Boolean) { viewModelScope.launch { c.settings.update { it.copy(multiFrame = on) } } }
    fun setMultiPip(on: Boolean) { viewModelScope.launch { c.settings.update { it.copy(multiPip = on) } } }

    /** 1.3: Multi-Watch's channel panel is open (Home's card, the "+ Add a channel" tile, a tile's Add channel). */
    var multiPickerOpen by androidx.compose.runtime.mutableStateOf(false)

    /** Home's Multi-Watch card: Multi-Watch with its channel panel open, even with no channel in it yet. */
    fun openMultiWatch() {
        multiPickerOpen = true
        if (stack.value.last() != Screen.MultiWatch) { player.toBackground(); push(Screen.MultiWatch) }
    }

    /** #65 "Add channel" on a tile: the guide opens, and the next channel picked for full screen joins Multi-Watch instead. */
    var pickingMulti = false
        private set

    fun pickForMulti() {
        if (stack.value.last() != Screen.MultiWatch) return
        player.forgetResume()
        pickingMulti = true
        selectTab(Tab.LIVE)
    }

    /** The guide's full-screen pick while [pickingMulti]: true when it was taken for Multi-Watch. */
    fun takeMultiPick(ch: org.imdtv.iptvtv.data.db.ChannelEntity): Boolean {
        if (!pickingMulti) return false
        pickingMulti = false
        addToMulti(ch)
        return true
    }

    /** Back in the guide while picking: back to Multi-Watch without adding. */
    fun cancelMultiPick(): Boolean {
        if (!pickingMulti) return false
        pickingMulti = false
        if (multi.value.isEmpty()) return false
        player.toBackground(); push(Screen.MultiWatch)
        return true
    }

    /** Leaves Multi-Watch without playing the stream it paused (a tile's channel goes full screen next). */
    fun leaveMulti() {
        if (stack.value.last() != Screen.MultiWatch) return
        multiPickerOpen = false
        player.forgetResume()
        dropTiles()
        stack.value = leftMulti(stack.value)
    }

    /** Returns false at a root screen, so the activity can finish. */
    fun back(): Boolean {
        val top = stack.value.last()
        if (stack.value.size == 1) return false
        // Live full screen returns to the guide with the same stream still in the preview.
        if (top is Screen.Player && top.recordingId != null) {
            val p = player.player
            val at = p.currentPosition.takeIf { p.duration <= 0 || it < p.duration - 30_000 } ?: 0 // watched to the end: start over next time
            viewModelScope.launch { c.recordings.setPosition(top.recordingId, at) }
        }
        // #140: catch-up opened from the guide carries on in the preview until something else is picked.
        val keepCatchUp = top is Screen.Player && !top.live && top.recordingId == null && stack.value.getOrNull(stack.value.size - 2) == Screen.Live
        if (top is Screen.Player && !top.live && !keepCatchUp) player.stop()
        keptCatchUp = if (keepCatchUp) (top as Screen.Player) to player.playingUrl.value else null
        stack.value = stack.value.dropLast(1)
        if (top == Screen.MultiWatch) { multiPickerOpen = false; dropTiles(); player.toForeground() } // the stream it paused
        // A channel played from search: there is no preview to return to.
        if (top is Screen.Player && stack.value.last() == Screen.Search) player.stop()
        // Catch-up opened from live full screen: back to the live stream.
        if (top is Screen.Player && !top.live && (stack.value.last() as? Screen.Player)?.live == true) resumeLive()
        // Back from Settings on the first-run form: a restore there has added playlists, so go on to the guide (#37).
        if (top is Screen.Settings && stack.value == listOf(Screen.Setup())) viewModelScope.launch {
            if (c.providerRepository.activeProviderId.first() != null && stack.value == listOf(Screen.Setup())) done()
        }
        return true
    }

    /** #231: the catch-up still playing in the guide's preview after Back, and its link. */
    private var keptCatchUp: Pair<Screen.Player, String?>? = null

    /** The kept catch-up, if the player is still on it. */
    fun catchUpInPreview(): Boolean = keptCatchUp?.second?.let { it == player.playingUrl.value } == true

    /** Back to the kept catch-up full screen (hold Back in the guide). */
    fun reopenCatchUp() { keptCatchUp?.takeIf { catchUpInPreview() }?.let { stack.value = stack.value + it.first } }

    /** Set by the activity: plays the live channel again (see [back]). */
    var resumeLive: () -> Unit = {}

    /** A blank [name] keeps the automatic one: the URL's host. */
    fun save(type: ProviderType, url: String, username: String, password: String, epgUrls: String, userAgent: String, editing: ProviderEntity? = null, name: String = "", contentOff: String = "",
             keyChecked: Boolean = false) {
        val dispatcharr = type == ProviderType.DISPATCHARR
        val trimmed = if (dispatcharr) org.imdtv.iptvtv.data.source.dispatcharrBase(url) else url.trim().trimEnd('/')
        if (Uri.parse(trimmed).host.isNullOrEmpty()) {
            form.value = FormState(error = str(R.string.set_b_enter_full_url))
            return
        }
        if (type == ProviderType.STALKER && !org.imdtv.iptvtv.data.source.isValidMac(username)) {
            form.value = FormState(error = str(R.string.set_b_enter_mac_pairs))
            return
        }
        val key = password.trim()
        if (dispatcharr && !keyChecked && key.isNotEmpty() && key != editing?.password) {
            // A new or changed key is tried once before saving; what was typed stays in the form if it fails.
            viewModelScope.launch {
                val access = org.imdtv.iptvtv.data.source.DispatcharrApi(trimmed, key, c.iptvHttp, c.json).check()
                if (access == org.imdtv.iptvtv.data.source.DispatcharrAccess.OK) save(type, url, username, key, epgUrls, userAgent, editing, name, contentOff, keyChecked = true)
                else form.value = FormState(keyAnyway = true, error = str(when (access) {
                    org.imdtv.iptvtv.data.source.DispatcharrAccess.KEY_REFUSED -> R.string.dis_key_refused
                    org.imdtv.iptvtv.data.source.DispatcharrAccess.NO_RECORDINGS -> R.string.dis_no_recordings
                    else -> R.string.dis_unreachable
                }))
            }
            return
        }
        val login = if (dispatcharr) null else username.trim().ifEmpty { null }?.let { if (type == ProviderType.STALKER) it.uppercase() else it }
        val pass = password.ifEmpty { null }
        val agent = userAgent.trim().ifEmpty { null }
        if (editing != null) {
            saveEdit(editing, editing.copy(name = name.trim().ifEmpty { Uri.parse(trimmed).host ?: editing.name }, url = trimmed, username = login, password = pass, userAgent = agent))
            return
        }
        val entity = ProviderEntity(
            name = name.trim().ifEmpty { Uri.parse(trimmed).host!! }, type = type, url = trimmed,
            username = login, password = pass,
            userAgent = agent, streamFormat = StreamFormat.TS,
            epgOverrideUrls = epgUrls.split('\n', ',', ' ').map { it.trim() }.filter { it.isNotEmpty() },
            lastSync = null, contentOff = contentOff,
        )
        startImport(FormState(busy = true, load = LoadState.of(), name = entity.name, m3u = type == ProviderType.M3U)) { show ->
            var id: Long? = null
            try {
                id = withContext(NonCancellable) { c.providerRepository.add(entity) } // cancelled inside, it would be added with no id to undo
                var missing: String? = null
                val r = try { c.providerRepository.syncNow(id, onStage = { s -> show { it.copy(load = it.load?.after(s, System.currentTimeMillis())) } }) }
                catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    // The channels are in and only movies or series failed (a huge or rate-limited portal): keep them rather than throw it all away.
                    val channels = c.db.channelDao().count(id)
                    if (channels == 0) throw e
                    android.util.Log.w("AppViewModel", "Add ${type.name} playlist: only partly loaded", e)
                    missing = str(R.string.set_b_partly_loaded, e.uiText(getApplication()) ?: e::class.simpleName ?: "")
                    org.imdtv.iptvtv.data.repo.SyncResult(0, channels, 0, 0, 0)
                }
                val countries = c.db.categoryDao().countryCounts(id)
                currentCoroutineContext().ensureActive() // cancelled at the very end: removed, not half kept
                c.providerRepository.setActive(id)
                hasProvider = true
                EpgRefreshWorker.runNow(getApplication())
                // Loaded through a certificate Android refused (LenientTls): said once, here, so the user knows what they accepted.
                val cert = runCatching { java.net.URI(entity.url).host }.getOrNull()?.takeIf { it in org.imdtv.iptvtv.data.net.LenientTls.untrusted }
                    ?.let { str(R.string.set_b_untrusted_cert) }
                show { it.copy(busy = false, load = null, result = r, countries = countries, providerId = id, notice = listOfNotNull(cert, missing).joinToString("\n\n").ifEmpty { null }) }
                if (countries.size < 2) chooseCountries(null)
            } catch (e: Exception) {
                // Cancelled or failed: don't leave a half-added provider behind; the user will retry with corrected details.
                withContext(NonCancellable) { id?.let { c.providerRepository.remove(it) } }
                currentCoroutineContext().ensureActive() // cancelled: nothing to say (a timeout inside the import is an error, though)
                android.util.Log.w("AppViewModel", "Add ${type.name} playlist failed", e) // for Send logs on the form
                show { FormState(error = loadError(e)) }
            }
        }
    }

    /** The form is left for the welcome screen. */
    fun clearError() { if (form.value.error != null) form.value = FormState() }

    private var importJob: Job? = null
    /** Which import the form shows: one cancelled may still report for a moment. */
    @Volatile private var importRun = 0

    private fun startImport(start: FormState, work: suspend (show: ((FormState) -> FormState) -> Unit) -> Unit) {
        val run = ++importRun
        form.value = start
        importJob = viewModelScope.launch { work { change -> form.update { if (run == importRun) change(it) else it } } }
    }

    /** The loading screen's Cancel / Back: an add is undone; an edit goes on in the background. */
    fun leaveImport() {
        if (form.value.job == FormJob.EDIT) { back(); return }
        importRun++
        importJob?.cancel()
        // Already added, looking for well-known channels: only that is skipped.
        form.value = if (form.value.result != null) form.value.copy(busy = false, load = null) else FormState(job = form.value.job)
    }

    /** The new playlist's countries to show (null = as they are), [matchTv] = also the "Match TV language" setting, for categories added later; then its well-known channels. Only changed ones are written, so a category hidden by a rule stays hidden. */
    fun chooseCountries(shown: Set<String?>?, matchTv: Boolean = false) {
        val s = form.value
        val id = s.providerId ?: return
        val changed = s.countries.orEmpty().filter { shown != null && it.hidden == it.country in shown }
        startImport(s.copy(countries = null, busy = true, load = LoadState.popular(System.currentTimeMillis()))) { show ->
            withContext(NonCancellable) {
                if (matchTv) c.settings.update { it.copy(matchTvLanguage = true) }
                for (hide in listOf(true, false)) {
                    val cs = changed.filter { it.hidden != hide }.map { it.country }
                    cs.filterNotNull().takeIf { it.isNotEmpty() }?.let { c.db.categoryDao().setHiddenForCountries(id, it, hide) }
                    if (null in cs) c.db.categoryDao().setHiddenForNoCountry(id, hide)
                }
            }
            val popular = if (s.result?.channels == 0) emptyList() else popularIn(id)
            show { it.copy(busy = false, load = null, popular = popular.ifEmpty { null }) }
        }
    }

    /** First run only (cancelling removes every playlist): restores [b] with the loading screen. */
    fun restoreBackup(b: org.imdtv.iptvtv.data.backup.Backup, logins: Map<Int, Pair<String, String>>, message: (Exception) -> String) = firstRunImport(FormJob.RESTORE) { onPlaylist, onStage ->
        val r = c.backup.restore(b, logins, { false }, message, onPlaylist, onStage, after = { c.epgMatcher.rematch(it) })
        EpgRefreshWorker.runNow(getApplication())
        val failed = r.failed.takeIf { it.isNotEmpty() }?.let { str(R.string.set_b_not_copied, it.joinToString()) }
        listOfNotNull(failed, str(R.string.pl_media_servers)).joinToString("\n") to failed
    }

    /** First run only: this box was just paired; copies its master with the loading screen. */
    fun followMaster() = firstRunImport(FormJob.FOLLOW) { onPlaylist, onStage ->
        c.sync.pull(force = true, onPlaylist, onStage)
        c.sync.problem.value.let { it to it }
    }

    /** [work] gives the summary's notice and, for when nothing was added, the error. */
    private fun firstRunImport(job: FormJob, work: suspend (onPlaylist: (org.imdtv.iptvtv.data.backup.BPlaylist) -> Unit, onStage: (org.imdtv.iptvtv.data.repo.SyncStage) -> Unit) -> Pair<String?, String?>) =
        startImport(FormState(busy = true, load = LoadState.of(), job = job)) { show ->
            val counts = java.util.concurrent.ConcurrentHashMap<org.imdtv.iptvtv.data.model.Kind, Int>()
            suspend fun undo() = withContext(NonCancellable) {
                c.db.providerDao().ids().forEach { c.providerRepository.remove(it) }
                if (job == FormJob.FOLLOW) c.sync.setRole(org.imdtv.iptvtv.data.sync.SyncRole.OFF)
            }
            try {
                val (notice, error) = work({ p -> show { it.copy(name = p.name, m3u = p.type == ProviderType.M3U.name, load = LoadState.of()) } }, { s ->
                    if (s is org.imdtv.iptvtv.data.repo.SyncStage.Loaded) counts.merge(s.kind, s.items ?: 0, Int::plus)
                    show { it.copy(load = it.load?.after(s, System.currentTimeMillis())) }
                })
                currentCoroutineContext().ensureActive()
                if (counts.isEmpty()) { // no playlist loaded (a wrong login): back to the page, with nothing half added
                    undo()
                    show { FormState(error = error ?: str(R.string.pl_nothing_added), job = job) }
                } else {
                    hasProvider = true
                    fun n(k: org.imdtv.iptvtv.data.model.Kind) = counts[k] ?: 0
                    show { it.copy(busy = false, load = null, notice = notice, result = org.imdtv.iptvtv.data.repo.SyncResult(0, n(org.imdtv.iptvtv.data.model.Kind.LIVE),
                        n(org.imdtv.iptvtv.data.model.Kind.MOVIE), n(org.imdtv.iptvtv.data.model.Kind.SERIES), 0, 0)) }
                }
            } catch (e: Exception) {
                undo()
                currentCoroutineContext().ensureActive()
                android.util.Log.w("AppViewModel", "First run $job failed", e)
                show { FormState(error = loadError(e), job = job) }
            }
        }

    /** Well-known channels of a new playlist; a failure only means nothing to pick from. */
    private suspend fun popularIn(providerId: Long) = try {
        withContext(Dispatchers.Default) {
            val table = org.imdtv.iptvtv.data.catalogue.parsePopular(getApplication<Application>().assets.open("popular_channels.txt").bufferedReader().use { it.readText() })
            org.imdtv.iptvtv.data.catalogue.findPopular(c.db.channelDao().popularRows(providerId), table, org.imdtv.iptvtv.data.catalogue.tvCountry())
        }
    } catch (e: CancellationException) { throw e } catch (e: Exception) {
        android.util.Log.w("AppViewModel", "Popular channels failed", e); emptyList()
    }

    /** The favourites picked for a new playlist, in the order shown (Favourites lists the newest first). */
    fun pickFavourites(channels: List<Long>) {
        val p = form.value.providerId ?: return
        form.value = form.value.copy(popular = null, favourites = channels.size)
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            c.db.favouriteDao().addAll(channels.mapIndexed { i, id -> org.imdtv.iptvtv.data.db.FavouriteEntity(p, org.imdtv.iptvtv.data.model.Kind.LIVE, id, now - i) })
        }
    }

    /** Saves the edit and re-syncs with it; if the playlist no longer loads, the old details are put back. A new name alone needs no sync. */
    private fun saveEdit(old: ProviderEntity, new: ProviderEntity) {
        if (new.name != old.name && new == old.copy(name = new.name)) {
            viewModelScope.launch { c.providerRepository.update(new); if (stack.value.last() is Screen.Setup) back() }
            return
        }
        val guide = settings.value.epgUpdateOnPlaylistChange
        startImport(FormState(busy = true, load = LoadState.of(), job = FormJob.EDIT, name = new.name, m3u = new.type == ProviderType.M3U, guide = guide)) { show ->
            c.providerRepository.update(new)
            try {
                val r = c.providerRepository.syncNow(new.id, onStage = { s -> show { it.copy(load = it.load?.after(s, System.currentTimeMillis())) } })
                show { it.copy(busy = false, load = null, result = r) }
                // Not waited for (seconds on a big playlist, with every line ticked), and its failure isn't the edit's.
                viewModelScope.launch {
                    try { c.epgMatcher.rematch(new.id) } catch (e: CancellationException) { throw e } catch (e: Exception) { android.util.Log.w("AppViewModel", "Guide match after an edit failed", e) }
                    if (guide) EpgRefreshWorker.runNow(getApplication())
                }
            } catch (e: Exception) {
                withContext(NonCancellable) { c.providerRepository.update(old) }
                android.util.Log.w("AppViewModel", "Edit ${new.type.name} playlist failed", e)
                show { FormState(error = loadError(e) + str(R.string.set_b_not_saved), job = FormJob.EDIT) }
            }
        }
    }

    private fun loadError(e: Exception) = when (e) {
        is XtreamAuthException -> str(R.string.set_b_login_failed, e.uiText(getApplication()) ?: "")
        is org.imdtv.iptvtv.data.source.StalkerException -> str(R.string.set_b_portal_login_failed, e.uiText(getApplication()) ?: "")
        else -> str(R.string.set_b_load_failed, e.uiText(getApplication()) ?: e::class.simpleName ?: "")
    }


    /** Deleting the active playlist restarts at Live on the next one, or at first-run setup if none is left. */
    fun deletePlaylist(id: Long) {
        viewModelScope.launch {
            val wasActive = c.providerRepository.activeProviderId.first() == id
            if (wasActive) player.stop()
            c.providerRepository.remove(id)
            c.logoPack.remove(id) // its unpacked pack folder
            c.logos.pruneCustom() // hand-picked logos of its channels
            hasProvider = c.providerRepository.activeProviderId.first() != null
            if (wasActive) {
                importRun++
                form.value = FormState() // first-run setup must not show the last add/edit result
                stack.value = startStack(hasProvider, settings.value, lastChannelExists = false)
                tab.value = if (stack.value == listOf(Screen.Home)) Tab.HOME else Tab.LIVE
            }
        }
    }

    /** Switches the active playlist and restarts at its Live guide (the Live/VOD/search screens follow the active id). */
    fun usePlaylist(id: Long) {
        viewModelScope.launch {
            player.stop()
            c.providerRepository.setActive(id) // stays in Settings: the playlist page's switch shows it took
        }
    }

    fun done() { importRun++; form.value = FormState(); tab.value = Tab.LIVE; stack.value = listOf(Screen.Live) }

}

/** Four tiles: more is beyond most TV boxes' video decoders. */
const val MULTI_MAX = 4

/** [ch] added to Multi-Watch's [list] once; a fifth replaces the last. */
internal fun withMulti(list: List<org.imdtv.iptvtv.data.db.ChannelEntity>, ch: org.imdtv.iptvtv.data.db.ChannelEntity) =
    if (list.any { it.id == ch.id }) list else (if (list.size >= MULTI_MAX) list.dropLast(1) else list) + ch

/** Multi-Watch closed for a tile's channel full screen: opened from live full screen, that goes too (Back = the guide, not a stale player). */
internal fun leftMulti(stack: List<Screen>): List<Screen> = stack.dropLast(1).let { s -> if ((s.last() as? Screen.Player)?.live == true && s.size > 1) s.dropLast(1) else s }
