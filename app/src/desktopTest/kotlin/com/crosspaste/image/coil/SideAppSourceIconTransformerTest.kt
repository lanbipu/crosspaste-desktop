package com.crosspaste.image.coil

import coil3.size.Size
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SideAppSourceIconTransformerTest {

    @Test
    fun `trims outer transparent margin without clipping icon edges`() =
        runTest {
            val bitmap = Bitmap()
            bitmap.allocN32Pixels(100, 100)
            Canvas(bitmap).use { canvas ->
                canvas.clear(0x00000000)
                // Draw a solid red frame from (10, 10) to (90, 90) with a green interior
                Paint().use { redPaint ->
                    redPaint.color = 0xFFFF0000.toInt()
                    canvas.drawRect(Rect.makeXYWH(10f, 10f, 80f, 80f), redPaint)
                }
                Paint().use { greenPaint ->
                    greenPaint.color = 0xFF00FF00.toInt()
                    canvas.drawRect(Rect.makeXYWH(14f, 14f, 72f, 72f), greenPaint)
                }
            }

            val transformed =
                SideAppSourceIconTransformer.transformations.fold(bitmap) { acc, t ->
                    t.transform(acc, Size(100, 100))
                }

            // Outer transparent padding trimmed symmetrically, leaving a square un-clipped icon
            assertTrue(transformed.width < 100, "Expected outer transparent margin to be trimmed")
            assertEquals(transformed.width, transformed.height)

            // Every edge of the red frame (top, bottom, left, right) must survive un-clipped
            fun hasRedInRow(y: Int): Boolean =
                (0 until transformed.width).any { x -> transformed.getColor(x, y) == 0xFFFF0000.toInt() }

            fun hasRedInCol(x: Int): Boolean =
                (0 until transformed.height).any { y -> transformed.getColor(x, y) == 0xFFFF0000.toInt() }

            val margin = 5
            assertTrue((0..margin).any(::hasRedInRow), "Top icon edge was clipped")
            assertTrue(
                ((transformed.height - 1 - margin) until transformed.height).any(::hasRedInRow),
                "Bottom icon edge was clipped",
            )
            assertTrue((0..margin).any(::hasRedInCol), "Left icon edge was clipped")
            assertTrue(
                ((transformed.width - 1 - margin) until transformed.width).any(::hasRedInCol),
                "Right icon edge was clipped",
            )
        }

    @Test
    fun `requestSize oversamples for crisp downscaling`() {
        val targetPx = 88
        val requestPx = SideAppSourceIconTransformer.requestSize(targetPx)
        assertTrue(requestPx > targetPx * 2, "Expected oversampled requestSize for trim-only icon, got $requestPx")
    }
}
