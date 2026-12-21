package org.imdtv.iptvtv.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.catalogue.displayName
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.repo.GuideProgramme
import org.imdtv.iptvtv.ui.ChannelLogo
import org.imdtv.iptvtv.ui.FocusBox
import org.imdtv.iptvtv.ui.live.LiveViewModel
import org.imdtv.iptvtv.ui.live.Preview
import org.imdtv.iptvtv.data.search.GuideHit
import org.imdtv.iptvtv.ui.clockTime
import org.imdtv.iptvtv.ui.live.PreviewEdge
import org.imdtv.iptvtv.ui.live.backgroundBitmap
import org.imdtv.iptvtv.ui.theme.LocalGlassBackdrop
import org.imdtv.iptvtv.ui.theme.LocalTheme
import org.imdtv.iptvtv.ui.theme.glass
import org.imdtv.iptvtv.ui.vod.Poster
import org.imdtv.iptvtv.ui.vod.VodItem
import org.imdtv.iptvtv.ui.vod.detailKey
import org.imdtv.iptvtv.ui.vod.VodViewModel
import org.imdtv.iptvtv.ui.vod.progressFraction

private const val HOUR = 3_600_000L
private val NOT_EVENT = Regex("""(?i)\b(highlights?|hlts|review|replay|rewind|classics?|preview|reaction)\b""")
private val LIVE_MARK = Regex("""(?i)^\W*live\b|\blive\s*[:|-]""")
private val FIXTURE = Regex("""(?i)\S\s+(?:v|vs\.?|versus)\s+\S""")

/**
 * Sport On Now shows events, not a sport channel's news or magazine shows (user, 18 Dec): a title marked live, a fixture
 * ("Arsenal v Spurs"), or a game SportsHub has in progress. Highlights, reviews and replays never.
 */
internal fun isSportEvent(p: GuideProgramme, playing: List<org.imdtv.iptvtv.data.sports.Game>): Boolean {
    if (NOT_EVENT.containsMatchIn(p.title)) return false
    if (LIVE_MARK.containsMatchIn(p.title) || FIXTURE.containsMatchIn(p.title)) return true
    // Short titles ("MNF", "FNF") carry the fixture in the description instead.
    val d = p.desc.orEmpty()
    if (LIVE_MARK.containsMatchIn(d) || FIXTURE.containsMatchIn(d) && !NOT_EVENT.containsMatchIn(d)) return true
    val text = p.title + ". " + p.desc.orEmpty()
    return playing.any { g -> org.imdtv.iptvtv.data.sports.gameMatch(text, g.home, g.away) != null }
}

/** The programme on [ch] at [now], from now-and-next [progs]. */
internal fun onNow(progs: Map<Long, List<GuideProgramme>>, ch: ChannelEntity, now: Long) = progs[ch.id]?.firstOrNull { it.start <= now && now < it.stop }

/** Each of [channels]' first programme of 20 minutes or more starting from [from] until [until], soonest first. */
internal fun startingIn(progs: Map<Long, List<GuideProgramme>>, channels: List<ChannelEntity>, from: Long, until: Long): List<GuideHit> =
    channels.distinctBy { it.id }.mapNotNull { ch -> progs[ch.id]?.firstOrNull { it.start in from until until && it.stop - it.start >= 20 * 60_000L && !it.fromName }?.let { GuideHit(ch, it) } }
        .sortedBy { it.p.start }.take(20)

/** This evening, 7 pm to midnight where the TV is. */
internal fun evening(now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Pair<Long, Long> =
    java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().let { d -> d.atTime(19, 0).atZone(zone).toInstant().toEpochMilli() to d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }

/** How far through [p] [now] is, 0..1. */
internal fun progressOf(p: GuideProgramme, now: Long): Float = if (p.stop <= p.start) 0f else ((now - p.start).toFloat() / (p.stop - p.start)).coerceIn(0f, 1f)

/** A Home row: its settings key, title and cards (channels, games on a channel, or posters). [later]: the programmes haven't started. */
private class HomeRow(val key: String, val title: Int, val channels: List<Pair<ChannelEntity, GuideProgramme?>> = emptyList(), val posters: List<VodItem> = emptyList(), val later: Boolean = false)

/**
 * 1.3 Home (Celestial Glass, Liquid Glass, TV Friend): the guide's own preview top right with the highlighted channel's programme beside it,
 * then rows of what to watch: Continue Watching, favourites and sport on now, recent channels, Multi-Watch.
 */
@Composable
fun HomeScreen(live: LiveViewModel, vod: VodViewModel, sports: org.imdtv.iptvtv.ui.sports.SportsViewModel, nav: @Composable () -> Unit,
               onFullScreen: (ChannelEntity) -> Unit, onOpen: (VodItem) -> Unit, onMultiWatch: () -> Unit) {
    val settings by live.settings.collectAsState()
    val hidden = settings.homeHidden
    val movies by remember { vod.continueWatchingOf(Kind.MOVIE) }.collectAsState(null)
    val series by remember { vod.continueWatchingOf(Kind.SERIES) }.collectAsState(null)
    val progress by vod.progress.collectAsState()
    val favourites by live.favouriteChannels.collectAsState()
    val recents by live.recents.collectAsState()
    val progs by live.homeProgrammes.collectAsState()
    val now by live.now.collectAsState()
    val strip by live.strip.collectAsState()
    val logoSource by live.logoSource.collectAsState()
    val previewingId by live.previewingId.collectAsState()

    // Sport On Now (approach taken from the naijaping fork, user 18 Dec): what's on now on the channels of the visible live
    // categories named like "Sport". One query and the guide, so it's there at once; SportsHub's game lookups took seconds each.
    val sportOn = "sport" !in hidden
    val sportChannels by live.homeSportChannels.collectAsState()
    val sportNow by live.homeSportNow.collectAsState()
    // shortcut: saved games only (SportsHub's full poll made the app crawl); a game shows here once SportsHub has fetched it.
    val games by produceState(emptyList<org.imdtv.iptvtv.data.sports.Game>(), sportOn, settings.sportsTab) { if (sportOn && settings.sportsTab) value = sports.savedToday() }
    val sport = remember(sportOn, sportChannels, sportNow, games, now) {
        val playing = games.filter { it.state != org.imdtv.iptvtv.data.sports.GameState.POST && it.start <= now && now - it.start < 4 * 3_600_000L } // saved states go stale: started, not finished, within 4 h
        if (!sportOn) emptyList() else sportChannels.mapNotNull { ch -> sportNow?.let { onNow(it, ch, now) }?.takeIf { isSportEvent(it, playing) }?.let { ch to it } }.take(20)
    }

    val rows = listOfNotNull(
        movies?.takeIf { it.isNotEmpty() && "movies" !in hidden }?.let { HomeRow("movies", R.string.home_row_movies, posters = it) },
        series?.takeIf { it.isNotEmpty() && "series" !in hidden }?.let { HomeRow("series", R.string.home_row_series, posters = it) },
        favourites.takeIf { it.isNotEmpty() && "favourites" !in hidden }?.let { l -> HomeRow("favourites", R.string.home_row_favourites, l.map { it to onNow(progs, it, now) }) },
        sport.takeIf { it.isNotEmpty() }?.let { l -> HomeRow("sport", R.string.home_row_sport, l) },
        // From the guide already loaded for these two rows' channels.
        startingIn(progs, favourites + recents, now + 1, now + HOUR).takeIf { it.isNotEmpty() && "soon" !in hidden }?.let { l -> HomeRow("soon", R.string.home_row_soon, l.map { it.ch to it.p }, later = true) },
        evening(now).let { (from, until) -> startingIn(progs, favourites + recents, maxOf(from, now + HOUR), until) }.takeIf { it.isNotEmpty() && "tonight" !in hidden }
            ?.let { l -> HomeRow("tonight", R.string.home_row_tonight, l.map { it.ch to it.p }, later = true) },
        recents.takeIf { it.isNotEmpty() && "recent" !in hidden }?.let { l -> HomeRow("recent", R.string.home_row_recent, l.map { it to onNow(progs, it, now) }) },
    ).let { built -> val order = org.imdtv.iptvtv.data.settings.homeRowOrder(settings.homeOrder); built.sortedBy { order.indexOf(it.key) } }
    val multi = "multiview" !in hidden
    // OK on a programme still to come offers Record and Remind me, as in the guide.
    val menus = remember(live) { org.imdtv.iptvtv.ui.live.GuideState(live, 0, androidx.compose.foundation.lazy.LazyListState(), false, previews = false) }
    org.imdtv.iptvtv.ui.live.GuideMenus(live, menus)

    // What the top shows: the card highlighted, else the channel in the preview.
    var hero by remember { mutableStateOf<Any?>(null) }
    val heroCh = (hero as? ChannelEntity) ?: (recents + favourites).find { it.id == previewingId }
    (hero as? VodItem)?.let { item -> LaunchedEffect(item.detailKey) { delay(500); vod.loadDetail(item) } }
    // Resting on a channel plays it in the preview, as the guide does with Autoplay on Scroll.
    (hero as? ChannelEntity)?.let { ch -> if (settings.autoplayOnScroll) LaunchedEffect(ch.id) { delay(1_000); if (previewingId != ch.id) live.preview(ch) } }

    // Back from a details page or full screen lands on the card opened; a fresh Home on the first card.
    val keyOf = { r: HomeRow, i: Int -> r.key + ":" + (r.channels.getOrNull(i)?.first?.id ?: r.posters.getOrNull(i)?.id) }
    val back = remember { live.homeKey }
    val first = remember { FocusRequester() }
    val target = back?.takeIf { k -> rows.any { r -> (0 until maxOf(r.channels.size, r.posters.size)).any { keyOf(r, it) == k } } || (k == "multiview" && multi) }
        ?: rows.firstOrNull()?.let { keyOf(it, 0) } ?: "multiview".takeIf { multi }
    val loaded = movies != null && series != null
    val col = rememberLazyListState()
    // The card's row is scrolled to first: a row off screen isn't composed, so its card can't take focus.
    val targetRow = rows.indexOfFirst { r -> target?.startsWith(r.key + ":") == true }.takeIf { it >= 0 } ?: if (target == "multiview") rows.size else 0
    // Rows arrive at different times (Sport On Now last): until a key is pressed, focus follows the target as they do,
    // so a fresh Home always starts on its top row (user, 18 Dec: it started on whichever row loaded first).
    // Rows show together once the guide's now-and-next is in (1 s at most: longer felt sluggish, user 18 Dec), and focus is
    // placed once; a row arriving later slots in without moving it (user's recording, 18 Dec: focus jumped as rows came in).
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(1_000); waited = true }
    val settled = loaded && (sportNow != null || !sportOn) || waited
    // A row arriving above after that (it was added off screen, user 18 Dec) brings Home back to its top, until a key is pressed.
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(settled, rows.firstOrNull()?.key) { if (settled && !touched) { col.scrollToItem(targetRow); androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } } }

    val backdrop = LocalGlassBackdrop.current
    val colors = LocalTheme.current.colors
    // TV Friend: a flat page, already moved clear of its side menu.
    val friend = LocalTheme.current.id == org.imdtv.iptvtv.data.settings.ThemeId.TV_FRIEND
    val start = if (friend) 8.dp else 24.dp
    var screen by remember { mutableStateOf(Size.Zero) }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) touched = true; false }.onSizeChanged { screen = Size(it.width.toFloat(), it.height.toFloat()) }.then(if (friend) Modifier else Modifier.drawWithCache {
        val img = backdrop?.sharp ?: backgroundBitmap(colors, this, size, Offset.Zero, size)
        onDrawBehind { drawImage(img) }
    })) {
        // The guide's preview: faded into the page in Celestial Glass, framed in Liquid Glass.
        Preview(live, visible = previewingId != null, screen = screen, edge = if (backdrop != null) PreviewEdge.RIM else PreviewEdge.FADE, flatBg = colors.bg.first().takeIf { friend },
            modifier = Modifier.align(Alignment.TopEnd).then(if (backdrop != null) Modifier.padding(top = 80.dp, end = 30.dp).size(352.dp, 198.dp) else Modifier.size(530.dp, 300.dp)))
        Box(Modifier.padding(start = start, top = 22.dp).offset(x = if (friend) (-14).dp else 0.dp)) { nav() } // the clock's own inset, so it lines up with the text below
        HomeHero(hero, heroCh, progs + sportNow.orEmpty(), now, strip, vod, Modifier.padding(start = start, top = 84.dp).width(if (friend) 456.dp else 520.dp))

        LazyColumn(Modifier.padding(top = 260.dp).fillMaxSize(), col, contentPadding = PaddingValues(bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (settled && rows.isEmpty()) item("empty") {
                Text(stringResource(R.string.q_home_empty), fontSize = 14.sp, color = Color.White, modifier = Modifier.padding(start = start, top = 8.dp, end = 40.dp))
            }
            if (settled) rows.forEach { r ->
                item(r.key) {
                    RowTitle(stringResource(r.title), start)
                    val size = maxOf(r.channels.size, r.posters.size)
                    val firstCard = (0 until size).firstOrNull { keyOf(r, it) == target } ?: 0
                    LazyRow(state = rememberLazyListState(firstCard), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(start = start, end = 48.dp, top = 6.dp, bottom = 6.dp)) {
                        if (r.posters.isNotEmpty()) items(r.posters.size, key = { r.posters[it].id }) { i ->
                            val item = r.posters[i]
                            Poster(item, if (keyOf(r, i) == target) Modifier.focusRequester(first) else Modifier, progress = progressFraction(item, progress), height = 150.dp,
                                onFocused = { hero = item }, onClick = { live.homeKey = keyOf(r, i); onOpen(item) })
                        } else items(r.channels.size, key = { r.channels[it].first.id }) { i ->
                            val (ch, p) = r.channels[i]
                            ChannelCard(ch, p, now, (if (r.later && p != null) clockTime(p.start) + " · " else "") + ch.displayName(strip), logoSource, if (keyOf(r, i) == target) Modifier.focusRequester(first) else Modifier,
                                onFocused = { hero = if (r.later && p != null) GuideHit(ch, p) else ch }) {
                                live.homeKey = keyOf(r, i)
                                if (r.later && p != null) menus.menu = org.imdtv.iptvtv.ui.live.GuideMenu.Programme(ch, p) else onFullScreen(ch)
                            }
                        }
                    }
                }
            }
            if (multi && settled) item("multiview") {
                RowTitle(stringResource(R.string.home_row_multiview), start)
                FocusBox(onClick = { live.homeKey = "multiview"; onMultiWatch() }, onFocused = { hero = null },
                    modifier = Modifier.padding(start = start, top = 6.dp, bottom = 6.dp).then(if (target == "multiview") Modifier.focusRequester(first) else Modifier)) { f ->
                    Row2(f) {
                        Icon(painterResource(R.drawable.ic_multiwatch), contentDescription = null, tint = if (f) Color.Black else Color.White, modifier = Modifier.size(22.dp))
                        Text("  " + stringResource(R.string.home_multiview_card), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (f) Color.Black else Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun Row2(focused: Boolean, content: @Composable () -> Unit) =
    androidx.compose.foundation.layout.Row(
        Modifier.size(340.dp, 72.dp).clip(RoundedCornerShape(12.dp)).then(if (focused) Modifier.background(Color.White) else Modifier.glass(RoundedCornerShape(12.dp)).background(Color(0x1AFFFFFF)))
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }

@Composable
private fun RowTitle(text: String, start: androidx.compose.ui.unit.Dp) =
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, modifier = Modifier.padding(start = start, top = 10.dp))

/** The top left: channel, programme, time left and description; or a movie or series' name and plot. As many lines as fit above the rows, then it scrolls. */
@Composable
private fun HomeHero(hero: Any?, ch: ChannelEntity?, progs: Map<Long, List<GuideProgramme>>, now: Long, strip: List<String>, vod: VodViewModel, modifier: Modifier) {
    val details by vod.details.collectAsState()
    Column(modifier) {
        when {
            hero is VodItem -> {
                org.imdtv.iptvtv.ui.ScrollingLine(hero.name, fontSize = 26.sp, fontWeight = FontWeight.Medium, color = Color.White) // user, 21 Dec: a long title scrolls
                details[hero.detailKey]?.plot?.let { org.imdtv.iptvtv.ui.ScrollingText(it, fontSize = 13.sp, lineHeight = 18.sp, color = Color.White.copy(alpha = .85f), maxLines = 7, modifier = Modifier.padding(top = 10.dp)) }
            }
            hero is GuideHit -> {
                Text(clockTime(hero.p.start) + " · " + hero.ch.displayName(strip), fontSize = 14.sp, color = LocalTheme.current.colors.muted, maxLines = 1)
                Text(hero.p.title, fontSize = 26.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                hero.p.desc?.let { org.imdtv.iptvtv.ui.ScrollingText(it, fontSize = 13.sp, lineHeight = 18.sp, color = Color.White.copy(alpha = .85f), maxLines = 6, modifier = Modifier.padding(top = 8.dp)) }
            }
            ch != null -> {
                val p = onNow(progs, ch, now)
                Text(ch.displayName(strip), fontSize = 14.sp, color = LocalTheme.current.colors.muted, maxLines = 1)
                Text(p?.title ?: ch.displayName(strip), fontSize = 26.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                p?.let { Text(stringResource(R.string.live_overlay_min_left, ((it.stop - now) / 60_000).toInt().coerceAtLeast(0)), fontSize = 13.sp, color = Color.White.copy(alpha = .8f), modifier = Modifier.padding(top = 4.dp)) }
                p?.desc?.let { org.imdtv.iptvtv.ui.ScrollingText(it, fontSize = 13.sp, lineHeight = 18.sp, color = Color.White.copy(alpha = .85f), maxLines = 5, modifier = Modifier.padding(top = 8.dp)) }
            }
        }
    }
}

/** A channel on Home: its logo on a glass tile, then its name, the programme on now and how far through it is. */
@Composable
private fun ChannelCard(ch: ChannelEntity, p: GuideProgramme?, now: Long, name: String, logoSource: List<org.imdtv.iptvtv.data.settings.LogoKind>, modifier: Modifier,
                        onFocused: () -> Unit, onClick: () -> Unit) {
    FocusBox(onClick = onClick, onFocused = onFocused, modifier = modifier) { f ->
        Column(Modifier.width(196.dp)) {
            Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(10.dp)).glass(RoundedCornerShape(10.dp)).background(Color(0x26FFFFFF))
                .border(if (f) 3.dp else 1.dp, if (f) Color.White else Color(0x40FFFFFF), RoundedCornerShape(10.dp))) {
                // The programme's own picture when the guide has one (the logo small in its corner), else the logo.
                val pic = p?.icon
                if (pic != null) {
                    coil.compose.AsyncImage(pic, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.padding(6.dp).size(width = 44.dp, height = 26.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x99000000)).padding(3.dp)) {
                        ChannelLogo(ch, logoSource, Modifier.fillMaxSize())
                    }
                } else ChannelLogo(ch, logoSource, Modifier.fillMaxSize().padding(18.dp))
            }
            Text(p?.title ?: name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Text(name, fontSize = 11.sp, color = LocalTheme.current.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            p?.takeIf { it.start <= now }?.let {
                Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x33FFFFFF))) {
                    Box(Modifier.fillMaxWidth(progressOf(it, now)).fillMaxHeight().background(Color.White))
                }
            }
        }
    }
}
