package io.github.thejohnd0e.fotolan.browse

/** How often a folder on screen is listed again by itself, in seconds. */
object AutoRefresh {
    val CHOICES = listOf(3, 10, 30, 60, 300)

    /** Every time the whole folder is listed, so not more often than this. */
    const val MIN_SECONDS = 3
    const val MAX_SECONDS = 24 * 60 * 60
    val RANGE = MIN_SECONDS..MAX_SECONDS

    /** Where choosing a time of one's own starts from. */
    const val CUSTOM_START = 120

    /** What was typed as so many seconds or minutes; null if it is not a number in [RANGE]. */
    fun parse(text: String, minutes: Boolean): Int? {
        val number = text.trim().toLongOrNull() ?: return null
        if (number !in 0..MAX_SECONDS) return null
        return (number * if (minutes) 60 else 1).takeIf { it in RANGE }?.toInt()
    }

    /** The steps of a remote: fine for short times, coarse for long ones. */
    private val STEPS: List<Int> =
        (3..9) + (10..55 step 5) + (1..10).map { it * 60 } + (15..60 step 5).map { it * 60 } + (90..24 * 60 step 30).map { it * 60 }

    fun longer(seconds: Int): Int = STEPS.firstOrNull { it > seconds } ?: MAX_SECONDS

    fun shorter(seconds: Int): Int = STEPS.lastOrNull { it < seconds } ?: MIN_SECONDS
}
