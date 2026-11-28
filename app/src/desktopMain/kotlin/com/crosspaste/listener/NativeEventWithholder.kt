package com.crosspaste.listener

import com.github.kwhat.jnativehook.NativeInputEvent
import io.github.oshai.kotlinlogging.KotlinLogging
import java.lang.reflect.Method

/**
 * Keeps an event the native hook delivered from reaching the focused app.
 *
 * libuiohook's macOS event tap drops an event whose reserved flag JNativeHook hands back
 * set once the listeners return. JNativeHook keeps the setter private (consuming events
 * is an unsupported feature there), and the flag only counts while listeners run on the
 * hook thread, which DesktopGlobalListener arranges with a VoidDispatchService.
 */
internal object NativeEventWithholder {

    private val logger = KotlinLogging.logger {}

    private const val CONSUME: Short = 0x01

    private val setReserved: Method? =
        runCatching {
            NativeInputEvent::class.java
                .getDeclaredMethod("setReserved", Short::class.javaPrimitiveType)
                .apply { isAccessible = true }
        }.onFailure { e ->
            logger.warn(e) { "Cannot withhold native events; shortcuts will reach other apps too" }
        }.getOrNull()

    fun withhold(event: NativeInputEvent) {
        runCatching { setReserved?.invoke(event, CONSUME) }
            .onFailure { e -> logger.warn(e) { "Failed to withhold native event" } }
    }
}
