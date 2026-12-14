package com.crosspaste.app

import com.crosspaste.config.DesktopConfigManager
import com.crosspaste.listener.ShortcutKeys
import com.crosspaste.listener.ShortcutKeysListener
import com.crosspaste.notification.NotificationManager
import com.crosspaste.path.UserDataPathProvider
import com.crosspaste.platform.macos.MacAppUtils
import com.crosspaste.platform.macos.MacPasteUtils
import com.crosspaste.platform.macos.api.SystemPowerCallback
import com.crosspaste.ui.MacSearchWindowMotion
import com.crosspaste.utils.getSystemProperty
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okio.Path
import okio.Path.Companion.toPath
import java.awt.Robot
import java.awt.event.KeyEvent
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

private val DRAG_ESCAPE_ACTIVATION_TIMEOUT = 500.milliseconds

private val DRAG_ESCAPE_POLL_INTERVAL = 10.milliseconds

private val DRAG_ESCAPE_SETTLE_DELAY = 50.milliseconds

private val DRAG_ESCAPE_END_TIMEOUT = 200.milliseconds

class MacAppWindowManager(
    private val appInfo: AppInfo,
    appSize: DesktopAppSize,
    private val lazyConfigManager: Lazy<DesktopConfigManager>,
    private val lazyShortcutKeys: Lazy<ShortcutKeys>,
    private val lazyShortcutKeysListener: Lazy<ShortcutKeysListener>,
    private val lazyNotificationManager: Lazy<NotificationManager>,
    private val userDataPathProvider: UserDataPathProvider,
) : DesktopAppWindowManager(appSize) {

    private val crosspasteBundleID = getSystemProperty().get("mac.bundleID")

    init {
        // Warms the native activation monitor so the search window's focus rechecks
        // read cached state instead of blocking the EDT on AppKit. The first call
        // waits for the main thread once (on this IO thread, never the UI thread)
        // to register the observer; it relies on this manager being created during
        // startup, before the search window can open.
        ioScope.launch { MacAppUtils.isApplicationActive() }
        // Keep the activation policy in step with the main window and the setting.
        // Demoting to .accessory deactivates the app, so it must happen when the main
        // window hides rather than when the search window is next brought to front:
        // there the deactivation races the new key window and dismisses it.
        // setDockIconVisibility only switches the activation policy — it must not
        // touch window visibility, so a toggle racing a window hide can never
        // re-show the window. No dedup here: bringToFront also writes the policy, so
        // the last value sent is not the native state; re-applying is a no-op.
        ioScope.launch {
            combine(
                mainWindowInfo.map { it.show },
                lazyConfigManager.value.config.map { it.showDockIcon },
            ) { mainShow, showDockIcon -> mainShow to (mainShow && showDockIcon) }
                .collect { (mainShow, dockIconPolicy) ->
                    // Only a demotion from the settings toggle (main window open) must
                    // restore focus; after a hide the previous app keeps it.
                    MacAppUtils.setDockIconVisibility(dockIconPolicy, restoreActivation = mainShow)
                }
        }
    }

    // The Dock icon is a pure function of "main window visible && setting enabled",
    // independent of which window is being focused
    private fun showDockIcon(mainWindowVisible: Boolean): Boolean =
        mainWindowVisible && lazyConfigManager.value.config.value.showDockIcon

    private var prevMacAppInfo: MutableStateFlow<MacAppInfo?> = MutableStateFlow(null)

    private val macPasteUtils: MacPasteUtils by lazy { MacPasteUtils(lazyShortcutKeys.value) }

    // A non-activating panel that joins all spaces shows on full-screen spaces whatever
    // its collection behavior, so the button is hidden there like on the other platforms
    override val fullscreenOverPastePanelButton: Flow<Boolean> =
        pollFullscreenOverPastePanelButton { window ->
            MacAppUtils.isFullScreenAppOnDisplay(window.bounds)
        }

    override fun getPrevAppName(): Flow<String?> =
        prevMacAppInfo.map { appInfo ->
            appInfo?.localizedName
        }

    override fun getCurrentActiveAppName(): String? =
        runCatching {
            MacAppUtils.getCurrentActiveAppInfo()?.let(::recordMacAppInfo)
        }.getOrElse { e ->
            logger.error(e) { "Failed to get current active app name" }
            null
        }

    override fun getPasteboardSourceAppName(expectedChangeCount: Int): String? =
        runCatching {
            MacAppUtils.getPasteboardSourceAppInfo(expectedChangeCount)?.let(::recordMacAppInfo)
        }.getOrElse { e ->
            logger.error(e) { "Failed to get pasteboard source app name" }
            null
        }

    private fun recordMacAppInfo(info: String): String? =
        createMacAppInfo(info = info)?.let { macAppInfo ->
            ioScope.launch {
                saveImagePathByApp(macAppInfo.bundleIdentifier, macAppInfo.localizedName)
            }
            macAppInfo.localizedName
        }

    override fun getRunningAppNames(): List<String> =
        runCatching {
            MacAppUtils
                .getRunningApplications()
                .map { (bundleId, name) ->
                    ioScope.launch { saveImagePathByApp(bundleId, name) }
                    name
                }.distinct()
                .sorted()
        }.getOrElse { e ->
            logger.error(e) { "Failed to get running applications" }
            emptyList()
        }

    override val appPickerExtensions: Set<String> = setOf("app")

    override val appPickerDirectory: Path = "/Applications".toPath()

    override fun resolveAppSource(appPath: Path): String? {
        if (!appPath.name.endsWith(".app", ignoreCase = true)) return null
        val macAppInfo =
            runCatching { MacAppUtils.getAppInfoAtPath(appPath.toString()) }
                .getOrNull()
                ?.let { createMacAppInfo(it) }
                ?: return null
        runCatching {
            val iconPath = userDataPathProvider.resolveIconPath(appInfo.appInstanceId, macAppInfo.localizedName)
            if (!iconPath.toFile().exists() &&
                !MacAppUtils.saveAppIconAtPath(appPath.toString(), iconPath.toString())
            ) {
                logger.debug { "No icon rendered for ${macAppInfo.localizedName}" }
            }
        }.onFailure { e ->
            logger.warn(e) { "Failed to save app icon for ${macAppInfo.localizedName}" }
        }
        return macAppInfo.localizedName
    }

    private fun createMacAppInfo(info: String): MacAppInfo? {
        val result = info.split("\n", limit = 2)
        if (result.size == 2) {
            val bundleIdentifier = result[0]
            val localizedName = result[1]
            return MacAppInfo(bundleIdentifier, localizedName)
        }
        return null
    }

    @Synchronized
    private fun saveImagePathByApp(
        bundleIdentifier: String,
        localizedName: String,
    ) {
        runCatching {
            val appImagePath = userDataPathProvider.resolveIconPath(appInfo.appInstanceId, localizedName)
            if (!appImagePath.toFile().exists()) {
                MacAppUtils.saveAppIcon(bundleIdentifier, appImagePath.toString())
            }
        }.onFailure { e ->
            logger.warn(e) { "Failed to save app icon for $localizedName ($bundleIdentifier)" }
        }
    }

    private val _isSystemAwake = MutableStateFlow(true)
    val isSystemAwake: StateFlow<Boolean> = _isSystemAwake.asStateFlow()

    private val _systemWakeEvents =
        MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    val systemWakeEvents: SharedFlow<Unit> = _systemWakeEvents.asSharedFlow()

    // Strong reference required: JNA does not retain callbacks passed to native observers.
    private val systemPowerCallback =
        SystemPowerCallback { awakeFlag ->
            val awake = awakeFlag != 0
            _isSystemAwake.value = awake
            if (awake) {
                _systemWakeEvents.tryEmit(Unit)
            }
        }

    override fun startWindowService() {
        runCatching { MacAppUtils.beginKeepResponsiveActivity() }
            .onFailure { e -> logger.warn(e) { "Failed to opt out of macOS App Nap" } }
        runCatching { MacAppUtils.startSystemPowerMonitor(systemPowerCallback) }
            .onFailure { e -> logger.warn(e) { "Failed to start macOS system power monitor" } }
    }

    override fun stopWindowService() {
        runCatching { MacAppUtils.stopSystemPowerMonitor() }
            .onFailure { e -> logger.warn(e) { "Failed to stop macOS system power monitor" } }
        runCatching { MacAppUtils.endKeepResponsiveActivity() }
            .onFailure { e -> logger.warn(e) { "Failed to end macOS responsive activity" } }
    }

    override fun saveCurrentActiveAppInfo() {
        MacAppUtils.getCurrentActiveAppInfo()?.let {
            createMacAppInfo(it)?.let { macAppInfo ->
                if (macAppInfo.bundleIdentifier != crosspasteBundleID) {
                    prevMacAppInfo.value = macAppInfo
                    logger.info { "save prevAppName $macAppInfo" }
                }
            }
        }
    }

    override suspend fun focusMainWindow(windowTrigger: WindowTrigger) {
        MacAppUtils.bringToFront(mainWindowTitle, showDockIcon(mainWindowVisible = true))
    }

    override suspend fun hideMainWindowAndPaste(preparePaste: suspend () -> Boolean) {
        logger.info { "unActive main window" }
        val toPaste = preparePaste()
        val prevAppId = prevMacAppInfo.value?.bundleIdentifier
        MacAppUtils.mainToBack(prevAppId ?: "")
        if (toPaste) {
            pasteIntoPreviousApp(prevAppId)
        }
        hideMainWindow()
    }

    override suspend fun focusSearchWindow(windowTrigger: WindowTrigger) {
        MacAppUtils.bringToFront(searchWindowTitle, showDockIcon(getCurrentMainWindowInfo().show))
    }

    override fun isAppActive(): Boolean = MacAppUtils.isApplicationActive()

    override suspend fun sendEscapeToDragOut(isDragging: () -> Boolean): Boolean {
        // The AppKit drag only cancels on an Esc routed to CrossPaste (one queued with
        // NSApp.postEvent does not reach it): make CrossPaste the app keys go to, without
        // bringing a window forward, then press Esc
        MacAppUtils.activateApplication()
        val deadline = TimeSource.Monotonic.markNow() + DRAG_ESCAPE_ACTIVATION_TIMEOUT
        while (!MacAppUtils.isApplicationActive()) {
            // Never press Esc while still in the background: the hook would take it again
            if (deadline.hasPassedNow()) {
                logger.warn { "CrossPaste did not become active; drag out left running" }
                return false
            }
            delay(DRAG_ESCAPE_POLL_INTERVAL)
        }
        delay(DRAG_ESCAPE_SETTLE_DELAY)
        // The user may still hold the Esc that got here
        lazyShortcutKeysListener.value.stopWithholdingHeldKeys()
        Robot().apply {
            keyPress(KeyEvent.VK_ESCAPE)
            keyRelease(KeyEvent.VK_ESCAPE)
        }
        return awaitDragEnd(isDragging).also { ended ->
            logger.info { "Drag out ${if (ended) "cancelled" else "still running"} after Esc with CrossPaste active" }
        }
    }

    private suspend fun awaitDragEnd(isDragging: () -> Boolean): Boolean {
        val deadline = TimeSource.Monotonic.markNow() + DRAG_ESCAPE_END_TIMEOUT
        while (isDragging()) {
            if (deadline.hasPassedNow()) return false
            delay(DRAG_ESCAPE_POLL_INTERVAL)
        }
        return true
    }

    override suspend fun focusBubbleWindow() {
        MacAppUtils.bringToFront(bubbleWindowTitle, showDockIcon(getCurrentMainWindowInfo().show))
    }

    override fun concealSearchWindow(): Duration {
        val window = searchComposeWindow ?: return Duration.ZERO
        val info = getCurrentSearchWindowInfo()
        if (!info.show) return Duration.ZERO
        MacSearchWindowMotion.conceal(window, info.state)
        return MacSearchWindowMotion.CONCEAL_DURATION
    }

    override fun restoreSearchWindow() {
        val window = searchComposeWindow ?: return
        val info = getCurrentSearchWindowInfo()
        if (info.show) {
            MacSearchWindowMotion.reveal(window, info.state)
        }
    }

    override suspend fun returnFocusToPreviousApp() {
        MacAppUtils.searchToBack(prevMacAppInfo.value?.bundleIdentifier ?: "")
    }

    override suspend fun hideSearchWindowAndPaste(
        size: Int,
        preparePaste: suspend (Int) -> Boolean,
    ) {
        logger.info { "unActive search window" }
        val toPaste = preparePaste(0)
        val prevAppId = prevMacAppInfo.value?.bundleIdentifier
        MacAppUtils.searchToBack(prevAppId ?: "")
        if (toPaste && pasteIntoPreviousApp(prevAppId)) {
            for (i in 1 until size) {
                delay(1000.milliseconds)
                if (preparePaste(i)) {
                    toPaste()
                }
            }
        }
        hideSearchWindow()
    }

    /**
     * Sends the paste once [prevAppId] is frontmost again, or asks the user to paste
     * manually when it never comes back. The caller passes the same app it asked to
     * activate. With no previous app recorded, any app other than CrossPaste counts.
     */
    private suspend fun pasteIntoPreviousApp(prevAppId: String?): Boolean {
        val activationStart = TimeSource.Monotonic.markNow()
        val foreground =
            awaitForeground {
                val frontmostId = MacAppUtils.getCurrentActiveAppInfo()?.let(::createMacAppInfo)?.bundleIdentifier
                if (prevAppId != null) frontmostId == prevAppId else frontmostId != crosspasteBundleID
            }
        if (!foreground) {
            notifyManualPasteRequired(lazyNotificationManager.value, lazyShortcutKeys.value)
            return false
        }
        // An app can report frontmost before its key window takes input, so always settle
        // briefly after it does. The keystroke used to go out a fixed 200 ms after
        // activation; keep that as a floor too. activationStart is taken when activation
        // is queued on the AppKit main thread, so on a busy main thread most of the floor
        // may already be spent and only the settle time remains.
        delay(maxOf(MIN_ACTIVATION_SETTLE - activationStart.elapsedNow(), FRONTMOST_SETTLE))
        toPaste()
        return true
    }

    override suspend fun toPaste() {
        lazyShortcutKeysListener.value.beginPasteSuppression(
            ShortcutKeysListener.PASTE_INJECTION_SUPPRESS_TIMEOUT,
        )
        macPasteUtils.simulatePasteCommand()
    }
}

private val MIN_ACTIVATION_SETTLE = 200.milliseconds

private val FRONTMOST_SETTLE = 50.milliseconds

private data class MacAppInfo(
    val bundleIdentifier: String,
    val localizedName: String,
) {

    override fun toString(): String = "MacAppInfo(bundleIdentifier='$bundleIdentifier', localizedName='$localizedName')"
}
