package org.imdtv.iptvtv.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpeningLogoTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val parts by lazy { logoParts(rule.activity.resources) }

    private fun frame(draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit): android.graphics.Bitmap {
        val image = ImageBitmap(960, 540)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(960f, 540f)) { drawRect(Color(0xFF1A39A6)); draw() }
        return image.asAndroidBitmap()
    }
    private fun frame(ms: Float) = frame { drawOpening(parts, openingFrame(ms)) }

    @Test fun endsOnTheLogoAtRest() {
        val f = openingFrame(OPENING_MS.toFloat())
        assertEquals(OpeningFrame(1f, 0f, 0f, 1f, 1f), f)
        assertEquals(f, openingFrame(9_999f))
        assertEquals(5, parts.size)
    }

    @Test fun nothingShowsAtTheStart() {
        val b = frame(0f)
        for (x in 0 until 960 step 3) for (y in 0 until 540 step 3) assertEquals("$x,$y", 0xFF1A39A6.toInt(), b.getPixel(x, y))
    }

    /** The last frame is the wordmark exactly as the app shows it: the arrow lands in its place. */
    @Test fun landsOnTheStillLogo() {
        val u = openingUnit(Size(960f, 540f))
        val still = frame { withTransform({ translate((960 - 910.7387f * u) / 2, (540 - 248.581f * u) / 2); scale(u, u, androidx.compose.ui.geometry.Offset.Zero) }) {
            parts.forEach { (p, b) -> drawPath(p, b) } } }
        val end = frame(OPENING_MS.toFloat())
        var off = 0
        for (x in 0 until 960) for (y in 0 until 540) if (end.getPixel(x, y) != still.getPixel(x, y)) off++
        assertTrue("$off pixels differ", off < 40) // anti-aliasing only
    }

    @Test fun theScreensWaitForTheLogoAndASkipBringsThem() {
        val opening = Opening(play = true)
        rule.mainClock.autoAdvance = false
        rule.activity.setContentAfterLogo(opening) { BasicText("guide") }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.onNodeWithText("guide").assertDoesNotExist()
        rule.runOnUiThread { opening.end(); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        repeat(60) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
        rule.onNodeWithText("guide").assertExists()
        assertEquals(Opening.Phase.GONE, opening.phase)
    }

    @Test fun noLogoWhenNotCold() {
        rule.activity.setContentAfterLogo(Opening(play = false)) { BasicText("guide") }
        rule.onNodeWithText("guide").assertExists()
    }
}
