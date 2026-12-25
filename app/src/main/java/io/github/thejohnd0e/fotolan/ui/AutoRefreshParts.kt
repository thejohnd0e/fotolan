package io.github.thejohnd0e.fotolan.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.library.FolderRef

// Refreshing a folder by itself, for both interfaces.

/** How often [folder] refreshes by itself, in seconds; null when it does not. */
@Composable
fun autoRefresh(app: FotoLanApp, folder: FolderRef): Int? {
    val chosen by app.deps.frameSettings.autoRefresh.collectAsStateWithLifecycle(initialValue = emptyMap())
    return chosen[folder]
}

/**
 * Lists [folder] again every [seconds] for as long as this is on screen: not in the background, with the
 * screen off, or while [paused] because the list must hold still.
 */
@Composable
fun KeepRefreshed(app: FotoLanApp, folder: FolderRef, seconds: Int?, paused: Boolean) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, folder, seconds, paused) {
        if (seconds == null || paused) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { app.browse.keepUpdated(folder, seconds * 1000L) }
    }
}

/** The name of the button: what it is for while off, how often while on, and when the server does not answer. */
@Composable
fun autoRefreshLabel(app: FotoLanApp, seconds: Int?): String {
    val unanswered by app.browse.unanswered.collectAsStateWithLifecycle()
    return when {
        seconds == null -> stringResource(R.string.auto_refresh)
        unanswered -> stringResource(R.string.auto_refresh_retrying)
        else -> stringResource(R.string.auto_refresh_every, durationName(seconds))
    }
}

/** "45 s", "2 min", "1 min 30 s". */
@Composable
fun durationName(seconds: Int): String = when {
    seconds < 60 -> stringResource(R.string.slideshow_seconds, seconds)
    seconds % 60 == 0 -> stringResource(R.string.duration_minutes, seconds / 60)
    else -> stringResource(R.string.duration_minutes_seconds, seconds / 60, seconds % 60)
}
