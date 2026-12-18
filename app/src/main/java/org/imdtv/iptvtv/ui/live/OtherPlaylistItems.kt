package org.imdtv.iptvtv.ui.live

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.db.CategoryEntity
import org.imdtv.iptvtv.data.repo.OtherPlaylist

/** How a rail draws one row of the playlist sections; [header] rows carry the chevron, [nested] rows are indented. */
typealias SectionRow = @Composable (title: String, trailing: String, header: Boolean, nested: Boolean, onClick: () -> Unit) -> Unit

/**
 * After the active playlist's categories: each other playlist as a header row (name + chevron, OK/Right opens or
 * closes it) with its categories nested under it. Picking one of those switches to that playlist ([onPick]).
 */
fun LazyListScope.otherPlaylistItems(
    others: List<OtherPlaylist>, expanded: Set<Long>, onToggle: (Long) -> Unit, onPick: (CategoryEntity) -> Unit,
    /** Wraps each row (by its item key), e.g. to track or request focus on it. */
    wrap: (String) -> Modifier = { Modifier }, row: SectionRow,
) = others.forEach { o ->
    val open = o.provider.id in expanded
    item(key = "p${o.provider.id}") { Box(wrap("p${o.provider.id}")) { row(o.provider.railTitle(), if (open) "⌃" else "⌄", true, false) { onToggle(o.provider.id) } } }
    if (open) items(o.categories, key = { "o${it.first.id}" }) { (cat, n) ->
        Box(wrap("o${cat.id}")) { row(cat.name.ifEmpty { stringResource(R.string.live_uncategorised) }, if (org.imdtv.iptvtv.ui.LocalShowCategoryCounts.current) n.toString() else "", false, true) { onPick(cat) } }
    }
}

/** A playlist's section header: media servers say which kind, "Plex (Home)", "Jellyfin (Home)". */
fun org.imdtv.iptvtv.data.db.ProviderEntity.railTitle() = when (type) {
    org.imdtv.iptvtv.data.db.ProviderType.PLEX -> "Plex ($name)"
    org.imdtv.iptvtv.data.db.ProviderType.JELLYFIN -> "Jellyfin ($name)"
    org.imdtv.iptvtv.data.db.ProviderType.EMBY -> "Emby ($name)"
    org.imdtv.iptvtv.data.db.ProviderType.STREMIO -> "Stremio ($name)"
    else -> name
}

/** The item keys [otherPlaylistItems] lays out, in order. */
fun otherPlaylistKeys(others: List<OtherPlaylist>, expanded: Set<Long>): List<String> = others.flatMap { o ->
    listOf("p${o.provider.id}") + if (o.provider.id in expanded) o.categories.map { "o${it.first.id}" } else emptyList()
}

/**
 * Hold Up / Down in a rail of sections starting at [starts] (ascending, first is 0): from [from], Up goes to the top of
 * its section, or the previous section's top when already there; Down to the next section's top, or the last row.
 */
fun railJump(starts: List<Int>, size: Int, from: Int, up: Boolean): Int =
    if (up) starts.lastOrNull { it < from } ?: 0
    else starts.firstOrNull { it > from } ?: (size - 1).coerceAtLeast(0)

/** [set] with [id] added, or removed if it was there. */
fun Set<Long>.toggled(id: Long) = if (id in this) this - id else this + id

/**
 * A rail's keys over [keys] (its rows, in order, as laid out in [state]): Channel/Page Up/Down move a screen; hold
 * Up/Down jumps by section (sections start at [starts], see railJump). [onKey] true = handled; give each row [track].
 */
class RailKeys internal constructor(private val state: androidx.compose.foundation.lazy.LazyListState) {
    internal var keys: List<String> = emptyList()
    internal var starts: List<Int> = emptyList()
    internal var holdJump = true
    internal var holdSides = false
    /** Celestial Q's column: hold Left/Right jumps as well as hold Up/Down. */
    internal var holdBoth = false
    private var focused: String? = null
    /** Left/Right mode: the side key pressed in this rail (a hold that opened the rail isn't one) and whether it jumped. */
    private var sidePress: Key? = null
    private var sideJumped = false
    private var holdFrom = -1
    internal var jumpKey by androidx.compose.runtime.mutableStateOf<String?>(null)
    internal val jumpFocus = androidx.compose.ui.focus.FocusRequester()

    fun track(key: String): Modifier = Modifier.onFocusChanged { if (it.hasFocus) focused = key }
        .then(if (key == jumpKey) Modifier.focusRequester(jumpFocus) else Modifier)

    fun onKey(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val down = e.type == KeyEventType.KeyDown
        pageKey(e.key)?.let { d -> // a screen of entries at a time (issue #10)
            val at = keys.indexOf(focused)
            if (down && at >= 0) jumpKey = keys[(at + d * (state.layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)).coerceIn(0, keys.lastIndex)]
            return true
        }
        if (holdSides && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) return sideKey(e, down)
        if (holdSides && !holdBoth || e.key != Key.DirectionUp && e.key != Key.DirectionDown || !down || !holdJump) return false
        val r = e.nativeKeyEvent.repeatCount
        // Remember where the press started: its first step already moved focus a row before the hold shows.
        if (r == 0) { holdFrom = keys.indexOf(focused); return false }
        if (r == 1 && holdFrom >= 0) jumpKey = keys[railJump(starts, keys.size, holdFrom, e.key == Key.DirectionUp)]
        return true // the rest of the hold does nothing
    }

    /**
     * #129, hold Left/Right: Left as Up (top / previous playlist), Right as Down. A short press passes its key-up on (rows
     * and the rail then act on release, see [LocalRailHoldSides]); key-ups after a jump, or of a hold begun outside, stop here.
     */
    private fun sideKey(e: androidx.compose.ui.input.key.KeyEvent, down: Boolean): Boolean {
        val r = e.nativeKeyEvent.repeatCount
        if (down && r == 0) { sidePress = e.key; sideJumped = false; holdFrom = keys.indexOf(focused); return true }
        if (sidePress != e.key) return true
        if (down) {
            if (r == 1 && holdFrom >= 0) { jumpKey = keys[railJump(starts, keys.size, holdFrom, e.key == Key.DirectionLeft)]; sideJumped = true }
            return true
        }
        sidePress = null
        return sideJumped
    }
}

/** A rail row's Right (acts like OK) or the rail's Left (closes): on press, or on release when [sides] (#129, see RailKeys). */
fun androidx.compose.ui.input.key.KeyEvent.railSide(key: Key, sides: Boolean): Boolean =
    this.key == key && type == (if (sides) KeyEventType.KeyUp else KeyEventType.KeyDown) && (sides || nativeKeyEvent.repeatCount == 0 || key == Key.DirectionRight)

/** [keys] and [starts] as in [RailKeys]; the jump scrolls the target into view, then focuses it. */
@Composable
fun rememberRailKeys(state: androidx.compose.foundation.lazy.LazyListState, keys: List<String>, starts: List<Int>, both: Boolean = false): RailKeys {
    val k = androidx.compose.runtime.remember(state) { RailKeys(state) }
    k.keys = keys; k.starts = starts; k.holdJump = org.imdtv.iptvtv.ui.LocalRailHoldJump.current; k.holdSides = org.imdtv.iptvtv.ui.LocalRailHoldSides.current || both; k.holdBoth = both
    androidx.compose.runtime.LaunchedEffect(k.jumpKey) {
        val target = k.jumpKey ?: return@LaunchedEffect
        state.scrollToItem((k.keys.indexOf(target) - 3).coerceAtLeast(0)); androidx.compose.runtime.withFrameNanos { }
        runCatching { k.jumpFocus.requestFocus() }; k.jumpKey = null
    }
    return k
}
