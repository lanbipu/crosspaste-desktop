package com.crosspaste.platform.windows

import com.crosspaste.paste.PasswordManagerHints
import com.crosspaste.platform.windows.api.Kernel32
import com.crosspaste.platform.windows.api.User32
import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinNT.HANDLE
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WindowsConcealedClipboardTest {

    private val owner = HWND(Pointer.createConstant(1L))
    private val formatIds = LinkedHashMap<String, Int>()
    private val memory = HashMap<HANDLE, Memory>()

    /** Format id to bytes, in the order written. */
    private val clipboard = LinkedHashMap<Int, ByteArray>()
    private var sequence = 7
    private var refusedFormat: String? = null

    private val user32 =
        mockk<User32> {
            every { OpenClipboard(owner) } returns true
            every { CloseClipboard() } returns true
            every { EmptyClipboard() } answers {
                clipboard.clear()
                true
            }
            every { RegisterClipboardFormatA(any()) } answers {
                formatIds.getOrPut(firstArg()) { 0xC000 + formatIds.size }
            }
            every { SetClipboardData(any(), any()) } answers {
                val handle = secondArg<HANDLE>()
                if (firstArg<Int>() == refusedFormat?.let(formatIds::get)) {
                    null
                } else {
                    val data = memory.getValue(handle)
                    clipboard[firstArg()] = data.getByteArray(0, data.size().toInt())
                    handle
                }
            }
            every { GetClipboardSequenceNumber() } answers { sequence }
            every { IsClipboardFormatAvailable(any()) } answers { firstArg<Int>() in clipboard }
        }

    private val kernel32 =
        mockk<Kernel32> {
            every { GlobalAlloc(any(), any()) } answers {
                val block = Memory(secondArg<Int>().toLong())
                HANDLE(block).also { memory[it] = block }
            }
            every { GlobalLock(any()) } answers { memory.getValue(firstArg()) }
            every { GlobalUnlock(any()) } returns true
            every { GlobalFree(any<HANDLE>()) } returns null
        }

    private val concealedClipboard = WindowsConcealedClipboard(user32, kernel32)

    @Test
    fun `writes every history opt-out before the text`() {
        assertNotNull(concealedClipboard.write("pässword", owner))

        assertEquals(ClipboardFormats.CF_UNICODETEXT, clipboard.keys.last())
        assertEquals("pässword\u0000", clipboard.getValue(ClipboardFormats.CF_UNICODETEXT).toString(Charsets.UTF_16LE))
        listOf(PasswordManagerHints.WINDOWS_CAN_INCLUDE_IN_HISTORY, "CanUploadToCloudClipboard").forEach { name ->
            assertEquals(listOf<Byte>(0, 0, 0, 0), clipboard.getValue(formatIds.getValue(name)).toList(), name)
        }
        assertNotNull(clipboard[formatIds.getValue(PasswordManagerHints.WINDOWS_EXCLUDE_FROM_MONITORING)])
    }

    @Test
    fun `never writes the text when a hint is refused`() {
        formatIds[PasswordManagerHints.WINDOWS_CAN_INCLUDE_IN_HISTORY] = 0xC100
        refusedFormat = PasswordManagerHints.WINDOWS_CAN_INCLUDE_IN_HISTORY

        assertNull(concealedClipboard.write("hunter2", owner))

        verify(exactly = 0) { user32.SetClipboardData(ClipboardFormats.CF_UNICODETEXT, any()) }
        verify { user32.CloseClipboard() }
    }

    @Test
    fun `clears its own write but leaves a newer copy alone`() {
        assertNotNull(concealedClipboard.write("hunter2", owner)).clearIfUnchanged()
        assertEquals(emptySet(), clipboard.keys)

        val lease = assertNotNull(concealedClipboard.write("hunter2", owner))
        clipboard.clear()
        clipboard[ClipboardFormats.CF_UNICODETEXT] = byteArrayOf(1)
        sequence++
        lease.clearIfUnchanged()
        assertEquals(setOf(ClipboardFormats.CF_UNICODETEXT), clipboard.keys)
    }
}
