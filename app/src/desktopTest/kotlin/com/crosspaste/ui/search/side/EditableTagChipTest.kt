package com.crosspaste.ui.search.side

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.crosspaste.paste.PasteTag
import com.crosspaste.ui.paste.createPasteTagScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class EditableTagChipTest {

    private val tagScope = createPasteTagScope(PasteTag(id = 7, name = "work", color = 0xFFFF3B30, sortOrder = 0))

    private fun ImageComposeScene.renderFrames(count: Int = 5) {
        repeat(count) { frame -> render(frame * 16_000_000L).close() }
    }

    @Test
    fun `name field of a chip being edited takes focus`() {
        var editorHasFocus = false

        val scene =
            ImageComposeScene(width = 300, height = 60) {
                MaterialTheme {
                    Box(modifier = Modifier.onFocusChanged { editorHasFocus = it.hasFocus }) {
                        tagScope.EditableTagChip {}
                    }
                }
            }
        // Read before closing: disposing the scene clears focus
        val focusedWhileShown =
            try {
                scene.renderFrames()
                editorHasFocus
            } finally {
                scene.close()
            }

        assertTrue(focusedWhileShown, "The tag name field must be focusable, or the tag cannot be renamed")
    }

    @Test
    fun `clicking a tag chip filters without taking focus from the focused field`() {
        assertClickKeepsFocus { modifier, onClick ->
            tagScope.TagChip(modifier = modifier, isSelected = false, onEdit = onClick, onSelect = {})
        }
    }

    @Test
    fun `clicking the add button leaves focus on the tag name being typed`() {
        assertClickKeepsFocus { modifier, onClick ->
            Box(modifier = modifier) { AddTagChip(isHighlighted = false, onClick = onClick) }
        }
    }

    private fun assertClickKeepsFocus(chip: @Composable (modifier: Modifier, onClick: () -> Unit) -> Unit) {
        var outsideFieldFocused = false
        var chipCenter = Offset.Unspecified
        var clicks = 0

        val scene =
            ImageComposeScene(width = 300, height = 120) {
                MaterialTheme {
                    Column {
                        val outsideFocusRequester = remember { FocusRequester() }
                        BasicTextField(
                            value = "query",
                            onValueChange = {},
                            modifier =
                                Modifier
                                    .size(width = 200.dp, height = 30.dp)
                                    .focusRequester(outsideFocusRequester)
                                    .onFocusChanged { outsideFieldFocused = it.isFocused },
                        )
                        LaunchedEffect(Unit) { outsideFocusRequester.requestFocus() }
                        chip(Modifier.onGloballyPositioned { chipCenter = it.boundsInRoot().center }) { clicks++ }
                    }
                }
            }
        // Read before closing: disposing the scene clears focus
        val focusedAfterClick =
            try {
                scene.renderFrames()
                assertTrue(outsideFieldFocused, "Precondition: the outside field holds focus before the click")

                scene.sendPointerEvent(PointerEventType.Move, chipCenter)
                scene.sendPointerEvent(PointerEventType.Press, chipCenter)
                scene.sendPointerEvent(PointerEventType.Release, chipCenter)
                scene.renderFrames()
                outsideFieldFocused
            } finally {
                scene.close()
            }

        assertEquals(1, clicks)
        assertTrue(focusedAfterClick, "Clicking a chip must leave focus on the field that had it")
    }
}
