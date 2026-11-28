package com.crosspaste.ui.paste.side.preview

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.crosspaste.ui.LocalThemeState
import com.crosspaste.ui.theme.AppUIColors
import com.crosspaste.ui.theme.AppUISize.tiny
import kotlin.math.ceil
import kotlin.math.min

/**
 * Card colors of the search window, after Paste: in the dark theme the cards sit on a dark
 * gray instead of the near-black app background, and image cards show transparency as a
 * dark checkerboard. The light theme keeps the plain background and the light checkerboard.
 */
object SideCardBackground {

    private val darkCardColor = Color(0xFF141414)
    private val darkCheckerDark = Color(0xFF1F1F1F)
    private val darkCheckerLight = Color(0xFF2D2D2D)
    private val lightCheckerDark = Color(0xFFE2E2E2)
    private val lightCheckerLight = Color(0xFFFFFFFF)
    private val darkLinkGradientTop = Color(0xFF3C3C3C)
    private val darkLinkGradientBottom = Color(0xFF1A1A1A)
    private val lightLinkGradientTop = Color(0xFFE4E4E4)
    private val lightLinkGradientBottom = Color(0xFFF6F6F6)

    val color: Color
        @Composable @ReadOnlyComposable
        get() =
            if (LocalThemeState.current.isCurrentThemeDark) {
                darkCardColor
            } else {
                AppUIColors.pasteBackground
            }

    /** Top and bottom colors of the gradient behind a link card's site icon. */
    val linkPreviewGradient: Pair<Color, Color>
        @Composable @ReadOnlyComposable
        get() =
            if (LocalThemeState.current.isCurrentThemeDark) {
                darkLinkGradientTop to darkLinkGradientBottom
            } else {
                lightLinkGradientTop to lightLinkGradientBottom
            }

    /** The two alternating cell colors of the checkerboard behind image cards: (base, cell). */
    val checkerColors: Pair<Color, Color>
        @Composable @ReadOnlyComposable
        get() =
            if (LocalThemeState.current.isCurrentThemeDark) {
                darkCheckerDark to darkCheckerLight
            } else {
                lightCheckerLight to lightCheckerDark
            }
}

/** Paste-style transparency checkerboard filling the area behind an image card's picture. */
@Composable
fun SideCheckerboard(modifier: Modifier = Modifier) {
    val (base, cell) = SideCardBackground.checkerColors
    Canvas(modifier = modifier) {
        drawRect(color = base)
        val step = tiny.toPx()
        if (step <= 0f) return@Canvas
        val columns = ceil(size.width / step).toInt()
        val rows = ceil(size.height / step).toInt()
        for (i in 0 until columns) {
            for (j in 0 until rows) {
                if ((i + j) % 2 == 0) continue
                val x = i * step
                val y = j * step
                drawRect(
                    color = cell,
                    topLeft = Offset(x, y),
                    size = Size(min(step, size.width - x), min(step, size.height - y)),
                )
            }
        }
    }
}
