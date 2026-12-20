package com.crosspaste.sync

import com.crosspaste.app.AppControl
import com.crosspaste.config.CommonConfigManager
import com.crosspaste.config.TestAppConfig
import com.crosspaste.db.sync.SyncState
import com.crosspaste.net.VersionRelation
import com.crosspaste.net.ws.WsEnvelope
import com.crosspaste.net.ws.WsMessageType
import com.crosspaste.net.ws.WsPayloadSendResult
import com.crosspaste.net.ws.WsSessionManager
import com.crosspaste.secure.SecureMessageProcessor
import com.crosspaste.secure.SecureStore
import com.crosspaste.sync.SyncTestFixtures.createConnectedSyncRuntimeInfo
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class ConcealedTextSenderTest {

    private val secret = "hunter2"
    private val cipherText = byteArrayOf(9, 9, 9)

    private val sent = mutableMapOf<String, WsEnvelope>()
    private val appControl = mockk<AppControl>(relaxed = true) { coEvery { isSendEnabled() } returns true }
    private val syncManager = mockk<SyncManager>()
    private val processor =
        mockk<SecureMessageProcessor> { every { encrypt(secret.encodeToByteArray()) } returns cipherText }
    private val secureStore = mockk<SecureStore> { coEvery { getMessageProcessor(any()) } returns processor }
    private val wsSessionManager =
        mockk<WsSessionManager> {
            every { supportsConcealedPush(any()) } returns true
            coEvery { sendPastePush(any(), any(), any(), any(), any()) } answers {
                sent[firstArg()] = secondArg()
                WsPayloadSendResult.Sent
            }
        }

    private fun sender(
        concealed: Boolean = true,
        encrypt: Boolean = true,
        text: Boolean = true,
        allowedDevices: String = "[]",
        deniedDevices: String = "[]",
    ): ConcealedTextSender {
        val configManager =
            mockk<CommonConfigManager> {
                every { getCurrentConfig() } returns
                    TestAppConfig(
                        enableConcealedSync = concealed,
                        enableEncryptSync = encrypt,
                        enableSyncText = text,
                        concealedSyncAllowedDevices = allowedDevices,
                        concealedSyncDeniedDevices = deniedDevices,
                    )
            }
        return ConcealedTextSender(appControl, configManager, secureStore, syncManager, wsSessionManager)
    }

    private fun peer(
        id: String,
        allowSend: Boolean = true,
        connectState: Int = SyncState.CONNECTED,
        versionRelation: VersionRelation = VersionRelation.EQUAL_TO,
    ): Pair<String, SyncHandler> =
        id to
            mockk {
                every { currentSyncRuntimeInfo } returns
                    createConnectedSyncRuntimeInfo(id).copy(allowSend = allowSend, connectState = connectState)
                every { currentVersionRelation } returns versionRelation
            }

    @Test
    fun `is enabled only when concealed, encrypted and text sync are all on`() {
        assertTrue(sender().isEnabled())
        assertFalse(sender(concealed = false).isEnabled())
        assertFalse(sender(encrypt = false).isEnabled())
        assertFalse(sender(text = false).isEnabled())
    }

    @Test
    fun `sends nothing when encrypted sync is off`() =
        runTest {
            every { syncManager.getSyncHandlers() } returns mapOf(peer("a"))

            assertEquals(0, sender(encrypt = false).send(secret))
            assertTrue(sent.isEmpty())
        }

    @Test
    fun `sends the encrypted secret only to eligible peers`() =
        runTest {
            every { wsSessionManager.supportsConcealedPush("old-version") } returns false
            every { syncManager.getSyncHandlers() } returns
                mapOf(
                    peer("ok"),
                    peer("old-version"),
                    peer("no-send", allowSend = false),
                    peer("offline", connectState = SyncState.DISCONNECTED),
                    peer("incompatible", versionRelation = VersionRelation.LOWER_THAN),
                )

            assertEquals(1, sender().send(secret))

            assertEquals(setOf("ok"), sent.keys)
            val envelope = sent.getValue("ok")
            assertEquals(WsMessageType.CONCEALED_PUSH, envelope.type)
            assertTrue(envelope.encrypted)
            assertContentEquals(cipherText, envelope.payload)
            coVerify(exactly = 1) { appControl.completeSendOperation() }
        }

    @Test
    fun `one failing peer does not stop the others`() =
        runTest {
            coEvery { secureStore.getMessageProcessor("broken") } throws IllegalStateException("no key")
            every { syncManager.getSyncHandlers() } returns mapOf(peer("broken"), peer("ok"))

            assertEquals(1, sender().send(secret))
            assertEquals(setOf("ok"), sent.keys)
        }

    @Test
    fun `a peer that does not answer does not delay the others`() =
        runTest {
            val deliveredAt = mutableMapOf<String, Long>()
            coEvery { wsSessionManager.sendPastePush(any(), any(), any(), any(), any()) } coAnswers {
                if (firstArg<String>() == "asleep") {
                    delay(arg<Long>(4).milliseconds)
                    WsPayloadSendResult.Failed
                } else {
                    deliveredAt[firstArg()] = testScheduler.currentTime
                    WsPayloadSendResult.Sent
                }
            }
            every { syncManager.getSyncHandlers() } returns linkedMapOf(peer("asleep"), peer("ok"))

            assertEquals(1, sender().send(secret))

            assertEquals(mapOf("ok" to 0L), deliveredAt)
            assertEquals(ConcealedTextSender.ACK_TIMEOUT_MS, testScheduler.currentTime)
        }

    @Test
    fun `refuses text above the size limit`() =
        runTest {
            every { syncManager.getSyncHandlers() } returns mapOf(peer("ok"))

            assertEquals(0, sender().send("x".repeat(ConcealedTextSender.MAX_CONCEALED_TEXT_BYTES + 1)))
            assertTrue(sent.isEmpty())
        }

    @Test
    fun `enforces per-device allowlist and denylist for concealed sync`() =
        runTest {
            every { syncManager.getSyncHandlers() } returns
                mapOf(
                    peer("personal-pc"),
                    peer("office-pc"),
                    peer("new-unlisted-device"),
                )

            val count =
                sender(
                    allowedDevices = "[\"personal-pc\",\"office-pc\"]",
                    deniedDevices = "[\"OFFICE-PC\"]",
                ).send(secret)

            assertEquals(1, count)
            assertEquals(setOf("personal-pc"), sent.keys)
        }
}
