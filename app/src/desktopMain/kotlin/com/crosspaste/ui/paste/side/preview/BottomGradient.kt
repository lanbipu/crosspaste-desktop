package com.crosspaste.ui.paste.side.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.crosspaste.ui.theme.AppUISize.medium
import com.crosspaste.ui.theme.AppUISize.xxxLarge
import com.crosspaste.ui.theme.DesktopAppUIFont

@Composable
fun BottomGradient(
    text: String,
    backgroundColor: Color = SideCardBackground.color,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(xxxLarge)
                .then(
                    // A transparent color means "no fade": copy(alpha = ...) on it would
                    // yield translucent black and draw a dark band over the card
                    if (backgroundColor.alpha > 0f) {
                        Modifier.background(
                            Brush.verticalGradient(
                                colors =
                                    listOf(
                                        backgroundColor.copy(alpha = 0.2f),
                                        backgroundColor.copy(alpha = 0.8f),
                                        backgroundColor.copy(alpha = 0.9f),
                                        backgroundColor,
                                        backgroundColor,
                                        backgroundColor,
                                    ),
                            ),
                        )
                    } else {
                        Modifier
                    },
                ).padding(horizontal = medium),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style =
                DesktopAppUIFont.sidePasteFooterTextStyle.copy(
                    color = Color(0x8A8A8A8A),
                ),
            maxLines = 1,
            softWrap = false,
        )
    }
}
