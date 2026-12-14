package org.imdtv.iptvtv.ui.tvfriend

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import org.imdtv.iptvtv.data.catalogue.displayName
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.settings.HeaderSize
import org.imdtv.iptvtv.ui.clockTime
import org.imdtv.iptvtv.ui.dayDate
import org.imdtv.iptvtv.ui.live.CategoryRail
import org.imdtv.iptvtv.ui.live.GLASS_GRID
import org.imdtv.iptvtv.ui.live.GuideGrid
import org.imdtv.iptvtv.ui.live.GuideMenus
import org.imdtv.iptvtv.ui.live.Hero
import org.imdtv.iptvtv.ui.live.LiveViewModel
import org.imdtv.iptvtv.ui.live.Preview
import org.imdtv.iptvtv.ui.live.PreviewEdge
import org.imdtv.iptvtv.ui.live.Timeline
import org.imdtv.iptvtv.ui.live.backOpensRail
import org.imdtv.iptvtv.ui.live.heroBadges
import org.imdtv.iptvtv.ui.live.rememberGuideState
import org.imdtv.iptvtv.ui.theme.LocalTheme

/** Taller rows with a soft lighter focus; the channel column is wide enough for number, logo and name. */
val TV_FRIEND_GRID = GLASS_GRID.copy(rowHeight = 36.dp, channelCol = 230.dp, gap = 6.dp, focusedProgramme = Color(0x40FFFFFF))

/**
 * TV Friend guide: a column of menu icons on the far left, the category list (with its playlist headers) always beside
 * it, the preview top-centre with the focused programme to its right, the date and time over the grid.
 * Left goes grid → categories → menu, Right the other way.
 */
@Composable
fun TvFriendGuideScreen(vm: LiveViewModel, sideNav: @Composable (Modifier) -> Unit, onFullScreen: (ChannelEntity) -> Unit, menuFocus: androidx.compose.ui.focus.FocusRequester) {
    val state = rememberGuideState(vm)
    androidx.compose.runtime.LaunchedEffect(vm.openRail) { if (vm.openRail) { vm.openRail = false; state.railOpen = true } }
    var screen by remember { mutableStateOf(Size.Zero) }
    val colors = LocalTheme.current.colors
    Box(Modifier.fillMaxSize().background(colors.bg.first()).onSizeChanged { screen = Size(it.width.toFloat(), it.height.toFloat()) }) {
        // Right from the menu goes back to the guide row (focus search would find the closed category list and stop).
        sideNav(Modifier.align(Alignment.CenterStart).padding(start = 12.dp).onPreviewKeyEvent { e ->
            if (e.key != Key.DirectionRight) false
            else { if (e.type == KeyEventType.KeyDown) runCatching { state.rowFocus.requestFocus() }; true }
        })
        // heldFocus: closing the list refocuses the guide row unless a layout holds focus elsewhere.
        CategoryRail(vm, state, menuFocus, Modifier.padding(start = 56.dp, top = 120.dp, bottom = 8.dp), docked = true,
            onLeft = { state.heldFocus = menuFocus; state.railOpen = false })
        Preview(vm, visible = state.previewing, screen = screen, edge = PreviewEdge.RIM,
            modifier = Modifier.padding(start = GRID_START, top = 14.dp).size(176.dp * 16 / 9, 176.dp))
        FriendHero(vm, Modifier.padding(start = GRID_START + 176.dp * 16 / 9 + 20.dp, top = 18.dp, end = 20.dp))
        Clock(vm, Modifier.padding(start = GRID_START, top = 198.dp))
        GuideGrid(vm, state, TV_FRIEND_GRID, onFullScreen, onLeftAtStart = { state.railOpen = true }, rows = 7,
            modifier = Modifier.backOpensRail(vm, state).padding(start = GRID_START, top = 222.dp, bottom = 8.dp).fillMaxSize())
        GuideMenus(vm, state)
    }
}

private val GRID_START = 56.dp + 260.dp + 12.dp

@Composable
private fun Clock(vm: LiveViewModel, modifier: Modifier) {
    val now by vm.now.collectAsState()
    Text("${dayDate(now)}, ${clockTime(now)}", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White, modifier = modifier)
}

/** The focused channel's programme beside the preview (the shared hero, its large layout). */
@Composable
private fun FriendHero(vm: LiveViewModel, modifier: Modifier) {
    val channels by vm.channels.collectAsState()
    val programmes by vm.programmes.collectAsState()
    val now by vm.now.collectAsState()
    val focused by vm.focused.collectAsState()
    val strip by vm.strip.collectAsState()
    val logoSource by vm.logoSource.collectAsState()
    val previewingId by vm.previewingId.collectAsState()
    val formats by vm.player.formats.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val hero = channels.find { it.id == focused?.id } ?: focused
    Box(modifier) {
        Hero(hero, hero?.displayName(strip).orEmpty(), programmes[focused?.id].orEmpty(), now, logoSource, heroBadges(focused?.id, previewingId, formats), Modifier,
            HeaderSize.LARGE, at = Timeline.cursorAt(cursor, now, vm.inPast.collectAsState().value), sky = true)
    }
}
