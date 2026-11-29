package com.crosspaste.ui

import com.crosspaste.image.DesktopIconColorExtractor
import com.crosspaste.paste.PasteCollection
import com.crosspaste.paste.PasteData
import com.crosspaste.paste.PasteState
import com.crosspaste.paste.PasteType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class MacSearchWindowPrewarmerTest {

    private class FakePrewarmWindow(
        override var isShowing: Boolean = false,
        override var windowHandle: Long = 42L,
        var throwOnRender: Boolean = false,
    ) : MacPrewarmWindow {
        val events = mutableListOf<String>()

        override fun setNonFocusableForPrewarm() {
            events += "setNonFocusableForPrewarm"
        }

        override fun ensurePeerRealized(bounds: PrewarmBounds) {
            events += "ensurePeerRealized(${bounds.x},${bounds.offscreenY},${bounds.width},${bounds.height})"
        }

        override fun showForPrewarm() {
            isShowing = true
            events += "showForPrewarm"
        }

        override fun renderImmediately() {
            events += "renderImmediately"
            if (throwOnRender) {
                throw IllegalStateException("Simulated Metal render failure")
            }
        }

        override fun hideAfterPrewarm() {
            isShowing = false
            events += "hideAfterPrewarm"
        }

        override fun restoreInteractiveFocus(focusable: Boolean) {
            events += "restoreInteractiveFocus($focusable)"
        }
    }

    private class FakePrewarmNativeOps(
        private val events: MutableList<String>,
        var prepareResult: Boolean = true,
        var onPrepare: (() -> Unit)? = null,
    ) : MacPrewarmNativeOps {
        override fun prepareWindowForPrewarm(
            windowHandle: Long,
            x: Double,
            width: Double,
            height: Double,
        ): Boolean {
            events += "prepareWindowForPrewarm($windowHandle)"
            onPrepare?.invoke()
            return prepareResult
        }

        override fun finishWindowPrewarm(windowHandle: Long) {
            events += "finishWindowPrewarm($windowHandle)"
        }

        override fun clearWindowAlpha(windowHandle: Long) {
            events += "clearWindowAlpha($windowHandle)"
        }
    }

    private val sampleBounds = PrewarmBounds(x = 0, offscreenY = 1200, width = 1512, height = 328)

    private fun paste(
        id: Long,
        hash: String = "h$id",
        source: String? = "Safari",
        appInstanceId: String = "local",
    ): PasteData =
        PasteData(
            id = id,
            appInstanceId = appInstanceId,
            pasteAppearItem = null,
            pasteCollection = PasteCollection(emptyList()),
            pasteType = PasteType.TEXT_TYPE.type,
            source = source,
            size = 10L,
            hash = hash,
            pasteState = PasteState.LOADED,
            createTime = id * 1000L,
        )

    @Test
    fun `cold start prewarm realizes peer offscreen renders and restores focus`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val window = FakePrewarmWindow()
            val nativeOps = FakePrewarmNativeOps(window.events)
            val prewarmer = MacSearchWindowPrewarmer(window, nativeOps, dispatcher, dispatcher)

            var frames = 0
            var settleRequested = 0L
            val result =
                prewarmer.prewarm(
                    coldStart = true,
                    bounds = sampleBounds,
                    isUserShown = { false },
                    desiredFocusable = { true },
                    awaitUserShownOrTimeout = { timeout ->
                        settleRequested = timeout.inWholeMilliseconds
                        window.events += "awaitSettle(${timeout.inWholeMilliseconds}ms)"
                        false
                    },
                    awaitFrame = {
                        frames++
                        window.events += "awaitFrame#$frames"
                    },
                )

            assertTrue(result)
            assertFalse(window.isShowing)
            assertEquals(MacSearchWindowWarmthPolicy.COLD_PREWARM_SETTLE_DELAY.inWholeMilliseconds, settleRequested)
            assertEquals(
                listOf(
                    "setNonFocusableForPrewarm",
                    "ensurePeerRealized(0,1200,1512,328)",
                    "prepareWindowForPrewarm(42)",
                    "showForPrewarm",
                    "renderImmediately",
                    "awaitFrame#1",
                    "awaitFrame#2",
                    "awaitSettle(${MacSearchWindowWarmthPolicy.COLD_PREWARM_SETTLE_DELAY.inWholeMilliseconds}ms)",
                    "renderImmediately",
                    "hideAfterPrewarm",
                    "clearWindowAlpha(42)",
                    "restoreInteractiveFocus(true)",
                    "finishWindowPrewarm(42)",
                ),
                window.events,
            )
        }

    @Test
    fun `rewarm uses single frame and shorter settle delay`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val window = FakePrewarmWindow()
            val nativeOps = FakePrewarmNativeOps(window.events)
            val prewarmer = MacSearchWindowPrewarmer(window, nativeOps, dispatcher, dispatcher)

            var frames = 0
            var settleMs = 0L
            val result =
                prewarmer.prewarm(
                    coldStart = false,
                    bounds = sampleBounds,
                    isUserShown = { false },
                    desiredFocusable = { true },
                    awaitUserShownOrTimeout = { timeout ->
                        settleMs = timeout.inWholeMilliseconds
                        false
                    },
                    awaitFrame = { frames++ },
                )

            assertTrue(result)
            assertEquals(1, frames)
            assertEquals(MacSearchWindowWarmthPolicy.REWARM_SETTLE_DELAY.inWholeMilliseconds, settleMs)
        }

    @Test
    fun `prewarm skips immediately when user already opened search window`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val window = FakePrewarmWindow()
            val nativeOps = FakePrewarmNativeOps(window.events)
            val prewarmer = MacSearchWindowPrewarmer(window, nativeOps, dispatcher, dispatcher)

            val result =
                prewarmer.prewarm(
                    coldStart = true,
                    bounds = sampleBounds,
                    isUserShown = { true },
                    desiredFocusable = { true },
                    awaitUserShownOrTimeout = { false },
                    awaitFrame = {},
                )

            assertFalse(result)
            assertTrue(window.events.isEmpty())
        }

    @Test
    fun `prewarm does not hide window when user opens during settle wait`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val window = FakePrewarmWindow()
            val nativeOps = FakePrewarmNativeOps(window.events)
            val prewarmer = MacSearchWindowPrewarmer(window, nativeOps, dispatcher, dispatcher)

            var userShown = false
            val result =
                prewarmer.prewarm(
                    coldStart = true,
                    bounds = sampleBounds,
                    isUserShown = { userShown },
                    desiredFocusable = { true },
                    awaitUserShownOrTimeout = {
                        userShown = true
                        true
                    },
                    awaitFrame = {},
                )

            assertFalse(result)
            assertTrue(window.isShowing)
            assertFalse("hideAfterPrewarm" in window.events)
            assertFalse("clearWindowAlpha(42)" in window.events)
            assertTrue("restoreInteractiveFocus(true)" in window.events)
            assertTrue("finishWindowPrewarm(42)" in window.events)
        }

    @Test
    fun `prewarm aborts cleanly when user opens during native prepare`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val window = FakePrewarmWindow()
            var userShown = false
            val nativeOps =
                FakePrewarmNativeOps(
                    events = window.events,
                    onPrepare = { userShown = true },
                )
            val prewarmer = MacSearchWindowPrewarmer(window, nativeOps, dispatcher, dispatcher)

            val result =
                prewarmer.prewarm(
                    coldStart = true,
                    bounds = sampleBounds,
                    isUserShown = { userShown },
                    desiredFocusable = { true },
                    awaitUserShownOrTimeout = { false },
                    awaitFrame = {},
                )

            assertFalse(result)
            assertFalse("showForPrewarm" in window.events)
            assertFalse("hideAfterPrewarm" in window.events)
            assertTrue("restoreInteractiveFocus(true)" in window.events)
            assertTrue("finishWindowPrewarm(42)" in window.events)
        }

    @Test
    fun `prewarm cleans up focus and native flags when prepare fails or handle is zero`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)

            val zeroHandleWindow = FakePrewarmWindow(windowHandle = 0L)
            val zeroHandleOps = FakePrewarmNativeOps(zeroHandleWindow.events)
            assertFalse(
                MacSearchWindowPrewarmer(zeroHandleWindow, zeroHandleOps, dispatcher, dispatcher).prewarm(
                    coldStart = true,
                    bounds = sampleBounds,
                    isUserShown = { false },
                    desiredFocusable = { true },
                    awaitUserShownOrTimeout = { false },
                    awaitFrame = {},
                ),
            )
            assertTrue("restoreInteractiveFocus(true)" in zeroHandleWindow.events)
            assertFalse("showForPrewarm" in zeroHandleWindow.events)

            val failedPrepareWindow = FakePrewarmWindow()
            val failedPrepareOps = FakePrewarmNativeOps(failedPrepareWindow.events, prepareResult = false)
            assertFalse(
                MacSearchWindowPrewarmer(failedPrepareWindow, failedPrepareOps, dispatcher, dispatcher).prewarm(
                    coldStart = true,
                    bounds = sampleBounds,
                    isUserShown = { false },
                    desiredFocusable = { true },
                    awaitUserShownOrTimeout = { false },
                    awaitFrame = {},
                ),
            )
            assertFalse("showForPrewarm" in failedPrepareWindow.events)
            assertTrue("restoreInteractiveFocus(true)" in failedPrepareWindow.events)
            assertTrue("finishWindowPrewarm(42)" in failedPrepareWindow.events)
        }

    @Test
    fun `prewarm hides window and restores focus if an error happens while shown`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val window = FakePrewarmWindow()
            val nativeOps = FakePrewarmNativeOps(window.events)
            val prewarmer = MacSearchWindowPrewarmer(window, nativeOps, dispatcher, dispatcher)

            val result =
                prewarmer.prewarm(
                    coldStart = true,
                    bounds = sampleBounds,
                    isUserShown = { false },
                    desiredFocusable = { true },
                    awaitUserShownOrTimeout = { false },
                    awaitFrame = { throw IllegalStateException("frame failure") },
                )

            assertFalse(result)
            assertFalse(window.isShowing)
            assertTrue("hideAfterPrewarm" in window.events)
            assertTrue("clearWindowAlpha(42)" in window.events)
            assertTrue("restoreInteractiveFocus(true)" in window.events)
            assertTrue("finishWindowPrewarm(42)" in window.events)
        }

    @Test
    fun `warmth policy governs cold start wake content and awake-only idle triggers`() {
        val timeSource = TestTimeSource()
        val policy =
            MacSearchWindowWarmthPolicy(
                timeSource = timeSource,
                wakeCooldown = 30.seconds,
                staleContentInterval = 3.minutes,
                idleInterval = 10.minutes,
            )

        assertTrue(policy.shouldRunColdStart(isUserShown = false))
        assertFalse(policy.shouldRunColdStart(isUserShown = true))
        assertFalse(policy.shouldRunWakeRewarm(isUserShown = false))
        assertFalse(policy.shouldRunIdleRewarm(isUserShown = false))

        val sigA = listOf(1L to "h1", 2L to "h2")
        val sigB = listOf(3L to "h3", 1L to "h1")
        policy.recordWarmOrShow(sigA)

        // Cold start no longer needed after first warm or show
        assertFalse(policy.shouldRunColdStart(isUserShown = false))

        // Wake respects cooldown
        timeSource += 29.seconds
        assertFalse(policy.shouldRunWakeRewarm(isUserShown = false))
        timeSource += 1.seconds
        assertTrue(policy.shouldRunWakeRewarm(isUserShown = false))
        assertFalse(policy.shouldRunWakeRewarm(isUserShown = true))

        // Content rewarm requires both a different signature and staleContentInterval elapsed
        assertFalse(policy.shouldRunContentRewarm(isUserShown = false, signature = sigB))
        timeSource += 2.minutes + 30.seconds
        assertFalse(policy.shouldRunContentRewarm(isUserShown = false, signature = sigA))
        assertTrue(policy.shouldRunContentRewarm(isUserShown = false, signature = sigB))

        // Idle rewarm fires at idleInterval while awake, but never while asleep
        assertFalse(policy.shouldRunIdleRewarm(isUserShown = false))
        timeSource += 7.minutes
        assertTrue(policy.shouldRunIdleRewarm(isUserShown = false))

        policy.onSystemPowerChanged(awake = false)
        assertFalse(policy.shouldRunIdleRewarm(isUserShown = false))
        assertFalse(policy.shouldRunWakeRewarm(isUserShown = false))
        assertFalse(policy.shouldRunContentRewarm(isUserShown = false, signature = sigB))

        policy.onSystemPowerChanged(awake = true)
        assertTrue(policy.shouldRunWakeRewarm(isUserShown = false))
    }

    @Test
    fun `topCardSignature caps at prewarm card count and prewarmTopCardIconColors deduplicates sources`() =
        runTest {
            val items =
                (1L..12L).map { id ->
                    val source =
                        when {
                            id % 3L == 0L -> null
                            id % 2L == 0L -> "Safari"
                            else -> "Ghostty"
                        }
                    paste(id = id, hash = "hash-$id", source = source)
                }

            val signature = MacSearchWindowPrewarmer.topCardSignature(items)
            assertEquals(MacSearchWindowWarmthPolicy.PREWARM_CARD_COUNT, signature.size)
            assertEquals(1L to "hash-1", signature.first())
            assertEquals(8L to "hash-8", signature.last())

            val extractor = mockk<DesktopIconColorExtractor>()
            coEvery { extractor.getBackgroundColor(any(), any()) } returns null

            MacSearchWindowPrewarmer.prewarmTopCardIconColors(items, extractor)

            coVerify(exactly = 1) { extractor.getBackgroundColor("Ghostty", "local") }
            coVerify(exactly = 1) { extractor.getBackgroundColor("Safari", "local") }
        }
}
