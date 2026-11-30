package com.crosspaste.ui.paste.side.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.crosspaste.ui.LocalThemeState
import com.crosspaste.ui.theme.AppUISize.tiny2X
import com.crosspaste.ui.theme.AppUISize.tiny5X
import com.crosspaste.ui.theme.AppUISize.tiny6X
import com.crosspaste.ui.theme.AppUISize.zeroRoundedCornerShape
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Gradient
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Path
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Shader
import kotlin.math.min

/** Crisp white photo-print border width around search window image previews. */
internal val SIDE_IMAGE_FRAME_BORDER: Dp = tiny2X

/** Subtle outer corner rounding of the white photo-print border. */
private val SIDE_IMAGE_FRAME_CORNER_RADIUS: Dp = tiny5X

/** Hairline edge separating both the white frame from light backgrounds and light images from the frame. */
private val SIDE_IMAGE_FRAME_HAIRLINE: Dp = tiny6X

internal data class SideImageFrameLayout(
    val innerSizePx: Size,
    val outerSizePx: Size,
    val borderPx: Float,
)

internal data class SideImageCurlShadowSpec(
    val ambientOffsetYPx: Float,
    val ambientInsetXPx: Float,
    val ambientBlurSigmaPx: Float,
    val ambientAlpha: Float,
    val curlCornerDropPx: Float,
    val curlCenterLiftPx: Float,
    val curlOutwardSpreadPx: Float,
    val curlTopAnchorRatio: Float,
    val curlBlurSigmaPx: Float,
    val curlAlpha: Float,
    val cornerRadiusPx: Float,
)

/**
 * Fits the image tightly inside [maxOuterSize] while reserving [preferredBorderPx] on each side
 * for the white photo frame.
 */
internal fun computeSideImageFrameLayout(
    srcSize: Size,
    maxOuterSize: Size,
    preferredBorderPx: Float,
    contentScale: ContentScale,
): SideImageFrameLayout {
    val safeOuterW = maxOuterSize.width.coerceAtLeast(1f)
    val safeOuterH = maxOuterSize.height.coerceAtLeast(1f)
    val maxBorder = (min(safeOuterW, safeOuterH) / 6f).coerceAtLeast(0f)
    val borderPx = preferredBorderPx.coerceIn(0f, maxBorder)

    val maxInnerW = (safeOuterW - borderPx * 2f).coerceAtLeast(1f)
    val maxInnerH = (safeOuterH - borderPx * 2f).coerceAtLeast(1f)
    val maxInnerSize = Size(maxInnerW, maxInnerH)

    val innerSize =
        if (
            srcSize.width <= 0f ||
            srcSize.height <= 0f ||
            !srcSize.width.isFinite() ||
            !srcSize.height.isFinite()
        ) {
            maxInnerSize
        } else {
            val scaleFactor = contentScale.computeScaleFactor(srcSize, maxInnerSize)
            val scaledW =
                if (scaleFactor.scaleX.isFinite() && scaleFactor.scaleX > 0f) {
                    (srcSize.width * scaleFactor.scaleX).coerceIn(1f, maxInnerW)
                } else {
                    maxInnerW
                }
            val scaledH =
                if (scaleFactor.scaleY.isFinite() && scaleFactor.scaleY > 0f) {
                    (srcSize.height * scaleFactor.scaleY).coerceIn(1f, maxInnerH)
                } else {
                    maxInnerH
                }
            Size(scaledW, scaledH)
        }

    val outerSize =
        Size(
            width = (innerSize.width + borderPx * 2f).coerceAtMost(safeOuterW),
            height = (innerSize.height + borderPx * 2f).coerceAtMost(safeOuterH),
        )
    return SideImageFrameLayout(
        innerSizePx = innerSize,
        outerSizePx = outerSize,
        borderPx = borderPx,
    )
}

/**
 * Computes theme-aware drop shadow and lifted-corner curl shadow parameters scaled to [frameSize].
 *
 * The curl shadow hugs closely under the bottom center while pulling downward and slightly outward
 * beneath the bottom-left and bottom-right corners, creating a lifted photo-print paper curl.
 */
internal fun computeSideImageCurlShadow(
    frameSize: Size,
    density: Float,
    isDarkTheme: Boolean,
): SideImageCurlShadowSpec {
    val d = density.coerceAtLeast(1f)
    val minDim = min(frameSize.width, frameSize.height).coerceAtLeast(1f)
    // Scale curl drop proportionally on small or very thin strip images so the shadow stays delicate.
    val maxProportionalDrop = (minDim * 0.12f).coerceAtLeast(1.8f * d)
    val baseDrop = (if (isDarkTheme) 6.8f else 5.5f) * d
    val curlDrop = min(baseDrop, maxProportionalDrop)
    val curlOutward = min((if (isDarkTheme) 1.2f else 1.0f) * d, frameSize.width * 0.016f)

    return SideImageCurlShadowSpec(
        ambientOffsetYPx = (if (isDarkTheme) 2.0f else 1.6f) * d,
        ambientInsetXPx = 0.5f * d,
        ambientBlurSigmaPx = (if (isDarkTheme) 4.4f else 3.2f) * d,
        ambientAlpha = if (isDarkTheme) 0.44f else 0.16f,
        curlCornerDropPx = curlDrop,
        curlCenterLiftPx = 0f,
        curlOutwardSpreadPx = curlOutward,
        curlTopAnchorRatio = 0.74f,
        curlBlurSigmaPx = (if (isDarkTheme) 4.4f else 3.2f) * d,
        curlAlpha = if (isDarkTheme) 0.62f else 0.24f,
        cornerRadiusPx = 1.0f * d,
    )
}

/**
 * Draws the flat background shadows cast onto the card surface behind the photo print:
 * 1. A tight ambient contact shadow around the frame so the bottom center hugs close to the surface.
 * 2. Two swept wing shadows underneath the bottom-left and bottom-right corners that dip downward
 *    and slightly outward while tucking cleanly behind the bottom center, creating the unmistakable
 *    lifted/curled-up photo print silhouette.
 */
internal fun drawSideImagePhotoShadows(
    canvas: Canvas,
    frameSize: Size,
    shadowSpec: SideImageCurlShadowSpec,
) {
    val w = frameSize.width
    val h = frameSize.height
    if (w <= 0f || h <= 0f) return

    // 1. Tight ambient contact shadow around the entire framed photo
    Paint().use { ambientPaint ->
        ambientPaint.isAntiAlias = true
        ambientPaint.color = Color.Black.copy(alpha = shadowSpec.ambientAlpha).toArgb()
        MaskFilter.makeBlur(FilterBlurMode.NORMAL, shadowSpec.ambientBlurSigmaPx).use { blur ->
            ambientPaint.maskFilter = blur
            val ambientRect =
                RRect.makeXYWH(
                    l = shadowSpec.ambientInsetXPx,
                    t = shadowSpec.ambientOffsetYPx,
                    w = (w - shadowSpec.ambientInsetXPx * 2f).coerceAtLeast(1f),
                    h = h,
                    radius = shadowSpec.cornerRadiusPx,
                )
            canvas.drawRRect(ambientRect, ambientPaint)
        }
    }

    // 2. Two subtle lifted-corner wing shadows tucked under the bottom-left and bottom-right halves.
    val topY = h * shadowSpec.curlTopAnchorRatio
    val centerTuckY = (h - shadowSpec.curlCornerDropPx * 0.38f).coerceAtLeast(topY)
    val cornerBottomY = h + shadowSpec.curlCornerDropPx
    val leftOuterX = -shadowSpec.curlOutwardSpreadPx
    val rightOuterX = w + shadowSpec.curlOutwardSpreadPx

    Paint().use { curlPaint ->
        curlPaint.isAntiAlias = true
        curlPaint.color = Color.Black.copy(alpha = shadowSpec.curlAlpha).toArgb()
        MaskFilter.makeBlur(FilterBlurMode.NORMAL, shadowSpec.curlBlurSigmaPx).use { blur ->
            curlPaint.maskFilter = blur

            // Left lifted-corner wing
            PathBuilder()
                .use { builder ->
                    builder.moveTo(w * 0.04f, topY)
                    builder.lineTo(w * 0.45f, topY)
                    builder.lineTo(w * 0.45f, centerTuckY)
                    builder.quadTo(w * 0.22f, h + shadowSpec.curlCornerDropPx * 0.24f, leftOuterX, cornerBottomY)
                    builder.closePath()
                    builder.detach()
                }.use { leftWing ->
                    canvas.drawPath(leftWing, curlPaint)
                }

            // Right lifted-corner wing
            PathBuilder()
                .use { builder ->
                    builder.moveTo(w * 0.55f, topY)
                    builder.lineTo(w * 0.96f, topY)
                    builder.lineTo(rightOuterX, cornerBottomY)
                    builder.quadTo(w * 0.78f, h + shadowSpec.curlCornerDropPx * 0.24f, w * 0.55f, centerTuckY)
                    builder.closePath()
                    builder.detach()
                }.use { rightWing ->
                    canvas.drawPath(rightWing, curlPaint)
                }
        }
    }
}

/**
 * Builds the outer white photo-print silhouette: straight crisp top/left/right edges, with a
 * whisper-subtle upward curl (`bottomCornerLiftPx`) at the bottom-left and bottom-right corners
 * while keeping the bottom center grounded. Because only the outer paper margin curls, the inner
 * picture stays 100% pixel-aligned and razor-sharp.
 */
internal fun buildCurledPhotoPaperPath(
    frameSize: Size,
    cornerRadiusPx: Float,
    bottomCornerLiftPx: Float,
    insetPx: Float = 0f,
): Path {
    val l = insetPx
    val t = insetPx
    val r = (frameSize.width - insetPx).coerceAtLeast(l + 1f)
    val b = (frameSize.height - insetPx).coerceAtLeast(t + 1f)
    val rad = cornerRadiusPx.coerceIn(0f, min(r - l, b - t) * 0.25f)
    val lift = bottomCornerLiftPx.coerceIn(0f, (b - t) * 0.12f)
    val liftedB = b - lift

    return PathBuilder().use { pb ->
        // Top-left corner -> top edge -> top-right corner
        pb.moveTo(l, t + rad)
        if (rad > 0f) pb.quadTo(l, t, l + rad, t) else pb.lineTo(l, t)
        pb.lineTo(r - rad, t)
        if (rad > 0f) pb.quadTo(r, t, r, t + rad) else pb.lineTo(r, t)

        // Right edge down to subtly lifted bottom-right corner
        pb.lineTo(r, liftedB - rad)
        if (rad > 0f) pb.quadTo(r, liftedB, r - rad, liftedB) else pb.lineTo(r, liftedB)

        // Gently curved bottom edge: dips to grounded center (b) and arches up to both lifted corners
        // For a quadratic Bezier through midpoint (cx, b) with endpoints at liftedB, controlY = 2*b - liftedB = b + lift
        pb.quadTo((l + r) * 0.5f, b + lift, l + rad, liftedB)
        if (rad > 0f) pb.quadTo(l, liftedB, l, liftedB - rad) else pb.lineTo(l, liftedB)

        pb.closePath()
        pb.detach()
    }
}

/**
 * Draws the crisp white photo-print paper frame (with subtly lifted bottom corners) and
 * delicate inner/outer hairlines in the same plane as the photo content.
 */
internal fun drawSideImagePhotoBorder(
    canvas: Canvas,
    frameSize: Size,
    borderPx: Float,
    hairlinePx: Float,
    cornerRadiusPx: Float,
    isDarkTheme: Boolean,
) {
    val w = frameSize.width
    val h = frameSize.height
    if (w <= 0f || h <= 0f) return

    // Lift the outer bottom corners delicately within the white paper border without ever touching the inner photo
    val bottomCornerLiftPx = (borderPx * 0.10f).coerceAtMost(min(w, h) * 0.02f)

    buildCurledPhotoPaperPath(
        frameSize = frameSize,
        cornerRadiusPx = cornerRadiusPx,
        bottomCornerLiftPx = bottomCornerLiftPx,
    ).use { paperPath ->
        Paint().use { paperPaint ->
            paperPaint.isAntiAlias = true
            // Ultra-subtle paper-curl vertical shading: bright white across top & sides, whisper-soft
            // lower trough, catching bright pure white right along the lifted bottom rim.
            val gradient =
                Gradient(
                    Gradient.Colors(
                        colors =
                            arrayOf(
                                Color4f(Color(0xFFFFFFFF).toArgb()),
                                Color4f(Color(0xFFFCFCFD).toArgb()),
                                Color4f(Color(0xFFF7F7F9).toArgb()),
                                Color4f(Color(0xFFFFFFFF).toArgb()),
                            ),
                        positions = floatArrayOf(0f, 0.58f, 0.86f, 1f),
                        tileMode = FilterTileMode.CLAMP,
                    ),
                )
            Shader.makeLinearGradient(0f, 0f, 0f, h, gradient).use { shader ->
                paperPaint.shader = shader
                canvas.drawPath(paperPath, paperPaint)
            }
        }
    }

    // Subtle outer hairline keeping the white edge crisp against light checker squares
    buildCurledPhotoPaperPath(
        frameSize = frameSize,
        cornerRadiusPx = cornerRadiusPx,
        bottomCornerLiftPx = bottomCornerLiftPx,
        insetPx = hairlinePx * 0.5f,
    ).use { strokePath ->
        Paint().use { outerStroke ->
            outerStroke.isAntiAlias = true
            outerStroke.mode = PaintMode.STROKE
            outerStroke.strokeWidth = hairlinePx
            outerStroke.color =
                if (isDarkTheme) {
                    Color.White.copy(alpha = 0.14f).toArgb()
                } else {
                    Color.Black.copy(alpha = 0.08f).toArgb()
                }
            canvas.drawPath(strokePath, outerStroke)
        }
    }

    // Subtle inner hairline along the picture opening (matching macOS Finder photo thumbnails)
    if (borderPx > hairlinePx * 2f) {
        Paint().use { innerStroke ->
            innerStroke.isAntiAlias = true
            innerStroke.mode = PaintMode.STROKE
            innerStroke.strokeWidth = hairlinePx
            innerStroke.color = Color.Black.copy(alpha = 0.10f).toArgb()
            val inset = borderPx - hairlinePx * 0.5f
            val innerRect =
                Rect.makeXYWH(
                    l = inset,
                    t = inset,
                    w = (w - inset * 2f).coerceAtLeast(1f),
                    h = (h - inset * 2f).coerceAtLeast(1f),
                )
            canvas.drawRect(innerRect, innerStroke)
        }
    }
}

/**
 * Wraps a search-window image preview in a crisp white photo-print border with a soft
 * background drop shadow and gently lifted/curled-up bottom corners.
 *
 * Inside the picture opening, a matching [SideCheckerboard] sits behind [content] so transparent
 * PNGs continue showing transparency cleanly instead of revealing the white paper backing.
 */
@Composable
fun SideImagePhotoFrame(
    srcSize: Size,
    maxOuterSize: Size,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val isDarkTheme = LocalThemeState.current.isCurrentThemeDark
    val preferredBorderPx = with(density) { SIDE_IMAGE_FRAME_BORDER.toPx() }
    val hairlinePx = with(density) { SIDE_IMAGE_FRAME_HAIRLINE.toPx() }
    val cornerRadiusPx = with(density) { SIDE_IMAGE_FRAME_CORNER_RADIUS.toPx() }

    val layout =
        remember(srcSize, maxOuterSize, preferredBorderPx, contentScale) {
            computeSideImageFrameLayout(
                srcSize = srcSize,
                maxOuterSize = maxOuterSize,
                preferredBorderPx = preferredBorderPx,
                contentScale = contentScale,
            )
        }

    val shadowSpec =
        remember(layout.outerSizePx, density.density, isDarkTheme, cornerRadiusPx) {
            computeSideImageCurlShadow(
                frameSize = layout.outerSizePx,
                density = density.density,
                isDarkTheme = isDarkTheme,
            ).copy(cornerRadiusPx = cornerRadiusPx)
        }

    val outerWidthDp = with(density) { layout.outerSizePx.width.toDp() }
    val outerHeightDp = with(density) { layout.outerSizePx.height.toDp() }
    val borderDp = with(density) { layout.borderPx.toDp() }

    Box(
        modifier =
            modifier
                .size(width = outerWidthDp, height = outerHeightDp)
                .drawBehind {
                    drawIntoCanvas { canvas ->
                        val skia = canvas.skiaCanvas
                        drawSideImagePhotoShadows(
                            canvas = skia,
                            frameSize = size,
                            shadowSpec = shadowSpec,
                        )
                        drawSideImagePhotoBorder(
                            canvas = skia,
                            frameSize = size,
                            borderPx = layout.borderPx,
                            hairlinePx = hairlinePx,
                            cornerRadiusPx = cornerRadiusPx,
                            isDarkTheme = isDarkTheme,
                        )
                    }
                }.padding(borderDp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(zeroRoundedCornerShape)
                    .clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            SideCheckerboard(modifier = Modifier.fillMaxSize())
            content()
        }
    }
}
