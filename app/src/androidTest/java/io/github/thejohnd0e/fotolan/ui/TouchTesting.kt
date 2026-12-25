package io.github.thejohnd0e.fotolan.ui

import android.app.Activity
import android.view.View
import android.view.ViewGroup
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

/** Whether anything on screen keeps it from going dark. Call it on the UI thread. */
internal fun Activity.keepsScreenOn(): Boolean {
    fun View.any(): Boolean = keepScreenOn || (this is ViewGroup && (0 until childCount).any { getChildAt(it).any() })
    return window.decorView.any()
}
