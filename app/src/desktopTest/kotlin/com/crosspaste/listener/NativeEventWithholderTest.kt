package com.crosspaste.listener

import com.github.kwhat.jnativehook.NativeInputEvent
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals

class NativeEventWithholderTest {

    private fun NativeInputEvent.reserved(): Short =
        NativeInputEvent::class.java
            .getDeclaredField("reserved")
            .apply { isAccessible = true }
            .getShort(this)

    @Test
    fun `withholding sets the flag libuiohook reads to consume the event`() {
        val event = NativeKeyEvent(NativeKeyEvent.NATIVE_KEY_PRESSED, 0, 0x09, NativeKeyEvent.VC_V, 'v')
        assertEquals(0, event.reserved())

        NativeEventWithholder.withhold(event)

        assertEquals(1, event.reserved())
    }
}
