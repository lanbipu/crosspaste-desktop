package com.crosspaste.ui.search.side

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.crosspaste.ui.theme.AppUISize

/**
 * Shared look of the search window's top bar (search field, tag chips, add button), modeled on
 * Paste: flat gray controls, a light gray fill only on the active item, 28dp tall.
 */
object SearchBarStyle {

    // Paste's chips measure 28pt; AppUISize has no 28dp step between xLarge and xxLarge
    val controlHeight = 28.dp

    val controlShape = AppUISize.tiny2XRoundedCornerShape

    val iconSize = AppUISize.medium

    /** Icons and the add button: neutral gray instead of the accent color. */
    val iconTint: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)

    /** Fill of the selected chip and the expanded search field. */
    val activeFill: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)

    val hoverFill: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)

    val labelColor: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
}
