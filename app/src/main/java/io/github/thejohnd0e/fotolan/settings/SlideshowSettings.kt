package io.github.thejohnd0e.fotolan.settings

/** How the TV slideshow plays: shuffled or by name, and how long each photo stays. */
data class SlideshowSettings(val shuffle: Boolean = true, val seconds: Int = DEFAULT_SECONDS) {
    /** The next of the offered times, wrapping around. */
    fun nextSeconds(): Int = CHOICES.firstOrNull { it > seconds } ?: CHOICES.first()

    companion object {
        const val DEFAULT_SECONDS = 5
        val CHOICES = listOf(3, 5, 10, 15, 30, 60)
    }
}
