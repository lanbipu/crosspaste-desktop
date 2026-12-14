package com.crosspaste.paste

import com.crosspaste.utils.DateUtils.nowEpochMilliseconds
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** A secret of ours on the system clipboard. */
fun interface ConcealedTextLease {
    /** Empties the clipboard, unless something else has been copied since. */
    fun clearIfUnchanged()
}

/**
 * Takes a received secret off the system clipboard after [ttl], or on
 * [expireNow] when the app exits first (the clipboard would otherwise outlive it).
 */
class ConcealedTextExpiry(
    private val scope: CoroutineScope,
    private val ttl: Duration = DEFAULT_TTL,
    private val wallClockMillis: () -> Long = { nowEpochMilliseconds() },
) {

    private val logger = KotlinLogging.logger {}

    private var lease: ConcealedTextLease? = null

    private var timer: Job? = null

    @Synchronized
    fun track(newLease: ConcealedTextLease) {
        timer?.cancel()
        lease = newLease
        timer =
            scope.launch {
                awaitTtl()
                take(newLease)?.let(::clear)
            }
    }

    /**
     * [delay] stands still while the computer sleeps, so a plain delay would leave the secret
     * there long after wake-up. The wall clock keeps going: check it every [WALL_CLOCK_CHECK].
     * The delays still add up to [ttl], so a clock set back cannot extend it.
     */
    private suspend fun awaitTtl() {
        val deadline = wallClockMillis() + ttl.inWholeMilliseconds
        var remaining = ttl
        while (remaining > Duration.ZERO && wallClockMillis() < deadline) {
            val step = minOf(remaining, WALL_CLOCK_CHECK)
            delay(step)
            remaining -= step
        }
    }

    /** Bounded: the native clipboard call must not be able to hang the exit. */
    suspend fun expireNow() {
        val current = take(null) ?: return
        val clearing = scope.launch { clear(current) }
        withTimeoutOrNull(EXIT_TIMEOUT) { clearing.join() }
    }

    /** Hands out the lease once; with [expected], only while that one is current. */
    @Synchronized
    private fun take(expected: ConcealedTextLease?): ConcealedTextLease? {
        val current = lease
        if (current == null || (expected != null && current !== expected)) return null
        lease = null
        return current
    }

    private fun clear(lease: ConcealedTextLease) {
        runCatching { lease.clearIfUnchanged() }
            .onFailure { e -> logger.warn(e) { "Failed to clear concealed text from the clipboard" } }
    }

    companion object {
        val DEFAULT_TTL = 60.seconds

        private val WALL_CLOCK_CHECK = 1.seconds

        private val EXIT_TIMEOUT = 2.seconds
    }
}
