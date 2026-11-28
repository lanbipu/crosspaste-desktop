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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import com.crosspaste.paste.item.UrlPasteItem
import com.crosspaste.ui.base.PasteUrlIcon
import com.crosspaste.ui.paste.PasteDataScope
import com.crosspaste.ui.theme.AppUIColors
import com.crosspaste.ui.theme.AppUISize.small2X
import com.crosspaste.ui.theme.AppUISize.tiny2X
import com.crosspaste.ui.theme.AppUISize.tiny4X
import com.crosspaste.ui.theme.AppUISize.xxLarge
import com.crosspaste.ui.theme.AppUISize.xxxxLarge
import com.crosspaste.ui.theme.DesktopAppUIFont

@Composable
fun PasteDataScope.UrlSidePreviewView() {
    val urlPasteItem = getPasteItem(UrlPasteItem::class)

    SidePasteLayoutView(
        pasteBottomContent = {
            SideLinkFooter(
                title = urlPasteItem.getTitle(),
                url = urlPasteItem.url,
            )
        },
    ) {
        // Paste-style link card: the site icon centered on a soft vertical gradient,
        // above the title and address, instead of the page's Open Graph image
        val (gradientTop, gradientBottom) = SideCardBackground.linkPreviewGradient
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(bottom = sideLinkFooterHeight)
                    .background(Brush.verticalGradient(listOf(gradientTop, gradientBottom))),
            contentAlignment = Alignment.Center,
        ) {
            PasteUrlIcon(size = xxLarge)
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
                .background(SideCardBackground.color)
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
