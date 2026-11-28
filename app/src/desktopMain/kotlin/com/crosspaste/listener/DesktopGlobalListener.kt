package com.crosspaste.listener

import com.crosspaste.app.DesktopAppLaunchState
import com.crosspaste.notification.MessageType
import com.crosspaste.notification.NotificationManager
import com.crosspaste.platform.Platform
import com.crosspaste.utils.getSystemProperty
import com.github.kwhat.jnativehook.GlobalScreen
import com.github.kwhat.jnativehook.NativeHookException
import com.github.kwhat.jnativehook.NativeHookException.DARWIN_AXAPI_DISABLED
import com.github.kwhat.jnativehook.dispatcher.VoidDispatchService
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener
import com.github.kwhat.jnativehook.mouse.NativeMouseListener
import io.github.oshai.kotlinlogging.KotlinLogging

class DesktopGlobalListener(
    private val appLaunchState: DesktopAppLaunchState,
    private val shortcutKeysListener: NativeKeyListener,
    private val mouseListener: NativeMouseListener,
    private val notificationManager: NotificationManager,
    private val platform: Platform,
) : GlobalListener {

    private val logger = KotlinLogging.logger {}

    private val systemProperty = getSystemProperty()

    override fun isRegistered(): Boolean = GlobalScreen.isNativeHookRegistered()

    override fun start() {
        if (systemProperty.get("globalListener", false.toString()).toBoolean()) {
            runCatching {
                if (appLaunchState.accessibilityPermissions && !isRegistered()) {
                    if (platform.isMacos()) {
                        // Run listeners on the hook thread, before the event goes on, so a
                        // shortcut can keep its keystroke from the focused app as a system
                        // hotkey does (NativeEventWithholder). Listeners only record state
                        // and hand work to coroutines, so input is not held up.
                        GlobalScreen.setEventDispatcher(VoidDispatchService())
                    }
                    GlobalScreen.registerNativeHook()
                    GlobalScreen.addNativeKeyListener(shortcutKeysListener)
                    GlobalScreen.addNativeMouseListener(mouseListener)
                } else {
                    grantAccessibilityPermissions()
                }
            }.onFailure { e ->
                if (e is NativeHookException) {
                    if (e.code == DARWIN_AXAPI_DISABLED) {
                        grantAccessibilityPermissions()
                    } else {
                        notificationManager.sendNotification(
                            title = { it.getText("failed_to_register_keyboard_listener") },
                            message = { "${it.getText("error_code")} ${e.code}" },
                            messageType = MessageType.Error,
                        )
                    }
                }
                logger.error(e) { "There was a problem registering the native hook" }
            }
        }
    }

    private fun grantAccessibilityPermissions() {
        appLaunchState.accessibilityPermissions = false
    }

    override fun stop() {
        if (systemProperty.get("globalListener", false.toString()).toBoolean()) {
            runCatching {
                if (isRegistered()) {
                    GlobalScreen.removeNativeKeyListener(shortcutKeysListener)
                    GlobalScreen.removeNativeMouseListener(mouseListener)
                    GlobalScreen.unregisterNativeHook()
                }
            }.onFailure { e ->
                logger.error(e) { "There was a problem unregistering the native hook" }
            }
        }
    }
}
