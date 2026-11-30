package com.crosspaste.image.coil

import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.request.maxBitmapSize
import coil3.size.Dimension
import coil3.size.Precision
import coil3.svg.isSvg
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import kotlin.math.roundToInt

/**
 * Skia bitmap decoder for desktop raster images that downscales using trilinear mipmap filtering
 * instead of Coil 3's default `SamplingMode.DEFAULT` (nearest-neighbor, no mipmaps).
 *
 * Without mipmapping, high-resolution Retina screenshots with text and macOS icons with
 * frosted-glass grain alias severely into jagged, broken strokes or salt-and-pepper noise when
 * point-sampled down to search-card thumbnail sizes.
 */
class MipmapSkiaImageDecoder(
    private val source: ImageSource,
    private val options: Options,
) : Decoder {

    override suspend fun decode(): DecodeResult {
        val bytes = source.source().use { it.readByteArray() }
        return decodeBytes(bytes, options)
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            if (isSvgSource(result)) return null
            return MipmapSkiaImageDecoder(result.source, options)
        }
    }

    companion object {
        private const val MIME_TYPE_SVG = "image/svg+xml"
        private val TRILINEAR_SAMPLING = FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)

        internal fun isSvgSource(result: SourceFetchResult): Boolean =
            result.mimeType.equals(MIME_TYPE_SVG, ignoreCase = true) ||
                DecodeUtils.isSvg(result.source.source())

        internal fun decodeBytes(
            bytes: ByteArray,
            options: Options,
        ): DecodeResult {
            val (bitmap, isSampled) =
                Image.makeFromEncoded(bytes).use { image ->
                    val srcWidth = image.width
                    val srcHeight = image.height
                    val (dstWidth, dstHeight) = computeTargetSize(srcWidth, srcHeight, options)
                    val dst = Bitmap()
                    dst.allocN32Pixels(dstWidth, dstHeight)
                    Canvas(dst).use { canvas ->
                        canvas.drawImageRect(
                            image = image,
                            src = Rect.makeWH(srcWidth.toFloat(), srcHeight.toFloat()),
                            dst = Rect.makeWH(dstWidth.toFloat(), dstHeight.toFloat()),
                            samplingMode = TRILINEAR_SAMPLING,
                            paint = null,
                            strict = false,
                        )
                    }
                    dst.setImmutable()
                    dst to (dstWidth < srcWidth || dstHeight < srcHeight)
                }
            return DecodeResult(
                image = bitmap.asImage(),
                isSampled = isSampled,
            )
        }

        internal fun computeTargetSize(
            srcWidth: Int,
            srcHeight: Int,
            options: Options,
        ): Pair<Int, Int> {
            val maxSize = options.maxBitmapSize
            val dstWidth =
                when (val w = options.size.width) {
                    is Dimension.Pixels -> w.px
                    Dimension.Undefined ->
                        when (val h = options.size.height) {
                            is Dimension.Pixels -> (srcWidth * (h.px.toDouble() / srcHeight)).roundToInt()
                            Dimension.Undefined -> srcWidth
                        }
                }.let { w ->
                    val maxW = (maxSize.width as? Dimension.Pixels)?.px
                    if (maxW != null) minOf(w, maxW) else w
                }

            val dstHeight =
                when (val h = options.size.height) {
                    is Dimension.Pixels -> h.px
                    Dimension.Undefined ->
                        when (val w = options.size.width) {
                            is Dimension.Pixels -> (srcHeight * (w.px.toDouble() / srcWidth)).roundToInt()
                            Dimension.Undefined -> srcHeight
                        }
                }.let { h ->
                    val maxH = (maxSize.height as? Dimension.Pixels)?.px
                    if (maxH != null) minOf(h, maxH) else h
                }

            var multiplier =
                DecodeUtils.computeSizeMultiplier(
                    srcWidth = srcWidth,
                    srcHeight = srcHeight,
                    dstWidth = dstWidth,
                    dstHeight = dstHeight,
                    scale = options.scale,
                    maxSize = maxSize,
                )
            if (options.precision == Precision.INEXACT) {
                multiplier = multiplier.coerceAtMost(1.0)
            }

            val outWidth = (multiplier * srcWidth).toInt().coerceAtLeast(1)
            val outHeight = (multiplier * srcHeight).toInt().coerceAtLeast(1)
            return outWidth to outHeight
        }
    }
}
