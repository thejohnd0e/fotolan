package io.github.thejohnd0e.fotolan.frame

import io.github.thejohnd0e.fotolan.library.PhotoRef
import kotlin.random.Random

/**
 * Endless order over (shuffled, or the given order when [shuffle] is off) one folder's photos: every photo once per cycle, a fresh order each
 * cycle. At a cycle boundary the last photo actually displayed goes behind all other candidates, so
 * the first photo of a new cycle never repeats what is on screen when two or more photos exist, even
 * if the photos returned after it in the old cycle could not be shown.
 */
class ShuffleCycle(photos: List<PhotoRef>, private val random: Random, private val shuffle: Boolean = true) {
    private val photos = photos.distinct()
    private val queue = ArrayDeque<PhotoRef>()
    private var lastDisplayed: PhotoRef? = null

    /** The next photo to try, or null for an empty folder. */
    fun next(): PhotoRef? {
        if (photos.isEmpty()) return null
        if (queue.isEmpty()) refill()
        return queue.removeFirst()
    }

    /** Records that [photo] actually reached the screen. */
    fun markDisplayed(photo: PhotoRef) {
        lastDisplayed = photo
    }

    private fun refill() {
        if (!shuffle) {
            queue.addAll(photos)
            return
        }
        val order = photos.shuffled(random).toMutableList()
        val last = lastDisplayed
        if (order.size >= 2 && last != null && order.remove(last)) order.add(last)
        queue.addAll(order)
    }
}
