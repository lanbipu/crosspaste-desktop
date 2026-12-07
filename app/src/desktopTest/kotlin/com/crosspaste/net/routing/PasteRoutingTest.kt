package com.crosspaste.net.routing

import com.crosspaste.app.AppControl
import com.crosspaste.app.AppInfo
import com.crosspaste.config.CommonConfigManager
import com.crosspaste.config.TestAppConfig
import com.crosspaste.dto.push.PushHeaders
import com.crosspaste.paste.PasteCollection
import com.crosspaste.paste.PasteData
import com.crosspaste.paste.PasteReleaseService
import com.crosspaste.paste.PasteType
import com.crosspaste.paste.PasteboardService
import com.crosspaste.paste.PushPrepareResult
import com.crosspaste.sync.PushSession
import com.crosspaste.sync.PushSessionManager
import com.crosspaste.sync.PushSessionReservation
import com.crosspaste.sync.RelaySeen
import com.crosspaste.sync.SyncHandler
import com.crosspaste.sync.SyncTestFixtures.createConnectedSyncRuntimeInfo
import com.crosspaste.utils.HEADER_APP_INSTANCE_ID
import com.crosspaste.utils.HEADER_TARGET_APP_INSTANCE_ID
import com.crosspaste.utils.getJsonUtils
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PasteRoutingTest {

    @Test
    fun `authenticated identity replaces body identity`() {
        val pasteData = createPasteData(appInstanceId = "spoofed-peer")

        val bound = pasteData.bindAuthenticatedRemoteIdentity("authenticated-peer")

        assertEquals("authenticated-peer", bound.appInstanceId)
        assertTrue(bound.remote)
        assertEquals(pasteData.hash, bound.hash)
    }

    // ========== /sync/paste target identity validation (#4894) ==========

    private val jsonUtils = getJsonUtils()

    private val localAppInfo =
        AppInfo(
            appInstanceId = "local-instance",
            appVersion = "1.0.0",
            appRevision = "abc",
            userName = "tester",
        )

    private fun withPasteRouting(
        pasteboardService: PasteboardService,
        appControl: AppControl =
            mockk(relaxed = true) {
                coEvery { isReceiveEnabled() } returns true
            },
        configManager: CommonConfigManager? = null,
        pasteReleaseService: PasteReleaseService = mockk<PasteReleaseService>(),
        pushSessionManager: PushSessionManager = mockk<PushSessionManager>(),
        block: suspend ApplicationTestBuilder.() -> Unit,
    ) = testApplication {
        val syncHandler =
            mockk<SyncHandler> {
                every { currentSyncRuntimeInfo } returns
                    createConnectedSyncRuntimeInfo(appInstanceId = "remote-peer")
            }
        val syncRoutingApi =
            mockk<SyncRoutingApi> {
                every { getSyncHandler("remote-peer") } returns syncHandler
            }
        application {
            install(ContentNegotiation) {
                json(jsonUtils.JSON)
            }
            routing {
                pasteRouting(
                    appControl,
                    localAppInfo,
                    pasteboardService,
                    pasteReleaseService,
                    pushSessionManager,
                    syncRoutingApi,
                    configManager,
                )
            }
        }
        block()
    }

    private suspend fun ApplicationTestBuilder.postSyncPaste(
        targetAppInstanceId: String?,
        relaySeen: String? = null,
        pasteType: PasteType = PasteType.TEXT_TYPE,
        syncMode: String? = null,
    ) = client.post("/sync/paste") {
        header(HEADER_APP_INSTANCE_ID, "remote-peer")
        targetAppInstanceId?.let { header(HEADER_TARGET_APP_INSTANCE_ID, it) }
        relaySeen?.let { header(RelaySeen.HEADER, it) }
        syncMode?.let { header(PushHeaders.SYNC_MODE, it) }
        contentType(ContentType.Application.Json)
        setBody(jsonUtils.JSON.encodeToString(createPasteData(appInstanceId = "remote-peer", pasteType = pasteType)))
    }

    @Test
    fun `paste targeting a stale identity is rejected without touching the pasteboard`() {
        val pasteboardService = mockk<PasteboardService>(relaxed = true)
        withPasteRouting(pasteboardService) {
            val response = postSyncPaste(targetAppInstanceId = "stale-old-identity")

            assertEquals(HttpStatusCode.BadRequest, response.status)
            coVerify(exactly = 0) { pasteboardService.tryWriteRemotePasteboard(any(), any()) }
        }
    }

    @Test
    fun `paste without target header is rejected`() {
        val pasteboardService = mockk<PasteboardService>(relaxed = true)
        withPasteRouting(pasteboardService) {
            val response = postSyncPaste(targetAppInstanceId = null)

            assertEquals(HttpStatusCode.BadRequest, response.status)
            coVerify(exactly = 0) { pasteboardService.tryWriteRemotePasteboard(any(), any()) }
        }
    }

    @Test
    fun `paste targeting our identity is accepted`() {
        val pasteboardService = mockk<PasteboardService>(relaxed = true)
        val appControl =
            mockk<AppControl>(relaxed = true) {
                coEvery { isReceiveEnabled() } returns true
            }
        coEvery { pasteboardService.tryWriteRemotePasteboard(any(), any()) } returns Result.success(Unit)
        withPasteRouting(pasteboardService, appControl) {
            val response = postSyncPaste(targetAppInstanceId = "local-instance")

            assertEquals(HttpStatusCode.OK, response.status)
            coVerify(exactly = 1) { pasteboardService.tryWriteRemotePasteboard(any(), any()) }
            coVerify(exactly = 1) { appControl.completeReceiveOperation() }
        }
    }

    @Test
    fun `relay seen header is passed to the pasteboard`() {
        val pasteboardService = mockk<PasteboardService>(relaxed = true)
        coEvery { pasteboardService.tryWriteRemotePasteboard(any(), any()) } returns Result.success(Unit)
        withPasteRouting(pasteboardService) {
            val response = postSyncPaste(targetAppInstanceId = "local-instance", relaySeen = "origin, sibling,,")

            assertEquals(HttpStatusCode.OK, response.status)
            coVerify(exactly = 1) {
                pasteboardService.tryWriteRemotePasteboard(any(), setOf("origin", "sibling"))
            }
        }
    }

    @Test
    fun `paste persistence failure is rejected without advancing cursor`() {
        val pasteboardService = mockk<PasteboardService>(relaxed = true)
        val appControl =
            mockk<AppControl>(relaxed = true) {
                coEvery { isReceiveEnabled() } returns true
            }
        coEvery { pasteboardService.tryWriteRemotePasteboard(any(), any()) } returns
            Result.failure(IllegalStateException("database unavailable"))

        withPasteRouting(pasteboardService, appControl) {
            val response = postSyncPaste(targetAppInstanceId = "local-instance")

            assertEquals(HttpStatusCode.BadRequest, response.status)
            coVerify(exactly = 1) { pasteboardService.tryWriteRemotePasteboard(any(), any()) }
            coVerify(exactly = 0) { appControl.completeReceiveOperation() }
        }
    }

    @Test
    fun `receiveImageOnly drops text and url pastes cleanly while accepting images`() {
        val pasteboardService = mockk<PasteboardService>(relaxed = true)
        val appControl =
            mockk<AppControl>(relaxed = true) {
                coEvery { isReceiveEnabled() } returns true
            }
        val configManager =
            mockk<CommonConfigManager> {
                every { getCurrentConfig() } returns TestAppConfig(receiveImageOnly = true)
            }
        coEvery { pasteboardService.tryWriteRemotePasteboard(any(), any()) } returns Result.success(Unit)

        withPasteRouting(pasteboardService, appControl, configManager) {
            val textResp = postSyncPaste(targetAppInstanceId = "local-instance", pasteType = PasteType.TEXT_TYPE)
            val urlResp = postSyncPaste(targetAppInstanceId = "local-instance", pasteType = PasteType.URL_TYPE)
            val imageResp = postSyncPaste(targetAppInstanceId = "local-instance", pasteType = PasteType.IMAGE_TYPE)

            assertEquals(HttpStatusCode.OK, textResp.status)
            assertEquals(HttpStatusCode.OK, urlResp.status)
            assertEquals(HttpStatusCode.OK, imageResp.status)
            coVerify(exactly = 1) {
                pasteboardService.tryWriteRemotePasteboard(
                    match { it.getType().isImage() },
                    any(),
                )
            }
            coVerify(exactly = 1) { appControl.completeReceiveOperation() }
        }
    }

    @Test
    fun `receiveImageAndFileOnly accepts image and file pastes while dropping text and url`() {
        val pasteboardService = mockk<PasteboardService>(relaxed = true)
        val appControl =
            mockk<AppControl>(relaxed = true) {
                coEvery { isReceiveEnabled() } returns true
            }
        val configManager =
            mockk<CommonConfigManager> {
                every { getCurrentConfig() } returns TestAppConfig(receiveImageAndFileOnly = true)
            }
        coEvery { pasteboardService.tryWriteRemotePasteboard(any(), any()) } returns Result.success(Unit)

        withPasteRouting(pasteboardService, appControl, configManager) {
            val textResp = postSyncPaste(targetAppInstanceId = "local-instance", pasteType = PasteType.TEXT_TYPE)
            val urlResp = postSyncPaste(targetAppInstanceId = "local-instance", pasteType = PasteType.URL_TYPE)
            val fileResp = postSyncPaste(targetAppInstanceId = "local-instance", pasteType = PasteType.FILE_TYPE)
            val imageResp = postSyncPaste(targetAppInstanceId = "local-instance", pasteType = PasteType.IMAGE_TYPE)

            assertEquals(HttpStatusCode.OK, textResp.status)
            assertEquals(HttpStatusCode.OK, urlResp.status)
            assertEquals(HttpStatusCode.OK, fileResp.status)
            assertEquals(HttpStatusCode.OK, imageResp.status)
            coVerify(exactly = 1) {
                pasteboardService.tryWriteRemotePasteboard(
                    match { it.getType().isFile() },
                    any(),
                )
            }
            coVerify(exactly = 1) {
                pasteboardService.tryWriteRemotePasteboard(
                    match { it.getType().isImage() },
                    any(),
                )
            }
            coVerify(exactly = 2) { appControl.completeReceiveOperation() }
        }
    }

    @Test
    fun `push mode rejects file under receiveImageOnly and accepts file under receiveImageAndFileOnly`() {
        val pasteboardService = mockk<PasteboardService>(relaxed = true)
        val pasteReleaseService = mockk<PasteReleaseService>(relaxed = true)
        val pushSessionManager = mockk<PushSessionManager>(relaxed = true)
        val reservation = mockk<PushSessionReservation>(relaxed = true)
        val session =
            mockk<PushSession>(relaxed = true) {
                every { token } returns "tok-1"
            }
        val prepared =
            PushPrepareResult(
                pasteId = 42L,
                filesIndex = mockk(relaxed = true),
                needIcon = false,
                chunkSize = 1024L,
            )
        every { pushSessionManager.tryReserve() } returns reservation
        coEvery { pasteReleaseService.releaseRemotePasteDataForPush(any()) } returns prepared
        every { pushSessionManager.create(any(), any(), any(), any(), any()) } returns session

        val imageOnlyConfig =
            mockk<CommonConfigManager> {
                every { getCurrentConfig() } returns TestAppConfig(receiveImageOnly = true)
            }
        withPasteRouting(
            pasteboardService,
            configManager = imageOnlyConfig,
            pasteReleaseService = pasteReleaseService,
            pushSessionManager = pushSessionManager,
        ) {
            val resp =
                postSyncPaste(
                    targetAppInstanceId = "local-instance",
                    pasteType = PasteType.FILE_TYPE,
                    syncMode = PushHeaders.SYNC_MODE_PUSH,
                )
            assertEquals(HttpStatusCode.BadRequest, resp.status)
            coVerify(exactly = 0) { pasteReleaseService.releaseRemotePasteDataForPush(any()) }
        }

        val imageAndFileConfig =
            mockk<CommonConfigManager> {
                every { getCurrentConfig() } returns TestAppConfig(receiveImageAndFileOnly = true)
            }
        withPasteRouting(
            pasteboardService,
            configManager = imageAndFileConfig,
            pasteReleaseService = pasteReleaseService,
            pushSessionManager = pushSessionManager,
        ) {
            val resp =
                postSyncPaste(
                    targetAppInstanceId = "local-instance",
                    pasteType = PasteType.FILE_TYPE,
                    syncMode = PushHeaders.SYNC_MODE_PUSH,
                )
            assertEquals(HttpStatusCode.OK, resp.status)
            coVerify(exactly = 1) {
                pasteReleaseService.releaseRemotePasteDataForPush(match { it.getType().isFile() })
            }
        }
    }

    private fun createPasteData(
        appInstanceId: String,
        pasteType: PasteType = PasteType.TEXT_TYPE,
    ): PasteData =
        PasteData(
            appInstanceId = appInstanceId,
            pasteCollection = PasteCollection(emptyList()),
            pasteType = pasteType.type,
            size = 4,
            hash = "hash",
        )
}
