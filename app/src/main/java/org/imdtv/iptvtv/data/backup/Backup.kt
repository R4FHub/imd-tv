package org.imdtv.iptvtv.data.backup

import org.imdtv.iptvtv.R
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.data.settings.DateFormat
import org.imdtv.iptvtv.data.settings.AudioDecoder
import org.imdtv.iptvtv.data.settings.GuideKind
import org.imdtv.iptvtv.data.settings.HeaderSize
import org.imdtv.iptvtv.data.settings.LogoKind
import org.imdtv.iptvtv.data.settings.PlayerClock
import org.imdtv.iptvtv.data.settings.ThemeColour
import org.imdtv.iptvtv.data.settings.themeIdOf
import org.imdtv.iptvtv.data.settings.withUserGuides

const val BACKUP_VERSION = 1

class BackupException(message: String, @androidx.annotation.StringRes val resId: Int? = null) : Exception(message) {
    /** The message in the app's language where it has a resource, else the English text. */
    fun localized(context: android.content.Context): String = resId?.let { context.getString(it) } ?: message.orEmpty()
}

/** Backup file (spec §7). Never holds a username or password; enums are stored by name so unknown ones read as defaults. */
@Serializable
data class Backup(val version: Int = BACKUP_VERSION, val playlists: List<BPlaylist>, val settings: BSettings)

@Serializable
data class BPlaylist(
    val name: String,
    val type: String,
    val url: String,
    val userAgent: String?,
    val streamFormat: String,
    val nameStrip: String,
    val epgSources: List<BEpgSource>,
    val categories: List<BCategory>,
    val groups: List<BGroup>,
    val favourites: List<BFavourite>,
    val categoryStrip: String = "",
    /** Where movies and episodes were left (older backups have none). */
    val progress: List<BProgress> = emptyList(),
    /** The user's channel order within live categories (older backups have none). */
    val channelOrder: List<BChannelOrder> = emptyList(),
    /** Kinds the playlist doesn't load (older backups: all loaded). */
    val contentOff: String = "",
    /** "Use this playlist" (older backups: on). */
    val enabled: Boolean = true,
    /** Channel numbers the user changed (older backups have none). */
    val channelNumbers: List<BChannelNumber> = emptyList(),
    /** Channels with Parental Lock on, by remote id (older backups have none). */
    val lockedChannels: List<String> = emptyList(),
    /** Channels hidden one by one, by remote id (older backups have none; a sync follower kept showing them, #22). */
    val hiddenChannels: List<String> = emptyList(),
    /** Renamed channels and channels with their own guide offset (older backups have none). */
    val channelEdits: List<BChannelEdit> = emptyList(),
    /** Channels merged by hand (older backups have none). */
    val merges: List<BMerge> = emptyList(),
    /** Merge channels for this playlist (older backups: on). */
    val mergeOn: Boolean = true,
    /** #149: catch-up offset in minutes (older backups: 0). */
    val catchUpOffsetMinutes: Int = 0,
    /** Guides picked or removed by hand per channel (older backups have none). */
    val guideLinks: List<BGuideLink> = emptyList(),
)

@Serializable
data class BChannelEdit(val channel: String, val name: String? = null, val offsetMinutes: Int? = null,
                        /** A logo picked by its web address (a file on this box can't travel; older backups have none, #62). */
                        val logo: String? = null)

/**
 * "Use guide from…" / "Remove guide" on a channel (#62): [source] = the guide's address, or "own:N" for the playlist's
 * own guide N (its address carries the login); [xmltvId] "" = no guide.
 */
@Serializable
data class BGuideLink(val channel: String, val source: String, val xmltvId: String)

/** [member] plays through [head]; both remote ids. */
@Serializable
data class BMerge(val member: String, val head: String)

@Serializable
data class BChannelNumber(val channel: String, val number: Int)

/** [url] null = the playlist's own guide, whose URL carries the login: restored from the new login. */
@Serializable
data class BEpgSource(val url: String?, val name: String?, val priority: Int, val offsetMinutes: Int)

@Serializable
data class BCategory(val kind: String, val remoteId: String, val hidden: Boolean, val sortOrder: Int, val pinned: Boolean, val sortBy: String? = null, val parentalLock: Boolean = false)

/** [channels] are channel remoteIds in group order. */
@Serializable
data class BGroup(val name: String, val sortOrder: Int, val channels: List<String>, val placement: String = "NORMAL", val sortBy: String? = null)

@Serializable
data class BFavourite(val kind: String, val remoteId: String)

/** [category] is a LIVE category remoteId; [channels] are the placed channels' remoteIds in order. */
@Serializable
data class BChannelOrder(val category: String, val channels: List<String>)

/** [remoteId] of the movie or series; [episode] the episode's remoteId ("" for a movie). */
@Serializable
data class BProgress(val kind: String, val remoteId: String, val episode: String, val positionMs: Long, val durationMs: Long,
                     val updatedAt: Long, val completed: Boolean)

/** [AppSettings] minus lastLiveChannelId (a row id, meaningless after restore). */
@Serializable
data class BSettings(
    val theme: String = AppSettings().theme.name,
    val themeColour: String = AppSettings().themeColour.name,
    val autoplayOnScroll: Boolean = AppSettings().autoplayOnScroll,
    val audioDecoder: String = AppSettings().audioDecoder.name,
    val lastChannelOnStart: Boolean = AppSettings().lastChannelOnStart,
    val confirmExit: Boolean = AppSettings().confirmExit,
    val startOnBoot: Boolean = AppSettings().startOnBoot,
    val epgUpdateIntervalHours: Int = AppSettings().epgUpdateIntervalHours,
    val epgUpdateOnStart: Boolean = AppSettings().epgUpdateOnStart,
    val epgUpdateOnPlaylistChange: Boolean = AppSettings().epgUpdateOnPlaylistChange,
    val epgDaysToKeep: Int = AppSettings().epgDaysToKeep,
    val epgPastDays: Int = AppSettings().epgPastDays,
    val matchTvLanguage: Boolean = AppSettings().matchTvLanguage,
    val logoOrder: List<String> = AppSettings().logoOrder.map { it.name },
    val guideOrder: List<String> = AppSettings().guideOrder.map { it.name },
    val borrowSiblingGuide: Boolean = AppSettings().borrowSiblingGuide,
    val hideHeaderChannels: Boolean = AppSettings().hideHeaderChannels,
    val showDateTime: Boolean = AppSettings().showDateTime,
    val showPing: Boolean = AppSettings().showPing,
    val subtitlesOn: Boolean = AppSettings().subtitlesOn,
    val subtitleLanguage: String? = AppSettings().subtitleLanguage,
    val recordingOn: Boolean = AppSettings().recordingOn,
    val recordTo: String = AppSettings().recordTo.name,
    val shiftTo: String = AppSettings().shiftTo.name,
    val startEarlyMin: Int = AppSettings().startEarlyMin,
    val endLateMin: Int = AppSettings().endLateMin,
    val keepAwake: Boolean = AppSettings().keepAwake,
    val smbServer: String = "",
    val smbShare: String = "",
    val smbFolder: String = "",
    val smbUser: String = "",
    val playlistUpdateHours: Int = AppSettings().playlistUpdateHours,
    val serverUpdateHours: Int? = null, // null: a backup from before 1.2, when both shared playlistUpdateHours
    val sportsTab: Boolean = AppSettings().sportsTab,
    val vodTabs: Boolean = AppSettings().vodTabs,
    val vodAllOneList: Boolean = AppSettings().vodAllOneList,
    val vodRecentlyAdded: Boolean = AppSettings().vodRecentlyAdded,
    val spoilerFree: Boolean = AppSettings().spoilerFree,
    val okFullScreen: Boolean = AppSettings().okFullScreen,
    val sportsReminders: Boolean = AppSettings().sportsReminders,
    val matchFrameRate: Boolean = AppSettings().matchFrameRate,
    val skipForwardS: Int = AppSettings().skipForwardS,
    val skipBackS: Int = AppSettings().skipBackS,
    val mediaKeysSkip: Boolean = AppSettings().mediaKeysSkip,
    val homeLive: Boolean = AppSettings().homeLive,
    val homeVod: Boolean = AppSettings().homeVod,
    val nameGuideAuto: Boolean = AppSettings().nameGuideAuto,
    val sports: List<String> = AppSettings().sports.toList(),
    val sportsSport: String = AppSettings().sportsSport,
    val sportsLeagues: List<String> = emptyList(),
    val sportsTeams: List<String> = emptyList(),
    val sportsPreviewFade: Boolean = AppSettings().sportsPreviewFade,
    val sportsTeamResults: Boolean = AppSettings().sportsTeamResults,
    val sportsFocusPreview: Boolean = AppSettings().sportsFocusPreview,
    val guideRows: Int = AppSettings().guideRows,
    val multiLineGuide: Boolean = AppSettings().multiLineGuide,
    val zapLeftRight: Boolean = AppSettings().zapLeftRight,
    val dpadKeys: String = AppSettings().dpadKeys,
    val backToFullScreen: Boolean = AppSettings().backToFullScreen,
    val backToCategories: Boolean = AppSettings().backToCategories,
    val showChannelNumbers: Boolean = AppSettings().showChannelNumbers,
    val clock24h: Boolean = AppSettings().clock24h,
    /** Before Live TV only / Universal (true = Universal); read only when [playerClockMode] is absent. */
    val playerClock: Boolean = false,
    val playerClockMode: String? = null,
    val showDate: Boolean = AppSettings().showDate,
    val themeLooks: Map<String, String> = emptyMap(),
    val guidesOff: List<String> = emptyList(),
    val topMenuOrder: List<String> = emptyList(),
    val topMenuNames: Map<String, String> = emptyMap(),
    val topMenuHidden: List<String> = emptyList(),
    val topMenuStyle: String? = null,
    val topMenuDim: String? = null,
    val topMenuOpenOnHighlight: Boolean = AppSettings().topMenuOpenOnHighlight,
    val homeHidden: List<String> = emptyList(),
    val homeOrder: List<String> = emptyList(),
    val logoCountries: List<String>? = null,
    val liveSubtitlesOn: Boolean = AppSettings().liveSubtitlesOn,
    val videoAspect: String? = null,
    val vodTwoRows: Boolean = AppSettings().vodTwoRows,
    val titleSize: String? = null,
    val logoSize: String? = null,
    val vodTitleSize: String? = null,
    val epgTextSize: String? = null,
    val guideLogos: Boolean = false, // old backups only
    val guideDisplay: String? = null,
    val vodSort: String? = null,
    /** Parental controls: the PIN and backup word as hashes only; sync passes them on to followers. */
    val parentalOn: Boolean = false,
    val parentalPin: String? = null,
    val parentalWord: String? = null,
    val ageLimit: String? = null,
    val unlockFor: String? = null,
    val lockUnrated: Boolean = false,
    val lockSettings: Boolean = false,
    val catchUpOn: Boolean = AppSettings().catchUpOn,
    val holdBackOther: Boolean = AppSettings().holdBackOther,
    val holdBackToPlaying: Boolean = AppSettings().holdBackToPlaying,
    val guideTimeoutMin: Int = AppSettings().guideTimeoutMin,
    val descScrollSec: Int = AppSettings().descScrollSec,
    val favouritesSortBy: String? = null,
    val showRecent: Boolean = AppSettings().showRecent,
    val showLiveBadge: Boolean = AppSettings().showLiveBadge,
    val showCatchUpCategory: Boolean = AppSettings().showCatchUpCategory,
    val showNavHints: Boolean = AppSettings().showNavHints,
    val showCategoryCounts: Boolean = AppSettings().showCategoryCounts,
    val showOverlayRecents: Boolean = AppSettings().showOverlayRecents,
    val railHoldJump: Boolean = AppSettings().railHoldJump,
    val railHoldSides: Boolean = AppSettings().railHoldSides,
    val genreGroups: Boolean = AppSettings().genreGroups,
    val autoGuide: Boolean = AppSettings().autoGuide, val autoGuideCountry: String = AppSettings().autoGuideCountry,
    val onlineSubs: String = AppSettings().onlineSubs,
    val globalGroups: Boolean = AppSettings().globalGroups,
    val favouritesPerPlaylist: Boolean = AppSettings().favouritesPerPlaylist,
    val customColours: String = AppSettings().customColours,
    val railOtherPlaylists: Boolean = AppSettings().railOtherPlaylists,
    val autoHideMenu: Boolean = AppSettings().autoHideMenu,
    val railOpenOnFocus: Boolean = AppSettings().railOpenOnFocus,
    val dateMonthFirst: Boolean = false, // older versions read this; Date format is in [dateFormat]
    val dateFormat: String? = null,
    val clock12Colon: Boolean = AppSettings().clock12Colon,
    val categoriesAz: Boolean = AppSettings().categoriesAz,
    val wideGuideNames: Boolean = false, // before #223; still written for older versions
    val channelWidth: String? = null,
    val markPlaying: Boolean = AppSettings().markPlaying,
    val playlistInPlayer: Boolean = AppSettings().playlistInPlayer,
    val playlistInGuide: Boolean = AppSettings().playlistInGuide,
    val railDocked: Boolean = AppSettings().railDocked,
    val multiPip: Boolean = AppSettings().multiPip,
    val multiFrame: Boolean = AppSettings().multiFrame,
    val autoplayNext: Boolean = AppSettings().autoplayNext,
    val externalPlayer: Boolean = AppSettings().externalPlayer,
    val headerSize: String = AppSettings().headerSize.name,
    val previewFade: Boolean = AppSettings().previewFade,
    val themeDark: Boolean = AppSettings().themeDark,
    /** The guide order with "Your EPG sources"; absent in older backups, whose [guideOrder] then gets it added. */
    val guideKinds: List<String>? = null,
    // Absent in older backups. Merging changes which channels a list shows, so a follower without them didn't match (#22).
    val removeNameSymbols: Boolean = AppSettings().removeNameSymbols,
    val capitaliseNames: Boolean = AppSettings().capitaliseNames,
    val mergeChannels: Boolean = AppSettings().mergeChannels,
    val mergeAcross: Boolean = AppSettings().mergeAcross,
    val mergeBy: String = AppSettings().mergeBy.name,
    val updateSpeed: String = AppSettings().updateSpeed.name,
    val leftHoldCatchUp: Boolean = AppSettings().leftHoldCatchUp,
    val wrapChannelList: Boolean = AppSettings().wrapChannelList,
    val reminderSwitch: Boolean = AppSettings().reminderSwitch,
) {
    fun toAppSettings(lastLiveChannelId: Long?): AppSettings {
        val d = AppSettings()
        return AppSettings(
            theme = themeIdOf(theme),
            themeColour = ThemeColour.entries.find { it.name == themeColour } ?: d.themeColour,
            autoplayOnScroll = autoplayOnScroll,
            audioDecoder = AudioDecoder.entries.find { it.name == audioDecoder } ?: d.audioDecoder,
            lastChannelOnStart = lastChannelOnStart,
            confirmExit = confirmExit,
            zapLeftRight = zapLeftRight, dpadKeys = dpadKeys, backToFullScreen = backToFullScreen, backToCategories = backToCategories, showChannelNumbers = showChannelNumbers, clock24h = clock24h,
            playerClock = PlayerClock.entries.find { it.name == playerClockMode } ?: if (playerClock) PlayerClock.ALL else PlayerClock.OFF,
            showDate = showDate, themeLooks = themeLooks, guidesOff = guidesOff.toSet(), topMenuOrder = topMenuOrder, topMenuNames = topMenuNames, topMenuHidden = topMenuHidden.toSet(),
            topMenuStyle = org.imdtv.iptvtv.data.settings.TopMenuStyle.entries.find { it.name == topMenuStyle } ?: d.topMenuStyle,
            topMenuDim = org.imdtv.iptvtv.data.settings.TopMenuDim.entries.find { it.name == topMenuDim } ?: d.topMenuDim, topMenuOpenOnHighlight = topMenuOpenOnHighlight, homeHidden = homeHidden.toSet(), homeOrder = homeOrder, logoCountries = logoCountries?.toSet(), liveSubtitlesOn = liveSubtitlesOn, showRecent = showRecent, showOverlayRecents = showOverlayRecents, showLiveBadge = showLiveBadge, showCatchUpCategory = showCatchUpCategory, showNavHints = showNavHints, showCategoryCounts = showCategoryCounts, railHoldJump = railHoldJump, railHoldSides = railHoldSides, genreGroups = genreGroups, autoGuide = autoGuide, autoGuideCountry = autoGuideCountry, onlineSubs = onlineSubs, globalGroups = globalGroups, favouritesPerPlaylist = favouritesPerPlaylist, customColours = customColours, railOtherPlaylists = railOtherPlaylists, autoHideMenu = autoHideMenu, railOpenOnFocus = railOpenOnFocus, dateFormat = dateFormat?.let { n -> DateFormat.entries.find { it.name == n } } ?: if (dateMonthFirst) DateFormat.MD else DateFormat.DM, clock12Colon = clock12Colon, categoriesAz = categoriesAz, channelWidth = org.imdtv.iptvtv.data.settings.ChannelWidth.entries.find { it.name == channelWidth } ?: if (wideGuideNames) org.imdtv.iptvtv.data.settings.ChannelWidth.XLARGE else d.channelWidth, markPlaying = markPlaying, playlistInPlayer = playlistInPlayer, playlistInGuide = playlistInGuide, railDocked = railDocked, multiPip = multiPip, multiFrame = multiFrame, autoplayNext = autoplayNext, externalPlayer = externalPlayer,
            videoAspect = org.imdtv.iptvtv.data.settings.VideoAspect.entries.find { it.name == videoAspect } ?: org.imdtv.iptvtv.data.settings.VideoAspect.AUTO,
            vodTwoRows = vodTwoRows,
            logoSize = org.imdtv.iptvtv.data.settings.LogoSize.entries.find { it.name == logoSize } ?: org.imdtv.iptvtv.data.settings.LogoSize.MEDIUM,
            titleSize = org.imdtv.iptvtv.data.settings.TitleSize.entries.find { it.name == titleSize } ?: org.imdtv.iptvtv.data.settings.TitleSize.LARGE,
            vodTitleSize = org.imdtv.iptvtv.data.settings.TitleSize.entries.find { it.name == vodTitleSize } ?: org.imdtv.iptvtv.data.settings.TitleSize.LARGE,
            epgTextSize = org.imdtv.iptvtv.data.settings.EpgTextSize.entries.find { it.name == epgTextSize } ?: org.imdtv.iptvtv.data.settings.EpgTextSize.MEDIUM,
            guideDisplay = org.imdtv.iptvtv.data.settings.GuideChannelDisplay.entries.find { it.name == guideDisplay } ?: if (guideLogos) org.imdtv.iptvtv.data.settings.GuideChannelDisplay.LOGO else org.imdtv.iptvtv.data.settings.GuideChannelDisplay.NAME,
            vodSort = org.imdtv.iptvtv.data.settings.VodSort.entries.find { it.name == vodSort } ?: org.imdtv.iptvtv.data.settings.VodSort.PLAYLIST,
            parentalOn = parentalOn && parentalPin != null, parentalPin = parentalPin, parentalWord = parentalWord,
            ageLimit = org.imdtv.iptvtv.data.parental.AgeLimit.entries.find { it.name == ageLimit } ?: org.imdtv.iptvtv.data.parental.AgeLimit.A12,
            unlockFor = org.imdtv.iptvtv.data.parental.UnlockFor.entries.find { it.name == unlockFor } ?: org.imdtv.iptvtv.data.parental.UnlockFor.APP,
            lockUnrated = lockUnrated, lockSettings = lockSettings,
            catchUpOn = catchUpOn, holdBackOther = holdBackOther, holdBackToPlaying = holdBackToPlaying, guideTimeoutMin = guideTimeoutMin, descScrollSec = descScrollSec, favouritesSortBy = favouritesSortBy?.let { n -> org.imdtv.iptvtv.data.db.SortBy.entries.find { it.name == n } },
            headerSize = HeaderSize.entries.find { it.name == headerSize } ?: d.headerSize, previewFade = previewFade, themeDark = themeDark,
            removeNameSymbols = removeNameSymbols, capitaliseNames = capitaliseNames, mergeChannels = mergeChannels, mergeAcross = mergeAcross,
            mergeBy = org.imdtv.iptvtv.data.settings.MergeBy.entries.find { it.name == mergeBy } ?: d.mergeBy,
            startOnBoot = startOnBoot,
            epgUpdateIntervalHours = epgUpdateIntervalHours,
            epgUpdateOnStart = epgUpdateOnStart,
            updateSpeed = org.imdtv.iptvtv.data.settings.UpdateSpeed.entries.find { it.name == updateSpeed } ?: d.updateSpeed,
            leftHoldCatchUp = leftHoldCatchUp, wrapChannelList = wrapChannelList, reminderSwitch = reminderSwitch,
            epgUpdateOnPlaylistChange = epgUpdateOnPlaylistChange,
            epgDaysToKeep = epgDaysToKeep,
            epgPastDays = epgPastDays,
            lastLiveChannelId = lastLiveChannelId,
            matchTvLanguage = matchTvLanguage,
            logoOrder = logoOrder.mapNotNull { n -> LogoKind.entries.find { it.name == n } }.distinct().ifEmpty { d.logoOrder },
            guideOrder = guideKinds?.let(::guideKindsOf)?.ifEmpty { null }
                ?: guideKindsOf(guideOrder).ifEmpty { null }?.let(::withUserGuides) ?: d.guideOrder,
            borrowSiblingGuide = borrowSiblingGuide,
            hideHeaderChannels = hideHeaderChannels,
            showDateTime = showDateTime,
            showPing = showPing,
            guideRows = guideRows,
            multiLineGuide = multiLineGuide,
            subtitlesOn = subtitlesOn,
            subtitleLanguage = subtitleLanguage,
            recordingOn = recordingOn,
            recordTo = org.imdtv.iptvtv.recording.RecStorage.entries.find { it.name == recordTo } ?: d.recordTo,
            shiftTo = org.imdtv.iptvtv.recording.RecStorage.entries.find { it.name == shiftTo } ?: d.shiftTo,
            startEarlyMin = startEarlyMin,
            endLateMin = endLateMin,
            keepAwake = keepAwake,
            smbServer = smbServer, smbShare = smbShare, smbFolder = smbFolder, smbUser = smbUser,
            playlistUpdateHours = playlistUpdateHours, serverUpdateHours = serverUpdateHours ?: playlistUpdateHours,
            sportsTab = sportsTab, vodTabs = vodTabs, vodAllOneList = vodAllOneList, vodRecentlyAdded = vodRecentlyAdded, spoilerFree = spoilerFree, okFullScreen = okFullScreen, sportsReminders = sportsReminders, matchFrameRate = matchFrameRate, skipForwardS = skipForwardS, skipBackS = skipBackS, mediaKeysSkip = mediaKeysSkip, homeLive = homeLive, homeVod = homeVod, nameGuideAuto = nameGuideAuto, sports = sports.toSet(), sportsSport = sportsSport, sportsLeagues = sportsLeagues.toSet(),
            sportsTeams = sportsTeams.toSet(), sportsPreviewFade = sportsPreviewFade, sportsTeamResults = sportsTeamResults, sportsFocusPreview = sportsFocusPreview,
        ).clamped()
    }

    companion object {
        fun of(s: AppSettings) = BSettings(
            s.theme.name, s.themeColour.name, s.autoplayOnScroll, s.audioDecoder.name, s.lastChannelOnStart, s.confirmExit,
            s.startOnBoot, s.epgUpdateIntervalHours, s.epgUpdateOnStart, s.epgUpdateOnPlaylistChange, s.epgDaysToKeep,
            s.epgPastDays, s.matchTvLanguage, s.logoOrder.map { it.name }, s.guideOrder.map { it.name },
            s.borrowSiblingGuide, s.hideHeaderChannels, s.showDateTime, s.showPing, s.subtitlesOn, s.subtitleLanguage,
            guideRows = s.guideRows, multiLineGuide = s.multiLineGuide,
            zapLeftRight = s.zapLeftRight, dpadKeys = s.dpadKeys, backToFullScreen = s.backToFullScreen, backToCategories = s.backToCategories, showChannelNumbers = s.showChannelNumbers, clock24h = s.clock24h,
            playerClockMode = s.playerClock.name, showDate = s.showDate, themeLooks = s.themeLooks, guidesOff = s.guidesOff.toList(), topMenuOrder = s.topMenuOrder, topMenuNames = s.topMenuNames, topMenuHidden = s.topMenuHidden.toList(), topMenuStyle = s.topMenuStyle.name, topMenuDim = s.topMenuDim.name, topMenuOpenOnHighlight = s.topMenuOpenOnHighlight, homeHidden = s.homeHidden.toList(), homeOrder = s.homeOrder, logoCountries = s.logoCountries?.toList(), liveSubtitlesOn = s.liveSubtitlesOn, showRecent = s.showRecent, showOverlayRecents = s.showOverlayRecents, showLiveBadge = s.showLiveBadge, showCatchUpCategory = s.showCatchUpCategory, showNavHints = s.showNavHints, showCategoryCounts = s.showCategoryCounts, railHoldJump = s.railHoldJump, railHoldSides = s.railHoldSides, genreGroups = s.genreGroups, autoGuide = s.autoGuide, autoGuideCountry = s.autoGuideCountry, onlineSubs = s.onlineSubs, globalGroups = s.globalGroups, favouritesPerPlaylist = s.favouritesPerPlaylist, customColours = s.customColours, railOtherPlaylists = s.railOtherPlaylists, autoHideMenu = s.autoHideMenu, railOpenOnFocus = s.railOpenOnFocus, dateMonthFirst = s.dateFormat.monthFirst, dateFormat = s.dateFormat.name, clock12Colon = s.clock12Colon, categoriesAz = s.categoriesAz, wideGuideNames = s.channelWidth == org.imdtv.iptvtv.data.settings.ChannelWidth.XLARGE, channelWidth = s.channelWidth.name, markPlaying = s.markPlaying, playlistInPlayer = s.playlistInPlayer, playlistInGuide = s.playlistInGuide, railDocked = s.railDocked, multiPip = s.multiPip, multiFrame = s.multiFrame, autoplayNext = s.autoplayNext, externalPlayer = s.externalPlayer, videoAspect = s.videoAspect.name, vodTwoRows = s.vodTwoRows, titleSize = s.titleSize.name, logoSize = s.logoSize.name, vodTitleSize = s.vodTitleSize.name, epgTextSize = s.epgTextSize.name, guideDisplay = s.guideDisplay.name, vodSort = s.vodSort.name, parentalOn = s.parentalOn, parentalPin = s.parentalPin, parentalWord = s.parentalWord, ageLimit = s.ageLimit.name, unlockFor = s.unlockFor.name, lockUnrated = s.lockUnrated, lockSettings = s.lockSettings, catchUpOn = s.catchUpOn, holdBackOther = s.holdBackOther, holdBackToPlaying = s.holdBackToPlaying, guideTimeoutMin = s.guideTimeoutMin, descScrollSec = s.descScrollSec, favouritesSortBy = s.favouritesSortBy?.name,
            updateSpeed = s.updateSpeed.name, leftHoldCatchUp = s.leftHoldCatchUp, wrapChannelList = s.wrapChannelList, reminderSwitch = s.reminderSwitch, headerSize = s.headerSize.name, previewFade = s.previewFade, themeDark = s.themeDark, guideKinds = s.guideOrder.map { it.name },
            removeNameSymbols = s.removeNameSymbols, capitaliseNames = s.capitaliseNames, mergeChannels = s.mergeChannels, mergeAcross = s.mergeAcross, mergeBy = s.mergeBy.name,
            recordingOn = s.recordingOn, recordTo = s.recordTo.name, shiftTo = s.shiftTo.name, startEarlyMin = s.startEarlyMin, endLateMin = s.endLateMin,
            keepAwake = s.keepAwake, smbServer = s.smbServer, smbShare = s.smbShare, smbFolder = s.smbFolder, smbUser = s.smbUser, playlistUpdateHours = s.playlistUpdateHours, serverUpdateHours = s.serverUpdateHours,
            sportsTab = s.sportsTab, vodTabs = s.vodTabs, vodAllOneList = s.vodAllOneList, vodRecentlyAdded = s.vodRecentlyAdded, spoilerFree = s.spoilerFree, okFullScreen = s.okFullScreen, sportsReminders = s.sportsReminders, matchFrameRate = s.matchFrameRate, skipForwardS = s.skipForwardS, skipBackS = s.skipBackS, mediaKeysSkip = s.mediaKeysSkip, homeLive = s.homeLive, homeVod = s.homeVod, nameGuideAuto = s.nameGuideAuto, sports = s.sports.toList(), sportsSport = s.sportsSport, sportsLeagues = s.sportsLeagues.toList(),
            sportsTeams = s.sportsTeams.toList(), sportsPreviewFade = s.sportsPreviewFade, sportsTeamResults = s.sportsTeamResults, sportsFocusPreview = s.sportsFocusPreview,
        )
    }
}

private fun guideKindsOf(names: List<String>) = names.mapNotNull { n -> GuideKind.entries.find { it.name == n } }.distinct()

private val backupJson = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

fun encodeBackup(b: Backup): String = backupJson.encodeToString(Backup.serializer(), b)

/** The version is read before the body, so a newer file is named as such even when its shape has changed. */
fun decodeBackup(s: String): Backup {
    val tree = try {
        backupJson.parseToJsonElement(s).jsonObject
    } catch (e: SerializationException) {
        throw BackupException("Not a readable backup file", R.string.set_b_backup_unreadable)
    } catch (e: IllegalArgumentException) {
        throw BackupException("Not a readable backup file", R.string.set_b_backup_unreadable)
    }
    val version = (tree["version"] as? JsonPrimitive)?.intOrNull ?: throw BackupException("Not a readable backup file", R.string.set_b_backup_unreadable)
    if (version > BACKUP_VERSION) throw BackupException("This backup was made by a newer version of the app", R.string.set_b_backup_newer)
    return try {
        backupJson.decodeFromJsonElement(Backup.serializer(), tree)
    } catch (e: SerializationException) {
        throw BackupException("Not a readable backup file", R.string.set_b_backup_unreadable)
    } catch (e: IllegalArgumentException) {
        throw BackupException("Not a readable backup file", R.string.set_b_backup_unreadable)
    }
}

/** Xtream and Stalker (MAC) always; M3U when its backed-up address had its login taken out. */
fun needsLogin(p: BPlaylist) = p.type == org.imdtv.iptvtv.data.db.ProviderType.XTREAM.name || p.type == org.imdtv.iptvtv.data.db.ProviderType.STALKER.name ||
    (p.type == org.imdtv.iptvtv.data.db.ProviderType.M3U.name && org.imdtv.iptvtv.data.security.hasLoginPlaceholders(p.url))
