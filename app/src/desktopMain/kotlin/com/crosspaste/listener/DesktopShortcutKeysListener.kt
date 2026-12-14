package com.crosspaste.listener

import androidx.compose.runtime.mutableStateListOf
import com.crosspaste.platform.Platform
import com.crosspaste.utils.DateUtils.nowEpochMilliseconds
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private val RELEASE_DELIVERY_DELAY = 50.milliseconds

// Longer than the slowest key repeat macOS can be set to (1.8 s before the first repeat)
private val MAX_KEY_REPEAT_GAP = 2.seconds

class DesktopShortcutKeysListener(
    platform: Platform,
    private val shortcutKeys: ShortcutKeys,
    // Only macOS dispatches listeners on the hook thread (see DesktopGlobalListener),
    // which is where withholding an event takes effect
    private val withholdEvent: ((NativeKeyEvent) -> Unit)? =
        if (platform.isMacos()) NativeEventWithholder::withhold else null,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : ShortcutKeysListener,
    NativeKeyListener {

    private val logger = KotlinLogging.logger {}

    private val keyboardKeys = getDesktopKeyboardKeys(platform)

    private val linuxSuperKeyState = if (platform.isLinux()) LinuxSuperKeyState() else null

    private val comparator = keyboardKeys.getComparator()

    private val groupKeys = keyboardKeys.groupModifierKeys

    @Volatile
    override var editShortcutKeysMode: Boolean = false

    @Volatile
    private var pasteSuppressing: Boolean = false

    @Volatile
    private var pasteSuppressDeadlineMillis: Long = 0L

    override var currentKeys: MutableList<KeyboardKey> = mutableStateListOf()

    private val heldKeyCodes = MutableStateFlow<Set<Int>>(emptySet())

    // Keys whose press a shortcut withheld: their release is withheld too, so the
    // focused app never sees half a keystroke. The mark is the key's last withheld press:
    // a release can go missing (secure input, screen lock), and a press coming later than
    // any key repeat would is then a new keystroke, which belongs to the app.
    private val withheldKeyCodes = ConcurrentHashMap<Int, TimeMark>()

    /**
     * Suspends until no key is held down and the last release has had time to reach
     * the focused window: this hook sees a release before the app it is routed to.
     * [timeout] bounds the wait in case a release event never arrives.
     */
    suspend fun awaitKeysReleased(timeout: Duration = 500.milliseconds) {
        val released = withTimeoutOrNull(timeout) { heldKeyCodes.first { it.isEmpty() } }
        if (released == null) {
            logger.warn { "Timed out waiting for held keys to release: ${heldKeyCodes.value}, clearing held keys" }
            clearHeldKeys()
        }
        delay(RELEASE_DELIVERY_DELAY)
    }

    private fun clearHeldKeys() {
        linuxSuperKeyState?.reset()
        heldKeyCodes.value = emptySet()
    }

    override fun beginPasteSuppression(timeout: Duration) {
        pasteSuppressDeadlineMillis = nowEpochMilliseconds() + timeout.inWholeMilliseconds
        pasteSuppressing = true
    }

    private fun isPasteSuppressed(): Boolean {
        if (!pasteSuppressing) {
            return false
        }
        // Safety net: stop suppressing if the injected key-release echo never arrived.
        if (pasteSuppressDeadlineMillis - nowEpochMilliseconds() <= 0) {
            pasteSuppressing = false
            return false
        }
        return true
    }

    override fun stopWithholdingHeldKeys() {
        withheldKeyCodes.clear()
    }

    private fun isRepeatOfWithheldKey(keyCode: Int): Boolean =
        withheldKeyCodes[keyCode]?.let { it.elapsedNow() <= MAX_KEY_REPEAT_GAP } == true

    override fun nativeKeyPressed(nativeEvent: NativeKeyEvent) {
        val event = linuxSuperKeyState?.normalize(nativeEvent) ?: nativeEvent
        heldKeyCodes.update { it + event.keyCode }
        if (!editShortcutKeysMode) {
            // Drop events while suppressed: this is CrossPaste's own injected paste
            // keystroke coming back, which would otherwise loop (issue #4500).
            if (isPasteSuppressed()) {
                return
            }
            val taken =
                shortcutKeys.shortcutKeysCore.value.eventConsumer
                    .accept(event)
            withholdEvent?.let { withhold ->
                // Not taken: a repeat of a withheld key that no longer completes a shortcut
                if (taken || isRepeatOfWithheldKey(event.keyCode)) {
                    withheldKeyCodes[event.keyCode] = timeSource.markNow()
                    withhold(nativeEvent)
                } else {
                    withheldKeyCodes.remove(event.keyCode)
                }
            }
        } else {
            val list: MutableList<KeyboardKeyDefine> = mutableListOf()
            val combineKeys = groupKeys[true]!!
            for (value in combineKeys.values) {
                if (value.match(event)) {
                    list.add(value)
                }
            }

            val noCombineKeys = groupKeys[false]!!
            noCombineKeys[event.keyCode]?.let {
                list.add(it)
            }

            currentKeys.clear()
            currentKeys.addAll(list.sortedWith(comparator))
        }
    }

    override fun nativeKeyReleased(nativeEvent: NativeKeyEvent) {
        val event = linuxSuperKeyState?.normalize(nativeEvent) ?: nativeEvent
        heldKeyCodes.update { it - event.keyCode }
        if (withheldKeyCodes.remove(event.keyCode) != null) {
            withholdEvent?.invoke(nativeEvent)
        }
        // The injected paste keystroke releasing marks the end of our own simulation:
        // lift suppression now rather than waiting for the safety timeout (issue #4500).
        if (pasteSuppressing) {
            pasteSuppressing = false
        }
    }
}
