package com.crosspaste.ui.paste.side.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.compose.AsyncImagePainter
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import com.crosspaste.image.coil.GenerateImageItem
import com.crosspaste.image.coil.ImageLoaderQualifiers
import com.crosspaste.paste.item.UrlPasteItem
import com.crosspaste.paste.item.getRenderingFilePath
import com.crosspaste.path.UserDataPathProvider
import com.crosspaste.ui.LocalDesktopAppSizeValueState
import com.crosspaste.ui.base.PasteUrlIcon
import com.crosspaste.ui.base.SmartImageDisplayStrategy
import com.crosspaste.ui.paste.PasteDataScope
import com.crosspaste.ui.theme.AppUIColors
import com.crosspaste.ui.theme.AppUISize.small2X
import com.crosspaste.ui.theme.AppUISize.tiny2X
import com.crosspaste.ui.theme.AppUISize.tiny4X
import com.crosspaste.ui.theme.AppUISize.xxxxLarge
import com.crosspaste.ui.theme.DesktopAppUIFont
import org.koin.compose.koinInject

@Composable
fun PasteDataScope.UrlSidePreviewView() {
    val generateImageLoader = koinInject<ImageLoader>(qualifier = ImageLoaderQualifiers.GENERATE_IMAGE)
    val platformContext = koinInject<PlatformContext>()
    val userDataPathProvider = koinInject<UserDataPathProvider>()

    val smartImageDisplayStrategy = remember { SmartImageDisplayStrategy() }

    val urlPasteItem = getPasteItem(UrlPasteItem::class)

    val openGraphPath =
        remember(pasteData.id, urlPasteItem.hash) {
            urlPasteItem.getRenderingFilePath(
                pasteData.getPasteCoordinate(),
                userDataPathProvider,
            )
        }

    val appSizeValue = LocalDesktopAppSizeValueState.current
    val density = LocalDensity.current
    val targetUiSize = appSizeValue.sidePasteContentSize
    val targetSizePx =
        with(density) {
            Size(
                targetUiSize.width.toPx(),
                (targetUiSize.height - sideLinkFooterHeight).toPx().coerceAtLeast(1f),
            )
        }

    SidePasteLayoutView(
        pasteBottomContent = {
            SideLinkFooter(
                title = urlPasteItem.getTitle(),
                url = urlPasteItem.url,
            )
        },
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(bottom = sideLinkFooterHeight),
            contentAlignment = Alignment.Center,
        ) {
            val request =
                remember(platformContext, openGraphPath, targetSizePx) {
                    ImageRequest
                        .Builder(platformContext)
                        .data(GenerateImageItem(openGraphPath))
                        .size(width = targetSizePx.width.toInt(), height = targetSizePx.height.toInt())
                        .precision(Precision.INEXACT)
                        .crossfade(true)
                        .build()
                }

            SubcomposeAsyncImage(
                modifier = Modifier.fillMaxSize(),
                model = request,
                imageLoader = generateImageLoader,
                contentDescription = "url preview",
                contentScale = ContentScale.Fit,
                content = {
                    val state by painter.state.collectAsState()
                    when (state) {
                        is AsyncImagePainter.State.Loading,
                        is AsyncImagePainter.State.Error,
                        -> {
                            Box(
                                Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                PasteUrlIcon(size = xxxxLarge)
                            }
                        }

                        else -> {
                            val intrinsicSize = painter.intrinsicSize

                            val displayResult =
                                smartImageDisplayStrategy.compute(
                                    srcSize = Size(intrinsicSize.width, intrinsicSize.height),
                                    dstSize = targetSizePx,
                                )

                            SubcomposeAsyncImageContent(
                                contentScale = displayResult.contentScale,
                                alignment = displayResult.alignment,
                            )
                        }
                    }
                },
            )
        }
    }
}

// Paste-style link footer: title over a bare host/path, both left-aligned on the card background
private val sideLinkFooterHeight = xxxxLarge + tiny2X

@Composable
private fun SideLinkFooter(
    title: String?,
    url: String,
) {
    val contentColor = MaterialTheme.colorScheme.contentColorFor(AppUIColors.pasteBackground)
    val displayUrl = remember(url) { sideDisplayUrl(url) }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(sideLinkFooterHeight)
                .background(AppUIColors.pasteBackground)
                .padding(horizontal = small2X),
        verticalArrangement = Arrangement.spacedBy(tiny4X, Alignment.CenterVertically),
    ) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = DesktopAppUIFont.sideLinkTitleTextStyle.copy(color = contentColor),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = displayUrl,
            style = DesktopAppUIFont.sideLinkUrlTextStyle.copy(color = contentColor.copy(alpha = 0.5f)),
            maxLines = if (title.isNullOrBlank()) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
