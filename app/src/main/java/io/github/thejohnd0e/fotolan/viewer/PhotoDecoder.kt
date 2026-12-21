package io.github.thejohnd0e.fotolan.viewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.min

/** Decodes photos into subsampled, EXIF-oriented bitmaps. Anything unreadable is a [PhotoDecodeException]. */
internal object PhotoDecoder {
    const val MAX_EDGE = 4096
    const val MAX_DECODE_PIXELS = 16L * 1024 * 1024

    /** The whole photo, as large as fits the target and never enlarged. */
    fun fit(file: File, targetWidth: Int, targetHeight: Int): Bitmap =
        decode(Source.OfFile(file)) { _, _ -> Size(targetWidth, targetHeight) }

    /** The whole photo with its shorter side at most [shortEdge] pixels. */
    fun small(file: File, shortEdge: Int): Bitmap =
        decode(Source.OfFile(file)) { width, height -> DecodePlanner.coverBox(width, height, shortEdge) }

    fun small(bytes: ByteArray, shortEdge: Int): Bitmap =
        decode(Source.OfBytes(bytes)) { width, height -> DecodePlanner.coverBox(width, height, shortEdge) }

    /** The small preview a camera stores in front of the photo. */
    class Embedded(
        val bitmap: Bitmap,
        /** It certainly shows the whole photo as it is now: an editor may leave an outdated preview behind. */
        val sameShape: Boolean,
    )

    /** Finds the preview in [start], the beginning of a photo file; null when there is none. */
    fun embedded(start: ByteArray): Embedded? {
        val source = Source.OfBytes(start)
        val exif = try {
            source.exif()
        } catch (_: Exception) {
            return null
        }
        val stored = try {
            exif.thumbnailBitmap
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } ?: return null
        // Previews are often 4:3 with black bars around a photo of another shape; cut the bars off.
        val bounds = source.bounds()
        val crop = bounds?.let { DecodePlanner.cropToShape(stored.width, stored.height, it.width, it.height) }
        val sameShape = crop == Size(stored.width, stored.height)
        val preview = if (crop == null || sameShape) stored else {
            Bitmap.createBitmap(stored, (stored.width - crop.width) / 2, (stored.height - crop.height) / 2, crop.width, crop.height)
        }
        val orientation = exif.orientation()
        val transposed = orientation in TRANSPOSING
        val out = if (transposed) Size(preview.height, preview.width) else Size(preview.width, preview.height)
        return Embedded(draw(preview, orientation, out), sameShape)
    }

    private fun decode(source: Source, target: (width: Int, height: Int) -> Size): Bitmap {
        val bounds = source.bounds() ?: throw PhotoDecodeException("Not a decodable image")
        val orientation = try {
            source.exif().orientation()
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL // unreadable metadata must not block a decodable image
        }
        val transposed = orientation in TRANSPOSING
        val box = if (transposed) target(bounds.height, bounds.width) else target(bounds.width, bounds.height)
        val plan = DecodePlanner.plan(bounds.width, bounds.height, transposed, box.width, box.height, MAX_EDGE, MAX_DECODE_PIXELS)
        val decoded = try {
            source.decode(BitmapFactory.Options().apply { inSampleSize = plan.sampleSize })
        } catch (e: OutOfMemoryError) {
            throw PhotoDecodeException("Image is too large to decode", e)
        } ?: throw PhotoDecodeException("Image data is corrupt")

        val orientedWidth = if (transposed) decoded.height else decoded.width
        val orientedHeight = if (transposed) decoded.width else decoded.height
        // The box is the output size. Only when the pixel budget forced a smaller decode do we fit again.
        val out = if (orientedWidth >= plan.boxWidth && orientedHeight >= plan.boxHeight) {
            Size(plan.boxWidth, plan.boxHeight)
        } else {
            DecodePlanner.fitWithin(orientedWidth, orientedHeight, plan.boxWidth, plan.boxHeight)
        }
        return draw(decoded, orientation, out)
    }

    /** Turns [image] upright and scales it to exactly [out]. Recycles [image] when it returns another bitmap. */
    private fun draw(image: Bitmap, orientation: Int, out: Size): Bitmap {
        val matrix = orientationMatrix(orientation)
        if (matrix.isIdentity && out.width == image.width && out.height == image.height) return image

        // Orient, move back to the origin, then scale to the exact output size in one draw.
        val mapped = RectF(0f, 0f, image.width.toFloat(), image.height.toFloat())
        matrix.mapRect(mapped)
        matrix.postTranslate(-mapped.left, -mapped.top)
        matrix.postScale(out.width / mapped.width(), out.height / mapped.height())
        val result = try {
            createBitmap(out.width, out.height)
        } catch (e: OutOfMemoryError) {
            image.recycle()
            throw PhotoDecodeException("Image is too large to decode", e)
        }
        Canvas(result).drawBitmap(image, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        image.recycle()
        return result
    }

    private fun ExifInterface.orientation(): Int =
        getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)

    private fun orientationMatrix(orientation: Int): Matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> { setRotate(180f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
        }
    }

    private val TRANSPOSING = setOf(
        ExifInterface.ORIENTATION_ROTATE_90,
        ExifInterface.ORIENTATION_ROTATE_270,
        ExifInterface.ORIENTATION_TRANSPOSE,
        ExifInterface.ORIENTATION_TRANSVERSE,
    )

    private sealed interface Source {
        fun decode(options: BitmapFactory.Options): Bitmap?
        fun exif(): ExifInterface

        /** Size as stored, before EXIF orientation; null when the data does not say. */
        fun bounds(): Size? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            decode(options)
            return if (options.outWidth > 0 && options.outHeight > 0) Size(options.outWidth, options.outHeight) else null
        }

        class OfFile(private val file: File) : Source {
            override fun decode(options: BitmapFactory.Options): Bitmap? = BitmapFactory.decodeFile(file.path, options)
            override fun exif() = ExifInterface(file)
        }

        class OfBytes(private val bytes: ByteArray) : Source {
            override fun decode(options: BitmapFactory.Options): Bitmap? =
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            override fun exif() = ExifInterface(ByteArrayInputStream(bytes))
        }
    }
}

/** The shorter side, whichever it is. */
internal val Bitmap.shortEdge: Int get() = min(width, height)
