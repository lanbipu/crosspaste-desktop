package com.crosspaste.ui.search.side

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults.iconButtonColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.More_horiz
import com.composables.icons.materialsymbols.rounded.Search
import com.composables.icons.materialsymbols.rounded.System_update
import com.composables.icons.materialsymbols.rounded.Undo
import com.crosspaste.app.AppUpdateService
import com.crosspaste.app.DesktopAppLaunch
import com.crosspaste.app.DesktopAppWindowManager
import com.crosspaste.app.WindowTrigger
import com.crosspaste.app.WindowsUpdateChannel
import com.crosspaste.app.WindowsZipUpdater
import com.crosspaste.config.DesktopConfigManager
import com.crosspaste.i18n.GlobalCopywriter
import com.crosspaste.paste.DesktopPasteMenuService
import com.crosspaste.ui.LocalDesktopAppSizeValueState
import com.crosspaste.ui.LocalSearchWindowInfoState
import com.crosspaste.ui.NavigationManager
import com.crosspaste.ui.Settings
import com.crosspaste.ui.base.GeneralIconButton
import com.crosspaste.ui.base.MenuHelper
import com.crosspaste.ui.base.TutorialButton
import com.crosspaste.ui.base.nonFocusable
import com.crosspaste.ui.model.FocusedElement
import com.crosspaste.ui.model.PasteSearchViewModel
import com.crosspaste.ui.model.PasteSelectionViewModel
import com.crosspaste.ui.model.RequestFocus
import com.crosspaste.ui.model.RequestOpenSettings
import com.crosspaste.ui.search.SearchTrailingIcon
import com.crosspaste.ui.search.keyboardHighlightRing
import com.crosspaste.ui.theme.AppUISize.large
import com.crosspaste.ui.theme.AppUISize.large2X
import com.crosspaste.ui.theme.AppUISize.small
import com.crosspaste.ui.theme.AppUISize.tiny
import com.crosspaste.ui.theme.AppUISize.tiny2X
import com.crosspaste.ui.theme.AppUISize.tiny2XRoundedCornerShape
import com.crosspaste.ui.theme.AppUISize.tiny3XRoundedCornerShape
import com.crosspaste.ui.theme.AppUISize.xLarge
import com.crosspaste.ui.theme.AppUISize.xxLarge
import com.crosspaste.ui.theme.AppUISize.zero
import com.crosspaste.ui.theme.DesktopAppUIFont
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
fun SideSearchInputView() {
    val appLaunch = koinInject<DesktopAppLaunch>()
    val appUpdateService = koinInject<AppUpdateService>()
    val appWindowManager = koinInject<DesktopAppWindowManager>()
    val configManager = koinInject<DesktopConfigManager>()
    val copywriter = koinInject<GlobalCopywriter>()
    val menuHelper = koinInject<MenuHelper>()
    val navigationManager = koinInject<NavigationManager>()
    val pasteMenuService = koinInject<DesktopPasteMenuService>()
    val pasteSearchViewModel = koinInject<PasteSearchViewModel>()
    val pasteSelectionViewModel = koinInject<PasteSelectionViewModel>()
    val windowsZipUpdater = koinInject<WindowsZipUpdater>()

    // Windows portable-zip only: a hint to update, shown when a newer version exists.
    val isPortableZipUpdate =
        remember { windowsZipUpdater.channel == WindowsUpdateChannel.PORTABLE_ZIP }
    val hasNewVersion by remember { appUpdateService.existNewVersion() }
        .collectAsState(initial = false)

    val appSizeValue = LocalDesktopAppSizeValueState.current
    val searchWindowInfo = LocalSearchWindowInfoState.current

    val inputSearch by pasteSearchViewModel.inputSearch.collectAsState()
    val searchBaseParams by pasteSearchViewModel.searchBaseParams.collectAsState()

    // Local field state so the caret position is known; the view model still owns the text
    var searchFieldValue by remember { mutableStateOf(TextFieldValue(inputSearch)) }

    // Set synchronously (not in an effect) so a key pressed right after typing sees the new caret
    fun setSearchFieldValue(value: TextFieldValue) {
        searchFieldValue = value
        pasteSelectionViewModel.updateSearchCaret(
            value.selection.collapsed &&
                value.selection.end == value.text.length &&
                value.composition == null,
        )
    }

    val config by configManager.config.collectAsState()

    val firstLaunchCompleted by appLaunch.firstLaunchCompleted.collectAsState()

    val pendingCutPasteId by pasteMenuService.pendingCutPasteId.collectAsState()

    val searchFocusRequester = remember { FocusRequester() }
    val settingsFocusRequester = remember { FocusRequester() }
    val focusedElement by pasteSelectionViewModel.focusedElement.collectAsState()

    // Asked for explicitly (magnifier click, keyboard move into the field). The field also
    // holds focus at rest, as the window hands focus back to it on every show, so focus
    // alone must not open it; typing does, through the text.
    var searchOpened by remember { mutableStateOf(false) }

    LaunchedEffect(focusedElement) {
        if (focusedElement != FocusedElement.SEARCH_INPUT && focusedElement != FocusedElement.TYPE_FILTER) {
            searchOpened = false
        }
    }

    fun openSearch() {
        searchOpened = true
        searchFocusRequester.requestFocus()
    }

    val scope = rememberCoroutineScope()

    fun openSettings() {
        scope.launch {
            navigationManager.navigateAndClearStack(Settings)
            appWindowManager.showMainWindow(WindowTrigger.MENU)
            appWindowManager.hideSearchWindow()
        }
    }

    LaunchedEffect(searchWindowInfo.show) {
        if (searchWindowInfo.show) {
            if (pasteSearchViewModel.inputSearch.value.isNotEmpty() ||
                pasteSearchViewModel.searchBaseParams.value.pasteTypeList
                    .isNotEmpty() ||
                pasteSearchViewModel.searchBaseParams.value.tag != null
            ) {
                pasteSearchViewModel.resetSearch()
            }
            searchOpened = false
        }
    }

    // Follow text set from outside the field (e.g. the reset above), parking the caret at the end
    LaunchedEffect(inputSearch) {
        val text = pasteSearchViewModel.inputSearch.value
        if (searchFieldValue.text != text) {
            setSearchFieldValue(TextFieldValue(text, TextRange(text.length)))
        }
    }

    LaunchedEffect(Unit) {
        pasteSelectionViewModel.uiEvent.collect { event ->
            when (event) {
                RequestFocus(FocusedElement.SEARCH_INPUT) -> openSearch()
                RequestFocus(FocusedElement.SETTINGS) -> settingsFocusRequester.requestFocus()
                RequestOpenSettings -> openSettings()
            }
        }
    }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(appSizeValue.sideSearchTopBarHeight)
                // Paste-style layout: controls sit near the top edge and leave a wider
                // gap above the card row (8 + 32 + 24 = 64)
                .padding(top = tiny, bottom = xLarge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = xxLarge),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Push the tutorial / update affordances to the right end so they sit next
            // to the centered search box instead of crowding it.
            Spacer(modifier = Modifier.weight(1f))

            if (firstLaunchCompleted && config.showTutorial) {
                TutorialButton()
                Spacer(modifier = Modifier.width(large))
            }

            // Windows portable-zip only: a labeled update affordance, right of
            // this section (left of the search box) where there is room. A text
            // button reads clearer than a bare icon, and TextButton gives it a
            // native hover highlight while matching TutorialButton's sizing.
            if (isPortableZipUpdate && hasNewVersion) {
                TextButton(
                    onClick = {
                        menuHelper.triggerPortableUpdate()
                        scope.launch { appWindowManager.hideSearchWindow() }
                    },
                ) {
                    Icon(
                        modifier = Modifier.size(small),
                        imageVector = MaterialSymbols.Rounded.System_update,
                        contentDescription = "update_available",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.width(tiny2X))
                    Text(
                        text = copywriter.getText("update_now"),
                        color = MaterialTheme.colorScheme.primary,
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                lineHeight = TextUnit.Unspecified,
                            ),
                    )
                }
                Spacer(modifier = Modifier.width(large))
            }
        }

        // Paste-style search: at rest only a gray magnifier; the field opens up with a light
        // fill once asked for, typed into or filtered by type.
        val searchExpanded =
            searchOpened ||
                focusedElement == FocusedElement.TYPE_FILTER ||
                searchFieldValue.text.isNotEmpty() ||
                searchBaseParams.pasteTypeList.isNotEmpty()
        // The type filter only shows inside the opened field; the key map steps over it otherwise
        SideEffect { pasteSelectionViewModel.updateTypeFilterVisible(searchExpanded) }
        val searchFieldWidth by animateDpAsState(if (searchExpanded) searchFieldExpandedWidth else zero)
        val searchFill by animateColorAsState(
            if (searchExpanded) SearchBarStyle.activeFill else Color.Transparent,
        )
        val searchTextStyle =
            DesktopAppUIFont.sideSearchInputTextStyle.copy(color = MaterialTheme.colorScheme.onSurface)

        Row(
            modifier =
                Modifier
                    .height(SearchBarStyle.controlHeight)
                    .clip(SearchBarStyle.controlShape)
                    .background(searchFill),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(SearchBarStyle.controlHeight)
                        .nonFocusable()
                        .clickable { openSearch() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    modifier = Modifier.size(SearchBarStyle.iconSize),
                    imageVector = MaterialSymbols.Rounded.Search,
                    contentDescription = "search",
                    tint = SearchBarStyle.iconTint,
                )
            }

            BasicTextField(
                modifier =
                    Modifier
                        .width(searchFieldWidth)
                        .focusRequester(searchFocusRequester)
                        .onFocusEvent {
                            pasteSelectionViewModel.updateFocus(FocusedElement.SEARCH_INPUT, it.isFocused)
                        },
                value = searchFieldValue,
                onValueChange = {
                    setSearchFieldValue(it)
                    pasteSearchViewModel.updateInputSearch(it.text)
                },
                textStyle = searchTextStyle,
                singleLine = true,
                keyboardOptions = KeyboardOptions.Default.copy(autoCorrectEnabled = true),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (searchFieldValue.text.isEmpty()) {
                            Text(
                                text = copywriter.getText("search_clipboard"),
                                style = searchTextStyle.copy(color = SearchBarStyle.iconTint),
                                maxLines = 1,
                                overflow = TextOverflow.Clip,
                                softWrap = false,
                            )
                        }
                        innerTextField()
                    }
                },
            )

            if (searchExpanded) {
                SearchTrailingIcon()
            }
        }

        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(end = xxLarge),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(modifier = Modifier.width(xLarge))

            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                contentAlignment = Alignment.CenterStart,
            ) {
                SearchTagsView()
            }

            Spacer(modifier = Modifier.width(small))

            if (pendingCutPasteId != null) {
                Row(
                    modifier =
                        Modifier
                            .wrapContentWidth()
                            .height(large2X)
                            .clip(tiny3XRoundedCornerShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .nonFocusable()
                            .clickable { pasteMenuService.cancelCut() },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        modifier = Modifier.padding(start = tiny2X).size(small),
                        imageVector = MaterialSymbols.Rounded.Undo,
                        contentDescription = "cancel_cut",
                        tint = Color.White,
                    )
                    Text(
                        modifier = Modifier.padding(start = tiny, end = tiny2X),
                        text = copywriter.getText("cancel_cut"),
                        color = Color.White,
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                lineHeight = TextUnit.Unspecified,
                            ),
                    )
                }
                Spacer(modifier = Modifier.width(large))
            }

            // A focus target of its own so the keyboard can reach it; the button stays unfocusable
            Box(
                modifier =
                    Modifier
                        .focusRequester(settingsFocusRequester)
                        .onFocusChanged {
                            pasteSelectionViewModel.updateFocus(FocusedElement.SETTINGS, it.isFocused)
                        }.focusable()
                        .keyboardHighlightRing(
                            visible = focusedElement == FocusedElement.SETTINGS,
                            outset = zero,
                            cornerRadius = tiny2X,
                        ),
            ) {
                GeneralIconButton(
                    // Paste ends the bar with a gray "more" glyph; it still opens settings here
                    imageVector = MaterialSymbols.Rounded.More_horiz,
                    desc = "settings",
                    colors =
                        iconButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = SearchBarStyle.iconTint,
                        ),
                    modifier = Modifier.nonFocusable(),
                    buttonSize = SearchBarStyle.controlHeight,
                    shape = tiny2XRoundedCornerShape,
                    onClick = ::openSettings,
                )
            }
        }
    }
}

// Room for a typical query plus the type filter glyph, like Paste's opened search field
private val searchFieldExpandedWidth = 220.dp
