package org.imdtv.iptvtv.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.platform.LocalContext
import org.imdtv.iptvtv.R

/** The logo's animation when the app opens from cold. A key or a tap skips it. */
class Opening(play: Boolean) {
    enum class Phase { PLAYING, COVERING, GONE }
    var phase by mutableStateOf(if (play) Phase.PLAYING else Phase.GONE)
    val playing get() = phase == Phase.PLAYING
    fun end() { if (playing) phase = Phase.COVERING }
    /** Not this time: the screens start at once. */
    fun skip() { if (playing) phase = Phase.GONE }
}

/** Only where the app doesn't open straight onto the last channel: a first run, or Last channel on start off (user, 2 Dec). */
internal fun opensWithLogo(start: List<Screen>) = start.lastOrNull() !is Screen.Player

/**
 * As setContent, after the opening logo. [content] isn't built while the logo moves (building it makes a box stutter, and
 * it starts the live preview): it is built under the finished logo, which then fades.
 */
fun ComponentActivity.setContentAfterLogo(opening: Opening, content: @Composable () -> Unit) = setContent {
    Box(Modifier.fillMaxSize()) {
        if (!opening.playing) content()
        if (opening.phase != Opening.Phase.GONE) OpeningLogo(opening)
    }
}

/** Where everything is [ms] into the animation; lengths are in the wordmark's own units (art/logo.svg, 910.7 x 248.6). */
internal data class OpeningFrame(val imd: Float, val imdX: Float, val tvX: Float, val arrowIn: Float, val arrow: Float)

internal const val OPENING_MS = 2_550
private val out = CubicBezierEasing(.2f, .75f, .2f, 1f)
private val inOut = CubicBezierEasing(.42f, 0f, .58f, 1f)

internal fun openingFrame(ms: Float): OpeningFrame {
    fun part(start: Int, length: Int, e: Easing) = e.transform(((ms - start) / length).coerceIn(0f, 1f))
    return OpeningFrame(
        imd = part(0, 350, LinearEasing), imdX = (part(0, 800, out) - 1) * 420f,
        tvX = (part(650, 700, out) - 1) * 350f,
        arrowIn = part(1_250, 250, out), arrow = part(1_400, 750, inOut),
    )
}

/** The wordmark's shapes in drawing order: I, M, D, TV, the arrow. */
internal fun logoParts(res: android.content.res.Resources): List<Pair<Path, Brush>> =
    ImageVector.vectorResource(null, res, R.drawable.logo).root.filterIsInstance<VectorPath>()
        .map { p -> p.pathData.toPath().apply { fillType = p.pathFillType } to p.fill!! }

@Composable
private fun OpeningLogo(opening: Opening) {
    val res = LocalContext.current.resources
    val parts = remember { runCatching { logoParts(res) }.onFailure { android.util.Log.w("Opening", "no logo", it) }.getOrNull()?.takeIf { it.size == 5 } }
    val ms = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        // Never keep anyone out of the app over a picture.
        if (parts != null) ms.animateTo(OPENING_MS.toFloat(), tween(OPENING_MS, easing = LinearEasing))
        opening.end()
    }
    LaunchedEffect(opening.phase) {
        if (opening.phase != Opening.Phase.COVERING) return@LaunchedEffect
        ms.snapTo(OPENING_MS.toFloat())
        withFrameNanos { }; withFrameNanos { } // the screens' first, slow frames
        fade.animateTo(0f, tween(250))
        opening.phase = Opening.Phase.GONE
    }
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }) {
        drawRect(Brush.linearGradient(0f to Color(0xFF0A1753), .55f to Color(0xFF1A39A6), 1f to Color(0xFF3459CA), end = Offset(size.width, size.height)))
        parts?.let { drawOpening(it, openingFrame(ms.value)) }
    }
}

private const val LOGO_W = 910.7387f
private const val LOGO_H = 248.581f
/** Where TV comes out: D's right edge, which is also T's left. */
private const val D_RIGHT = 449.1712f
/** The arrow's centre at rest; where it starts, in the gap of TV's V; and where it has risen out of the V. */
private val ARROW_AT = Offset(828.75f, 124.29f)
private val ARROW_IN_V = Offset(716f, 140f)
private val ARROW_OUT = Offset(716f, 40f)

/** One wordmark unit in pixels: the logo is 40% of the screen's width. */
internal fun openingUnit(size: Size) = size.width * .4f / LOGO_W

/** IMD slides in from the left, TV out of the D, then a small V out of TV's V that turns and grows into the arrow. */
internal fun DrawScope.drawOpening(parts: List<Pair<Path, Brush>>, f: OpeningFrame) {
    val u = openingUnit(size)
    val left = (size.width - LOGO_W * u) / 2
    val top = (size.height - LOGO_H * u) / 2
    withTransform({ translate(left, top); scale(u, u, Offset.Zero) }) {
        if (f.arrowIn > 0f) {
            // Behind TV, so it comes out of the V. A V turned a quarter anticlockwise is the arrow.
            val at = if (f.arrow > 0f) lerp(ARROW_OUT, ARROW_AT, f.arrow) else lerp(ARROW_IN_V, ARROW_OUT, f.arrowIn)
            val s = if (f.arrow > 0f) .5f + .5f * f.arrow else .25f + .25f * f.arrowIn
            withTransform({ translate(at.x - ARROW_AT.x, at.y - ARROW_AT.y); rotate(90f * (1 - f.arrow), ARROW_AT); scale(s, s, ARROW_AT) }) {
                drawPath(parts[4].first, parts[4].second, alpha = f.arrowIn)
            }
        }
        withTransform({ translate(f.imdX, 0f) }) { for (i in 0..2) drawPath(parts[i].first, parts[i].second, alpha = f.imd) }
        clipRect(left = D_RIGHT + f.imdX) { withTransform({ translate(f.imdX + f.tvX, 0f) }) { drawPath(parts[3].first, parts[3].second) } }
    }
}
