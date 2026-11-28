package com.crosspaste.listener

import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent

interface ShortcutKeysAction {

    val actioning: Boolean

    val event: NativeKeyEvent?

    val action: (String, NativeKeyEvent) -> Unit

    /**
     * Whether the keystroke that triggered [actionName] belongs to CrossPaste alone and must be
     * kept from the focused app, as with a system hotkey. Asked on the native hook thread
     * when the keystroke arrives, so it must answer at once.
     */
    fun withholdsKeystroke(actionName: String): Boolean
}
