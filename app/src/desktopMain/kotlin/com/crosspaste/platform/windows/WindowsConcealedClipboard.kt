package com.crosspaste.platform.windows

import com.crosspaste.paste.ClipboardConflictRules
import com.crosspaste.paste.ConcealedTextLease
import com.crosspaste.paste.PasswordManagerHints
import com.crosspaste.platform.windows.api.Kernel32
import com.crosspaste.platform.windows.api.User32
import com.sun.jna.platform.win32.WinDef.HWND
import io.github.oshai.kotlinlogging.KotlinLogging

/**
 * Writes a received secret to the Windows clipboard with every hint that keeps it
 * out of clipboard managers, the Win+V history and the cloud clipboard, plus our
 * origin marker so that we do not pick up our own write and send it on.
 */
internal class WindowsConcealedClipboard(
    private val user32: User32 = User32.INSTANCE,
    private val kernel32: Kernel32 = Kernel32.INSTANCE,
) {

    private val logger = KotlinLogging.logger {}

    /**
     * [owner] must be a live window of ours: with a null owner, `EmptyClipboard`
     * leaves the clipboard unowned and `SetClipboardData` may fail.
     */
    fun write(
        text: String,
        owner: HWND,
    ): ConcealedTextLease? {
        if (!openWithRetry(owner)) {
            logger.warn { "Could not open the clipboard to write concealed text" }
            return null
        }
        val written =
            try {
                // Hints first: the text must never be there without them.
                user32.EmptyClipboard() &&
                    MARKERS.all { (name, data) -> setData(user32.RegisterClipboardFormatA(name), data) } &&
                    setData(ClipboardFormats.CF_UNICODETEXT, (text + '\u0000').toByteArray(Charsets.UTF_16LE))
            } finally {
                user32.CloseClipboard()
            }
        if (!written) {
            logger.warn { "Could not write concealed text to the clipboard" }
            return null
        }
        val sequence = user32.GetClipboardSequenceNumber()
        return ConcealedTextLease { clearIfUnchanged(sequence, owner) }
    }

    private fun clearIfUnchanged(
        sequence: Int,
        owner: HWND,
    ) {
        if (!openWithRetry(owner)) {
            logger.warn { "Could not open the clipboard to clear concealed text" }
            return
        }
        try {
            // Checked with the clipboard open, so nobody can write in between. The
            // marker covers a copy that landed before the sequence was sampled.
            val marker = user32.RegisterClipboardFormatA(ClipboardConflictRules.MACOS_CROSSPASTE_TYPE)
            if (user32.GetClipboardSequenceNumber() == sequence && user32.IsClipboardFormatAvailable(marker)) {
                user32.EmptyClipboard()
            }
        } finally {
            user32.CloseClipboard()
        }
    }

    private fun setData(
        format: Int,
        data: ByteArray,
    ): Boolean {
        if (format == 0) return false
        val handle = kernel32.GlobalAlloc(GlobalMemoryFlags.GMEM_MOVEABLE, data.size) ?: return false
        val pointer = kernel32.GlobalLock(handle)
        if (pointer == null) {
            kernel32.GlobalFree(handle)
            return false
        }
        pointer.write(0, data, 0, data.size)
        kernel32.GlobalUnlock(handle)
        // On success the system owns the memory.
        if (user32.SetClipboardData(format, handle) == null) {
            kernel32.GlobalFree(handle)
            return false
        }
        return true
    }

    private fun openWithRetry(owner: HWND): Boolean {
        repeat(OPEN_ATTEMPTS) { attempt ->
            if (user32.OpenClipboard(owner)) return true
            if (attempt < OPEN_ATTEMPTS - 1) Thread.sleep(OPEN_RETRY_INTERVAL_MS)
        }
        return false
    }

    private companion object {
        const val OPEN_ATTEMPTS = 20
        const val OPEN_RETRY_INTERVAL_MS = 50L

        val DWORD_ZERO = ByteArray(Int.SIZE_BYTES)

        val MARKERS: List<Pair<String, ByteArray>> =
            listOf(
                ClipboardConflictRules.MACOS_CROSSPASTE_TYPE to DWORD_ZERO,
                PasswordManagerHints.WINDOWS_EXCLUDE_FROM_MONITORING to DWORD_ZERO,
                PasswordManagerHints.WINDOWS_CAN_INCLUDE_IN_HISTORY to DWORD_ZERO,
                "CanUploadToCloudClipboard" to DWORD_ZERO,
            )
    }
}
