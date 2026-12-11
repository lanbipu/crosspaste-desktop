package com.crosspaste.ui.search.side

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.Close
import com.crosspaste.ui.base.nonFocusable
import com.crosspaste.ui.paste.PasteTagScope
import com.crosspaste.ui.search.keyboardHighlightRing
import com.crosspaste.ui.theme.AppUISize.large2X
import com.crosspaste.ui.theme.AppUISize.small
import com.crosspaste.ui.theme.AppUISize.small3X
import com.crosspaste.ui.theme.AppUISize.tiny
import com.crosspaste.ui.theme.AppUISize.tiny2X
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

private val DOUBLE_CLICK_TIMEOUT_MS = 300L.milliseconds

/**
 * A tag in the search window's top bar, styled like Paste's: the tag's color only as a dot,
 * a flat label, and a light gray fill marking the active filter (a fainter one on hover).
 */
@Composable
fun PasteTagScope.TagChip(
    modifier: Modifier = Modifier,
    isSelected: Boolean,
    isHighlighted: Boolean = false,
    onEdit: () -> Unit,
    onSelect: () -> Unit,
) {
    var clickJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    SearchBarChip(
        modifier = modifier.keyboardHighlightRing(isHighlighted),
        isSelected = isSelected,
        // The first click applies the tag filter (onEdit) at once instead of waiting out the
        // double-click window; a second click inside that window enters edit mode (onSelect)
        // and leaves the filter the first click set
        onClick = {
            if (clickJob?.isActive == true) {
                clickJob?.cancel()
                clickJob = null
                onSelect()
            } else {
                onEdit()
                clickJob =
                    scope.launch {
                        delay(DOUBLE_CLICK_TIMEOUT_MS)
                        clickJob = null
                    }
            }
        },
    ) {
        TagDot(tagAccent(tag.color))
        Text(
            text = tag.name,
            style = searchBarChipTextStyle(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PasteTagScope.EditableTagChip(onEditDone: suspend (String) -> Unit) {
    var name by remember(tag.id) { mutableStateOf(tag.name) }

    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val textStyle = searchBarChipTextStyle()

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    // The name field has focus while editing, so the chip keeps the active fill;
    // clicking the chip outside the name field must not pull focus off it
    SearchBarChip(
        modifier = Modifier,
        isSelected = true,
        onClick = null,
    ) {
        TagDot(tagAccent(tag.color))
        BasicTextField(
            value = name,
            onValueChange = { name = it },
            modifier =
                Modifier
                    .width(IntrinsicSize.Min)
                    .widthIn(min = large2X)
                    .focusRequester(focusRequester),
            textStyle = textStyle,
            singleLine = true,
            cursorBrush = SolidColor(textStyle.color),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions =
                KeyboardActions(
                    onDone = {
                        scope.launch {
                            onEditDone(name)
                        }
                    },
                ),
        )
        Icon(
            imageVector = MaterialSymbols.Rounded.Close,
            contentDescription = "Delete",
            modifier =
                Modifier
                    .size(small)
                    .clickable {
                        scope.launch {
                            onEditDone(name)
                        }
                    },
            tint = SearchBarStyle.iconTint,
        )
    }
}

/** The flat, rounded-rect body shared by the tag chips and the "all items" chip. */
@Composable
fun SearchBarChip(
    modifier: Modifier = Modifier,
    isSelected: Boolean,
    onClick: (() -> Unit)?,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val fill by animateColorAsState(
        when {
            isSelected -> SearchBarStyle.activeFill
            isHovered && onClick != null -> SearchBarStyle.hoverFill
            else -> Color.Transparent
        },
    )
    Row(
        modifier =
            modifier
                .height(SearchBarStyle.controlHeight)
                .clip(SearchBarStyle.controlShape)
                .background(fill)
                .hoverable(interactionSource)
                .then(
                    if (onClick != null) {
                        // nonFocusable reaches the first focus target below it: it must sit before
                        // the clickable, and must be absent without one, or it would land on the
                        // chip's content instead (the name field of a chip being edited)
                        Modifier
                            .nonFocusable()
                            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
                    } else {
                        Modifier
                    },
                ).padding(horizontal = tiny),
        horizontalArrangement = Arrangement.spacedBy(tiny2X),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun searchBarChipTextStyle(): TextStyle =
    MaterialTheme.typography.bodyMedium.copy(
        color = SearchBarStyle.labelColor,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = TextUnit.Unspecified,
    )

private fun tagAccent(tagColor: Long): Color = Color(tagColor.toInt())

@Composable
private fun TagDot(accent: Color) {
    Box(
        modifier =
            Modifier
                .size(small3X)
                .background(color = accent, shape = CircleShape),
    )
}
