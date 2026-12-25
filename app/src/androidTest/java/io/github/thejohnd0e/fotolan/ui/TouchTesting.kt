package io.github.thejohnd0e.fotolan.ui

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo

/** Taps an action of a folder. On a phone these are in a row that scrolls; a wide screen has room for all of them. */
internal fun SemanticsNodeInteraction.performTapInBar() {
    try {
        performScrollTo()
    } catch (_: AssertionError) {
        // nothing to scroll
    }
    performClick()
}
