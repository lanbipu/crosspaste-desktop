package com.crosspaste.ui.paste.side.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.renderComposeScene
import androidx.compose.ui.unit.Density
import com.crosspaste.ui.LocalThemeState
import com.crosspaste.ui.base.SmartImageDisplayStrategy
import com.crosspaste.ui.theme.CrossPasteColor
import com.crosspaste.ui.theme.ThemeState
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import androidx.compose.ui.graphics.Color as ComposeColor

@OptIn(ExperimentalComposeUiApi::class)
class SideImagePhotoFrameTest {

    private val strategy = SmartImageDisplayStrategy(aspectRatioDifferenceThreshold = 0f)

    @Test
    fun `landscape image fits tightly inside max outer size with exact border`() {
        val maxOuter = Size(336f, 280f)
        val borderPx = 8f
        val src = Size(1600f, 800f)
        val display = strategy.compute(src, Size(maxOuter.width - borderPx * 2f, maxOuter.height - borderPx * 2f))

        val layout = computeSideImageFrameLayout(src, maxOuter, borderPx, display.contentScale)

        assertEquals(borderPx, layout.borderPx)
        assertEquals(320f, layout.innerSizePx.width, absoluteTolerance = 0.01f)
        assertEquals(160f, layout.innerSizePx.height, absoluteTolerance = 0.01f)
        assertEquals(336f, layout.outerSizePx.width, absoluteTolerance = 0.01f)
        assertEquals(176f, layout.outerSizePx.height, absoluteTolerance = 0.01f)
    }

    @Test
    fun `portrait image fits vertically and narrows outer frame to match image aspect`() {
        val maxOuter = Size(336f, 280f)
        val borderPx = 8f
        val src = Size(600f, 1200f)
        val display = strategy.compute(src, Size(maxOuter.width - borderPx * 2f, maxOuter.height - borderPx * 2f))

        val layout = computeSideImageFrameLayout(src, maxOuter, borderPx, display.contentScale)

        assertEquals(132f, layout.innerSizePx.width, absoluteTolerance = 0.01f)
        assertEquals(264f, layout.innerSizePx.height, absoluteTolerance = 0.01f)
        assertEquals(148f, layout.outerSizePx.width, absoluteTolerance = 0.01f)
        assertEquals(280f, layout.outerSizePx.height, absoluteTolerance = 0.01f)
    }

    @Test
    fun `long vertical screenshot with FillWidth stays clamped to inner viewport`() {
        val maxOuter = Size(336f, 280f)
        val borderPx = 8f
        val src = Size(800f, 4000f)
        val display = strategy.compute(src, Size(maxOuter.width - borderPx * 2f, maxOuter.height - borderPx * 2f))

        assertEquals(ContentScale.FillWidth, display.contentScale)
        val layout = computeSideImageFrameLayout(src, maxOuter, borderPx, display.contentScale)

        assertEquals(320f, layout.innerSizePx.width, absoluteTolerance = 0.01f)
        assertEquals(264f, layout.innerSizePx.height, absoluteTolerance = 0.01f)
        assertEquals(336f, layout.outerSizePx.width, absoluteTolerance = 0.01f)
        assertEquals(280f, layout.outerSizePx.height, absoluteTolerance = 0.01f)

        // Decode request size must also target FillWidth (320px wide), not shrink to 52px wide
        val requestSize = strategy.computeRequestSize(src, Size(320f, 264f))
        assertEquals(320f, requestSize.width, absoluteTolerance = 0.01f)
        assertEquals(1600f, requestSize.height, absoluteTolerance = 0.01f)
    }

    @Test
    fun `invalid source sizes fall back safely and tiny outer box clamps border`() {
        val layoutUnspecified = computeSideImageFrameLayout(Size.Unspecified, Size(200f, 160f), 8f, ContentScale.Fit)
        assertEquals(184f, layoutUnspecified.innerSizePx.width, absoluteTolerance = 0.01f)
        assertEquals(144f, layoutUnspecified.innerSizePx.height, absoluteTolerance = 0.01f)

        val tinyLayout = computeSideImageFrameLayout(Size(100f, 100f), Size(24f, 24f), 8f, ContentScale.Fit)
        assertEquals(4f, tinyLayout.borderPx, absoluteTolerance = 0.01f)
        assertTrue(tinyLayout.innerSizePx.width >= 1f && tinyLayout.innerSizePx.height >= 1f)
        assertTrue(tinyLayout.outerSizePx.width <= 24f && tinyLayout.outerSizePx.height <= 24f)
    }

    @Test
    fun `curl shadow strengthens in dark theme and scales down on thin strips`() {
        val regularFrame = Size(320f, 220f)
        val lightSpec = computeSideImageCurlShadow(regularFrame, density = 2f, isDarkTheme = false)
        val darkSpec = computeSideImageCurlShadow(regularFrame, density = 2f, isDarkTheme = true)

        assertTrue(darkSpec.ambientAlpha > lightSpec.ambientAlpha)
        assertTrue(darkSpec.curlAlpha > lightSpec.curlAlpha)

        val thinStrip = Size(440f, 44f)
        val stripSpec = computeSideImageCurlShadow(thinStrip, density = 2f, isDarkTheme = false)
        assertTrue(stripSpec.curlCornerDropPx < lightSpec.curlCornerDropPx)
    }

    @Test
    fun `rendered backdrop produces white border and stronger lifted shadow at bottom corners than center`() {
        val surfaceWidth = 400
        val surfaceHeight = 320
        val originX = 60f
        val originY = 50f
        val frameSize = Size(280f, 190f)
        val borderPx = 8f
        val shadowSpec = computeSideImageCurlShadow(frameSize, density = 2f, isDarkTheme = false)

        val bitmap =
            Surface.makeRasterN32Premul(surfaceWidth, surfaceHeight).use { surface ->
                val canvas = surface.canvas
                canvas.clear(Color.WHITE)
                canvas.save()
                canvas.translate(originX, originY)
                drawSideImagePhotoShadows(canvas, frameSize, shadowSpec)
                drawSideImagePhotoBorder(
                    canvas = canvas,
                    frameSize = frameSize,
                    borderPx = borderPx,
                    hairlinePx = 1f,
                    cornerRadiusPx = 2f,
                    isDarkTheme = false,
                )
                Paint().use { imgPaint ->
                    imgPaint.color = Color.makeRGB(35, 35, 40)
                    canvas.drawRect(
                        Rect.makeXYWH(
                            borderPx,
                            borderPx,
                            frameSize.width - borderPx * 2f,
                            frameSize.height - borderPx * 2f,
                        ),
                        imgPaint,
                    )
                }
                canvas.restore()

                Bitmap().apply {
                    allocPixels(ImageInfo.makeN32Premul(surfaceWidth, surfaceHeight))
                    surface.readPixels(this, 0, 0)
                }
            }

        bitmap.use { bmp ->
            fun luma(
                x: Int,
                y: Int,
            ): Int {
                val argb = bmp.getColor(x, y)
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF
                return (r + g + b) / 3
            }

            // White border frame is bright white around the dark picture
            val leftBorderLuma = luma((originX + 4).toInt(), (originY + frameSize.height / 2).toInt())
            val innerPictureLuma =
                luma((originX + frameSize.width / 2).toInt(), (originY + frameSize.height / 2).toInt())
            assertTrue(leftBorderLuma >= 245, "Expected bright white frame border, got luma=$leftBorderLuma")
            assertTrue(innerPictureLuma <= 50, "Expected dark sample picture inside frame, got luma=$innerPictureLuma")

            // Background shadow exists below the frame
            val sampleY = (originY + frameSize.height + 8f).toInt()
            val leftCornerShadow = luma((originX + 12f).toInt(), sampleY)
            val centerBottomShadow = luma((originX + frameSize.width / 2f).toInt(), sampleY)
            val rightCornerShadow = luma((originX + frameSize.width - 12f).toInt(), sampleY)
            val farBackground = luma(10, 10)

            assertEquals(255, farBackground)
            assertTrue(leftCornerShadow < 230, "Expected shadow under bottom-left corner, got luma=$leftCornerShadow")
            assertTrue(
                rightCornerShadow < 230,
                "Expected shadow under bottom-right corner, got luma=$rightCornerShadow",
            )
            assertTrue(
                leftCornerShadow < centerBottomShadow - 10 && rightCornerShadow < centerBottomShadow - 10,
                "Expected lifted-corner shadows (left=$leftCornerShadow, right=$rightCornerShadow) " +
                    "to be darker than bottom center ($centerBottomShadow)",
            )
            assertTrue(
                abs(leftCornerShadow - rightCornerShadow) <= 2,
                "Expected symmetric corner curl shadows (left=$leftCornerShadow, right=$rightCornerShadow)",
            )
        }
    }

    private fun testThemeState(isDark: Boolean): ThemeState =
        ThemeState.createThemeState(
            themeColor = CrossPasteColor,
            isFollowSystem = false,
            isUserInDark = isDark,
            isSystemInDark = isDark,
        )

    @Test
    fun `compose SideImagePhotoFrame renders crisp white border, bottom-corner curl, and lifted shadows`() {
        val density = Density(2f)
        val image =
            renderComposeScene(width = 480, height = 480, density = density) {
                CompositionLocalProvider(LocalThemeState provides testThemeState(isDark = false)) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(ComposeColor.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        SideImagePhotoFrame(
                            srcSize = Size(1600f, 1100f),
                            maxOuterSize = Size(336f, 280f),
                            contentScale = ContentScale.Fit,
                        ) {
                            Box(modifier = Modifier.fillMaxSize().background(ComposeColor(0xFF222226)))
                        }
                    }
                }
            }

        Bitmap.makeFromImage(image).use { bmp ->
            fun luma(
                x: Int,
                y: Int,
            ): Int {
                val argb = bmp.getColor(x, y)
                return (((argb ushr 16) and 0xFF) + ((argb ushr 8) and 0xFF) + (argb and 0xFF)) / 3
            }

            // Locate the dark picture bounds inside the framed photo
            val darkRows = (0 until bmp.height).filter { y -> luma(bmp.width / 2, y) < 60 }
            assertTrue(darkRows.size > 150, "Expected framed dark picture to render, rows=${darkRows.size}")
            val topInnerY = darkRows.first() + 6
            val bottomInnerY = darkRows.last() - 6

            val topDarkCols = (0 until bmp.width).filter { x -> luma(x, topInnerY) < 60 }
            val bottomDarkCols = (0 until bmp.width).filter { x -> luma(x, bottomInnerY) < 60 }
            // Inner picture stays pixel-aligned and rectangular (no horizontal distortion)
            assertEquals(topDarkCols.first(), bottomDarkCols.first())
            assertEquals(topDarkCols.last(), bottomDarkCols.last())

            // Crisp white border exists immediately outside the inner dark picture
            val borderSampleLuma = luma(topDarkCols.first() - 6, (topInnerY + bottomInnerY) / 2)
            assertTrue(borderSampleLuma >= 245, "Expected crisp white border, got luma=$borderSampleLuma")

            // Bottom shadow under the outer corners is deeper than directly below the bottom center
            val shadowY = darkRows.last() + 24
            val leftCornerShadow = luma(bottomDarkCols.first(), shadowY)
            val centerBottomShadow = luma(bmp.width / 2, shadowY)
            val rightCornerShadow = luma(bottomDarkCols.last(), shadowY)
            assertTrue(
                leftCornerShadow < centerBottomShadow - 10 && rightCornerShadow < centerBottomShadow - 10,
                "Expected lifted-corner shadows (left=$leftCornerShadow, right=$rightCornerShadow) " +
                    "darker than center ($centerBottomShadow)",
            )
        }
    }

    @Test
    fun `curled photo paper path lifts bottom corners above grounded bottom center`() {
        val frameSize = Size(320f, 220f)
        val liftPx = 3f
        val path =
            buildCurledPhotoPaperPath(
                frameSize = frameSize,
                cornerRadiusPx = 2f,
                bottomCornerLiftPx = liftPx,
            )
        path.use { p ->
            val bounds = p.computeTightBounds()
            assertEquals(0f, bounds.left, absoluteTolerance = 0.01f)
            assertEquals(0f, bounds.top, absoluteTolerance = 0.01f)
            assertEquals(frameSize.width, bounds.right, absoluteTolerance = 0.01f)
            // Grounded bottom center reaches frameSize.height while outer bottom corners sit liftPx higher
            assertEquals(frameSize.height, bounds.bottom, absoluteTolerance = 0.1f)
            assertTrue(p.contains(frameSize.width / 2f, frameSize.height - 0.5f))
            assertTrue(!p.contains(frameSize.width / 2f, frameSize.height + 0.5f))
            assertTrue(!p.contains(1f, frameSize.height - 0.5f))
            assertTrue(!p.contains(frameSize.width - 1f, frameSize.height - 0.5f))
        }
    }
}
