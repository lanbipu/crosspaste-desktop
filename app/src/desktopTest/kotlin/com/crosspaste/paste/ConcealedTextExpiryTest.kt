package com.crosspaste.paste

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ConcealedTextExpiryTest {

    private val cleared = mutableListOf<String>()

    private fun lease(name: String) = ConcealedTextLease { cleared += name }

    @Test
    fun `clears the clipboard once the ttl has passed`() =
        runTest {
            val expiry = ConcealedTextExpiry(this, ttl = 60.seconds)
            expiry.track(lease("a"))

            advanceTimeBy(59.seconds)
            runCurrent()
            assertEquals(emptyList(), cleared)

            advanceTimeBy(1.seconds)
            runCurrent()
            assertEquals(listOf("a"), cleared)
        }

    @Test
    fun `a newer secret gets its own full ttl`() =
        runTest {
            val expiry = ConcealedTextExpiry(this, ttl = 60.seconds)
            expiry.track(lease("a"))
            advanceTimeBy(40.seconds)
            expiry.track(lease("b"))

            advanceTimeBy(59.seconds)
            runCurrent()
            assertEquals(emptyList(), cleared)

            advanceTimeBy(1.seconds)
            runCurrent()
            assertEquals(listOf("b"), cleared)
        }

    @Test
    fun `time spent asleep counts towards the ttl`() =
        runTest {
            var wallClock = 1_000_000L
            val expiry = ConcealedTextExpiry(this, ttl = 60.seconds, wallClockMillis = { wallClock })
            expiry.track(lease("a"))
            advanceTimeBy(5.seconds)
            runCurrent()
            assertEquals(emptyList(), cleared)

            // The lid was closed for an hour: the wall clock moved, coroutine time did not
            wallClock += 3_600_000L
            advanceTimeBy(1.seconds)
            runCurrent()
            assertEquals(listOf("a"), cleared)
        }

    @Test
    fun `expireNow clears at once and only once`() =
        runTest {
            val expiry = ConcealedTextExpiry(this, ttl = 60.seconds)
            expiry.track(lease("a"))

            expiry.expireNow()
            assertEquals(listOf("a"), cleared)

            advanceTimeBy(120.seconds)
            expiry.expireNow()
            assertEquals(listOf("a"), cleared)
        }
}
