package io.github.thejohnd0e.fotolan.ui.touch

import android.graphics.Bitmap
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.frame.FrameState
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.folderTitle
import io.github.thejohnd0e.fotolan.ui.tv.frameStopMessage
import kotlinx.coroutines.delay

/**
 * The slideshow on a phone or tablet: the photos alone, full screen. A tap pauses it and shows the way
 * back; the next tap, or the play button, goes on. Ends when the app leaves the screen.
 */
@Composable
internal fun TouchFrameScreen(app: FotoLanApp, folder: FolderRef) {
    val state by app.frame.state.collectAsStateWithLifecycle()
    val paused by app.frame.paused.collectAsStateWithLifecycle()
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val running = state is FrameState.Starting || state is FrameState.Showing
    val view = LocalView.current
    DisposableEffect(view, running, paused) {
        view.keepScreenOn = running && !paused
        onDispose { view.keepScreenOn = false }
    }
    HideSystemBars(hidden = !paused)
    val activity = LocalActivity.current
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (activity?.isChangingConfigurations != true) app.navigator.back()
    }

    val image: Bitmap? = when (val s = state) {
        is FrameState.Showing -> s.image
        is FrameState.Stopped -> s.lastImage
        else -> null
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag(TestTags.FRAME)
            .pointerInput(Unit) {
                detectTapGestures {
                    if (app.frame.paused.value) app.frame.resume() else app.frame.pause()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(targetState = image, label = "slide") { bitmap ->
            if (bitmap != null) {
                val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                Image(imageBitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
        }
        if (state is FrameState.Starting) CircularProgressIndicator(color = Color.White)
        TapHint(visible = state is FrameState.Showing && !paused)
        if (paused) PausedControls(app, folder, onSettings = { settingsOpen = true }, photo = (state as? FrameState.Showing<Bitmap>)?.photo?.name)
        if (settingsOpen) SlideshowSheet(app) { settingsOpen = false }
        (state as? FrameState.Stopped<Bitmap>)?.let { stopped -> StoppedPanel(app, frameStopMessage(stopped.reason)) }
    }
}

/** Says once, for a few seconds, how to stop: nothing else is on the screen. */
@Composable
private fun TapHint(visible: Boolean) {
    var shown by rememberSaveable { mutableStateOf(false) }
    var showing by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (!visible || shown) return@LaunchedEffect
        shown = true
        showing = true
        delay(3_000)
        showing = false
    }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 32.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(showing, enter = fadeIn(), exit = fadeOut()) {
            Text(
                stringResource(R.string.frame_tap_hint),
                color = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun PausedControls(app: FotoLanApp, folder: FolderRef, photo: String?, onSettings: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(Color(0x99000000)).statusBarsPadding().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { app.navigator.back() }) {
                Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back), tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text(folderTitle(app, folder), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (photo != null) {
                    Text(
                        photo,
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            LabeledAction(
                R.drawable.ic_settings,
                stringResource(R.string.settings),
                onClick = onSettings,
                color = Color.White,
                modifier = Modifier.testTag(TestTags.VIEWER_SETTINGS),
            )
        }
        FilledIconButton(
            onClick = app.frame::resume,
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xCC000000), contentColor = Color.White),
            modifier = Modifier.align(Alignment.Center).size(80.dp).testTag(TestTags.FRAME_PLAY),
        ) {
            Icon(painterResource(R.drawable.ic_play), contentDescription = stringResource(R.string.frame_resume), modifier = Modifier.size(44.dp))
        }
    }
}

@Composable
private fun StoppedPanel(app: FotoLanApp, message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Color(0xCC000000))
                .navigationBarsPadding()
                .padding(24.dp),
        ) {
            Text(message, color = Color.White)
            Spacer(Modifier.size(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = app.frame::retry, modifier = Modifier.testTag(TestTags.FRAME_RETRY)) { Text(stringResource(R.string.retry)) }
                OutlinedButton(onClick = { app.navigator.back() }) { Text(stringResource(R.string.frame_exit), color = Color.White) }
            }
        }
    }
}
