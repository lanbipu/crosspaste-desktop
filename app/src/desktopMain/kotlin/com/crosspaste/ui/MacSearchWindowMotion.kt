package com.crosspaste.ui

import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.crosspaste.platform.macos.MacAppUtils
import com.sun.jna.Pointer
import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.geom.Rectangle2D
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Slides the bottom-docked search window on macOS with an AppKit animation.
 *
 * Driving the slide from Compose moves the native window once per frame through AWT,
 * and each move is a round trip to AppKit that also resamples the blurred backdrop, so
 * the panel stutters on the way in. AppKit animates the same move on its own thread in
 * step with the display. Compose keeps the window at its resting position; AppKit
 * reports every step back through AWT, which Compose records as the window's position
 * without moving it again.
 */
object MacSearchWindowMotion {

    private val logger = KotlinLogging.logger {}

    val REVEAL_DURATION: Duration = 150.milliseconds

    val CONCEAL_DURATION: Duration = 120.milliseconds

    /** Slides the window up into [state]'s bounds from just below them. */
    fun reveal(
        window: ComposeWindow,
        state: WindowState,
    ) {
        slide(window, state, reveal = true, duration = REVEAL_DURATION)
    }

    /**
     * Slides the window down out of sight. The window stays ordered in, and keeps key
     * focus, until it is hidden for real.
     */
    fun conceal(
        window: ComposeWindow,
        state: WindowState,
    ) {
        slide(window, state, reveal = false, duration = CONCEAL_DURATION)
    }

    /** Leaves a hidden window transparent so its next show starts invisible. */
    fun clear(window: ComposeWindow) {
        val pointer = window.nativePointer() ?: return
        runCatching { MacAppUtils.clearWindowAlpha(pointer) }
            .onFailure { e -> logger.warn(e) { "Failed to clear search window alpha" } }
    }

    private fun slide(
        window: ComposeWindow,
        state: WindowState,
        reveal: Boolean,
        duration: Duration,
    ) {
        val pointer = window.nativePointer() ?: return
        val bounds = state.restingBounds() ?: return
        runCatching {
            MacAppUtils.slideWindow(pointer, bounds, distance = bounds.height, reveal = reveal, duration = duration)
        }.onFailure { e -> logger.warn(e) { "Failed to slide search window, reveal=$reveal" } }
    }

    private fun ComposeWindow.nativePointer(): Pointer? = windowHandle.takeIf { it != 0L }?.let(::Pointer)

    /** Window units are AWT coordinates, which is what the native side expects. */
    internal fun WindowState.restingBounds(): Rectangle2D? {
        val position = position as? WindowPosition.Absolute ?: return null
        if (!size.isSpecified) return null
        return Rectangle2D.Double(
            position.x.value.toDouble(),
            position.y.value.toDouble(),
            size.width.value.toDouble(),
            size.height.value.toDouble(),
        )
    }
}
