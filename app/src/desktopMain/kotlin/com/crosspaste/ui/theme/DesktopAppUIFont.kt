package com.crosspaste.ui.theme

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

object DesktopAppUIFont {

    val detailPasteTextStyle
        @Composable @ReadOnlyComposable
        get() =
            TextStyle(
                color =
                    MaterialTheme.colorScheme.contentColorFor(
                        DesktopAppUIColors.searchBackground,
                    ),
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 16.sp,
                lineHeight = 1.25.em,
            )

    val keyboardCharTextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.labelMedium

    // Search window (side) card typography, sized after Paste's compact cards:
    // 14sp title, 11sp time / footer, 13sp body on a 16sp line.
    val sidePasteTitleTextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)

    val sidePasteTimeTextStyle
        @Composable @ReadOnlyComposable
        get() =
            MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Light,
                fontSize = 11.sp,
            )

    val sidePasteTextStyle: TextStyle
        @Composable @ReadOnlyComposable
        get() = AppUIFont.pasteTextStyle.copy(fontSize = 13.sp, lineHeight = 16.sp)

    val sidePasteTextAutoSize: TextAutoSize =
        TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 13.sp, stepSize = 0.2.sp)

    val sidePasteFooterTextStyle: TextStyle
        @Composable @ReadOnlyComposable
        get() =
            MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Light,
                fontSize = 11.sp,
                lineHeight = TextUnit.Unspecified,
            )

    val sideLinkTitleTextStyle: TextStyle
        @Composable @ReadOnlyComposable
        get() =
            MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                lineHeight = TextUnit.Unspecified,
            )

    val sideLinkUrlTextStyle: TextStyle
        @Composable @ReadOnlyComposable
        get() =
            MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp,
                lineHeight = 15.sp,
            )

    val sideSearchInputTextStyle: TextStyle
        @Composable @ReadOnlyComposable
        get() =
            MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.sp,
                lineHeight = TextUnit.Unspecified,
            )

    @Composable
    fun StorePathTextStyle(useDefaultStoragePath: Boolean): TextStyle =
        TextStyle(
            textAlign = TextAlign.Start,
            color =
                if (!useDefaultStoragePath) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                },
            fontSize = if (!useDefaultStoragePath) 12.sp else 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            lineHeight = 14.sp,
        )

    val tooltipTextStyle: TextStyle
        @Composable
        get() =
            MaterialTheme.typography.bodySmall
}
