package com.crosspaste.ui.paste.side.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.renderComposeScene
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import coil3.ColorImage
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.ImageRequest
import com.crosspaste.ui.theme.AppUISize.tiny
import com.crosspaste.ui.theme.AppUISize.tiny2X
import com.crosspaste.ui.theme.AppUISize.tiny3X
import com.crosspaste.ui.theme.AppUISize.xxxxLarge
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class SidePasteTitleViewTest {

    // Default 328dp search window height yields a 240dp card and a 52dp header.
    private val defaultCardWidthDp = 240
    private val defaultTitleHeightDp = 52
    private val defaultIconSizeDp = 44.dp

    @Test
    fun `ten Chinese characters display without truncation in default card header`() {
        val tenChineseChars = "常用数据库连接密码表"
        var layoutResult: TextLayoutResult? = null

        renderComposeScene(width = defaultCardWidthDp, height = defaultTitleHeightDp) {
            MaterialTheme {
                SidePasteTitleHeader(
                    sideTitleHeight = defaultTitleHeightDp.dp,
                    background = Color.DarkGray,
                    onBackground = Color.White,
                    title = tenChineseChars,
                    relativeTimeText = "刚刚",
                    isEditing = false,
                    onStartEditing = {},
                    onTitleTextLayout = { layoutResult = it },
                    editField = {},
                    trailingIcon = {
                        Box(
                            modifier =
                                Modifier
                                    .padding(start = tiny3X, top = tiny3X, end = tiny2X, bottom = tiny3X)
                                    .size(defaultIconSizeDp),
                        )
                    },
                )
            }
        }.close()

        val result = assertNotNull(layoutResult)
        assertFalse(
            result.hasVisualOverflow,
            "10 Chinese characters should fit without overflow, but width=${result.size.width}px, " +
                "visibleEnd=${result.getLineEnd(0, visibleEnd = true)}",
        )
        assertTrue(
            result.size.width >= 130,
            "Expected measured width >= 130px for 10 Chinese chars, got ${result.size.width}px",
        )
    }

    @Test
    fun `spaced Chinese title displays full width instead of collapsing to one word`() {
        val spacedChineseTitle = "常用 数据库 连接 密码 表"
        var layoutResult: TextLayoutResult? = null

        renderComposeScene(width = defaultCardWidthDp, height = defaultTitleHeightDp) {
            MaterialTheme {
                SidePasteTitleHeader(
                    sideTitleHeight = defaultTitleHeightDp.dp,
                    background = Color.DarkGray,
                    onBackground = Color.White,
                    title = spacedChineseTitle,
                    relativeTimeText = "刚刚",
                    isEditing = false,
                    onStartEditing = {},
                    onTitleTextLayout = { layoutResult = it },
                    editField = {},
                    trailingIcon = {
                        Box(
                            modifier =
                                Modifier
                                    .padding(start = tiny3X, top = tiny3X, end = tiny2X, bottom = tiny3X)
                                    .size(defaultIconSizeDp),
                        )
                    },
                )
            }
        }.close()

        val result = assertNotNull(layoutResult)
        assertFalse(
            result.hasVisualOverflow,
            "Spaced Chinese title should fit without collapsing to one word, width=${result.size.width}px, " +
                "visibleEnd=${result.getLineEnd(0, visibleEnd = true)}",
        )
        assertTrue(
            result.size.width >= 130,
            "Expected spaced Chinese title width >= 130px, got ${result.size.width}px",
        )
    }

    @Test
    fun `long Chinese title shows at least ten characters before ellipsis`() {
        val longTitle = "常用数据库连接密码记录配置说明文档测试"
        var layoutResult: TextLayoutResult? = null

        renderComposeScene(
            width = defaultCardWidthDp * 2,
            height = defaultTitleHeightDp * 2,
            density = Density(2f),
        ) {
            MaterialTheme {
                SidePasteTitleHeader(
                    sideTitleHeight = defaultTitleHeightDp.dp,
                    background = Color.DarkGray,
                    onBackground = Color.White,
                    title = longTitle,
                    relativeTimeText = "5 分钟前",
                    isEditing = false,
                    onStartEditing = {},
                    onTitleTextLayout = { layoutResult = it },
                    editField = {},
                    trailingIcon = {
                        Box(
                            modifier =
                                Modifier
                                    .padding(start = tiny3X, top = tiny3X, end = tiny2X, bottom = tiny3X)
                                    .size(defaultIconSizeDp),
                        )
                    },
                )
            }
        }.close()

        val result = assertNotNull(layoutResult)
        val visibleChars = result.getLineEnd(0, visibleEnd = true)
        assertTrue(
            result.hasVisualOverflow,
            "19-character Chinese title should overflow and trigger tooltip",
        )
        assertTrue(
            visibleChars >= 10,
            "Expected at least 10 visible Chinese chars before ellipsis, got $visibleChars (width=${result.size.width}px)",
        )
    }

    @Test
    fun `long Chinese title still shows at least ten characters beside default type icon`() {
        val longTitle = "常用数据库连接密码记录配置说明文档测试"
        var layoutResult: TextLayoutResult? = null

        renderComposeScene(width = defaultCardWidthDp, height = defaultTitleHeightDp) {
            MaterialTheme {
                SidePasteTitleHeader(
                    sideTitleHeight = defaultTitleHeightDp.dp,
                    background = Color.DarkGray,
                    onBackground = Color.White,
                    title = longTitle,
                    relativeTimeText = "5 分钟前",
                    isEditing = false,
                    onStartEditing = {},
                    onTitleTextLayout = { layoutResult = it },
                    editField = {},
                    trailingIcon = {
                        // Matches SideDefaultPasteTypeIcon width (8dp + 48dp + 8dp = 64dp)
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxHeight()
                                    .wrapContentWidth()
                                    .padding(start = tiny, end = tiny)
                                    .size(xxxxLarge),
                        )
                    },
                )
            }
        }.close()

        val result = assertNotNull(layoutResult)
        val visibleChars = result.getLineEnd(0, visibleEnd = true)
        assertTrue(
            visibleChars >= 10,
            "Expected at least 10 visible Chinese chars beside default icon, got $visibleChars (width=${result.size.width}px)",
        )
    }

    @Test
    fun `multi-word mixed title is not collapsed to single longest word`() {
        val mixedTitle = "GitHub 个人账号配置说明"
        var layoutResult: TextLayoutResult? = null

        renderComposeScene(width = defaultCardWidthDp, height = defaultTitleHeightDp) {
            MaterialTheme {
                SidePasteTitleHeader(
                    sideTitleHeight = defaultTitleHeightDp.dp,
                    background = Color.DarkGray,
                    onBackground = Color.White,
                    title = mixedTitle,
                    relativeTimeText = "刚刚",
                    isEditing = false,
                    onStartEditing = {},
                    onTitleTextLayout = { layoutResult = it },
                    editField = {},
                    trailingIcon = {
                        Box(
                            modifier =
                                Modifier
                                    .padding(start = tiny3X, top = tiny3X, end = tiny2X, bottom = tiny3X)
                                    .size(defaultIconSizeDp),
                        )
                    },
                )
            }
        }.close()

        val result = assertNotNull(layoutResult)
        assertFalse(
            result.hasVisualOverflow,
            "Mixed title should fit without collapsing to a single word, width=${result.size.width}px, " +
                "visibleEnd=${result.getLineEnd(0, visibleEnd = true)}",
        )
    }

    @Test
    fun `short title keeps compact click target instead of expanding across empty header`() {
        var layoutResult: TextLayoutResult? = null

        renderComposeScene(width = defaultCardWidthDp, height = defaultTitleHeightDp) {
            MaterialTheme {
                SidePasteTitleHeader(
                    sideTitleHeight = defaultTitleHeightDp.dp,
                    background = Color.DarkGray,
                    onBackground = Color.White,
                    title = "文本",
                    relativeTimeText = "刚刚",
                    isEditing = false,
                    onStartEditing = {},
                    onTitleTextLayout = { layoutResult = it },
                    editField = {},
                    trailingIcon = {
                        Box(
                            modifier =
                                Modifier
                                    .padding(start = tiny3X, top = tiny3X, end = tiny2X, bottom = tiny3X)
                                    .size(defaultIconSizeDp),
                        )
                    },
                )
            }
        }.close()

        val result = assertNotNull(layoutResult)
        assertFalse(result.hasVisualOverflow)
        assertTrue(
            result.size.width in 20..60,
            "Short 2-char title should stay compact, got ${result.size.width}px",
        )
    }

    @Test
    fun `edit field spans full available header width even for short title`() {
        var editFieldWidthPx = 0

        renderComposeScene(width = defaultCardWidthDp, height = defaultTitleHeightDp) {
            MaterialTheme {
                SidePasteTitleHeader(
                    sideTitleHeight = defaultTitleHeightDp.dp,
                    background = Color.DarkGray,
                    onBackground = Color.White,
                    title = "文本",
                    relativeTimeText = "刚刚",
                    isEditing = true,
                    onStartEditing = {},
                    onTitleTextLayout = {},
                    editField = {
                        SidePasteTitleEditField(
                            value = TextFieldValue("文本"),
                            onValueChange = {},
                            onBackground = Color.White,
                            focusRequester = FocusRequester(),
                            onFocusChanged = {},
                            onDone = {},
                            modifier =
                                Modifier.onGloballyPositioned { coords ->
                                    editFieldWidthPx = coords.size.width
                                },
                        )
                    },
                    trailingIcon = {
                        Box(
                            modifier =
                                Modifier
                                    .padding(start = tiny3X, top = tiny3X, end = tiny2X, bottom = tiny3X)
                                    .size(defaultIconSizeDp),
                        )
                    },
                )
            }
        }.close()

        assertTrue(
            editFieldWidthPx >= 160,
            "Expected edit field to fill available header width (>= 160px), got ${editFieldWidthPx}px",
        )
    }

    @Test
    fun `subcompose async icon does not steal title width`() {
        var iconWidthPx = 0
        var layoutResult: TextLayoutResult? = null
        val imageLoader =
            ImageLoader
                .Builder(PlatformContext.INSTANCE)
                .components {
                    add(
                        coil3.fetch.Fetcher.Factory<Any> { _, _, _ ->
                            coil3.fetch.Fetcher {
                                coil3.fetch.ImageFetchResult(
                                    image = ColorImage(color = 0xFF336699.toInt(), width = 128, height = 128),
                                    isSampled = false,
                                    dataSource = coil3.decode.DataSource.MEMORY,
                                )
                            }
                        },
                    )
                }.build()

        renderComposeScene(width = defaultCardWidthDp, height = defaultTitleHeightDp) {
            MaterialTheme {
                SidePasteTitleHeader(
                    sideTitleHeight = defaultTitleHeightDp.dp,
                    background = Color.DarkGray,
                    onBackground = Color.White,
                    title = "常用数据库连接密码记录配置说明文档测试",
                    relativeTimeText = "刚刚",
                    isEditing = false,
                    onStartEditing = {},
                    onTitleTextLayout = { layoutResult = it },
                    editField = {},
                    trailingIcon = {
                        SubcomposeAsyncImage(
                            modifier =
                                Modifier
                                    .fillMaxHeight()
                                    .wrapContentWidth()
                                    .onGloballyPositioned { iconWidthPx = it.size.width },
                            model =
                                ImageRequest
                                    .Builder(PlatformContext.INSTANCE)
                                    .data("test-icon")
                                    .build(),
                            imageLoader = imageLoader,
                            contentDescription = null,
                            content = {
                                SubcomposeAsyncImageContent(
                                    modifier =
                                        Modifier
                                            .padding(start = tiny3X, top = tiny3X, end = tiny2X, bottom = tiny3X)
                                            .size(defaultIconSizeDp),
                                    contentScale = ContentScale.Fit,
                                )
                            },
                        )
                    },
                )
            }
        }.close()

        val result = assertNotNull(layoutResult)
        assertTrue(
            iconWidthPx in 50..60,
            "Expected SubcomposeAsyncImage width ~54px, got ${iconWidthPx}px",
        )
        assertTrue(
            result.getLineEnd(0, visibleEnd = true) >= 10,
            "Expected >= 10 visible Chinese chars beside SubcomposeAsyncImage, got " +
                "${result.getLineEnd(0, visibleEnd = true)} (width=${result.size.width}px, iconWidth=${iconWidthPx}px)",
        )
    }
}
