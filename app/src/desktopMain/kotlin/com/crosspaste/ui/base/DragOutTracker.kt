package com.crosspaste.ui.base

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Knows whether a paste is being dragged out of a CrossPaste window right now.
 *
 * During a platform drag Esc belongs to the drag session, which cancels the drag on it.
 * The global hide-window shortcut must then neither take the keystroke nor hide the window.
 */
class DragOutTracker(
    private val timeSource: TimeSource = TimeSource.Monotonic,
    // A drag whose end was never reported (the platform failed to start it, say) must not
    // keep Esc from hiding the window for good
    private val maxDragDuration: Duration = 2.minutes,
) {

    @Volatile
    private var startedAt: TimeMark? = null

    val isDragging: Boolean
        get() = startedAt?.let { it.elapsedNow() < maxDragDuration } ?: false

    fun onDragStarted() {
        startedAt = timeSource.markNow()
    }

    fun onDragEnded() {
        startedAt = null
    }
}
