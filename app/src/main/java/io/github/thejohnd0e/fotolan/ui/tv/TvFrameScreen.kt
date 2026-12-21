package io.github.thejohnd0e.fotolan.ui.tv

import io.github.thejohnd0e.fotolan.ui.folderTitle
import io.github.thejohnd0e.fotolan.ui.PlayFlash
import io.github.thejohnd0e.fotolan.ui.Flash
import io.github.thejohnd0e.fotolan.library.FolderRef
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import android.graphics.Bitmap
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.frame.FrameState
import io.github.thejohnd0e.fotolan.frame.FrameStop
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.failureMessage

/**
 * Full-screen slideshow. OK pauses it and shows where it is; OK again goes on. Keeps the screen on
 * only while it is playing, and ends when the app leaves the foreground (it does not resume by
 * itself). Back is handled by the screen host.
 */
@Composable
fun TvFrameScreen(app: FotoLanApp, folder: FolderRef) {
    val state by app.frame.state.collectAsStateWithLifecycle()
    val paused by app.frame.paused.collectAsStateWithLifecycle()
    val playing = (state is FrameState.Starting || state is FrameState.Showing) && !paused
    var flash by remember { mutableStateOf<Flash?>(null) }

    val view = LocalView.current
    DisposableEffect(view, playing) {
        view.keepScreenOn = playing
        onDispose { view.keepScreenOn = false }
    }
    val activity = LocalActivity.current
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (activity?.isChangingConfigurations != true) app.navigator.back()
    }
    LaunchedEffect(state) {
        (state as? FrameState.Stopped<Bitmap>)?.let(app.navigator::frameStopped)
    }

    val image: Bitmap? = when (val s = state) {
        is FrameState.Showing -> s.image
        is FrameState.Stopped -> s.lastImage
        else -> null
    }
    val rootFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        try {
            rootFocus.requestFocus()
        } catch (_: IllegalStateException) {
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag(TestTags.FRAME)
            .focusRequester(rootFocus)
            .onKeyEvent { event ->
                val ok = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (!ok || event.type != KeyEventType.KeyDown || state !is FrameState.Showing) return@onKeyEvent false
                if (event.nativeKeyEvent.repeatCount == 0) {
                    flash = Flash(play = paused)
                    if (paused) app.frame.resume() else app.frame.pause()
                }
                true
            }
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(targetState = image, label = "slide") { bitmap ->
            if (bitmap != null) {
                val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                Image(imageBitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
        }
        if (state is FrameState.Starting) Text(stringResource(R.string.loading), color = Color.White)
        PlayFlash(flash)
        if (paused) PausedCaption(folderTitle(app, folder), (state as? FrameState.Showing<Bitmap>)?.photo?.name)
        (state as? FrameState.Stopped<Bitmap>)?.let { stopped -> StoppedPanel(app, stopped.reason) }
    }
}

@Composable
private fun PausedCaption(folder: String, photo: String?) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
        Row(
            Modifier.fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 48.dp, vertical = 16.dp).testTag(TestTags.FRAME_PAUSED),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(folder, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (photo != null) Text(photo, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(stringResource(R.string.frame_paused) + "  ·  " + stringResource(R.string.frame_ok_resume), color = Color.White)
        }
    }
}

@Composable
private fun StoppedPanel(app: FotoLanApp, reason: FrameStop) {
    val retryFocus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Color(0xCC000000))
                .padding(horizontal = 48.dp, vertical = 24.dp),
        ) {
            Text(frameStopMessage(reason), color = Color.White)
            Spacer(Modifier.size(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = app.frame::retry,
                    modifier = Modifier.focusRequester(retryFocus).testTag(TestTags.FRAME_RETRY),
                ) { Text(stringResource(R.string.retry)) }
                Button(onClick = { app.navigator.back() }) { Text(stringResource(R.string.frame_exit)) }
            }
        }
    }
    LaunchedEffect(reason) {
        withFrameNanos { }
        try {
            retryFocus.requestFocus()
        } catch (_: IllegalStateException) {
        }
    }
}

@Composable
fun frameStopMessage(reason: FrameStop): String = when (reason) {
    is FrameStop.Library -> failureMessage(reason.failure)
    FrameStop.NoPhotos -> stringResource(R.string.frame_no_photos)
    FrameStop.AllUnreadable -> stringResource(R.string.frame_all_unreadable)
}
