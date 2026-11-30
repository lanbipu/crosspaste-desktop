package com.crosspaste.ui.paste.side.preview

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import coil3.ImageLoader
import coil3.PlatformContext
import com.crosspaste.app.UserAttentionService
import com.crosspaste.i18n.GlobalCopywriter
import com.crosspaste.image.ImageHandler
import com.crosspaste.image.coil.ImageLoaderQualifiers
import com.crosspaste.paste.item.ImagesPasteItem
import com.crosspaste.paste.item.PasteFileCoordinate
import com.crosspaste.paste.item.externalFolderName
import com.crosspaste.paste.item.getFilePaths
import com.crosspaste.path.UserDataPathProvider
import com.crosspaste.ui.LocalDesktopAppSizeValueState
import com.crosspaste.ui.base.SmartImageDisplayStrategy
import com.crosspaste.ui.paste.PasteDataScope
import com.crosspaste.ui.theme.AppUISize.small2X
import com.crosspaste.ui.theme.AppUISize.tiny
import com.crosspaste.ui.theme.AppUISize.xxxLarge
import com.crosspaste.utils.getFileUtils
import com.crosspaste.utils.ioDispatcher
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.awt.image.BufferedImage

@Composable
fun PasteDataScope.ImageSidePreviewView() {
    val copywriter = koinInject<GlobalCopywriter>()
    val imageHandler = koinInject<ImageHandler<BufferedImage>>()
    val platformContext = koinInject<PlatformContext>()
    val userAttentionService = koinInject<UserAttentionService>()
    val userDataPathProvider = koinInject<UserDataPathProvider>()
    val userImageLoader = koinInject<ImageLoader>(qualifier = ImageLoaderQualifiers.USER_IMAGE)
    val fileUtils = remember { getFileUtils() }
    // Paste shows the whole picture on the checkerboard: never crop to fill the card,
    // only very long screenshots keep their fill-width, top-aligned view
    val smartImageDisplayStrategy = remember { SmartImageDisplayStrategy(aspectRatioDifferenceThreshold = 0f) }

    val imagePasteItem = getPasteItem(ImagesPasteItem::class)

    // These three read the file layout (basePath + relativePathList), not the content.
    // A download conflict rename rewrites relativePathList while deliberately keeping
    // the same hash, so hash is not a valid freshness key here.
    val fileLayout = imagePasteItem.basePath to imagePasteItem.relativePathList

    val imageCount = remember(pasteData.id, fileLayout) { imagePasteItem.getDirectChildrenCount() }
    val externalFolderName =
        remember(pasteData.id, fileLayout) {
            imagePasteItem.externalFolderName(userDataPathProvider)
        }

    var index by remember(pasteData.id) { mutableStateOf(0) }

    val filePaths =
        remember(pasteData.id, fileLayout) {
            imagePasteItem.getFilePaths(userDataPathProvider)
        }
    if (filePaths.isEmpty()) return

    val safeIndex = index.coerceIn(filePaths.indices)
    val imagePath = filePaths[safeIndex]

    val pasteFileCoordinate =
        remember(pasteData.id, imagePath) {
            PasteFileCoordinate(pasteData.getPasteCoordinate(), imagePath)
        }

    val intSize by produceState<IntSize?>(initialValue = null, key1 = imagePath) {
        value = withContext(ioDispatcher) { imageHandler.readSize(imagePath) }
    }

    // Wide strips stay near-full-width with a slim margin so the white photo border & shadow
    // stay unclipped; other pictures sit centered with generous side margins
    val horizontalInset = if (isSideWideStrip(intSize?.width, intSize?.height)) tiny else xxxLarge

    val density = LocalDensity.current
    val targetUiSize = LocalDesktopAppSizeValueState.current.sidePasteContentSize
    val targetSizePx =
        with(density) {
            // Matches the inner opening of SideImagePhotoFrame inside the padded image box below
            Size(
                (targetUiSize.width - horizontalInset * 2 - SIDE_IMAGE_FRAME_BORDER * 2).toPx().coerceAtLeast(1f),
                (targetUiSize.height - small2X - xxxLarge - SIDE_IMAGE_FRAME_BORDER * 2).toPx().coerceAtLeast(1f),
            )
        }

    val fileSize by produceState(initialValue = 0L, key1 = imagePath) {
        value = withContext(ioDispatcher) { fileUtils.getFileSize(imagePath) }
    }

    val footerText =
        remember(intSize, fileSize, externalFolderName) {
            sideImageFooterText(
                width = intSize?.width,
                height = intSize?.height,
                fileSize = fileSize,
                formatBytes = fileUtils::formatBytes,
                folderLabel = externalFolderName?.let { copywriter.getText("in_folder", it) },
            )
        }

    SidePasteLayoutView(
        pasteBottomContent = {
            // The footer text sits straight on the checkerboard, without a fade
            BottomGradient(footerText, backgroundColor = Color.Transparent)
        },
    ) {
        // Paste-style image card: the whole content area is a transparency checkerboard and
        // the whole picture sits on it, clear of the one-line gray footer
        SideCheckerboard(modifier = Modifier.fillMaxSize())
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(start = horizontalInset, top = small2X, end = horizontalInset, bottom = xxxLarge),
            contentAlignment = Alignment.Center,
        ) {
            val maxOuterSizePx =
                Size(
                    width = constraints.maxWidth.toFloat().coerceAtLeast(1f),
                    height = constraints.maxHeight.toFloat().coerceAtLeast(1f),
                )
            if (imagePath.isAnimatedImage()) {
                AnimatedImageSidePreview(
                    imagePath = imagePath,
                    targetSizePx = targetSizePx,
                    maxOuterSizePx = maxOuterSizePx,
                    smartImageDisplayStrategy = smartImageDisplayStrategy,
                    userAttentionService = userAttentionService,
                )
            } else {
                StaticImageSidePreview(
                    imagePath = imagePath,
                    pasteFileCoordinate = pasteFileCoordinate,
                    intSize = intSize,
                    targetSizePx = targetSizePx,
                    maxOuterSizePx = maxOuterSizePx,
                    smartImageDisplayStrategy = smartImageDisplayStrategy,
                    imageLoader = userImageLoader,
                    platformContext = platformContext,
                )
            }

            ImageCountBadge(imageCount)
        }
    }
}

@Composable
private fun BoxScope.ImageCountBadge(imageCount: Long) {
    if (imageCount <= 1L) return
    val label = remember(imageCount) { if (imageCount > 99) "99+" else imageCount.toString() }
    Badge(
        modifier =
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = tiny, end = tiny),
    ) {
        Text(label)
    }
}
