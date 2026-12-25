package io.github.thejohnd0e.fotolan.ui.tv

import io.github.thejohnd0e.fotolan.ui.toScreenEdges
import io.github.thejohnd0e.fotolan.browse.visible
import io.github.thejohnd0e.fotolan.browse.canHideFolders
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import io.github.thejohnd0e.fotolan.ui.UNDO_MILLIS
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.browse.FolderEntry
import io.github.thejohnd0e.fotolan.browse.FolderState
import io.github.thejohnd0e.fotolan.browse.PhotoOrder
import io.github.thejohnd0e.fotolan.browse.entries
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.browse.Culling
import io.github.thejohnd0e.fotolan.ui.cullingMessage
import io.github.thejohnd0e.fotolan.ui.Brand
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.FrameOrigin
import io.github.thejohnd0e.fotolan.ui.KeepRefreshed
import io.github.thejohnd0e.fotolan.ui.KeepScreenOn
import io.github.thejohnd0e.fotolan.ui.autoRefresh
import io.github.thejohnd0e.fotolan.ui.autoRefreshLabel
import io.github.thejohnd0e.fotolan.ui.PhotoThumbnail
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.TintedIcon
import io.github.thejohnd0e.fotolan.ui.failureMessage
import io.github.thejohnd0e.fotolan.ui.folderAttempt
import io.github.thejohnd0e.fotolan.ui.folderCount
import io.github.thejohnd0e.fotolan.ui.folderPreview
import io.github.thejohnd0e.fotolan.ui.folderState
import io.github.thejohnd0e.fotolan.ui.folderTitle
import io.github.thejohnd0e.fotolan.ui.photoOrderName
import io.github.thejohnd0e.fotolan.ui.windowViewport
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One folder: its subfolders as covers, then its photos. */
@Composable
internal fun TvFolderScreen(app: FotoLanApp, folder: FolderRef) {
    var autoMenu by remember(folder) { mutableStateOf(false) }
    KeepScreenOn(autoRefresh(app, folder) != null) // somebody is watching for new photos: no screensaver
    Box(Modifier.fillMaxSize()) {
        FolderBody(app, folder, autoMenu, onAutoMenu = { autoMenu = true })
        if (autoMenu) TvAutoRefreshMenu(app, folder, onDismiss = { autoMenu = false })
    }
}

/** The folder without the menu of how often it refreshes, which is open while [autoMenu]. */
@Composable
private fun FolderBody(app: FotoLanApp, folder: FolderRef, autoMenu: Boolean, onAutoMenu: () -> Unit) {
    val state = folderState(app, folder)
    if (state is FolderState.Loaded && !state.contents.isEmpty) return FolderGrid(app, folder, state.contents, autoMenu, onAutoMenu)
    KeepRefreshed(app, folder, autoRefresh(app, folder), paused = autoMenu)
    Column(Modifier.fillMaxSize().padding(ScreenPadding)) {
        Text(folderTitle(app, folder), style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(16.dp))
        when (state) {
            is FolderState.Loaded -> EmptyPane(app, folder, autoMenu, onAutoMenu)
            is FolderState.Failed -> FailurePane(
                message = failureMessage(state.failure),
                onRetry = app.browse::retry,
                onEditShare = if (state.failure == LibraryFailure.AUTH) ({ app.navigator.editShare(folder.shareId) }) else null,
            )
            else -> {
                var slow by remember { mutableStateOf(false) } // most folders open before this could be read
                LaunchedEffect(Unit) {
                    delay(300)
                    slow = true
                }
                if (slow) Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun FolderGrid(app: FotoLanApp, folder: FolderRef, all: FolderContents, autoMenu: Boolean, onAutoMenu: () -> Unit) {
    val settings = app.deps.frameSettings
    // Known before the first frame of the grid, so that focus does not go to a folder about to be hidden.
    val showFolders = settings.showFolders.collectAsStateWithLifecycle(initialValue = null).value ?: return
    val contents = remember(all, showFolders) { all.visible(showFolders) }
    val favorites by settings.savedFolders.collectAsStateWithLifecycle(initialValue = emptyList())
    val startup by settings.startupFolder.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val viewport = windowViewport()
    val attempt = folderAttempt(app)
    val order by app.photoOrder.collectAsStateWithLifecycle(initialValue = PhotoOrder.DEFAULT)
    val refreshing by app.browse.refreshing.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf<FolderMenu?>(null) }
    var photoMenu by remember { mutableStateOf<PhotoRef?>(null) }
    val menuOpen = menu != null || photoMenu != null || autoMenu
    val auto = autoRefresh(app, folder)
    KeepRefreshed(app, folder, auto, paused = menuOpen)
    val focus = remember { TvFocus { app.browse.rememberFocus(folder, it) } }
    val culling by app.culling.state.collectAsStateWithLifecycle()
    val shown = culling?.takeIf { it.folder == folder }
    val grid = rememberLazyGridState()
    val hasPhotos = contents.photos.isNotEmpty()
    val hasGap = hasPhotos && contents.folders.isNotEmpty()

    // Give focus to what the user left here, or to the first entry; also when the focused one is gone.
    val keys = remember(contents) { contents.entries().map { it.key } }
    LaunchedEffect(keys, menuOpen) {
        fun exists(key: String?) = key == FAVORITE_ACTION || key == TRASH_ACTION || key == REFRESH_ACTION || key == AUTO_ACTION ||
            (key == FOLDERS_ACTION && all.canHideFolders) ||
            ((key == FRAME_ACTION || key == ORDER_ACTION) && hasPhotos) || key in keys
        fun index(key: String): Int { // after the header, which is 0 and has all that is not an entry
            val entry = keys.indexOf(key)
            return if (hasGap && entry >= contents.folders.size) entry + 2 else entry + 1
        }
        if (menuOpen) return@LaunchedEffect
        val current = focus.current
        if (current != null && exists(current)) {
            // New photos before the focused one may have pushed it off the screen.
            withFrameNanos { }
            if (grid.layoutInfo.visibleItemsInfo.none { it.index == index(current) }) grid.scrollToItem(index(current))
            return@LaunchedEffect
        }
        val target = app.browse.focusKey(folder)?.takeIf(::exists) ?: keys.first()
        val index = index(target)
        if (grid.layoutInfo.visibleItemsInfo.none { it.index == index }) grid.scrollToItem(index)
        focus.request(target)
    }
    /** Deletes [names] of this folder; focus then goes to the entry after the first of them, or before it. */
    fun delete(names: List<String>, key: String) {
        val at = keys.indexOf(key)
        val next = keys.drop(at + 1).firstOrNull() ?: keys.getOrNull(at - 1)
        next?.let { app.browse.rememberFocus(folder, it) }
        app.culling.delete(folder, names)
    }

    LaunchedEffect(shown) {
        if (shown is Culling.Done || shown is Culling.Failed) {
            delay(UNDO_MILLIS)
            app.culling.dismiss()
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                // Right after a deletion OK undoes it, as in the viewer; moving on ends the offer.
                if (app.culling.state.value?.folder != folder || app.culling.state.value !is Culling.Done) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (event.type == KeyEventType.KeyDown) app.culling.undo()
                        true
                    }
                    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight -> {
                        if (event.type == KeyEventType.KeyDown) app.culling.dismiss()
                        false
                    }
                    else -> false
                }
            },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(COLUMNS),
            state = grid,
            contentPadding = ScreenPadding,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().testTag(TestTags.ENTRIES),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                Header(
                    title = folderTitle(app, folder),
                    count = folderCount(all.photos.size, all.folders.size, both = true),
                    favorite = folder in favorites,
                    focus = focus,
                    onSlideshow = if (hasPhotos) {
                        { app.navigator.startFrame(folder, viewport, FrameOrigin.Folder(folder, FRAME_ACTION)) }
                    } else {
                        null
                    },
                    onFavorite = { favorite -> scope.launch { settings.setSaved(folder, favorite) } },
                    order = order.takeIf { hasPhotos },
                    onOrder = { scope.launch { app.setPhotoOrder(it) } },
                    refreshing = refreshing,
                    onRefresh = app.browse::refresh,
                    auto = autoRefreshLabel(app, auto),
                    onAuto = {
                        focus.leave()
                        onAutoMenu()
                    },
                    onTrash = { app.navigator.trash(folder.shareId) },
                    showFolders = showFolders.takeIf { all.canHideFolders },
                    onShowFolders = { scope.launch { settings.setShowFolders(it) } },
                )
            }

            items(contents.folders, key = { FolderEntry.Folder(it).key }, contentType = { "folder" }) { child ->
                val entry = FolderEntry.Folder(child)
                val preview = folderPreview(app, child, attempt)
                TvFolderCard(
                    app,
                    title = entry.name,
                    caption = folderCount(preview),
                    preview = preview,
                    attempt = attempt,
                    onClick = { app.navigator.open(folder, entry, contents, viewport) },
                    onLongClick = {
                        focus.leave()
                        menu = FolderMenu(child, entry.name)
                    },
                    modifier = focus.modifier(entry.key).testTag(TestTags.entry(entry.key)),
                    favorite = child in favorites,
                    startup = child == startup,
                    coverHeight = 96.dp,
                )
            }
            if (hasGap) item(key = "gap", span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(4.dp)) } // photos start on a new line
            items(contents.photos, key = { FolderEntry.photoKey(it) }, contentType = { "photo" }) { photo ->
                val entry = FolderEntry.Photo(photo)
                TvCard(
                    onClick = { app.navigator.open(folder, entry, contents, viewport) },
                    onLongClick = {
                        focus.leave()
                        photoMenu = photo
                    },
                    modifier = focus.modifier(entry.key)
                        .aspectRatio(4f / 3f)
                        .testTag(TestTags.entry(entry.key))
                        .semantics { contentDescription = photo.name },
                    radius = 8.dp,
                ) {
                    PhotoThumbnail(app, photo, attempt, Modifier.fillMaxSize()) { UnreadablePhoto(photo.name) }
                }
            }
        }
        menu?.let { open ->
            TvFolderMenu(
                app,
                open,
                onSlideshow = {
                    menu = null
                    app.navigator.startFrame(open.folder, viewport, FrameOrigin.Folder(folder, FolderEntry.Folder(open.folder).key))
                },
                onFavorite = { favorite ->
                    menu = null
                    scope.launch { settings.setSaved(open.folder, favorite) }
                },
                onDismiss = { menu = null },
                onDelete = {
                    menu = null
                    delete(listOf(open.folder.segments.last()), FolderEntry.Folder(open.folder).key)
                },
            )
        }
        shown?.let { CullingCaption(it, Modifier.align(Alignment.BottomStart)) }
        photoMenu?.let { photo ->
            TvPhotoMenu(
                photo.name,
                onOpen = {
                    photoMenu = null
                    app.navigator.open(folder, FolderEntry.Photo(photo), contents, viewport)
                },
                onDelete = {
                    photoMenu = null
                    delete(listOf(photo.name), FolderEntry.photoKey(photo))
                },
                onDismiss = { photoMenu = null },
            )
        }
    }
}

/**
 * The name of the folder and, below it, what can be done with it; [onSlideshow] and [order] are null
 * without photos, [showFolders] where there is no choice to hide the folders. The order button goes through the orders one by one.
 */
@Composable
private fun Header(
    title: String,
    count: String,
    favorite: Boolean,
    focus: TvFocus,
    onSlideshow: (() -> Unit)?,
    onFavorite: (favorite: Boolean) -> Unit,
    order: PhotoOrder?,
    onOrder: (PhotoOrder) -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    auto: String,
    onAuto: () -> Unit,
    onTrash: () -> Unit,
    showFolders: Boolean?,
    onShowFolders: (Boolean) -> Unit,
) {
    Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
            )
            Text(count, modifier = Modifier.alignByBaseline(), maxLines = 1, style = MaterialTheme.typography.bodyLarge, color = Brand.Muted)
        }
        // Up from any photo lands on the slideshow, not on whichever button is nearer.
        val first = focus.requester(if (onSlideshow != null) FRAME_ACTION else FAVORITE_ACTION)
        Row(
            Modifier
                .focusProperties {
                    onEnter = { if (requestedFocusDirection == FocusDirection.Up) requestFocusSafely(first) }
                    onExit = { if (requestedFocusDirection.isSideways()) cancelFocusChange() }
                }
                .focusGroup()
                // More buttons than fit: the row scrolls, to the edges of the screen.
                .toScreenEdges(48.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (onSlideshow != null) {
                Button(onClick = onSlideshow, modifier = focus.modifier(FRAME_ACTION).testTag(TestTags.FRAME_START)) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.frame_start))
                }
            }
            Button(onClick = { onFavorite(!favorite) }, modifier = focus.modifier(FAVORITE_ACTION).testTag(TestTags.FOLDER_FAVORITE)) {
                Icon(
                    painterResource(if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(stringResource(if (favorite) R.string.favorite_on else R.string.favorite_add))
            }
            if (order != null) {
                Button(onClick = { onOrder(order.next()) }, modifier = focus.modifier(ORDER_ACTION).testTag(TestTags.PHOTO_ORDER)) {
                    Icon(painterResource(R.drawable.ic_sort), contentDescription = stringResource(R.string.photo_order), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(photoOrderName(order))
                }
            }
            Button(onClick = onRefresh, modifier = focus.modifier(REFRESH_ACTION).testTag(TestTags.FOLDER_REFRESH)) {
                Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(if (refreshing) R.string.refreshing else R.string.refresh))
            }
            Button(onClick = onAuto, modifier = focus.modifier(AUTO_ACTION).testTag(TestTags.AUTO_REFRESH)) {
                Icon(painterResource(R.drawable.ic_autorenew), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(auto)
            }
            Button(onClick = onTrash, modifier = focus.modifier(TRASH_ACTION).testTag(TestTags.FOLDER_TRASH)) {
                Icon(painterResource(R.drawable.ic_trash), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.trash))
            }
            if (showFolders != null) {
                Button(onClick = { onShowFolders(!showFolders) }, modifier = focus.modifier(FOLDERS_ACTION).testTag(TestTags.FOLDERS_TOGGLE)) {
                    Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(if (showFolders) R.string.folders_hide else R.string.folders_show))
                }
            }
        }
    }
}

/** What was deleted here, at the bottom of the screen; right after it, "OK: undo". */
@Composable
private fun CullingCaption(culling: Culling, modifier: Modifier) {
    Text(
        cullingMessage(culling) + if (culling is Culling.Done) "  ·  " + stringResource(R.string.viewer_ok_undo) else "",
        style = MaterialTheme.typography.bodyLarge,
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth().background(Color(0xE6000000)).padding(horizontal = 48.dp, vertical = 16.dp).testTag(TestTags.CULLING),
    )
}

@Composable
private fun UnreadablePhoto(name: String) {
    Column(
        Modifier.fillMaxSize().background(Brand.Surface).padding(8.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TintedIcon(R.drawable.ic_photo, Brand.Muted, 28.dp)
        Text(
            name,
            style = MaterialTheme.typography.bodySmall,
            color = Brand.Muted,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Nothing here yet; what was just copied to the server appears after a refresh. */
@Composable
private fun EmptyPane(app: FotoLanApp, folder: FolderRef, autoMenu: Boolean, onAutoMenu: () -> Unit) {
    val refreshing by app.browse.refreshing.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val auto = remember { FocusRequester() }
    var menuSeen by remember { mutableStateOf(false) }
    Text(stringResource(R.string.browse_empty), style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = app.browse::refresh, modifier = Modifier.focusRequester(focus).testTag(TestTags.FOLDER_REFRESH)) {
            Text(stringResource(if (refreshing) R.string.refreshing else R.string.refresh))
        }
        Button(
            onClick = {
                menuSeen = true
                onAutoMenu()
            },
            modifier = Modifier.focusRequester(auto).testTag(TestTags.AUTO_REFRESH),
        ) { Text(autoRefreshLabel(app, autoRefresh(app, folder))) }
    }
    if (!autoMenu) RequestFocusOnShow(if (menuSeen) auto else focus, Unit)
}

@Composable
private fun FailurePane(message: String, onRetry: () -> Unit, onEditShare: (() -> Unit)?) {
    val focus = remember { FocusRequester() }
    Column(Modifier.fillMaxWidth()) {
        Text(message, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onRetry, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.retry)) }
            if (onEditShare != null) Button(onClick = onEditShare) { Text(stringResource(R.string.browse_edit_share)) }
        }
    }
    RequestFocusOnShow(focus, message)
}

private const val COLUMNS = 5
private const val FRAME_ACTION = "a:frame"
private const val FAVORITE_ACTION = "a:favorite"
private const val ORDER_ACTION = "a:order"
private const val REFRESH_ACTION = "a:refresh"
private const val AUTO_ACTION = "a:auto"
private const val TRASH_ACTION = "a:trash"
private const val FOLDERS_ACTION = "a:folders"

