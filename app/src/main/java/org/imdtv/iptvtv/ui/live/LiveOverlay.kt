package org.imdtv.iptvtv.ui.live

import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.setValue

import org.imdtv.iptvtv.ui.hasCatchUp
import androidx.compose.ui.res.stringResource
import org.imdtv.iptvtv.R

import org.imdtv.iptvtv.ui.theme.glass
import org.imdtv.iptvtv.data.settings.ThemeId
import org.imdtv.iptvtv.ui.theme.LocalTheme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import org.imdtv.iptvtv.data.settings.LogoKind
import org.imdtv.iptvtv.ui.ChannelLogo
import org.imdtv.iptvtv.data.catalogue.displayName
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.repo.GuideProgramme
import org.imdtv.iptvtv.player.badges
import org.imdtv.iptvtv.ui.FocusBox
import org.imdtv.iptvtv.ui.clockTime

/** Info overlay over live full screen: every theme has the 1.3 glass controls (user, 22 Dec: Celestial Glass's in every theme). */
@Composable
fun LiveOverlay(vm: LiveViewModel, showClock: Boolean, onPick: (ChannelEntity) -> Unit, onMenuOpen: (Boolean) -> Unit = {}) =
    GlassLiveOverlay(vm, showClock, onPick, onMenuOpen)

/**
 * 1.3 glass themes: channel logo and big title, the badges (resolution, FPS, audio), a timeline with its start and time left,
 * then a centred row of round buttons: Record and Stop (only with recording on), rewind / pause / fast-forward (live pause),
 * the Settings cog and Multi-Watch; under them an arrow to the recent channels (#204, Down onto it slides the controls up over their cards, Up or Back down again);
 * the focused button's name under the row, ● LIVE at the bottom right while it shows.
 */
@Composable
private fun GlassLiveOverlay(vm: LiveViewModel, showClock: Boolean, onPick: (ChannelEntity) -> Unit, onMenuOpen: (Boolean) -> Unit) {
    val now by vm.now.collectAsState()
    val focused by vm.focused.collectAsState()
    val channels by vm.channels.collectAsState()
    val programmes by vm.programmes.collectAsState()
    val recentProgs by vm.recentProgrammes.collectAsState()
    val strip by vm.strip.collectAsState()
    val logoSource by vm.logoSource.collectAsState()
    val formats by vm.player.formats.collectAsState()
    val recordingOn by vm.recordingOn.collectAsState()
    val recordButtons by vm.recordButtons.collectAsState()
    val recordingOnChannel by vm.recordingOnChannel.collectAsState()
    val ch = channels.find { it.id == focused?.id } ?: focused ?: return
    val progs = programmes[ch.id] ?: recentProgs[ch.id].orEmpty()
    val cur = progs.firstOrNull { it.start <= now && now < it.stop }?.takeUnless { it.fromName }
    val progress = cur?.let { ((now - it.start).toFloat() / (it.stop - it.start)).coerceIn(0f, 1f) }
    val shift = org.imdtv.iptvtv.ui.shiftNow(vm.player)
    val rec = recordingOnChannel[ch.id]

    val menus = remember(vm) { GuideState(vm, 0, androidx.compose.foundation.lazy.LazyListState(), false, previews = false) }
    GuideMenus(vm, menus)
    val menuOpen = menus.menu != null
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onMenuOpen(false) } }
    val start = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { start.requestFocus() } }
    var label by remember { androidx.compose.runtime.mutableStateOf("") }
    val recents = if (vm.settings.collectAsState().value.showOverlayRecents) vm.recents.collectAsState().value else emptyList()
    var recentsOpen by remember { androidx.compose.runtime.mutableStateOf(false) }
    val firstCard = remember { FocusRequester() }
    androidx.activity.compose.BackHandler(enabled = recentsOpen) { recentsOpen = false }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { recentsOpen }.drop(1).collect { open -> withFrameNanos { }; runCatching { (if (open) firstCard else start).requestFocus() } }
    }
    // Up guide (user, 20 Dec): Up onto the pill above the logo swaps the info for the category's channels with now and next.
    var guideOpen by remember { androidx.compose.runtime.mutableStateOf(false) }
    val guideRow = remember { FocusRequester() }
    androidx.activity.compose.BackHandler(enabled = guideOpen) { guideOpen = false }
    // A menu or the guide holds the overlay up: no 5 s hide while choosing a channel.
    LaunchedEffect(menuOpen, guideOpen) { onMenuOpen(menuOpen || guideOpen) }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { guideOpen }.drop(1).collect { open -> withFrameNanos { }; runCatching { (if (open) guideRow else start).requestFocus() } }
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient((if (recentsOpen || guideOpen) .2f else .4f) to Color.Transparent, (if (recentsOpen || guideOpen) .55f else .72f) to Color(0xB3000000), 1f to Color(0xE6000000))))
        if (showClock) Text(clockTime(now), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 48.dp, top = 26.dp))
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 18.dp).onKeyEvent { e ->
            // Up / Down move focus as ever (the live pause bar); with nothing further that way they open the guide / recent channels.
            if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || guideOpen || recentsOpen) return@onKeyEvent false
            when (e.key) {
                androidx.compose.ui.input.key.Key.DirectionUp -> { if (!focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up) && channels.isNotEmpty()) { label = ""; guideOpen = true }; true }
                androidx.compose.ui.input.key.Key.DirectionDown -> { if (!focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) && recents.isNotEmpty()) { label = ""; recentsOpen = true }; true }
                else -> false
            }
        }) {
            if (guideOpen) UpGuide(channels, ch.id, now, programmes, recentProgs, strip, logoSource, guideRow, onPick)
            else Column(Modifier.fillMaxWidth().padding(horizontal = 48.dp)) {
            org.imdtv.iptvtv.ui.HeaderLogo(ch, logoSource, 64.dp, 40.dp, fontSize = 14.sp)
            Text(cur?.title ?: ch.displayName(strip), fontSize = 30.sp * org.imdtv.iptvtv.ui.LocalTitleScale.current, fontWeight = FontWeight.SemiBold, color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cur != null) Text(ch.displayName(strip), fontSize = 13.sp, color = Color.White.copy(alpha = .85f), maxLines = 1)
                if (vm.settings.collectAsState().value.playlistInPlayer) vm.playlistNames.collectAsState().value[ch.providerId]?.let {
                    Text(it, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp)) }
                if (ch.hasCatchUp) CatchUpClock(Color.White)
                badges(formats).forEach { b -> // resolution, the FPS counter (#127), audio
                    Text(b, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                        modifier = Modifier.border(1.dp, Color(0xB3FFFFFF), RoundedCornerShape(3.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                }
            }
            // The timeline: live pause's kept stretch when it's on, else how far through the programme.
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(cur?.let { clockTime(it.start) }.orEmpty(), fontSize = 13.sp, color = Color.White, modifier = Modifier.width(64.dp))
                if (shift != null) ShiftSeekBar(vm.player, Modifier.weight(1f))
                else Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x33FFFFFF))) {
                    if (progress != null) Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(LocalTheme.current.colors.focus))
                }
                Text(cur?.let { stringResource(R.string.osd_time_left, org.imdtv.iptvtv.ui.duration((it.stop - now).coerceAtLeast(0))) }.orEmpty(),
                    fontSize = 13.sp, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(96.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                if (recordingOn && recordButtons) { // #254: the buttons can be hidden with recording left on
                    RoundButton(stringResource(R.string.live_menu_record_now), { label = it }, onClick = { if (rec == null) vm.recordNow(ch) }) { f ->
                        Box(Modifier.size(14.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFE5332A).copy(alpha = if (rec != null || f) 1f else .9f)))
                    }
                    RoundButton(stringResource(R.string.live_menu_stop_recording), { label = it }, enabled = rec != null, onClick = { rec?.let(vm::stopRecording) }) { f ->
                        Box(Modifier.size(12.dp).background(if (f) Color.Black else Color.White.copy(alpha = if (rec != null) 1f else .4f)))
                    }
                }
                if (shift != null) {
                    val (paused, _) = shift
                    RoundScan(stringResource(R.string.live_shift_back), androidx.media3.ui.R.drawable.exo_icon_rewind, -1, vm.player) { label = it }
                    RoundButton(stringResource(if (paused) R.string.live_shift_play else R.string.live_shift_pause), { label = it }, Modifier.focusRequester(start), big = true,
                        onClick = { vm.player.shiftPause(!paused) }) { f -> OsdIcon(if (paused) androidx.media3.ui.R.drawable.exo_icon_play else androidx.media3.ui.R.drawable.exo_icon_pause, f) }
                    RoundScan(stringResource(R.string.live_shift_forward), androidx.media3.ui.R.drawable.exo_icon_fastforward, 1, vm.player) { label = it }
                }
                RoundButton(stringResource(R.string.live_overlay_settings), { label = it }, if (shift == null) Modifier.focusRequester(start) else Modifier,
                    onClick = { menus.menu = GuideMenu.Player(ch) }) { f -> OsdIcon(R.drawable.ic_tab_settings, f) }
                RoundButton(stringResource(R.string.multi_add), { label = it }, onClick = { vm.multiWatch.tryEmit(ch) }) { f -> OsdIcon(R.drawable.ic_multiwatch, f) }
                // User, 21 Dec: what Up / Down do, beside the last button instead of rows of their own (more picture).
                if (!guideOpen && !recentsOpen && (channels.isNotEmpty() || recents.isNotEmpty())) Column(Modifier.padding(start = 4.dp)) {
                    if (channels.isNotEmpty()) KeyHint(up = true, stringResource(R.string.live_tv_guide))
                    if (recents.isNotEmpty()) KeyHint(up = false, stringResource(R.string.q_home_channels))
                }
            }
            Text(label, fontSize = 13.sp, color = Color.White, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp))
        }
            androidx.compose.animation.AnimatedVisibility(recentsOpen, enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
                LazyRow(Modifier.padding(top = 10.dp).height(ROW_HEIGHT).onPreviewKeyEvent { e ->
                    (e.key == androidx.compose.ui.input.key.Key.DirectionUp).also { if (it && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) recentsOpen = false }
                }, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 48.dp)) {
                    items(recents, key = { it.id }) { r ->
                        val rp = recentProgs[r.id].orEmpty().firstOrNull { it.start <= now && now < it.stop }
                        OverlayCard(onClick = { onPick(r) }, if (r.id == recents.first().id) Modifier.focusRequester(firstCard) else Modifier) { f -> RecentCard(r, r.displayName(strip), rp, f, logoSource) }
                    }
                }
            }
        }
        // ● LIVE only while the controls show (user, 18 Dec); behind live it says how far. The open cards take its place.
        val behind = shift?.second
        if (!recentsOpen && !guideOpen) Row(Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFE5332A)))
            Text("  " + if (behind == null || (!shift.first && behind < org.imdtv.iptvtv.ui.SHIFT_LIVE)) stringResource(R.string.live_badge_live) else org.imdtv.iptvtv.ui.shiftLabel(behind),
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
    }
}

/** The Up guide: about five rows of [channels], opened on the one playing ([playing]; else the first); Up/Down stop at the ends. */
@Composable
private fun UpGuide(channels: List<ChannelEntity>, playing: Long, now: Long, programmes: Map<Long, List<GuideProgramme>>, recentProgs: Map<Long, List<GuideProgramme>>,
                    strip: List<String>, logoSource: List<LogoKind>, first: FocusRequester, onPick: (ChannelEntity) -> Unit) {
    val at = channels.indexOfFirst { it.id == playing }.coerceAtLeast(0)
    val list = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (at - 2).coerceAtLeast(0))
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().height(UP_ROW * 5), state = list,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 48.dp)) {
        items(channels.size, key = { channels[it].id }) { i ->
            val c = channels[i]
            val (cur, next) = nowNext(programmes[c.id] ?: recentProgs[c.id].orEmpty(), now)
            val edges = Modifier.focusProperties {
                if (i == 0) up = FocusRequester.Cancel
                if (i == channels.lastIndex) down = FocusRequester.Cancel
            }
            FocusBox(onClick = { onPick(c) }, modifier = (if (i == at) Modifier.focusRequester(first) else Modifier).then(edges).fillMaxWidth().height(UP_ROW).padding(vertical = 2.dp)) { f ->
                val fg = if (f) Color.Black else Color.White
                Row(Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).background(if (f) Color.White else Color(0x1FFFFFFF)).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (c.id == playing) "▶" else "", fontSize = 11.sp, color = fg, modifier = Modifier.width(16.dp))
                    Box(Modifier.size(44.dp, 26.dp), contentAlignment = Alignment.Center) { ChannelLogo(c, logoSource, Modifier.fillMaxSize(), fontSize = 11.sp) }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.displayName(strip), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                            Text("   " + (cur?.title ?: stringResource(R.string.live_no_guide_info)), fontSize = 13.sp, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (cur != null) Box(Modifier.width(120.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(fg.copy(alpha = .25f))) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth(((now - cur.start).toFloat() / (cur.stop - cur.start)).coerceIn(0f, 1f)).background(if (f) Color.Black else LocalTheme.current.colors.focus))
                            }
                            if (next != null) Text((if (cur != null) "   " else "") + clockTime(next.start) + "  " + next.title, fontSize = 11.sp, color = fg.copy(alpha = .7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

private val UP_ROW = 52.dp

@Composable
private fun OsdIcon(icon: Int, focused: Boolean) =
    androidx.tv.material3.Icon(androidx.compose.ui.res.painterResource(icon), null, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(20.dp))

/** "⌃ TV guide" / "⌄ Recent channels": what Up / Down do from the buttons (not focusable). */
@Composable
private fun KeyHint(up: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        // An arrow with a stem: tip at the top for Up, at the bottom for Down.
        androidx.compose.foundation.Canvas(Modifier.size(10.dp, 12.dp)) {
            val w = 1.6.dp.toPx(); val cap = androidx.compose.ui.graphics.StrokeCap.Round
            val tip = if (up) w else size.height - w; val tail = if (up) size.height - w else w
            val head = if (up) tip + size.width / 2 else tip - size.width / 2
            drawLine(Color.White, Offset(size.width / 2, tail), Offset(size.width / 2, tip), w, cap)
            drawLine(Color.White, Offset(w, head), Offset(size.width / 2, tip), w, cap); drawLine(Color.White, Offset(size.width - w, head), Offset(size.width / 2, tip), w, cap)
        }
        Text(text, fontSize = 12.sp, color = Color.White.copy(alpha = .85f), modifier = Modifier.padding(start = 6.dp))
    }
}

/** A round OSD button: white when focused; [onLabel] gets its name for the line under the row (and screen readers). */
@Composable
private fun RoundButton(name: String, onLabel: (String) -> Unit, modifier: Modifier = Modifier, big: Boolean = false, enabled: Boolean = true,
                        onClick: () -> Unit, content: @Composable (Boolean) -> Unit) {
    FocusBox(onClick = { if (enabled) onClick() }, onFocused = { onLabel(name) },
        modifier = modifier.size(if (big) 56.dp else 46.dp).semantics { contentDescription = name }) { f ->
        Box(Modifier.fillMaxSize().clip(androidx.compose.foundation.shape.CircleShape).background(if (f) Color.White else Color.Transparent) // user, 21 Dec: no fill until focused
            .then(if (!f) Modifier.border(if (big) 2.dp else 1.5.dp, LocalTheme.current.colors.focus, androidx.compose.foundation.shape.CircleShape) else Modifier),
            contentAlignment = Alignment.Center) { content(f) }
    }
}

/** Round rewind / fast-forward with live pause's scan keys (held = 2x, pressed = 2x, 3x, 4x). */
@Composable
private fun RoundScan(name: String, icon: Int, dir: Int, player: org.imdtv.iptvtv.player.PlayerManager, onLabel: (String) -> Unit) {
    val held = remember { org.imdtv.iptvtv.ui.ScanHold() }
    val speed = player.scan.collectAsState().value.takeIf { it * dir > 0 }
    RoundButton(name, onLabel, Modifier.onPreviewKeyEvent { e ->
        (e.key == androidx.compose.ui.input.key.Key.DirectionCenter || e.key == androidx.compose.ui.input.key.Key.Enter) && held.key(e, dir, player)
    }, onClick = { player.shiftScan(dir) }) { f ->
        if (speed == null) OsdIcon(icon, f) else Text("${kotlin.math.abs(speed)}x", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (f) Color.Black else Color.White)
    }
}

/**
 * Live pause's kept stretch as a bar, live at the right end (#158). Focused it thickens and shows how far behind;
 * Left/Right jump [SEEK_STEP_MS] back or forward (forward stops at live). Key-ups are swallowed with their presses.
 */
@Composable
private fun ShiftSeekBar(player: org.imdtv.iptvtv.player.PlayerManager, modifier: Modifier = Modifier) {
    val state = androidx.compose.runtime.produceState(player.shiftState(), player) {
        // A jump reloads the stream and the state reads null a moment: keep the bar (and its focus) meanwhile.
        while (true) { kotlinx.coroutines.delay(500); value = player.shiftState() ?: value }
    }.value ?: return
    val (behind, most) = state
    val at = shiftBarFraction(behind, most)
    FocusBox(onClick = {}, modifier = modifier.fillMaxWidth().height(22.dp).onPreviewKeyEvent { e ->
        val dir = when (e.key) { androidx.compose.ui.input.key.Key.DirectionLeft -> -1; androidx.compose.ui.input.key.Key.DirectionRight -> 1; else -> return@onPreviewKeyEvent false }
        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) player.shiftBy(dir * player.skipMs(dir, SEEK_STEP_MS))
        true
    }) { f ->
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(if (f) 6.dp else 2.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x33FFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(at).background(if (f) LocalTheme.current.colors.focus else Color.White))
            }
            if (f) Text(if (behind < org.imdtv.iptvtv.ui.SHIFT_LIVE) stringResource(R.string.live_badge_live) else org.imdtv.iptvtv.ui.shiftLabel(behind),
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(start = 10.dp))
        }
    }
}

/** Where the picture is along what live pause kept: 0 = the oldest kept, 1 = live. */
/** Up guide: the programme on at [now] and the one after it; name-as-guide entries (no real times) count as neither. */
internal fun nowNext(progs: List<GuideProgramme>, now: Long): Pair<GuideProgramme?, GuideProgramme?> {
    val real = progs.filter { !it.fromName }
    val cur = real.firstOrNull { it.start <= now && now < it.stop }
    val from = cur?.stop ?: now
    return cur to real.filter { it.start >= from }.minByOrNull { it.start }
}

internal fun shiftBarFraction(behind: Long, most: Long): Float = if (most <= 0) 1f else (1f - behind.toFloat() / most).coerceIn(0f, 1f)
internal const val SEEK_STEP_MS = 30_000L

private val ROW_HEIGHT = 78.dp

@Composable
private fun OverlayCard(onClick: () -> Unit, modifier: Modifier = Modifier, width: androidx.compose.ui.unit.Dp = 190.dp, content: @Composable (Boolean) -> Unit) {
    FocusBox(onClick = onClick, modifier = modifier.width(width).fillMaxHeight()) { f ->
        val smoked = !f && LocalTheme.current.id == ThemeId.LIQUID_GLASS
        Box(Modifier.fillMaxSize().then(if (smoked) Modifier.glass(RoundedCornerShape(6.dp), smoked = true)
            else Modifier.clip(RoundedCornerShape(6.dp)).background(if (f) LocalTheme.current.colors.focus else Color(0x33FFFFFF)))) { content(f) }
    }
}

@Composable
private fun RecentCard(ch: ChannelEntity, name: String, cur: GuideProgramme?, focused: Boolean, logoSource: List<LogoKind>) {
    val fg = if (focused) LocalTheme.current.colors.onFocus else Color.White
    Row(Modifier.fillMaxSize().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp, 34.dp), contentAlignment = Alignment.Center) {
            ChannelLogo(ch, logoSource, Modifier.fillMaxSize().padding(3.dp), fontSize = 12.sp)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(((ch.customNumber ?: ch.number)?.takeIf { org.imdtv.iptvtv.ui.LocalShowNumbers.current }?.let { "$it  " }.orEmpty()) + name, fontSize = 12.sp * org.imdtv.iptvtv.ui.LocalTitleScale.current, fontWeight = FontWeight.SemiBold,
                color = fg, maxLines = if (cur?.fromName == true) 2 else 1, overflow = TextOverflow.Ellipsis) // name as guide: the name has the room the title had
            if (cur?.fromName != true) Text(cur?.title ?: stringResource(R.string.live_no_guide_info), fontSize = 11.sp * org.imdtv.iptvtv.ui.LocalTitleScale.current, color = fg.copy(alpha = .75f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
