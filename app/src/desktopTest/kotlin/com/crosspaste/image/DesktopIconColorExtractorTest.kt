package com.crosspaste.image

import androidx.compose.ui.graphics.Color
import com.crosspaste.path.UserDataPathProvider
import com.crosspaste.utils.ColorAccessibility.getBestTextColor
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopIconColorExtractorTest {

    private val fileSystem = FileSystem.SYSTEM
    private val tempDir: Path = Files.createTempDirectory("icon_color_test").toOkioPath()

    private val userDataPathProvider = mockk<UserDataPathProvider>()
    private val extractor = DesktopIconColorExtractor(userDataPathProvider)

    @AfterTest
    fun cleanup() {
        fileSystem.deleteRecursively(tempDir)
    }

    private fun writeIcon(
        name: String,
        bytes: ByteArray,
    ): Path {
        val path = tempDir.resolve("$name.png")
        fileSystem.write(path) { write(bytes) }
        every { userDataPathProvider.findIconPath("local", name) } returns path
        return path
    }

    private fun renderPng(
        size: Int = 64,
        draw: (Canvas) -> Unit,
    ): ByteArray =
        Surface.makeRasterN32Premul(size, size).use { surface ->
            surface.canvas.clear(0x00000000)
            draw(surface.canvas)
            surface.makeImageSnapshot().encodeToData()!!.bytes
        }

    @Test
    fun `translucent monochrome glass icon extracts light neutral gray instead of red`() =
        runTest {
            val ghosttyLikeIcon =
                renderPng { canvas ->
                    // Dark charcoal outer bezel (opaque, achromatic)
                    Paint().use { bezelPaint ->
                        bezelPaint.color = 0xFF333333.toInt()
                        canvas.drawRect(Rect.makeXYWH(4f, 4f, 56f, 56f), bezelPaint)
                    }
                    // Frosted translucent light-gray interior (low alpha, achromatic)
                    Paint().use { glassPaint ->
                        glassPaint.blendMode = BlendMode.SRC
                        glassPaint.color = 0x33F0F0F0
                        canvas.drawRect(Rect.makeXYWH(10f, 10f, 44f, 44f), glassPaint)
                    }
                    // Semi-transparent white glyph on the frosted glass
                    Paint().use { glyphPaint ->
                        glyphPaint.color = 0x80FFFFFF.toInt()
                        canvas.drawRect(Rect.makeXYWH(16f, 16f, 14f, 18f), glyphPaint)
                    }
                }
            writeIcon("Ghostty", ghosttyLikeIcon)

            val color = extractor.getBackgroundColor("Ghostty", "local")

            assertEquals(Color(217, 217, 217), color)
            assertEquals(Color.Black, color!!.getBestTextColor())
        }

    @Test
    fun `opaque grayscale icon extracts light neutral gray`() =
        runTest {
            val monochromeIcon =
                renderPng { canvas ->
                    canvas.clear(0xFF1A1A1A.toInt())
                    Paint().use { midGray ->
                        midGray.color = 0xFFA0A0A0.toInt()
                        canvas.drawRect(Rect.makeXYWH(16f, 16f, 32f, 32f), midGray)
                    }
                }
            writeIcon("Linear", monochromeIcon)

            val color = extractor.getBackgroundColor("Linear", "local")

            assertEquals(Color(217, 217, 217), color)
        }

    @Test
    fun `chromatic icon preserves enhanced brand hue`() =
        runTest {
            val orangeIcon =
                renderPng { canvas ->
                    canvas.clear(0xFFE57850.toInt())
                }
            writeIcon("Claude", orangeIcon)

            val color = extractor.getBackgroundColor("Claude", "local")

            assertTrue(color != null && color.red > color.green && color.green > color.blue)
        }

    @Test
    fun `missing icon returns null and caches miss`() =
        runTest {
            every { userDataPathProvider.findIconPath("local", "Missing") } returns null

            assertNull(extractor.getBackgroundColor("Missing", "local"))
            assertNull(extractor.getBackgroundColor("Missing", "local"))
            verify(exactly = 1) { userDataPathProvider.findIconPath("local", "Missing") }
        }
}
