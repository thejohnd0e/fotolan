package io.github.thejohnd0e.fotolan.ui.touch

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs

/**
 * Zoom of the photo on screen: scale 1 shows it whole. Pinching zooms around the fingers, a drag
 * moves a zoomed photo, and the photo never leaves the screen.
 */
@Stable
class PhotoZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    val zoomed: Boolean get() = scale > 1.01f

    /** Zooms by [zoomChange] around [centroid] and moves by [pan]; positions are within [size]. */
    fun transform(centroid: Offset, pan: Offset, zoomChange: Float, size: IntSize) {
        val newScale = (scale * zoomChange).coerceIn(1f, MAX_SCALE)
        val center = Offset(size.width / 2f, size.height / 2f)
        val fromCenter = centroid - center
        // Keep the point under the fingers where it is.
        val moved = fromCenter - (fromCenter - offset) * (newScale / scale) + pan
        scale = newScale
        offset = clamp(moved, size)
    }

    /** Double tap: zooms in at [at], or back to the whole photo. */
    fun toggle(at: Offset, size: IntSize) {
        if (zoomed) return reset()
        transform(at, Offset.Zero, DOUBLE_TAP_SCALE, size)
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    private fun clamp(offset: Offset, size: IntSize): Offset {
        val maxX = (scale - 1f) * size.width / 2f
        val maxY = (scale - 1f) * size.height / 2f
        return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
    }

    private companion object {
        const val MAX_SCALE = 5f
        const val DOUBLE_TAP_SCALE = 2.5f
    }
}

/** Shows the content zoomed by [zoom]. */
fun Modifier.zoomedBy(zoom: PhotoZoom) = graphicsLayer {
    scaleX = zoom.scale
    scaleY = zoom.scale
    translationX = zoom.offset.x
    translationY = zoom.offset.y
}

/**
 * Pinch and, once zoomed, drag gestures for [zoom]. They are taken before the children see them, so a
 * pager below pages only with one finger on a photo that is not zoomed. [onZoomStart] runs when a
 * pinch begins.
 */
fun Modifier.zoomGestures(zoom: PhotoZoom, onZoomStart: () -> Unit) = pointerInput(zoom) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var pinching = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val fingers = event.changes.count { it.pressed }
            if (fingers >= 2 || zoom.zoomed) {
                val zoomChange = event.calculateZoom()
                val pan = event.calculatePan()
                if (fingers >= 2 && !pinching && abs(zoomChange - 1f) > 0.001f) {
                    pinching = true
                    onZoomStart()
                }
                if (zoomChange != 1f || pan != Offset.Zero) {
                    zoom.transform(event.calculateCentroid(useCurrent = true), pan, zoomChange, size)
                }
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}
