package io.github.thejohnd0e.fotolan.ui.touch

import androidx.compose.foundation.layout.widthIn
import io.github.thejohnd0e.fotolan.ui.addServerViewModel
import io.github.thejohnd0e.fotolan.ui.AddServerContent
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import android.graphics.Bitmap
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clip
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.thejohnd0e.fotolan.frame.FrameStop
import io.github.thejohnd0e.fotolan.ui.tv.frameStopMessage
import io.github.thejohnd0e.fotolan.viewer.ViewerState
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thejohnd0e.fotolan.AppDependencies
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.ui.BrandDarkColors
import io.github.thejohnd0e.fotolan.ui.BrandLightColors
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.ui.FollowNewPhotos
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.autoRefresh
import io.github.thejohnd0e.fotolan.ui.viewerCaption
import io.github.thejohnd0e.fotolan.ui.Screen
import io.github.thejohnd0e.fotolan.ui.ScreenHost
import io.github.thejohnd0e.fotolan.ui.ShareFormContent
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.TrashContent
import io.github.thejohnd0e.fotolan.ui.DeletionTimeout
import io.github.thejohnd0e.fotolan.ui.deletionMessage
import io.github.thejohnd0e.fotolan.viewer.Deletion
import io.github.thejohnd0e.fotolan.ui.photoErrorMessage
import io.github.thejohnd0e.fotolan.ui.Flash
import io.github.thejohnd0e.fotolan.ui.KeepScreenOn
import io.github.thejohnd0e.fotolan.ui.PlayFlash
import io.github.thejohnd0e.fotolan.ui.rememberFotoLanApp
import io.github.thejohnd0e.fotolan.ui.shareFormViewModel
import io.github.thejohnd0e.fotolan.ui.AboutContent
import io.github.thejohnd0e.fotolan.ui.UpdateOfferDialog
import io.github.thejohnd0e.fotolan.viewer.ImageState

/** Phone and tablet interface. */
@Composable
fun TouchRoot(deps: AppDependencies) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) BrandDarkColors else BrandLightColors) {
        Surface(Modifier.fillMaxSize()) {
            val app = rememberFotoLanApp(deps)
            ScreenHost(app) { screen ->
                when (screen) {
                    Screen.Home -> {
                        TouchHomeScreen(app)
                        UpdateOfferDialog(app)
                    }
                    Screen.About -> AboutScreen(app)
                    is Screen.EditShare -> ShareFormScreen(app, screen)
                    is Screen.AddServer -> AddServerScreen(app, screen)
                    is Screen.Trash -> TrashScreen(app, screen)
                    is Screen.Folder -> TouchFolderScreen(app, screen.folder)
                    is Screen.Viewer -> ViewerScreen(app, screen.folder)
                    is Screen.Frame -> TouchFrameScreen(app, screen.folder)
                }
            }
        }
    }
}

@Composable
private fun AddServerScreen(app: FotoLanApp, screen: Screen.AddServer) {
    val vm = addServerViewModel(app, screen)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 8.dp)) {
        IconButton(onClick = { if (!vm.back()) app.navigator.back() }) {
            Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
        }
        Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.TopCenter) {
            AddServerContent(app, screen)
        }
    }
}

@Composable
private fun AboutScreen(app: FotoLanApp) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 8.dp)) {
        IconButton(onClick = { app.navigator.back() }) {
            Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
        }
        Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.TopCenter) {
            AboutContent(app)
        }
    }
}

@Composable
private fun TrashScreen(app: FotoLanApp, screen: Screen.Trash) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 8.dp)) {
        IconButton(onClick = { app.navigator.back() }) {
            Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
        }
        Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.TopCenter) {
            TrashContent(app, screen)
        }
    }
}

@Composable
private fun ShareFormScreen(app: FotoLanApp, screen: Screen.EditShare) {
    val vm = shareFormViewModel(app, screen)
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) app.shareFormDone(screen.id, state.saved) }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.TopCenter) {
        if (!state.loaded) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        } else {
            ShareFormContent(
                state = state,
                onChange = vm::update,
                onSave = vm::save,
                onCancel = { app.navigator.back() },
                onDelete = vm::delete,
            )
        }
    }
}

/**
 * The photos of one folder, like a video player. A swipe pages, a tap hides or shows the buttons, a
 * pinch or a double tap zooms. "Slideshow" makes the photos change by themselves from the one on
 * screen and hides the buttons; a tap brings them back, "Pause" holds the photo.
 */
@Composable
private fun ViewerScreen(app: FotoLanApp, folder: FolderRef) {
    val current by app.viewer.state.collectAsStateWithLifecycle()
    val deletion by app.viewer.deletion.collectAsStateWithLifecycle()
    DeletionTimeout(app, deletion)
    val zoom = remember(current?.photo) { PhotoZoom() }
    val auto = autoRefresh(app, folder)
    // A photo that is looked at closely, or about to be put back, is not taken away.
    FollowNewPhotos(app, folder, auto, hold = zoom.zoomed || current?.playing == true || deletion != null)
    KeepScreenOn(auto != null || current?.playing == true) // the screen does not go dark while waiting for new photos
    val state = current ?: return NoPhotosLeft(app, deletion)
    var controls by rememberSaveable { mutableStateOf(true) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var flash by remember { mutableStateOf<Flash?>(null) }
    HideSystemBars(!controls)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { app.viewer.pause() }
    val position = stringResource(R.string.viewer_position, state.index + 1, state.photos.size)
    val toggle = {
        val play = app.viewer.state.value?.playing != true
        app.viewer.toggle()
        flash = Flash(play)
        controls = !play
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag(TestTags.VIEWER)
            .semantics { stateDescription = position }
            .zoomGestures(zoom, onZoomStart = app.viewer::pause)
            .pointerInput(zoom) {
                detectTapGestures(
                    onTap = { controls = !controls },
                    onDoubleTap = {
                        zoom.toggle(it, size)
                        if (zoom.zoomed) app.viewer.pause()
                    },
                )
            },
    ) {
        // A deleted or restored photo or another order changes the list: the pager starts afresh on the photo shown.
        if (state.playing) PlayingPhoto(app, state) else key(state.photos) { PagedPhotos(app, state, zoom) }
        PlayFlash(flash)
        if (controls) {
            Row(
                Modifier.fillMaxWidth().background(Color(0x99000000)).statusBarsPadding().padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { app.navigator.back() }) {
                    Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back), tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(state.photo.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        viewerCaption(app, position, auto),
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag(TestTags.VIEWER_POSITION),
                    )
                }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
            state.stop?.let { stop -> ViewerStopped(stop, onRetry = app.viewer::retry) }
            deletion?.let { DeletionBar(it, onUndo = app.viewer::undo) }
            if (controls) {
                PlayerButtons(
                    app,
                    state.playing,
                    canPlay = state.photos.size > 1,
                    onToggle = toggle,
                    onSettings = { settingsOpen = true },
                    onDelete = if (app.viewer.canDelete) app.viewer::delete else null,
                    deleting = deletion is Deletion.Working || deletion is Deletion.Undoing,
                )
            }
        }
    }
    if (settingsOpen) SlideshowSheet(app) { settingsOpen = false }
}

/** Swipe paging; only the photo on screen is loaded. */
@Composable
private fun PagedPhotos(app: FotoLanApp, state: ViewerState<Bitmap>, zoom: PhotoZoom) {
    val pager = rememberPagerState(initialPage = state.index) { state.photos.size }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect(app.viewer::select) }
    HorizontalPager(
        state = pager,
        key = { state.photos[it].name },
        userScrollEnabled = !zoom.zoomed,
        modifier = Modifier.fillMaxSize(),
    ) { page ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (page == state.index) {
                PhotoContent(state.image, state.photo.name, onRetry = app.viewer::retry, modifier = Modifier.zoomedBy(zoom))
            } else {
                CircularProgressIndicator(color = Color.White)
            }
        }
    }
}

/** While playing, photos fade into each other; a swipe still goes to the next or previous one. */
@Composable
private fun PlayingPhoto(app: FotoLanApp, state: ViewerState<Bitmap>) {
    var last by remember { mutableStateOf<Bitmap?>(null) }
    (state.image as? ImageState.Ready)?.let { last = it.image }
    var dragged by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragEnd = {
                        val threshold = 48.dp.toPx()
                        if (dragged < -threshold) app.viewer.next() else if (dragged > threshold) app.viewer.previous()
                    },
                ) { _, amount -> dragged += amount }
            },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(targetState = last, label = "slide") { bitmap ->
            if (bitmap != null) {
                val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                Image(imageBitmap, contentDescription = state.photo.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
        }
        when (val image = state.image) {
            ImageState.Loading -> CircularProgressIndicator(color = Color.White)
            is ImageState.Failed -> PhotoContent(image, state.photo.name, onRetry = app.viewer::retry)
            is ImageState.Ready -> Unit
        }
    }
}

/** What can be done with the photo and the folder, each by name under its icon. */
@Composable
private fun PlayerButtons(
    app: FotoLanApp,
    playing: Boolean,
    canPlay: Boolean,
    onToggle: () -> Unit,
    onSettings: () -> Unit,
    onDelete: (() -> Unit)?,
    deleting: Boolean,
) {
    Box(
        Modifier.fillMaxWidth().background(Color(0x99000000)).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
            val each = Modifier.weight(1f)
            if (canPlay) {
                PhotoAction(
                    if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                    stringResource(if (playing) R.string.viewer_pause else R.string.frame_start),
                    onClick = onToggle,
                    modifier = each.testTag(TestTags.VIEWER_PLAY),
                )
                PhotoOrderMenu(app, each) { _, open ->
                    PhotoAction(
                        R.drawable.ic_sort,
                        stringResource(R.string.photo_order),
                        onClick = open,
                        modifier = Modifier.fillMaxWidth().testTag(TestTags.PHOTO_ORDER),
                    )
                }
            }
            PhotoAction(
                R.drawable.ic_settings,
                stringResource(R.string.settings),
                onClick = onSettings,
                modifier = each.testTag(TestTags.VIEWER_SETTINGS),
            )
            if (onDelete != null) {
                PhotoAction(
                    R.drawable.ic_delete,
                    stringResource(R.string.delete_photo),
                    onClick = onDelete,
                    enabled = !deleting,
                    modifier = each.testTag(TestTags.VIEWER_DELETE),
                )
            }
        }
    }
}

/** "Deleted · Undo", or what is going on, or why it failed. */
@Composable
private fun DeletionBar(deletion: Deletion, onUndo: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xCC000000)).padding(horizontal = 16.dp, vertical = 4.dp).testTag(TestTags.VIEWER_DELETION),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            deletionMessage(deletion),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        if (deletion is Deletion.Done) {
            TextButton(onClick = onUndo, modifier = Modifier.testTag(TestTags.VIEWER_UNDO)) { Text(stringResource(R.string.undo)) }
        }
    }
}

/** The last photo of the folder was deleted: undo, or go back. */
@Composable
private fun NoPhotosLeft(app: FotoLanApp, deletion: Deletion?) {
    Column(
        Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(24.dp).testTag(TestTags.VIEWER),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.viewer_empty), color = Color.White, textAlign = TextAlign.Center)
        Spacer(Modifier.size(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (deletion is Deletion.Done) {
                Button(onClick = app.viewer::undo, modifier = Modifier.testTag(TestTags.VIEWER_UNDO)) { Text(stringResource(R.string.undo)) }
            }
            OutlinedButton(onClick = { app.navigator.back() }) { Text(stringResource(R.string.back), color = Color.White) }
        }
        if (deletion != null && deletion !is Deletion.Done) {
            Spacer(Modifier.size(12.dp))
            Text(deletionMessage(deletion), color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ViewerStopped(stop: FrameStop, onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xCC000000)).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.viewer_stopped, frameStopMessage(stop)), color = Color.White, modifier = Modifier.weight(1f))
        TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}

/** Hides the status and navigation bars while [hidden]; restores them when the screen is left. */
@Composable
internal fun HideSystemBars(hidden: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(window, hidden) {
        val controller = WindowCompat.getInsetsController(window, view)
        if (hidden) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { if (hidden) controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
private fun PhotoContent(image: ImageState<Bitmap>, name: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    when (image) {
        ImageState.Loading -> CircularProgressIndicator(color = Color.White)
        is ImageState.Ready -> {
            val bitmap = remember(image.image) { image.image.asImageBitmap() }
            Image(bitmap, contentDescription = name, contentScale = ContentScale.Fit, modifier = modifier.fillMaxSize())
        }
        is ImageState.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            Text(photoErrorMessage(image.error), color = Color.White, textAlign = TextAlign.Center)
            Spacer(Modifier.size(16.dp))
            Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}
