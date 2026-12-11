package com.crosspaste.app

import com.crosspaste.config.DesktopAppConfig
import com.crosspaste.config.DesktopConfigManager
import com.crosspaste.path.AppPathProvider
import com.crosspaste.path.DesktopPathProvider
import com.crosspaste.utils.DesktopSystemProperty
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import okio.Path
import okio.Path.Companion.toOkioPath
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@DisabledOnOs(OS.WINDOWS, disabledReason = "asserts POSIX paths inside the LaunchAgent plist")
class MacAppStartUpServiceTest {
    @TempDir
    lateinit var tempDir: File

    private lateinit var homeDir: File
    private lateinit var appBundle: File
    private lateinit var appPathProvider: AppPathProvider
    private lateinit var configManager: DesktopConfigManager

    @BeforeTest
    fun setup() {
        homeDir = File(tempDir, "home").apply { mkdirs() }
        appBundle = File(tempDir, "Applications/CrossPaste.app").apply { mkdirs() }

        val userPath = File(homeDir, "Library/Application Support/CrossPaste").apply { mkdirs() }.toOkioPath()
        val bundlePath = appBundle.toOkioPath()
        val desktopPathProvider = DesktopPathProvider(bundlePath, userPath)
        appPathProvider =
            object : AppPathProvider {
                override val userHome: Path = homeDir.toOkioPath()
                override val pasteAppPath: Path = bundlePath
                override val pasteAppJarPath: Path = bundlePath.resolve("Contents/Resources")
                override val pasteAppExePath: Path = bundlePath.resolve("Contents/runtime/Contents/Home/lib")
                override val pasteUserPath: Path = userPath

                override fun resolve(
                    fileName: String?,
                    appFileType: AppFileType,
                ): Path = desktopPathProvider.resolve(fileName, appFileType)
            }

        configManager = mockk()
        mockkObject(DesktopSystemProperty)
        every { DesktopSystemProperty.get("mac.bundleID") } returns "com.crosspaste.mac"
    }

    @AfterTest
    fun cleanup() {
        unmockkObject(DesktopSystemProperty)
    }

    private fun writeInfoPlist(executableName: String) {
        val contentsDir = File(appBundle, "Contents").apply { mkdirs() }
        File(contentsDir, "Info.plist").writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0">
            <dict>
                <key>CFBundleExecutable</key>
                <string>$executableName</string>
                <key>CFBundleIdentifier</key>
                <string>com.crosspaste.mac</string>
            </dict>
            </plist>
            """.trimIndent(),
        )
    }

    private fun plistFile(): File = File(homeDir, "Library/LaunchAgents/com.crosspaste.mac.plist")

    @Test
    fun `resolveMacAppExecutablePath reads CFBundleExecutable from Info plist`() {
        writeInfoPlist("crosspaste")

        val resolved = resolveMacAppExecutablePath(appBundle.toOkioPath())

        assertEquals(appBundle.toOkioPath().resolve("Contents/MacOS/crosspaste"), resolved)
    }

    @Test
    fun `resolveMacAppExecutablePath falls back to Contents MacOS when Info plist is missing or unsafe`() {
        val macOsDir = File(appBundle, "Contents/MacOS").apply { mkdirs() }
        File(macOsDir, "crosspaste").writeText("#!/bin/sh\n")

        assertEquals(
            appBundle.toOkioPath().resolve("Contents/MacOS/crosspaste"),
            resolveMacAppExecutablePath(appBundle.toOkioPath()),
        )

        writeInfoPlist("../escape")
        assertEquals(
            appBundle.toOkioPath().resolve("Contents/MacOS/crosspaste"),
            resolveMacAppExecutablePath(appBundle.toOkioPath()),
        )
    }

    @Test
    fun `buildMacLaunchAgentPlist produces valid XML with interactive Aqua keys and escaped path`() {
        val pathWithSpecialChars = tempDir.toOkioPath().resolve("A&B/CrossPaste.app/Contents/MacOS/crosspaste")
        val xml = buildMacLaunchAgentPlist("com.crosspaste.mac", pathWithSpecialChars)

        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        val doc = factory.newDocumentBuilder().parse(xml.byteInputStream())
        val strings =
            (0 until doc.getElementsByTagName("string").length).map { idx ->
                doc.getElementsByTagName("string").item(idx).textContent
            }

        assertEquals(
            listOf(
                "com.crosspaste.mac",
                pathWithSpecialChars.toString(),
                "--minimize",
                "Aqua",
                "Interactive",
                "com.crosspaste.mac",
            ),
            strings,
        )
        assertEquals(1, doc.getElementsByTagName("true").length)
    }

    @Test
    fun `makeAutoStartUp writes LaunchAgent plist and skips rewriting when already up to date`() {
        writeInfoPlist("crosspaste")
        every { configManager.getCurrentConfig() } returns DesktopAppConfig(language = "en", enableAutoStartUp = true)
        val service = MacAppStartUpService(configManager, appPathProvider)

        assertFalse(service.isAutoStartUp())

        service.followConfig()

        val plist = plistFile()
        assertTrue(plist.exists())
        assertTrue(service.isAutoStartUp())
        val expectedExe = appBundle.toOkioPath().resolve("Contents/MacOS/crosspaste").toString()
        assertTrue(plist.readText().contains("<string>$expectedExe</string>"))

        val sentinelMtime = 1_700_000_000_000L
        assertTrue(plist.setLastModified(sentinelMtime))

        service.followConfig()

        assertEquals(sentinelMtime, plist.lastModified())
    }

    @Test
    fun `followConfig repairs stale LaunchAgent plist with broken path`() {
        writeInfoPlist("crosspaste")
        every { configManager.getCurrentConfig() } returns DesktopAppConfig(language = "en", enableAutoStartUp = true)
        val plist = plistFile()
        plist.parentFile.mkdirs()
        plist.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <plist version="1.0"><dict>
                <key>Label</key><string>com.crosspaste.mac</string>
                <key>ProgramArguments</key><array>
                    <string>${appBundle.absolutePath}/Contents/Contents/MacOS/CrossPaste</string>
                    <string>--minimize</string>
                </array>
            </dict></plist>
            """.trimIndent(),
        )

        val service = MacAppStartUpService(configManager, appPathProvider)
        assertFalse(service.isAutoStartUp())

        service.followConfig()

        assertTrue(service.isAutoStartUp())
        val updated = plist.readText()
        assertFalse(updated.contains("Contents/Contents"))
        assertTrue(updated.contains("<string>${appBundle.absolutePath}/Contents/MacOS/crosspaste</string>"))
    }

    @Test
    fun `followConfig removes even a stale plist when auto startup is disabled`() {
        writeInfoPlist("crosspaste")
        every { configManager.getCurrentConfig() } returns DesktopAppConfig(language = "en", enableAutoStartUp = false)
        val plist = plistFile()
        plist.parentFile.mkdirs()
        plist.writeText("stale-broken-plist")

        val service = MacAppStartUpService(configManager, appPathProvider)
        assertFalse(service.isAutoStartUp())

        service.followConfig()

        assertFalse(plist.exists())
    }
}
