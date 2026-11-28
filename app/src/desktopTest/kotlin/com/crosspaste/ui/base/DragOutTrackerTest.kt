package com.crosspaste.ui.base

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class DragOutTrackerTest {

    private val time = TestTimeSource()

    private val tracker = DragOutTracker(timeSource = time, maxDragDuration = 2.minutes)

    @Test
    fun `a drag counts from its start until its end is reported`() {
        assertFalse(tracker.isDragging)

        tracker.onDragStarted()
        time += 30.seconds
        assertTrue(tracker.isDragging)

        tracker.onDragEnded()
        assertFalse(tracker.isDragging)
    }

    @Test
    fun `a drag whose end is never reported stops counting after the time limit`() {
        tracker.onDragStarted()

        time += 2.minutes
        assertFalse(tracker.isDragging)
    }

    @Test
    fun `a new drag counts again after an unreported one expired`() {
        tracker.onDragStarted()
        time += 3.minutes

        tracker.onDragStarted()
        assertTrue(tracker.isDragging)
    }
}
