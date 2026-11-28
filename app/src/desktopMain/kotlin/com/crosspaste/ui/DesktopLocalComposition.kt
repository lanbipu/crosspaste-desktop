package com.crosspaste.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import com.crosspaste.app.DesktopAppSizeValue
import com.crosspaste.app.ExitMode
import com.crosspaste.app.WindowInfo

internal val LocalExitApplication =
    staticCompositionLocalOf<(ExitMode) -> Unit> {
        error("CompositionLocal ExitApplication not present")
    }

internal val LocalDesktopAppSizeValueState =
    staticCompositionLocalOf<DesktopAppSizeValue> {
        error("CompositionLocal DesktopAppSizeValue not present")
    }

internal val LocalMainWindowInfoState =
    staticCompositionLocalOf<WindowInfo> {
        error("CompositionLocal MainWindowInfo not present")
    }

// Not static: a new WindowInfo arrives on every show and hide, and a static local would
// recompose the whole search window content for it instead of the few readers.
internal val LocalSearchWindowInfoState =
    compositionLocalOf<WindowInfo> {
        error("CompositionLocal SearchWindowInfo not present")
    }
