package com.crosspaste.ui

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.crosspaste.ui.MacSearchWindowMotion.restingBounds
import java.awt.geom.Rectangle2D
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MacSearchWindowMotionTest {

    @Test
    fun `resting bounds follow the absolute position and size`() {
        val state =
            WindowState(
                placement = WindowPlacement.Floating,
                position = WindowPosition(-1440.dp, 600.5.dp),
                size = DpSize(1440.dp, 300.dp),
            )

        assertEquals(Rectangle2D.Double(-1440.0, 600.5, 1440.0, 300.0), state.restingBounds())
    }

    @Test
    fun `no resting bounds without an absolute position`() {
        val state =
            WindowState(
                position = WindowPosition.PlatformDefault,
                size = DpSize(1440.dp, 300.dp),
            )

        assertNull(state.restingBounds())
    }

    @Test
    fun `no resting bounds with an unspecified size`() {
        val state =
            WindowState(
                position = WindowPosition(0.dp, 600.dp),
                size = DpSize.Unspecified,
            )

        assertNull(state.restingBounds())
    }
}
