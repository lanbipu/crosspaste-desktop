package com.crosspaste.ui.paste.side.preview

import kotlin.test.Test
import kotlin.test.assertEquals

class SideCardTextsTest {

    private val formatBytes: (Long) -> String = { "${it}B" }

    @Test
    fun `image footer shows pixel size when known`() {
        assertEquals("2086 × 1136", sideImageFooterText(2086, 1136, 707_300, formatBytes))
    }

    @Test
    fun `image footer falls back to file size without pixel size`() {
        assertEquals("512B", sideImageFooterText(null, null, 512, formatBytes))
        assertEquals("512B", sideImageFooterText(0, 0, 512, formatBytes))
    }

    @Test
    fun `image footer prefixes the external folder`() {
        assertEquals(
            "in Downloads · 10 × 20",
            sideImageFooterText(10, 20, 1, formatBytes, folderLabel = "in Downloads"),
        )
    }

    @Test
    fun `image footer is empty when nothing is known`() {
        assertEquals("", sideImageFooterText(null, null, 0, formatBytes))
    }

    @Test
    fun `display url drops scheme and www`() {
        assertEquals(
            "youtube.com/watch?v=HKvB7R4TUH0",
            sideDisplayUrl("https://www.youtube.com/watch?v=HKvB7R4TUH0"),
        )
    }

    @Test
    fun `display url drops trailing slash and keeps other subdomains`() {
        assertEquals("docs.example.com/guide", sideDisplayUrl("http://docs.example.com/guide/"))
    }

    @Test
    fun `display url leaves scheme-less text alone`() {
        assertEquals("example.com", sideDisplayUrl("  www.example.com  "))
    }
}
