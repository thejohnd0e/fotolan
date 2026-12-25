package io.github.thejohnd0e.fotolan.ui.tv

import io.github.thejohnd0e.fotolan.ui.AboutContent
import io.github.thejohnd0e.fotolan.ui.UpdateOfferDialog
import io.github.thejohnd0e.fotolan.ui.AddServerContent
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import android.graphics.Bitmap
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import io.github.thejohnd0e.fotolan.viewer.ViewerState
import io.github.thejohnd0e.fotolan.ui.PlayFlash
import io.github.thejohnd0e.fotolan.ui.KeepScreenOn
import io.github.thejohnd0e.fotolan.ui.Flash
import io.github.thejohnd0e.fotolan.settings.SlideshowSettings
import androidx.tv.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.tv.material3.Button
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.Crossfade
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme as M3Theme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import io.github.thejohnd0e.fotolan.AppDependencies
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.ui.Brand
import io.github.thejohnd0e.fotolan.ui.BrandDarkColors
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
import io.github.thejohnd0e.fotolan.ui.photoOrderName
import io.github.thejohnd0e.fotolan.browse.PhotoOrder
import io.github.thejohnd0e.fotolan.ui.rememberFotoLanApp
import io.github.thejohnd0e.fotolan.ui.shareFormViewModel
import io.github.thejohnd0e.fotolan.ui.windowViewport
import io.github.thejohnd0e.fotolan.viewer.ImageState
import kotlinx.coroutines.flow.first

/** TV interface: everything works with the D-pad, OK and Back. */
@Composable
fun TvRoot(deps: AppDependencies, freshLaunch: Boolean = false) {
    MaterialTheme(colorScheme = TvColors) {
        Surface(Modifier.fillMaxSize()) {
            val app = rememberFotoLanApp(deps)
            val viewport = windowViewport()
            LaunchedEffect(Unit) {
                // Startup slideshow: only on a fresh launch (not rotation or a return from background).
                if (freshLaunch) app.navigator.launchStartup(deps.frameSettings.startupFolder.first(), viewport)
            }
            ScreenHost(app) { screen ->
                when (screen) {
                    Screen.Home -> {
                        TvHomeScreen(app)
                        M3Theme(colorScheme = BrandDarkColors) { UpdateOfferDialog(app, tv = true) }
                    }
                    Screen.About -> AboutScreen(app)
                    is Screen.EditShare -> ShareFormScreen(app, screen)
                    is Screen.AddServer -> AddServerScreen(app, screen)
                    is Screen.Trash -> TrashScreen(app, screen)
                    is Screen.Folder -> TvFolderScreen(app, screen.folder)
                    is Screen.Viewer -> ViewerScreen(app, screen.folder)
                    is Screen.Frame -> TvFrameScreen(app, screen.folder)
                }
            }
        }
    }
}

/** TVs may cut off the edges of the picture. */
internal val ScreenPadding = PaddingValues(horizontal = 48.dp, vertical = 27.dp)

private val TvColors = darkColorScheme(
    primary = Brand.Silver,
    onPrimary = Brand.Ink,
    background = Brand.Ink,
    onBackground = Brand.Silver,
    surface = Brand.Ink,
    onSurface = Brand.Silver,
    surfaceVariant = Brand.SurfaceHigh,
    onSurfaceVariant = Brand.Muted,
    inverseSurface = Brand.Silver,
    inverseOnSurface = Brand.Ink,
    error = Brand.Error,
    onError = Brand.Ink,
)

/** Requests focus once the target is composed and laid out. */
@Composable
internal fun RequestFocusOnShow(requester: FocusRequester, key: Any?) {
    LaunchedEffect(key) {
        withFrameNanos { }
        requestFocusSafely(requester)
    }
}

@Composable
private fun AddServerScreen(app: FotoLanApp, screen: Screen.AddServer) {
    M3Theme(colorScheme = BrandDarkColors) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().padding(ScreenPadding), contentAlignment = Alignment.TopCenter) {
                AddServerContent(app, screen, focusFirst = true)
            }
        }
    }
}

@Composable
private fun AboutScreen(app: FotoLanApp) {
    M3Theme(colorScheme = BrandDarkColors) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().padding(ScreenPadding), contentAlignment = Alignment.TopCenter) {
                AboutContent(app, focusFirst = true)
            }
        }
    }
}

@Composable
private fun TrashScreen(app: FotoLanApp, screen: Screen.Trash) {
    M3Theme(colorScheme = BrandDarkColors) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().padding(ScreenPadding), contentAlignment = Alignment.TopCenter) {
                TrashContent(app, screen, focusFirst = true)
            }
        }
    }
}

@Composable
private fun ShareFormScreen(app: FotoLanApp, screen: Screen.EditShare) {
    val vm = shareFormViewModel(app, screen)
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) app.shareFormDone(screen.id, state.saved) }
    // The form uses Material 3 text fields; give them a dark Material 3 theme to match the TV surface.
    M3Theme(colorScheme = BrandDarkColors) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().padding(ScreenPadding), contentAlignment = Alignment.TopCenter) {
                if (state.loaded) {
                    ShareFormContent(
                        state = state,
                        onChange = vm::update,
                        onSave = vm::save,
                        onCancel = { app.navigator.back() },
                        onDelete = vm::delete,
                        focusFirstField = true,
                    )
                }
            }
        }
    }
}

/**
 * The photos of one folder, like a video player on the remote: Left and Right page, OK starts or
 * pauses the slideshow from the photo on screen, Down opens its settings. The caption shows after
 * each key and hides after a few seconds.
 */
@Composable
private fun ViewerScreen(app: FotoLanApp, folder: FolderRef) {
    val current by app.viewer.state.collectAsStateWithLifecycle()
    val deletion by app.viewer.deletion.collectAsStateWithLifecycle()
    DeletionTimeout(app, deletion)
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    val auto = autoRefresh(app, folder)
    // The panel can delete the photo on screen: it must stay the same one.
    FollowNewPhotos(app, folder, auto, hold = panelOpen || current?.playing == true || deletion != null)
    // No screensaver over a photo, nor while waiting for new ones; a failure may be left to it.
    KeepScreenOn(auto != null || current?.let { it.playing || it.image !is ImageState.Failed } == true)
    val state = current ?: return NoPhotosLeft(app, deletion)
    val focus = remember { FocusRequester() }
    var flash by remember { mutableStateOf<Flash?>(null) }
    var captionAt by remember { mutableLongStateOf(0L) }
    var captionShown by remember { mutableStateOf(true) }
    LaunchedEffect(captionAt) {
        captionShown = true
        delay(CAPTION_MILLIS)
        captionShown = false
    }
    LaunchedEffect(panelOpen) {
        if (panelOpen) return@LaunchedEffect
        withFrameNanos { }
        requestFocusSafely(focus)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { app.viewer.pause() }
    BackHandler(enabled = panelOpen) { panelOpen = false }
    val position = stringResource(R.string.viewer_position, state.index + 1, state.photos.size)
    val toggle = {
        val s = app.viewer.state.value
        if (s != null && s.image is ImageState.Failed && !s.playing) {
            app.viewer.retry()
        } else if (s != null && s.photos.size > 1) {
            flash = Flash(!s.playing)
            app.viewer.toggle()
        }
        captionAt = System.nanoTime()
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag(TestTags.VIEWER)
            .semantics { stateDescription = position }
            .focusRequester(focus)
            .onKeyEvent { event ->
                // Keys of the open settings panel are its own: Left and Right move between its buttons.
                if (event.type != KeyEventType.KeyDown || panelOpen) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionRight -> app.viewer.next()
                    Key.DirectionLeft -> app.viewer.previous()
                    Key.DirectionDown -> if (state.photos.size > 1 || app.viewer.canDelete) panelOpen = true
                    Key.DirectionUp -> Unit
                    // A held button repeats; toggle once per press.
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (event.nativeKeyEvent.repeatCount == 0) {
                        if (app.viewer.deletion.value is Deletion.Done) app.viewer.undo() else toggle()
                    }
                    else -> return@onKeyEvent false
                }
                captionAt = System.nanoTime()
                true
            }
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        var last by remember { mutableStateOf<Bitmap?>(null) }
        (state.image as? ImageState.Ready)?.let { last = it.image }
        // While playing, photos fade into each other; paging by hand shows each photo at once.
        if (state.playing) {
            Crossfade(targetState = last, label = "slide") { bitmap ->
                if (bitmap != null) {
                    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                    Image(imageBitmap, contentDescription = state.photo.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
            }
        }
        when (val image = state.image) {
            ImageState.Loading -> if (last == null || !state.playing) Text(stringResource(R.string.loading), color = Color.White)
            is ImageState.Failed -> Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(photoErrorMessage(image.error), color = Color.White, textAlign = TextAlign.Center)
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.retry) + " — OK", color = Color.White.copy(alpha = 0.7f))
                }
            }
            is ImageState.Ready -> if (!state.playing) {
                val bitmap = remember(image.image) { image.image.asImageBitmap() }
                Image(bitmap, contentDescription = state.photo.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
        }
        PlayFlash(flash)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
            state.stop?.let { stop ->
                Text(
                    stringResource(R.string.viewer_stopped, frameStopMessage(stop)) + "  " + stringResource(R.string.retry) + " — OK",
                    color = Color.White,
                    modifier = Modifier.fillMaxWidth().background(Color(0xCC000000)).padding(horizontal = 48.dp, vertical = 12.dp),
                )
            }
            if (panelOpen) {
                SlideshowPanel(
                    app,
                    state.playing,
                    canPlay = state.photos.size > 1,
                    onToggle = toggle,
                    onDelete = {
                        panelOpen = false
                        app.viewer.delete()
                    },
                    onClose = { panelOpen = false },
                )
            } else if (deletion != null) {
                val d = deletion!!
                Text(
                    deletionMessage(d) + if (d is Deletion.Done) "  ·  " + stringResource(R.string.viewer_ok_undo) else "",
                    color = Color.White,
                    modifier = Modifier.fillMaxWidth().background(Color(0xCC000000)).padding(horizontal = 48.dp, vertical = 16.dp)
                        .testTag(TestTags.VIEWER_DELETION),
                )
            } else if (captionShown || state.stop != null) {
                ViewerCaption(state, viewerCaption(app, position, auto))
            }
        }
    }
}

@Composable
private fun ViewerCaption(state: ViewerState<Bitmap>, position: String) {
    Row(
        Modifier.fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 48.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(state.photo.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                position,
                color = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.testTag(TestTags.VIEWER_POSITION),
            )
        }
        if (state.photos.size > 1) {
            Text(
                stringResource(if (state.playing) R.string.viewer_ok_pause else R.string.viewer_ok_play) + "  ·  " +
                    stringResource(R.string.viewer_down_settings),
                color = Color.White.copy(alpha = 0.8f),
            )
        } else {
            Text(stringResource(R.string.viewer_down_settings), color = Color.White.copy(alpha = 0.8f))
        }
    }
}

/** Opened with Down: the slideshow switch, time per photo and order, Delete, and how the folder is sorted. Up or Back closes it. */
@Composable
private fun SlideshowPanel(
    app: FotoLanApp,
    playing: Boolean,
    canPlay: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    val settings by app.slideshow.collectAsStateWithLifecycle(initialValue = SlideshowSettings())
    val order by app.photoOrder.collectAsStateWithLifecycle(initialValue = PhotoOrder.DEFAULT)
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    RequestFocusOnShow(first, Unit)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color(0xE6000000))
            .padding(horizontal = 32.dp, vertical = 20.dp)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                    onClose()
                    true
                } else {
                    false
                }
            },
    ) {
        Text(stringResource(if (canPlay) R.string.frame_start else R.string.delete_photo), color = Color.White, modifier = Modifier.padding(start = 16.dp))
        Spacer(Modifier.size(12.dp))
        // The padding scrolls along: without it the focused button, which grows, is cut off at the ends.
        Row(Modifier.focusRow().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (canPlay) {
                Button(onClick = onToggle, modifier = Modifier.focusRequester(first).testTag(TestTags.VIEWER_PLAY)) {
                    Text(stringResource(if (playing) R.string.viewer_pause else R.string.frame_start))
                }
                Button(
                    onClick = { scope.launch { app.setSlideSeconds(settings.nextSeconds()) } },
                    modifier = Modifier.testTag(TestTags.SLIDE_TIME),
                ) { Text(stringResource(R.string.slideshow_every_button, settings.seconds)) }
                Button(
                    onClick = { scope.launch { app.setShuffle(!settings.shuffle) } },
                    modifier = Modifier.testTag(TestTags.SLIDE_ORDER),
                ) { Text(stringResource(if (settings.shuffle) R.string.slideshow_random_order else R.string.slideshow_in_order)) }
            }
            if (app.viewer.canDelete) {
                Button(
                    onClick = onDelete,
                    modifier = (if (canPlay) Modifier else Modifier.focusRequester(first)).testTag(TestTags.VIEWER_DELETE),
                ) { Text(stringResource(R.string.delete_photo)) }
            }
            if (canPlay) {
                Button(
                    onClick = { scope.launch { app.setPhotoOrder(order.next()) } },
                    modifier = Modifier.testTag(TestTags.PHOTO_ORDER),
                ) {
                    Icon(painterResource(R.drawable.ic_sort), contentDescription = stringResource(R.string.photo_order), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(photoOrderName(order))
                }
            }
        }
    }
}

/** The last photo of the folder was deleted: OK puts it back, Back leaves. */
@Composable
private fun NoPhotosLeft(app: FotoLanApp, deletion: Deletion?) {
    val focus = remember { FocusRequester() }
    RequestFocusOnShow(focus, Unit)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag(TestTags.VIEWER)
            .focusRequester(focus)
            .onKeyEvent { event ->
                val ok = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (event.type == KeyEventType.KeyDown && ok) {
                    app.viewer.undo()
                    true
                } else {
                    false
                }
            }
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.viewer_empty), color = Color.White)
            Spacer(Modifier.size(8.dp))
            val hint = when (deletion) {
                is Deletion.Done -> stringResource(R.string.viewer_ok_undo) + "  ·  " + stringResource(R.string.back)
                null -> stringResource(R.string.back)
                else -> deletionMessage(deletion)
            }
            Text(hint, color = Color.White.copy(alpha = 0.7f))
        }
    }
}

private const val CAPTION_MILLIS = 4_000L
