package com.crosspaste.ui.paste.side.preview

/**
 * The one-line gray footer of an image card in the search window: the pixel size when it is
 * known, else the file size, prefixed by the external folder when the image lives outside
 * CrossPaste's own storage.
 */
fun sideImageFooterText(
    width: Int?,
    height: Int?,
    fileSize: Long,
    formatBytes: (Long) -> String,
    folderLabel: String? = null,
): String {
    val sizeText =
        when {
            width != null && height != null && width > 0 && height > 0 -> "$width × $height"
            fileSize > 0 -> formatBytes(fileSize)
            else -> null
        }
    return listOfNotNull(folderLabel, sizeText).joinToString(" · ")
}

/** Width-to-height ratio from which an image card picture counts as a wide strip. */
const val SIDE_WIDE_STRIP_RATIO = 4f

/**
 * Whether an image card picture is a wide strip (a screenshot of a toolbar, a table row, ...).
 * Strips span the whole card width, as in Paste; other pictures sit centered with side margins
 * so a big image does not fill the card edge to edge. Unknown sizes count as not a strip.
 */
fun isSideWideStrip(
    width: Int?,
    height: Int?,
): Boolean =
    width != null &&
        height != null &&
        width > 0 &&
        height > 0 &&
        width.toFloat() / height >= SIDE_WIDE_STRIP_RATIO

private val URL_SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")

/**
 * A link as Paste shows it under the preview: no scheme, no leading `www.`, no trailing slash,
 * so the host and path start right at the left edge (`youtube.com/watch?v=...`).
 */
fun sideDisplayUrl(url: String): String =
    url
        .trim()
        .replaceFirst(URL_SCHEME, "")
        .removePrefix("www.")
        .removeSuffix("/")
