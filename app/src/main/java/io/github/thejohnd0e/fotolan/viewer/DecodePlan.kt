package io.github.thejohnd0e.fotolan.viewer

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How to decode an image: [sampleSize] for BitmapFactory, then scale (and orient) the result to fit
 * a [boxWidth]x[boxHeight] box, which is already in display orientation.
 */
data class DecodePlan(val sampleSize: Int, val boxWidth: Int, val boxHeight: Int)

data class Size(val width: Int, val height: Int)

object DecodePlanner {
    /**
     * [transposed] means the EXIF orientation swaps width and height on screen. The box fits the
     * oriented image into the target, capped at [maxEdge] and never upscaled. The sample size is the
     * largest power of two that keeps the decoded image at least as large as the box, then grows
     * until the decoded image holds at most [maxDecodePixels] pixels.
     */
    fun plan(
        sourceWidth: Int,
        sourceHeight: Int,
        transposed: Boolean,
        targetWidth: Int,
        targetHeight: Int,
        maxEdge: Int,
        maxDecodePixels: Long,
    ): DecodePlan {
        require(sourceWidth > 0 && sourceHeight > 0) { "Empty source image" }
        require(targetWidth > 0 && targetHeight > 0) { "Empty viewport" }
        require(maxEdge > 0 && maxDecodePixels > 0) { "Invalid limits" }
        val orientedWidth = if (transposed) sourceHeight else sourceWidth
        val orientedHeight = if (transposed) sourceWidth else sourceHeight
        val box = fitWithin(orientedWidth, orientedHeight, min(targetWidth, maxEdge), min(targetHeight, maxEdge))

        var sample = 1
        while (orientedWidth / (sample * 2) >= box.width && orientedHeight / (sample * 2) >= box.height) {
            sample *= 2
        }
        while ((sourceWidth.toLong() / sample) * (sourceHeight.toLong() / sample) > maxDecodePixels) {
            sample *= 2
        }
        return DecodePlan(sample, box.width, box.height)
    }

    /**
     * The size to decode a thumbnail to: the whole photo with its shorter side at [shortEdge], so it can
     * fill a cell of that size. A very long panorama gets a shorter side instead of a huge longer one.
     */
    fun coverBox(width: Int, height: Int, shortEdge: Int): Size {
        require(shortEdge > 0) { "Empty size" }
        val long = shortEdge * MAX_THUMBNAIL_RATIO
        return if (width >= height) fitWithin(width, height, long, shortEdge) else fitWithin(width, height, shortEdge, long)
    }

    /**
     * The largest centred part of a [width]x[height] preview that has the shape of the [realWidth]x[realHeight]
     * photo. The preview's own size means it already has that shape (give or take rounding).
     */
    fun cropToShape(width: Int, height: Int, realWidth: Int, realHeight: Int): Size {
        require(width > 0 && height > 0 && realWidth > 0 && realHeight > 0) { "Empty size" }
        val shape = realWidth.toDouble() / realHeight
        val cropped = if (width.toDouble() / height > shape) {
            Size((height * shape).roundToInt().coerceIn(1, width), height)
        } else {
            Size(width, (width / shape).roundToInt().coerceIn(1, height))
        }
        val rounding = width - cropped.width <= width * SHAPE_TOLERANCE && height - cropped.height <= height * SHAPE_TOLERANCE
        return if (rounding) Size(width, height) else cropped
    }

    private const val MAX_THUMBNAIL_RATIO = 3
    private const val SHAPE_TOLERANCE = 0.02

    /** Largest size with the aspect of [width]x[height] that fits the box; never larger than the input. */
    fun fitWithin(width: Int, height: Int, boxWidth: Int, boxHeight: Int): Size {
        require(width > 0 && height > 0 && boxWidth > 0 && boxHeight > 0) { "Empty size" }
        val scale = min(1.0, min(boxWidth.toDouble() / width, boxHeight.toDouble() / height))
        return Size(
            (width * scale).roundToInt().coerceIn(1, maxOf(1, min(width, boxWidth))),
            (height * scale).roundToInt().coerceIn(1, maxOf(1, min(height, boxHeight))),
        )
    }
}
