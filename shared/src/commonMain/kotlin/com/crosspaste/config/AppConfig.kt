package com.crosspaste.config

import com.crosspaste.paste.PasteType
import kotlinx.serialization.json.Json

interface AppConfig {
    val language: String
    val font: String
    val isFollowSystemTheme: Boolean
    val isDarkTheme: Boolean
    val port: Int
    val enableEncryptSync: Boolean
    val enableExpirationCleanup: Boolean
    val imageCleanTimeIndex: Int
    val fileCleanTimeIndex: Int
    val enableThresholdCleanup: Boolean

    // MB
    val maxStorage: Long
    val cleanupPercentage: Int
    val enableDiscovery: Boolean
    val blacklist: String
    val enableSkipPreLaunchPasteboardContent: Boolean
    val lastPasteboardChangeCount: Int
    val enablePasteboardListening: Boolean

    // MB
    val maxBackupFileSize: Long

    // Where received files above maxBackupFileSize are written. Empty means the
    // system Downloads folder, otherwise an absolute directory the user picked.
    // Resolve it with AppConfig.resolveLargeFileDestination() rather than reading
    // the raw string. Only affects new receives: each row stores its own basePath,
    // so existing rows stay where they were written.
    val largeFileDestinationPath: String
    val enabledSyncFileSizeLimit: Boolean
    val maxSyncFileSize: Long

    // Always-on limit for non-file paste items (text/html/rtf/url/color);
    // file and image pastes are governed by maxSyncFileSize instead. MB
    val maxNonFilePasteSize: Long
    val useDefaultStoragePath: Boolean
    val storagePath: String
    val enableSoundEffect: Boolean

    // Fetch favicon and Open Graph metadata (title/preview image) for copied
    // URLs; disabling avoids any background network request to the copied link
    val enableUrlPreview: Boolean
    val pastePrimaryTypeOnly: Boolean
    val useNetworkInterfaces: String

    // Sync content type controls
    val enableSyncText: Boolean
    val enableSyncUrl: Boolean
    val enableSyncHtml: Boolean
    val enableSyncRtf: Boolean
    val enableSyncImage: Boolean
    val enableSyncFile: Boolean
    val enableSyncColor: Boolean
    val enableRemoteShowPairingCode: Boolean

    // Pass text that a password manager marked as secret to the paired devices'
    // clipboards, without recording it on either side. Off by default, and only
    // effective together with enableEncryptSync: a secret never travels in clear
    val enableConcealedSync: Boolean
        get() = false

    // Optional JSON array of peer appInstanceIds allowed for concealed sync.
    // When non-empty, only listed devices are permitted (default-deny for others).
    val concealedSyncAllowedDevices: String
        get() = "[]"

    // JSON array of peer appInstanceIds explicitly denied concealed sync in both
    // send and receive directions (takes precedence over concealedSyncAllowedDevices).
    val concealedSyncDeniedDevices: String
        get() = "[]"

    // Catch up on a trusted peer's pastes (missed while disconnected) through the
    // incremental pull cursor whenever that peer becomes CONNECTED
    val enableAutoPastePull: Boolean
        get() = true

    // JSON array of peer appInstanceIds excluded from automatic history catch-up pulls.
    val autoPastePullDeniedDevices: String
        get() = "[]"

    fun allowsConcealedSyncForDevice(appInstanceId: String): Boolean {
        if (!enableConcealedSync) return false
        val normalizedId = appInstanceId.trim().lowercase()
        val denied = parseDeviceIdSet(concealedSyncDeniedDevices) ?: return false
        if (normalizedId in denied) return false
        val allowed = parseDeviceIdSet(concealedSyncAllowedDevices) ?: return false
        return allowed.isEmpty() || normalizedId in allowed
    }

    fun allowsAutoPastePullFrom(appInstanceId: String): Boolean {
        if (!enableAutoPastePull) return false
        val normalizedId = appInstanceId.trim().lowercase()
        val denied = parseDeviceIdSet(autoPastePullDeniedDevices) ?: return false
        return normalizedId !in denied
    }

    // Whether the newest paste fetched by a catch-up pull also replaces the
    // system clipboard. Off by default: a catch-up runs in the background on
    // reconnect and must not overwrite what the user has just copied locally
    val enableAutoPullWriteClipboard: Boolean
        get() = false

    // Receive-side filter: when true, drop non-image remote pastes before persisting
    // or writing to the clipboard, returning a normal ACK so senders do not retry.
    // Takes precedence over receiveImageAndFileOnly if both are set (fail-closed).
    val receiveImageOnly: Boolean
        get() = false

    // Receive-side filter: when true (and receiveImageOnly is false), allow IMAGE_TYPE
    // and FILE_TYPE remote pastes while dropping text/URL/HTML/RTF/color before
    // persisting or writing to the clipboard.
    val receiveImageAndFileOnly: Boolean
        get() = false

    fun acceptsRemotePasteType(type: PasteType): Boolean =
        when {
            receiveImageOnly -> type.isImage()
            receiveImageAndFileOnly -> type.isImage() || type.isFile()
            else -> true
        }

    // JSON list of explicit external/NAT-forwarded IPv4 addresses allowed to be
    // echoed by /sync/syncInfo when a peer dials this host through port forwarding.
    val additionalAdvertiseHosts: String
        get() = "[]"

    fun copy(
        key: String,
        value: Any,
    ): AppConfig

    companion object {
        // For compatibility with different storage implementations
        // it is convenient to read the correct configuration from the storage
        fun toBoolean(any: Any): Boolean =
            when (any) {
                is Boolean -> any
                is String -> any.toBoolean()
                is Int -> any != 0
                is Long -> any != 0L
                else -> false
            }

        fun toInt(any: Any): Int =
            when (any) {
                is Int -> any
                is String -> any.toIntOrNull() ?: 0
                is Boolean -> if (any) 1 else 0
                is Long -> any.toInt()
                else -> 0
            }

        fun toLong(any: Any): Long =
            when (any) {
                is Long -> any
                is String -> any.toLongOrNull() ?: 0L
                is Boolean -> if (any) 1L else 0L
                is Int -> any.toLong()
                else -> 0L
            }

        fun toString(any: Any): String = any.toString()

        internal fun parseDeviceIdSet(raw: String): Set<String>? =
            runCatching {
                Json
                    .decodeFromString<List<String>>(raw)
                    .mapNotNull { id -> id.trim().lowercase().takeIf { it.isNotEmpty() } }
                    .toSet()
            }.getOrNull()
    }
}
