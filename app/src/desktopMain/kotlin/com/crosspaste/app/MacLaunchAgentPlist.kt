package com.crosspaste.app

import okio.Path

private const val DEFAULT_MAC_EXECUTABLE_NAME = "CrossPaste"
private const val FALLBACK_MAC_EXECUTABLE_NAME = "crosspaste"

private val CF_BUNDLE_EXECUTABLE_REGEX =
    Regex("""<key>\s*CFBundleExecutable\s*</key>\s*<string>\s*([^<]+?)\s*</string>""")

/**
 * Resolves the macOS launcher binary inside an `.app` bundle.
 *
 * Official Conveyor builds use `Contents/MacOS/CrossPaste`, while local Compose
 * `createDistributable` builds emit `Contents/MacOS/crosspaste`. Prefer the
 * `CFBundleExecutable` declared in `Contents/Info.plist`, then fall back to exact
 * filenames present in `Contents/MacOS/` so case-sensitive volumes also work.
 */
internal fun resolveMacAppExecutablePath(appBundlePath: Path): Path {
    val infoPlist = appBundlePath.resolve("Contents/Info.plist").toFile()
    val fromPlist =
        if (infoPlist.isFile) {
            runCatching { infoPlist.readText() }
                .getOrNull()
                ?.let {
                    CF_BUNDLE_EXECUTABLE_REGEX
                        .find(it)
                        ?.groupValues
                        ?.get(1)
                        ?.trim()
                }?.takeIf { isSafeSingleFileName(it) }
        } else {
            null
        }
    if (fromPlist != null) {
        return appBundlePath.resolve("Contents/MacOS/$fromPlist")
    }

    val macOsDir = appBundlePath.resolve("Contents/MacOS").toFile()
    val entryNames = macOsDir.listFiles()?.mapTo(HashSet()) { it.name }.orEmpty()
    val resolvedName =
        when {
            DEFAULT_MAC_EXECUTABLE_NAME in entryNames -> DEFAULT_MAC_EXECUTABLE_NAME
            FALLBACK_MAC_EXECUTABLE_NAME in entryNames -> FALLBACK_MAC_EXECUTABLE_NAME
            else -> DEFAULT_MAC_EXECUTABLE_NAME
        }
    return appBundlePath.resolve("Contents/MacOS/$resolvedName")
}

internal fun buildMacLaunchAgentPlist(
    bundleId: String,
    executablePath: Path,
): String {
    val escapedBundleId = xmlEscapePlistText(bundleId)
    val escapedExecutable = xmlEscapePlistText(executablePath.toString())
    return buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine(
            """<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">""",
        )
        appendLine("""<plist version="1.0">""")
        appendLine("<dict>")
        appendLine("    <key>Label</key>")
        appendLine("    <string>$escapedBundleId</string>")
        appendLine("    <key>ProgramArguments</key>")
        appendLine("    <array>")
        appendLine("        <string>$escapedExecutable</string>")
        appendLine("        <string>--minimize</string>")
        appendLine("    </array>")
        appendLine("    <key>LimitLoadToSessionType</key>")
        appendLine("    <string>Aqua</string>")
        appendLine("    <key>ProcessType</key>")
        appendLine("    <string>Interactive</string>")
        appendLine("    <key>AssociatedBundleIdentifiers</key>")
        appendLine("    <array>")
        appendLine("        <string>$escapedBundleId</string>")
        appendLine("    </array>")
        appendLine("    <key>RunAtLoad</key>")
        appendLine("    <true/>")
        appendLine("</dict>")
        appendLine("</plist>")
    }
}

private fun isSafeSingleFileName(name: String): Boolean =
    name.isNotEmpty() &&
        name != "." &&
        name != ".." &&
        '/' !in name &&
        '\\' !in name

private fun xmlEscapePlistText(value: String): String =
    buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
