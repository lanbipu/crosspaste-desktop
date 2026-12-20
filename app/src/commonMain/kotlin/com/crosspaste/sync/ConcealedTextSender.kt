package com.crosspaste.sync

import com.crosspaste.app.AppControl
import com.crosspaste.config.CommonConfigManager
import com.crosspaste.db.sync.SyncState
import com.crosspaste.net.VersionRelation
import com.crosspaste.net.ws.WS_MAX_FRAME_SIZE
import com.crosspaste.net.ws.WsEnvelope
import com.crosspaste.net.ws.WsMessageType
import com.crosspaste.net.ws.WsPayloadSendResult
import com.crosspaste.net.ws.WsSessionManager
import com.crosspaste.secure.SecureStore
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.cancellation.CancellationException

/**
 * Passes text a password manager marked as secret straight to the paired
 * devices' clipboards. The secret never becomes a PasteData: nothing is written
 * to the database, the task queue or the search index on either side, and it is
 * never relayed or caught up later through a history pull.
 *
 * It only ever travels encrypted, over a WebSocket session whose peer advertised
 * [com.crosspaste.net.ws.WsCapability.CONCEALED_PUSH]. There is deliberately no
 * HTTP fallback: a peer without support would store the text as an ordinary paste.
 *
 * Never log the text, nor an exception that could quote it.
 */
class ConcealedTextSender(
    private val appControl: AppControl,
    private val configManager: CommonConfigManager,
    private val secureStore: SecureStore,
    private val syncManager: SyncManager,
    private val wsSessionManager: WsSessionManager,
) {

    private val logger = KotlinLogging.logger {}

    fun isEnabled(): Boolean {
        val config = configManager.getCurrentConfig()
        return config.enableConcealedSync && config.enableEncryptSync && config.enableSyncText
    }

    /** Returns the number of devices that confirmed the secret is on their clipboard. */
    suspend fun send(text: String): Int {
        if (!isEnabled() || text.isEmpty()) return 0
        val plainBytes = text.encodeToByteArray()
        if (plainBytes.size > MAX_CONCEALED_TEXT_BYTES) {
            logger.info { "Concealed text not sent: larger than $MAX_CONCEALED_TEXT_BYTES bytes" }
            return 0
        }
        if (!appControl.isSendEnabled()) return 0

        val targets = eligibleTargets()
        if (targets.isEmpty()) {
            logger.info { "Concealed text not sent: no connected device supports it" }
            return 0
        }
        // All at once: a device that does not answer must not hold up the others
        return coroutineScope {
            targets.map { target -> async { sendTo(target, plainBytes) } }.awaitAll().count { it }
        }
    }

    private fun eligibleTargets(): Set<String> {
        val config = configManager.getCurrentConfig()
        return syncManager
            .getSyncHandlers()
            .filter { (appInstanceId, handler) ->
                val info = handler.currentSyncRuntimeInfo
                info.allowSend &&
                    info.connectState == SyncState.CONNECTED &&
                    handler.currentVersionRelation == VersionRelation.EQUAL_TO &&
                    config.allowsConcealedSyncForDevice(appInstanceId) &&
                    wsSessionManager.supportsConcealedPush(appInstanceId)
            }.keys
    }

    private suspend fun sendTo(
        targetAppInstanceId: String,
        plainBytes: ByteArray,
    ): Boolean =
        try {
            val result =
                wsSessionManager.sendPastePush(
                    appInstanceId = targetAppInstanceId,
                    envelope =
                        WsEnvelope(
                            type = WsMessageType.CONCEALED_PUSH,
                            payload = secureStore.getMessageProcessor(targetAppInstanceId).encrypt(plainBytes),
                            encrypted = true,
                        ),
                    singleFramePayloadLimit = WS_MAX_FRAME_SIZE,
                    chunkedPayloadLimit = WS_MAX_FRAME_SIZE,
                    ackTimeoutMs = ACK_TIMEOUT_MS,
                )
            val sent = result == WsPayloadSendResult.Sent
            if (sent) {
                logger.info { "Concealed text delivered to $targetAppInstanceId" }
                appControl.completeSendOperation()
            } else {
                logger.warn { "Concealed text not delivered to $targetAppInstanceId: $result" }
            }
            sent
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn { "Concealed text not delivered to $targetAppInstanceId: ${e::class.simpleName}" }
            false
        }

    companion object {
        /** Far above any real secret (SSH keys included), far below the WebSocket frame limit. */
        const val MAX_CONCEALED_TEXT_BYTES: Int = 64 * 1024

        /** The peer only writes its clipboard before it answers, so it is quick or asleep. */
        const val ACK_TIMEOUT_MS: Long = 5_000L
    }
}
