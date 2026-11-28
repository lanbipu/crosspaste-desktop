package com.crosspaste.listener

import com.crosspaste.app.DesktopAppWindowManager
import com.crosspaste.app.WindowInfo
import com.crosspaste.app.WindowTrigger
import com.crosspaste.platform.Platform
import com.crosspaste.ui.base.DragOutTracker
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShortcutKeystrokeWithholdingTest {

    private val macos = Platform(name = Platform.MACOS, arch = "aarch64", bitMode = 64, version = "15")

    private fun press(
        keyCode: Int,
        modifiers: Int = 0,
    ) = NativeKeyEvent(NativeKeyEvent.NATIVE_KEY_PRESSED, modifiers, 0, keyCode, NativeKeyEvent.CHAR_UNDEFINED)

    private fun release(keyCode: Int) =
        NativeKeyEvent(NativeKeyEvent.NATIVE_KEY_RELEASED, 0, 0, keyCode, NativeKeyEvent.CHAR_UNDEFINED)

    private fun macListener(
        taken: (NativeKeyEvent) -> Boolean,
        withheld: MutableList<NativeKeyEvent>,
    ): DesktopShortcutKeysListener {
        val shortcutKeys = mockk<ShortcutKeys>()
        every { shortcutKeys.shortcutKeysCore } returns
            MutableStateFlow(ShortcutKeysCore({ taken(it as NativeKeyEvent) }, emptyMap()))
        return DesktopShortcutKeysListener(macos, shortcutKeys) { withheld += it }
    }

    @Test
    fun `a taken press and its release are withheld, other keys pass`() {
        val withheld = mutableListOf<NativeKeyEvent>()
        val listener = macListener({ it.keyCode == NativeKeyEvent.VC_C }, withheld)
        val shiftDown = press(NativeKeyEvent.VC_SHIFT)
        val cDown = press(NativeKeyEvent.VC_C, NativeKeyEvent.META_MASK or NativeKeyEvent.SHIFT_MASK)
        val cUp = release(NativeKeyEvent.VC_C)

        listener.nativeKeyPressed(shiftDown)
        listener.nativeKeyPressed(cDown)
        listener.nativeKeyReleased(cUp)
        listener.nativeKeyReleased(release(NativeKeyEvent.VC_SHIFT))

        assertEquals(listOf(cDown, cUp), withheld)
    }

    @Test
    fun `nothing is withheld while the paste keystroke is suppressed or shortcuts are edited`() {
        val withheld = mutableListOf<NativeKeyEvent>()
        val listener = macListener({ true }, withheld)

        listener.beginPasteSuppression(ShortcutKeysListener.PASTE_INJECTION_SUPPRESS_TIMEOUT)
        listener.nativeKeyPressed(press(NativeKeyEvent.VC_V, NativeKeyEvent.META_MASK))
        listener.nativeKeyReleased(release(NativeKeyEvent.VC_V))

        listener.editShortcutKeysMode = true
        listener.nativeKeyPressed(press(NativeKeyEvent.VC_C, NativeKeyEvent.META_MASK))

        assertEquals(emptyList(), withheld)
    }

    private class RecordingAction(
        private val withholds: Boolean,
    ) : ShortcutKeysAction {
        val actions = mutableListOf<String>()
        override val actioning: Boolean = false
        override val event: NativeKeyEvent? = null
        override val action: (String, NativeKeyEvent) -> Unit = { name, _ -> actions += name }

        override fun withholdsKeystroke(actionName: String): Boolean = withholds
    }

    private fun loadCore(action: ShortcutKeysAction): ShortcutKeysCore {
        val file = Files.createTempFile("shortcut-keys", ".properties")
        // Cmd+V paste, Cmd+Shift+C search, Esc hide
        Files.writeString(file, "paste=3675+47\nshow_search=42+3675+46\nhide_window=1\n")
        return try {
            DesktopShortcutKeysLoader(macos, action).load(file.toOkioPath())
        } finally {
            Files.delete(file)
        }
    }

    @Test
    fun `a shortcut keystroke is taken when its action withholds it`() {
        val action = RecordingAction(withholds = true)
        val core = loadCore(action)

        val taken =
            core.eventConsumer.accept(
                press(NativeKeyEvent.VC_C, NativeKeyEvent.META_MASK or NativeKeyEvent.SHIFT_MASK),
            )

        assertTrue(taken)
        assertEquals(listOf(DesktopShortcutKeys.SHOW_SEARCH), action.actions)
    }

    @Test
    fun `an action that does not withhold still runs and lets the keystroke through`() {
        val action = RecordingAction(withholds = false)
        val core = loadCore(action)

        assertFalse(core.eventConsumer.accept(press(NativeKeyEvent.VC_ESCAPE)))
        assertEquals(listOf(DesktopShortcutKeys.HIDE_WINDOW), action.actions)
    }

    @Test
    fun `the paste keystroke CrossPaste simulates is never taken`() {
        val action = RecordingAction(withholds = true)
        val core = loadCore(action)

        assertFalse(core.eventConsumer.accept(press(NativeKeyEvent.VC_V, NativeKeyEvent.META_MASK)))
        assertEquals(emptyList(), action.actions)
    }

    private fun desktopAction(
        appWindowManager: DesktopAppWindowManager,
        dragOutTracker: DragOutTracker = DragOutTracker(),
    ) = DesktopShortKeysAction(
        appFileChooser = mockk(relaxed = true),
        appWindowManager = appWindowManager,
        lazyShortcutKeysListener = lazyOf(mockk(relaxed = true)),
        configManager = mockk(relaxed = true),
        currentPaste = mockk(relaxed = true),
        notificationManager = mockk(relaxed = true),
        pasteboardService = mockk(relaxed = true),
        pasteDao = mockk(relaxed = true),
        pasteSelectionViewModel = mockk(relaxed = true),
        dragOutTracker = dragOutTracker,
    )

    private fun windowManager(searchShown: Boolean): DesktopAppWindowManager =
        mockk(relaxed = true) {
            every { getCurrentSearchWindowInfo() } returns
                WindowInfo(show = searchShown, state = mockk(relaxed = true), trigger = WindowTrigger.SHORTCUT)
            every { mainComposeWindow } returns null
        }

    @Test
    fun `Esc is taken only while the search window shows`() {
        assertFalse(
            desktopAction(windowManager(searchShown = false)).withholdsKeystroke(DesktopShortcutKeys.HIDE_WINDOW),
        )
        assertTrue(desktopAction(windowManager(searchShown = true)).withholdsKeystroke(DesktopShortcutKeys.HIDE_WINDOW))
    }

    @Test
    fun `Esc reaches a drag out of the search window so the drag can cancel`() {
        val tracker = DragOutTracker()
        val windowManager = windowManager(searchShown = true)
        every { windowManager.isAppActive() } returns true
        val action = desktopAction(windowManager, tracker)

        tracker.onDragStarted()
        assertFalse(action.withholdsKeystroke(DesktopShortcutKeys.HIDE_WINDOW))

        tracker.onDragEnded()
        assertTrue(action.withholdsKeystroke(DesktopShortcutKeys.HIDE_WINDOW))
    }

    @Test
    fun `Esc during a drag is kept from the app in front and sent on to the drag`() {
        val tracker = DragOutTracker()
        val windowManager = windowManager(searchShown = true)
        every { windowManager.isAppActive() } returns false
        coEvery { windowManager.sendEscapeToDragOut(any()) } returns true
        val action = desktopAction(windowManager, tracker)

        tracker.onDragStarted()
        assertTrue(action.withholdsKeystroke(DesktopShortcutKeys.HIDE_WINDOW))

        action.action(DesktopShortcutKeys.HIDE_WINDOW, press(NativeKeyEvent.VC_ESCAPE))
        coVerify(timeout = 2_000) { windowManager.sendEscapeToDragOut(any()) }
        coVerify(exactly = 0) { windowManager.dismissSearchWindow(any()) }
    }

    @Test
    fun `other shortcuts are always taken`() {
        val action = desktopAction(windowManager(searchShown = false))

        assertTrue(action.withholdsKeystroke(DesktopShortcutKeys.SHOW_SEARCH))
        assertTrue(action.withholdsKeystroke(DesktopShortcutKeys.PASTE_PLAIN_TEXT))
    }
}
