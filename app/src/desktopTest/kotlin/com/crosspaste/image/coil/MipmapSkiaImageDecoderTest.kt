package com.crosspaste.image.coil

import coil3.BitmapImage
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Size
import com.crosspaste.path.UserDataPathProvider
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MipmapSkiaImageDecoderTest {

    private fun encodeAlternatingGrainPng(
        size: Int,
        alpha: Int,
        darkValue: Int = 24,
        lightValue: Int = 255,
    ): ByteArray {
        val info = ImageInfo.makeN32(size, size, ColorAlphaType.UNPREMUL)
        val pixels = ByteArray(size * size * 4)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val v = if ((x + y) % 2 == 0) lightValue else darkValue
                val offset = (y * size + x) * 4
                pixels[offset] = v.toByte()
                pixels[offset + 1] = v.toByte()
                pixels[offset + 2] = v.toByte()
                pixels[offset + 3] = alpha.toByte()
            }
        }
        val bitmap = Bitmap()
        bitmap.setImageInfo(info)
        bitmap.installPixels(pixels)
        return Image.makeFromBitmap(bitmap).use { image ->
            image.encodeToData()!!.bytes
        }
    }

    @Test
    fun `downscaling high-frequency checkerboard averages pixels via mipmaps`() {
        val png = encodeAlternatingGrainPng(size = 512, alpha = 255, darkValue = 0, lightValue = 255)
        val options =
            Options(
                context = PlatformContext.INSTANCE,
                size = Size(64, 64),
                precision = Precision.INEXACT,
            )

        val result = MipmapSkiaImageDecoder.decodeBytes(png, options)
        assertTrue(result.isSampled)
        val bitmap = assertIs<BitmapImage>(result.image).bitmap
        assertEquals(64, bitmap.width)
        assertEquals(64, bitmap.height)

        // With mipmapping, alternating 0/255 pixels average to ~128 across the entire interior.
        // Without mipmapping (nearest or bilinear), interior pixels stay stuck at 0 or 255.
        for (y in 8 until 56) {
            for (x in 8 until 56) {
                val argb = bitmap.getColor(x, y)
                val r = (argb ushr 16) and 0xFF
                assertTrue(
                    abs(r - 128) <= 8,
                    "Expected smooth mid-gray ~128 at ($x,$y) from mipmap averaging, got $r",
                )
            }
        }
    }

    @Test
    fun `downscaling translucent frosted glass grain eliminates salt-and-pepper noise`() {
        // Mirrors Ghostty's `macos-icon = glass` translucent interior: low alpha with alternating dark/white grain
        val png = encodeAlternatingGrainPng(size = 512, alpha = 32, darkValue = 24, lightValue = 255)
        val options =
            Options(
                context = PlatformContext.INSTANCE,
                size = Size(96, 96),
                precision = Precision.INEXACT,
            )

        val result = MipmapSkiaImageDecoder.decodeBytes(png, options)
        val bitmap = assertIs<BitmapImage>(result.image).bitmap
        assertEquals(96, bitmap.width)
        assertEquals(96, bitmap.height)

        var minR = 255
        var maxR = 0
        for (y in 12 until 84) {
            for (x in 12 until 84) {
                val argb = bitmap.getColor(x, y)
                val r = (argb ushr 16) and 0xFF
                if (r < minR) minR = r
                if (r > maxR) maxR = r
            }
        }
        assertTrue(
            maxR - minR <= 16,
            "Expected smooth frosted glass with low variance, got range $minR..$maxR",
        )
    }

    @Test
    fun `inexact precision does not upscale smaller icons`() {
        val png = encodeAlternatingGrainPng(size = 32, alpha = 255, darkValue = 100, lightValue = 100)
        val options =
            Options(
                context = PlatformContext.INSTANCE,
                size = Size(128, 128),
                precision = Precision.INEXACT,
            )

        val result = MipmapSkiaImageDecoder.decodeBytes(png, options)
        assertFalse(result.isSampled)
        val bitmap = assertIs<BitmapImage>(result.image).bitmap
        assertEquals(32, bitmap.width)
        assertEquals(32, bitmap.height)
    }

    @Test
    fun `undefined dimension preserves aspect ratio`() {
        val options =
            Options(
                context = PlatformContext.INSTANCE,
                size = Size(Dimension.Pixels(100), Dimension.Undefined),
                precision = Precision.INEXACT,
            )

        val (w, h) = MipmapSkiaImageDecoder.computeTargetSize(400, 200, options)
        assertEquals(100, w)
        assertEquals(50, h)
    }

    @Test
    fun `registered factory takes precedence over default Coil Skia decoder`() =
        runTest {
            val tempDir = Files.createTempDirectory("mipmap_loader_test").toOkioPath()
            try {
                val iconPath = tempDir.resolve("Ghostty.png")
                FileSystem.SYSTEM.write(iconPath) {
                    write(encodeAlternatingGrainPng(size = 512, alpha = 255, darkValue = 0, lightValue = 255))
                }
                val pathProvider =
                    mockk<UserDataPathProvider> {
                        every { findIconPath("local", "Ghostty") } returns iconPath
                    }
                val loader =
                    ImageLoader
                        .Builder(PlatformContext.INSTANCE)
                        .components {
                            add(AppSourceFactory(pathProvider))
                                .add(AppSourceKeyer())
                                .add(MipmapSkiaImageDecoder.Factory())
                        }.build()

                val request =
                    ImageRequest
                        .Builder(PlatformContext.INSTANCE)
                        .data(AppSourceItem("Ghostty", "local"))
                        .size(64)
                        .precision(Precision.INEXACT)
                        .build()

                val result = assertIs<SuccessResult>(loader.execute(request))
                val bitmap = assertIs<BitmapImage>(result.image).bitmap
                val centerR = (bitmap.getColor(32, 32) ushr 16) and 0xFF
                assertTrue(
                    abs(centerR - 128) <= 8,
                    "Expected ImageLoader to invoke MipmapSkiaImageDecoder (~128), got $centerR",
                )
            } finally {
                FileSystem.SYSTEM.deleteRecursively(tempDir)
            }
        }
}
