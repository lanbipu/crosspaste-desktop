package com.crosspaste.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.ComposeWindow
import com.crosspaste.app.DesktopAppWindowManager
import com.crosspaste.app.MacAppWindowManager
import com.crosspaste.app.WindowTrigger
import com.crosspaste.image.DesktopIconColorExtractor
import com.crosspaste.paste.PasteData
import com.crosspaste.platform.macos.MacAppUtils
import com.crosspaste.ui.MacSearchWindowMotion.restingBounds
import com.crosspaste.ui.model.PasteSearchViewModel
import com.crosspaste.utils.ioDispatcher
import com.crosspaste.utils.mainDispatcher
import com.sun.jna.Pointer
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.GraphicsEnvironment
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal data class PrewarmBounds(
    val x: Int,
    val offscreenY: Int,
    val width: Int,
    val height: Int,
)

internal interface MacPrewarmWindow {
    val isShowing: Boolean
    val windowHandle: Long

    fun setNonFocusableForPrewarm()

    fun ensurePeerRealized(bounds: PrewarmBounds)

    fun showForPrewarm()

    fun renderImmediately()

    fun hideAfterPrewarm()

    fun restoreInteractiveFocus(focusable: Boolean)
}

internal interface MacPrewarmNativeOps {
    fun prepareWindowForPrewarm(
        windowHandle: Long,
        x: Double,
        width: Double,
        height: Double,
    ): Boolean

    fun finishWindowPrewarm(windowHandle: Long)

    fun clearWindowAlpha(windowHandle: Long)
}

internal class ComposeMacPrewarmWindow(
    private val window: ComposeWindow,
) : MacPrewarmWindow {

    override val isShowing: Boolean
        get() = window.isShowing

    override val windowHandle: Long
        get() = window.windowHandle

    override fun setNonFocusableForPrewarm() {
        window.isAutoRequestFocus = false
        window.focusableWindowState = false
    }

    override fun ensurePeerRealized(bounds: PrewarmBounds) {
        window.setBounds(bounds.x, bounds.offscreenY, bounds.width, bounds.height)
        if (!window.isDisplayable) {
            window.addNotify()
        }
    }

    override fun showForPrewarm() {
        window.isVisible = true
    }

    @OptIn(ExperimentalComposeUiApi::class)
    override fun renderImmediately() {
        window.renderImmediately()
    }

    override fun hideAfterPrewarm() {
        window.isVisible = false
    }

    override fun restoreInteractiveFocus(focusable: Boolean) {
        window.isAutoRequestFocus = true
        window.focusableWindowState = focusable
    }
}

internal object DefaultMacPrewarmNativeOps : MacPrewarmNativeOps {
    override fun prepareWindowForPrewarm(
        windowHandle: Long,
        x: Double,
        width: Double,
        height: Double,
    ): Boolean = MacAppUtils.prepareWindowForPrewarm(Pointer(windowHandle), x, width, height)

    override fun finishWindowPrewarm(windowHandle: Long) {
        MacAppUtils.finishWindowPrewarm(Pointer(windowHandle))
    }

    override fun clearWindowAlpha(windowHandle: Long) {
        MacAppUtils.clearWindowAlpha(Pointer(windowHandle))
    }
}

/**
 * Decides when the hidden macOS search window needs a silent off-screen warm pass so
 * neither cold starts nor long idle/sleep gaps leave Metal, AppKit, or Compose cold.
 */
internal class MacSearchWindowWarmthPolicy(
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val wakeCooldown: Duration = MIN_REWARM_COOLDOWN,
    private val staleContentInterval: Duration = STALE_CONTENT_REWARM_INTERVAL,
    private val idleInterval: Duration = IDLE_REWARM_INTERVAL,
) {
    private var warmedOnce: Boolean = false
    private var lastWarmOrShowMark: TimeMark? = null
    private var warmedContentSignature: List<Pair<Long, String>> = emptyList()
    var isSystemAwake: Boolean = true
        private set

    fun onSystemPowerChanged(awake: Boolean) {
        isSystemAwake = awake
    }

    fun recordWarmOrShow(signature: List<Pair<Long, String>>) {
        warmedOnce = true
        lastWarmOrShowMark = timeSource.markNow()
        warmedContentSignature = signature
    }

    fun shouldRunColdStart(isUserShown: Boolean): Boolean = !warmedOnce && !isUserShown

    fun shouldRunWakeRewarm(isUserShown: Boolean): Boolean {
        if (!warmedOnce || isUserShown || !isSystemAwake) return false
        val last = lastWarmOrShowMark ?: return true
        return last.elapsedNow() >= wakeCooldown
    }

    fun shouldRunContentRewarm(
        isUserShown: Boolean,
        signature: List<Pair<Long, String>>,
    ): Boolean {
        if (!warmedOnce || isUserShown || !isSystemAwake) return false
        if (signature == warmedContentSignature) return false
        val last = lastWarmOrShowMark ?: return true
        return last.elapsedNow() >= staleContentInterval
    }

    fun shouldRunIdleRewarm(isUserShown: Boolean): Boolean {
        if (!warmedOnce || isUserShown || !isSystemAwake) return false
        val last = lastWarmOrShowMark ?: return true
        return last.elapsedNow() >= idleInterval
    }

    companion object {
        val INITIAL_DATA_WAIT: Duration = 1500.milliseconds
        val INITIAL_SETTLE_DELAY: Duration = 400.milliseconds
        val COLD_PREWARM_SETTLE_DELAY: Duration = 180.milliseconds
        val REWARM_SETTLE_DELAY: Duration = 30.milliseconds
        val WAKE_SETTLE_DELAY: Duration = 1500.milliseconds
        val CONTENT_PREWARM_DEBOUNCE: Duration = 500.milliseconds
        val MIN_REWARM_COOLDOWN: Duration = 30.seconds
        val STALE_CONTENT_REWARM_INTERVAL: Duration = 3.minutes
        val IDLE_REWARM_INTERVAL: Duration = 10.minutes
        val IDLE_CHECK_INTERVAL: Duration = 1.minutes
        const val PREWARM_CARD_COUNT: Int = 8
    }
}

/**
 * Realizes and renders the macOS search window silently off-screen while hidden so:
 * 1. Cold start after boot/launch creates NSWindow, Skia/Metal, shaders, glyph atlases,
 *    and the acrylic backdrop before the user ever presses the shortcut.
 * 2. After long idle or system/display wake, purged Metal/WindowServer drawables and
 *    newly copied cards are refreshed off-screen instead of stalling the reveal slide.
 */
internal class MacSearchWindowPrewarmer(
    private val window: MacPrewarmWindow,
    private val nativeOps: MacPrewarmNativeOps = DefaultMacPrewarmNativeOps,
    private val uiDispatcher: CoroutineDispatcher = mainDispatcher,
    private val backgroundDispatcher: CoroutineDispatcher = ioDispatcher,
) {
    private val logger = KotlinLogging.logger {}
    private val mutex = Mutex()

    suspend fun prewarm(
        coldStart: Boolean,
        bounds: PrewarmBounds,
        isUserShown: () -> Boolean,
        desiredFocusable: () -> Boolean,
        awaitUserShownOrTimeout: suspend (Duration) -> Boolean,
        awaitFrame: suspend () -> Unit,
    ): Boolean =
        mutex.withLock {
            if (isUserShown() || window.isShowing) {
                return@withLock false
            }

            var focusMutated = false
            var shownByPrewarm = false
            var handle = 0L

            try {
                handle =
                    withContext(uiDispatcher) {
                        if (isUserShown() || window.isShowing) {
                            return@withContext 0L
                        }
                        window.setNonFocusableForPrewarm()
                        focusMutated = true
                        window.ensurePeerRealized(bounds)
                        window.windowHandle
                    }
                if (handle == 0L) {
                    return@withLock false
                }

                // Runs synchronously on AppKit main thread from backgroundDispatcher (never EDT)
                // so alpha=0, ignoresMouseEvents=true, canHide=false, and offscreen frame are
                // guaranteed to be in place before AWT orders the window in.
                val prepared =
                    withContext(backgroundDispatcher) {
                        nativeOps.prepareWindowForPrewarm(
                            windowHandle = handle,
                            x = bounds.x.toDouble(),
                            width = bounds.width.toDouble(),
                            height = bounds.height.toDouble(),
                        )
                    }
                if (!prepared) {
                    return@withLock false
                }

                val interruptedByUser =
                    withContext(uiDispatcher) {
                        if (isUserShown()) {
                            return@withContext true
                        }
                        window.showForPrewarm()
                        shownByPrewarm = true
                        runCatching { window.renderImmediately() }
                        awaitFrame()
                        if (coldStart) {
                            awaitFrame()
                        }
                        val settle =
                            if (coldStart) {
                                MacSearchWindowWarmthPolicy.COLD_PREWARM_SETTLE_DELAY
                            } else {
                                MacSearchWindowWarmthPolicy.REWARM_SETTLE_DELAY
                            }
                        val userOpened = awaitUserShownOrTimeout(settle)
                        if (!userOpened && !isUserShown()) {
                            runCatching { window.renderImmediately() }
                        }
                        userOpened || isUserShown()
                    }

                !interruptedByUser
            } catch (e: Throwable) {
                logger.warn(e) { "Failed to prewarm macOS search window (coldStart=$coldStart)" }
                false
            } finally {
                withContext(NonCancellable + uiDispatcher) {
                    val userTookOver = isUserShown()
                    if (shownByPrewarm && !userTookOver) {
                        runCatching { window.hideAfterPrewarm() }
                        if (handle != 0L) {
                            runCatching { nativeOps.clearWindowAlpha(handle) }
                        }
                    }
                    if (focusMutated) {
                        runCatching { window.restoreInteractiveFocus(desiredFocusable()) }
                    }
                    if (handle != 0L) {
                        runCatching { nativeOps.finishWindowPrewarm(handle) }
                    }
                }
            }
        }

    companion object {
        fun topCardSignature(items: List<PasteData>): List<Pair<Long, String>> =
            items
                .take(MacSearchWindowWarmthPolicy.PREWARM_CARD_COUNT)
                .map { it.id to it.hash }

        /**
         * Pre-extracts dominant icon colors for the top visible cards off the UI thread so
         * SidePasteTitleView hits memory cache immediately on reopen.
         */
        suspend fun prewarmTopCardIconColors(
            items: List<PasteData>,
            iconColorExtractor: DesktopIconColorExtractor,
        ) {
            val uniqueSources =
                items
                    .take(MacSearchWindowWarmthPolicy.PREWARM_CARD_COUNT)
                    .mapNotNull { item -> item.source?.let { it to item.appInstanceId } }
                    .distinct()
            for ((source, appInstanceId) in uniqueSources) {
                runCatching {
                    iconColorExtractor.getBackgroundColor(source, appInstanceId)
                }
            }
        }

        /** Computes off-screen AWT bounds matching the resting search window size below all displays. */
        fun computeOffscreenBounds(
            restingX: Float,
            width: Float,
            height: Float,
        ): PrewarmBounds {
            val maxBottom =
                runCatching {
                    GraphicsEnvironment
                        .getLocalGraphicsEnvironment()
                        .screenDevices
                        .maxOf { device ->
                            val rect = device.defaultConfiguration.bounds
                            rect.y + rect.height
                        }
                }.getOrDefault(0)
            return PrewarmBounds(
                x = restingX.roundToInt(),
                offscreenY = maxBottom + 100,
                width = width.roundToInt().coerceAtLeast(1),
                height = height.roundToInt().coerceAtLeast(1),
            )
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
internal fun MacSearchWindowWarmthEffect(
    macSearchWindow: AtomicReference<ComposeWindow?>,
    appWindowManager: DesktopAppWindowManager,
    pasteSearchViewModel: PasteSearchViewModel,
    iconColorExtractor: DesktopIconColorExtractor,
) {
    val logger = remember { KotlinLogging.logger("MacSearchWindowWarmth") }
    val policy = remember { MacSearchWindowWarmthPolicy() }
    val prewarmerRef = remember { AtomicReference<Pair<ComposeWindow, MacSearchWindowPrewarmer>?>(null) }

    fun getPrewarmer(): MacSearchWindowPrewarmer? {
        val window = macSearchWindow.get() ?: return null
        val cached = prewarmerRef.get()
        if (cached != null && cached.first === window) {
            return cached.second
        }
        val created = MacSearchWindowPrewarmer(ComposeMacPrewarmWindow(window))
        prewarmerRef.set(window to created)
        return created
    }

    suspend fun runPrewarm(
        coldStart: Boolean,
        reason: String,
    ) {
        val prewarmer = getPrewarmer() ?: return
        val resting =
            appWindowManager.appSize
                .getSearchWindowState(false)
                .restingBounds()
                ?: return
        val bounds =
            MacSearchWindowPrewarmer.computeOffscreenBounds(
                restingX = resting.x.toFloat(),
                width = resting.width.toFloat(),
                height = resting.height.toFloat(),
            )
        val startedAt = TimeSource.Monotonic.markNow()
        val warmed =
            prewarmer.prewarm(
                coldStart = coldStart,
                bounds = bounds,
                isUserShown = { appWindowManager.getCurrentSearchWindowInfo().show },
                desiredFocusable = {
                    val info = appWindowManager.getCurrentSearchWindowInfo()
                    info.trigger != WindowTrigger.PREVIEW && !appWindowManager.isBubbleWindowVisible()
                },
                awaitUserShownOrTimeout = { timeout ->
                    withTimeoutOrNull(timeout) {
                        appWindowManager.searchWindowInfo.first { it.show }
                    } != null
                },
                awaitFrame = { withFrameNanos { } },
            )
        if (warmed) {
            policy.recordWarmOrShow(
                MacSearchWindowPrewarmer.topCardSignature(pasteSearchViewModel.searchResults.value),
            )
            logger.info {
                "Prewarmed macOS search window ($reason, coldStart=$coldStart) in ${startedAt.elapsedNow()}"
            }
        }
    }

    LaunchedEffect(appWindowManager, pasteSearchViewModel, iconColorExtractor) {
        launch {
            var wasShown = false
            appWindowManager.searchWindowInfo
                .map { it.show }
                .distinctUntilChanged()
                .collect { show ->
                    if (show) {
                        wasShown = true
                        policy.recordWarmOrShow(
                            MacSearchWindowPrewarmer.topCardSignature(pasteSearchViewModel.searchResults.value),
                        )
                    } else if (wasShown) {
                        policy.recordWarmOrShow(
                            MacSearchWindowPrewarmer.topCardSignature(pasteSearchViewModel.searchResults.value),
                        )
                    }
                }
        }

        // Wait briefly for initial clipboard history so the cold-start warm pass also lays out
        // and paints the real top cards instead of an empty state.
        withTimeoutOrNull(MacSearchWindowWarmthPolicy.INITIAL_DATA_WAIT) {
            pasteSearchViewModel.searchResults.first { it.isNotEmpty() }
        }
        delay(MacSearchWindowWarmthPolicy.INITIAL_SETTLE_DELAY)

        withContext(ioDispatcher) {
            MacSearchWindowPrewarmer.prewarmTopCardIconColors(
                pasteSearchViewModel.searchResults.value,
                iconColorExtractor,
            )
        }
        if (policy.shouldRunColdStart(appWindowManager.getCurrentSearchWindowInfo().show)) {
            runPrewarm(coldStart = true, reason = "cold-start")
        }

        // Keep top-card icon colors cached off the UI thread and refresh the hidden window
        // once after stale content accumulates during long background periods.
        launch {
            pasteSearchViewModel.searchResults
                .map(MacSearchWindowPrewarmer::topCardSignature)
                .distinctUntilChanged()
                .debounce(MacSearchWindowWarmthPolicy.CONTENT_PREWARM_DEBOUNCE)
                .collect { signature ->
                    if (appWindowManager.getCurrentSearchWindowInfo().show) return@collect
                    withContext(ioDispatcher) {
                        MacSearchWindowPrewarmer.prewarmTopCardIconColors(
                            pasteSearchViewModel.searchResults.value,
                            iconColorExtractor,
                        )
                    }
                    if (policy.shouldRunContentRewarm(appWindowManager.getCurrentSearchWindowInfo().show, signature)) {
                        runPrewarm(coldStart = false, reason = "stale-content")
                    }
                }
        }

        val macManager = appWindowManager as? MacAppWindowManager
        if (macManager != null) {
            launch {
                macManager.isSystemAwake.collect { awake ->
                    policy.onSystemPowerChanged(awake)
                }
            }
            launch {
                macManager.systemWakeEvents.collectLatest {
                    delay(MacSearchWindowWarmthPolicy.WAKE_SETTLE_DELAY)
                    if (policy.shouldRunWakeRewarm(appWindowManager.getCurrentSearchWindowInfo().show)) {
                        runPrewarm(coldStart = false, reason = "system-wake")
                    }
                }
            }
        }

        // Gentle awake-only idle keep-warm so WindowServer/Metal drawables stay resident
        // across long stretches without opening CrossPaste. Skipped while display/Mac sleeps.
        while (true) {
            delay(MacSearchWindowWarmthPolicy.IDLE_CHECK_INTERVAL)
            if (policy.shouldRunIdleRewarm(appWindowManager.getCurrentSearchWindowInfo().show)) {
                runPrewarm(coldStart = false, reason = "idle-keepwarm")
            }
        }
    }
}
