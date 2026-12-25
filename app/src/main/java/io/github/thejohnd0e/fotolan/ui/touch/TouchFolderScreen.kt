package io.github.thejohnd0e.fotolan.ui.touch

import io.github.thejohnd0e.fotolan.browse.visible
import io.github.thejohnd0e.fotolan.browse.canHideFolders
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Snackbar
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.selected
import io.github.thejohnd0e.fotolan.browse.Culling
import io.github.thejohnd0e.fotolan.ui.UNDO_MILLIS
import io.github.thejohnd0e.fotolan.ui.cullingMessage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.browse.FolderEntry
import io.github.thejohnd0e.fotolan.browse.FolderState
import io.github.thejohnd0e.fotolan.browse.PhotoOrder
import io.github.thejohnd0e.fotolan.browse.entries
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.FrameOrigin
import io.github.thejohnd0e.fotolan.ui.KeepRefreshed
import io.github.thejohnd0e.fotolan.ui.KeepScreenOn
import io.github.thejohnd0e.fotolan.ui.autoRefresh
import io.github.thejohnd0e.fotolan.ui.PhotoThumbnail
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.TintedIcon
import io.github.thejohnd0e.fotolan.ui.failureMessage
import io.github.thejohnd0e.fotolan.ui.folderAttempt
import io.github.thejohnd0e.fotolan.ui.folderCount
import io.github.thejohnd0e.fotolan.ui.folderPreview
import io.github.thejohnd0e.fotolan.ui.folderState
import io.github.thejohnd0e.fotolan.ui.folderTitle
import io.github.thejohnd0e.fotolan.ui.windowViewport
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One folder: its subfolders as covers, then its photos. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TouchFolderScreen(app: FotoLanApp, folder: FolderRef) {
    val state = folderState(app, folder)
    val contents = (state as? FolderState.Loaded)?.contents
    val refreshing by app.browse.refreshing.collectAsStateWithLifecycle()
    val viewport = windowViewport()
    // Photos picked by holding a finger on one, or after "Select"; meanwhile a tap picks or drops another.
    var selected by rememberSaveable(folder) { mutableStateOf(listOf<String>()) }
    LaunchedEffect(contents) {
        val names = contents?.photos?.map { it.name }?.toSet() ?: return@LaunchedEffect
        if (selected.any { it !in names }) selected = selected.filter { it in names }
    }
    // "Select" was pressed: picking goes on also while nothing is picked.
    var selecting by rememberSaveable(folder) { mutableStateOf(false) }
    val picking = selected.isNotEmpty() || (selecting && contents?.photos?.isNotEmpty() == true)
    val stopPicking = {
        selected = emptyList()
        selecting = false
    }
    BackHandler(enabled = picking) { stopPicking() }
    val auto = autoRefresh(app, folder)
    KeepRefreshed(app, folder, auto, paused = picking) // photos must not move under the finger
    KeepScreenOn(auto != null)
    val toggle: (String) -> Unit = { name -> selected = if (name in selected) selected - name else selected + name }
    val culling by app.culling.state.collectAsStateWithLifecycle()
    val shown = culling?.takeIf { it.folder == folder }
    LaunchedEffect(shown) {
        if (shown is Culling.Done || shown is Culling.Failed) {
            delay(UNDO_MILLIS)
            app.culling.dismiss()
        }
    }
    Scaffold(
        topBar = {
            if (picking) {
                SelectionBar(
                    count = selected.size,
                    onClear = stopPicking,
                    onSelectAll = { selected = contents?.photos?.map { it.name }.orEmpty() },
                )
                return@Scaffold
            }
            val labels = roomForLabels()
            val onSelect = if (contents?.photos?.isNotEmpty() == true) ({ selecting = true }) else null
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(folderTitle(app, folder), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (contents != null && !contents.isEmpty) {
                                Text(
                                    folderCount(contents.photos.size, contents.folders.size, both = true),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { app.navigator.back() }) {
                            Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
                        }
                    },
                    actions = {
                        if (labels) FolderActions(app, folder, onSelect)
                    },
                )
                // On a phone the actions keep their names in a row of their own.
                if (!labels) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp)) { FolderActions(app, folder, onSelect) }
                }
            }
        },
        snackbarHost = { shown?.let { CullingBar(it, onUndo = app.culling::undo) } },
        floatingActionButton = {
            if (selected.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = {
                        app.culling.delete(folder, selected)
                        stopPicking()
                    },
                    icon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
                    text = { Text(stringResource(R.string.delete_photo)) },
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                    modifier = Modifier.testTag(TestTags.SELECTION_DELETE),
                )
            } else if (!picking && contents != null && contents.photos.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = {
                        val origin = FrameOrigin.Folder(folder, app.browse.focusKey(folder) ?: FolderEntry.photoKey(contents.photos.first()))
                        app.navigator.startFrame(folder, viewport, origin)
                    },
                    icon = { Icon(painterResource(R.drawable.ic_play), contentDescription = null) },
                    text = { Text(stringResource(R.string.frame_start)) },
                    // The one thing to do here besides looking: it must stand out against the photos.
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag(TestTags.FRAME_START),
                )
            }
        },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        Box(
            Modifier.fillMaxSize().padding(
                start = padding.calculateStartPadding(direction),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(direction),
            ),
        ) {
            when {
                state is FolderState.Failed -> FailurePane(
                    message = failureMessage(state.failure),
                    onRetry = app.browse::retry,
                    onEditShare = if (state.failure == LibraryFailure.AUTH) ({ app.navigator.editShare(folder.shareId) }) else null,
                )
                contents == null -> SlowProgress(Modifier.align(Alignment.Center))
                else -> PullToRefreshBox(isRefreshing = refreshing, onRefresh = app.browse::refresh, modifier = Modifier.fillMaxSize()) {
                    if (contents.isEmpty) {
                        // In a list, because only something that scrolls can be pulled down.
                        val line = roomForLabels()
                        LazyColumn(Modifier.fillMaxSize().testTag(TestTags.FOLDER_EMPTY)) {
                            if (line) item { FolderLine(app, folder, folders = null, shown = true, onToggle = {}) }
                            item { Box(if (line) Modifier.fillParentMaxWidth().fillParentMaxHeight(0.8f) else Modifier.fillParentMaxSize()) { CenteredMessage(stringResource(R.string.browse_empty)) } }
                        }
                        return@PullToRefreshBox
                    }
                    // Room below the last photos for the slideshow button.
                    val button = if (contents.photos.isNotEmpty()) 88.dp else 0.dp
                    EntryGrid(app, folder, contents, state.order, bottom = padding.calculateBottomPadding() + button, picking = picking, selected = selected.toSet(), onToggle = toggle)
                }
            }
        }
    }
}

/** The order of the photos, picking several, the favourite mark and the way to the trash, by name. */
@Composable
private fun FolderActions(app: FotoLanApp, folder: FolderRef, onSelect: (() -> Unit)?) {
    PhotoOrderButton(app)
    if (onSelect != null) {
        LabeledAction(R.drawable.ic_select, stringResource(R.string.select_photo), onSelect, Modifier.testTag(TestTags.SELECT))
    }
    // On a tablet it has its place above the photos.
    if (!roomForLabels()) {
        AutoRefreshMenu(app, folder) { label, on, open ->
            LabeledAction(
                R.drawable.ic_autorenew,
                label,
                onClick = open,
                iconColor = if (on) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag(TestTags.AUTO_REFRESH),
            )
        }
    }
    FavoriteButton(app, folder)
    LabeledAction(
        R.drawable.ic_trash,
        stringResource(R.string.trash),
        onClick = { app.navigator.trash(folder.shareId) },
        modifier = Modifier.testTag(TestTags.FOLDER_TRASH),
    )
}

@Composable
private fun FavoriteButton(app: FotoLanApp, folder: FolderRef) {
    val favorites by app.deps.frameSettings.savedFolders.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val favorite = folder in favorites
    LabeledAction(
        if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline,
        stringResource(if (favorite) R.string.favorite_on else R.string.favorite_add),
        onClick = { scope.launch { app.deps.frameSettings.setSaved(folder, !favorite) } },
        iconColor = if (favorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag(TestTags.FOLDER_FAVORITE),
    )
}

@Composable
private fun EntryGrid(
    app: FotoLanApp,
    folder: FolderRef,
    contents: FolderContents,
    order: PhotoOrder,
    bottom: Dp,
    picking: Boolean,
    selected: Set<String>,
    onToggle: (String) -> Unit,
) = BoxWithConstraints {
    // Known before the first frame of the grid, so that hidden folders do not flash by.
    val showFolders = app.deps.frameSettings.showFolders.collectAsStateWithLifecycle(initialValue = null).value ?: return@BoxWithConstraints
    val folders = contents.visible(showFolders).folders
    val favorites by app.deps.frameSettings.savedFolders.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()
    val viewport = windowViewport()
    val attempt = folderAttempt(app)
    val hasLine = contents.canHideFolders || roomForLabels()
    // The grid keeps its first cell in place when others come before it. At the top that would hide the new
    // photos a refresh has just brought, and after a change of order the beginning is what is wanted.
    val before = remember { Shown(contents, order) }
    DisposableEffect(contents, order) {
        val atTop = grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0
        if (order != before.order || (contents != before.contents && atTop)) grid.requestScrollToItem(0)
        before.contents = contents
        before.order = order
        onDispose { }
    }
    // After paging in the viewer, bring the last viewed photo into view if it scrolled away.
    LaunchedEffect(Unit) {
        val entries = contents.visible(showFolders).entries()
        val entry = entries.indexOfFirst { it.key == app.browse.focusKey(folder) }
        // The line above the folders and the end of their last row are cells too.
        val hasGap = folders.isNotEmpty() && contents.photos.isNotEmpty()
        val index = if (entry < 0) entry else entry + (if (hasLine) 1 else 0) + (if (hasGap && entry >= folders.size) 1 else 0)
        if (index >= 0 && grid.layoutInfo.visibleItemsInfo.none { it.index == index }) grid.scrollToItem(index)
    }
    // Folders are wider than photos, so one grid has fine columns of which each takes a different number.
    val wide = maxWidth >= TABLET_WIDTH
    val folderColumns = (maxWidth / if (wide) 200.dp else 170.dp).toInt().coerceAtLeast(2)
    val photoColumns = (maxWidth / if (wide) 150.dp else 110.dp).toInt().coerceAtLeast(3)
    val columns = leastCommonMultiple(folderColumns, photoColumns)
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = grid,
        contentPadding = PaddingValues(bottom = bottom + 16.dp),
        modifier = Modifier.fillMaxSize().testTag(TestTags.ENTRIES),
    ) {
        if (hasLine) {
            item(key = "folders", span = { GridItemSpan(maxLineSpan) }, contentType = "line") {
                FolderLine(app, folder, contents.folders.size.takeIf { contents.canHideFolders }, showFolders) { scope.launch { app.deps.frameSettings.setShowFolders(!showFolders) } }
            }
        }
        itemsIndexed(
            folders,
            key = { _, child -> FolderEntry.Folder(child).key },
            span = { _, _ -> GridItemSpan(columns / folderColumns) },
            contentType = { _, _ -> "folder" },
        ) { index, child ->
            val entry = FolderEntry.Folder(child)
            val preview = folderPreview(app, child, attempt)
            // 16 dp at the sides and between cards; the cells themselves have no gaps. Shared out like this,
            // every card gets the same width, and no padding is negative however many columns there are.
            val column = index % folderColumns
            val sides = PaddingValues(
                start = 16.dp * (folderColumns - column) / folderColumns,
                end = 16.dp * (column + 1) / folderColumns,
                bottom = 16.dp,
            )
            Box(Modifier.padding(sides)) {
                TouchFolderCard(
                    app,
                    title = entry.name,
                    caption = folderCount(preview),
                    preview = preview,
                    attempt = attempt,
                    favorite = child in favorites,
                    onClick = { app.navigator.open(folder, entry, contents, viewport) },
                    onFavorite = { scope.launch { app.deps.frameSettings.setSaved(child, it) } },
                    onSlideshow = { app.navigator.startFrame(child, viewport, FrameOrigin.Folder(folder, entry.key)) },
                    onDelete = { app.culling.delete(folder, listOf(entry.name)) },
                    modifier = Modifier.testTag(TestTags.entry(entry.key)),
                )
            }
        }
        // Photos start on a line of their own.
        if (folders.isNotEmpty() && contents.photos.isNotEmpty()) {
            item(key = "gap", span = { GridItemSpan(maxLineSpan) }, contentType = "line") { Spacer(Modifier.fillMaxWidth()) }
        }
        items(
            contents.photos,
            key = { FolderEntry.photoKey(it) },
            span = { GridItemSpan(columns / photoColumns) },
            contentType = { "photo" },
        ) { photo ->
            val entry = FolderEntry.Photo(photo)
            val isSelected = photo.name in selected
            Box(
                Modifier
                    .padding(1.5.dp)
                    .aspectRatio(1f)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .combinedClickable(
                        onLongClickLabel = stringResource(R.string.select_photo),
                        onLongClick = { onToggle(photo.name) },
                        onClick = { if (picking) onToggle(photo.name) else app.navigator.open(folder, entry, contents, viewport) },
                    )
                    .testTag(TestTags.entry(entry.key))
                    .semantics {
                        contentDescription = photo.name
                        this.selected = isSelected
                    },
            ) {
            PhotoThumbnail(app, photo, attempt, Modifier.fillMaxSize()) {
                Column(
                    Modifier.fillMaxSize().padding(8.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TintedIcon(R.drawable.ic_photo, MaterialTheme.colorScheme.onSurfaceVariant, 28.dp)
                    Text(
                        photo.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isSelected) SelectedMark() else if (picking) UnselectedMark()
            }
        }
    }
}

/**
 * How many [folders] there are here and the button that hides or shows them, which holds for every folder; null
 * where there is no such choice. On a tablet also how often this folder refreshes by itself.
 */
@Composable
private fun FolderLine(app: FotoLanApp, folder: FolderRef, folders: Int?, shown: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (folders != null) {
            TintedIcon(R.drawable.ic_folder, colors.onSurfaceVariant, 20.dp)
            Text(folderCount(photos = 0, folders = folders, both = false), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.size(4.dp))
            FilledTonalButton(
                onClick = onToggle,
                contentPadding = PaddingValues(start = 16.dp, end = 12.dp),
                modifier = Modifier.testTag(TestTags.FOLDERS_TOGGLE),
            ) {
                Text(stringResource(if (shown) R.string.folders_hide else R.string.folders_show))
                Spacer(Modifier.size(6.dp))
                Icon(painterResource(R.drawable.ic_expand), contentDescription = null, modifier = Modifier.size(20.dp).rotate(if (shown) 180f else 0f))
            }
        }
        if (roomForLabels()) {
            Spacer(Modifier.weight(1f))
            AutoRefreshMenu(app, folder) { label, on, open ->
                FilledTonalButton(
                    onClick = open,
                    contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
                    modifier = Modifier.testTag(TestTags.AUTO_REFRESH),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_autorenew),
                        contentDescription = null,
                        tint = if (on) colors.tertiary else colors.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(label)
                }
            }
        }
    }
}

/** What the grid showed last. */
private class Shown(var contents: FolderContents, var order: PhotoOrder)

/** A picked photo: dimmed, outlined, with a tick. */
@Composable
private fun BoxScope.SelectedMark() {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.matchParentSize().background(Color(0x66000000)).border(3.dp, colors.primary))
    Box(
        Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).clip(CircleShape).background(colors.primary),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(18.dp))
    }
}

/** While photos are being picked: this one is not, a tap picks it. */
@Composable
private fun BoxScope.UnselectedMark() {
    Box(
        Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).clip(CircleShape).background(Color(0x66000000)).border(2.dp, Color.White, CircleShape),
    )
}

/** The app bar while photos are picked: how many, all of them. "Delete" takes the place of "Slideshow" below. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(count: Int, onClear: () -> Unit, onSelectAll: () -> Unit) {
    val labels = roomForLabels()
    val selectAll = @Composable {
        LabeledAction(R.drawable.ic_check, stringResource(R.string.select_all), onSelectAll, Modifier.testTag(TestTags.SELECT_ALL))
    }
    Column {
        TopAppBar(
            title = { Text(if (count == 0) stringResource(R.string.select_none) else pluralStringResource(R.plurals.selected_count, count, count)) },
            navigationIcon = {
                IconButton(onClick = onClear, modifier = Modifier.testTag(TestTags.SELECTION_CLEAR)) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.selection_clear))
                }
            },
            actions = { if (labels) selectAll() },
        )
        // As high as the folder's own bar, so that the photos stay under the finger that picks them.
        if (!labels) Row(Modifier.padding(horizontal = 6.dp)) { selectAll() }
    }
}

/** "Deleted … · Undo" at the bottom of the folder, or what is going on, or why it failed. */
@Composable
private fun CullingBar(culling: Culling, onUndo: () -> Unit) {
    Snackbar(
        modifier = Modifier.padding(12.dp).testTag(TestTags.CULLING),
        action = if (culling is Culling.Done) {
            { TextButton(onClick = onUndo, modifier = Modifier.testTag(TestTags.CULLING_UNDO)) { Text(stringResource(R.string.undo)) } }
        } else {
            null
        },
    ) { Text(cullingMessage(culling), maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

/** Most folders open before a spinner could be noticed; show it only when one takes longer. */
@Composable
private fun SlowProgress(modifier: Modifier) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(300)
        slow = true
    }
    if (slow) CircularProgressIndicator(modifier)
}

@Composable
private fun FailurePane(message: String, onRetry: () -> Unit, onEditShare: (() -> Unit)?) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.size(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            if (onEditShare != null) TextButton(onClick = onEditShare) { Text(stringResource(R.string.browse_edit_share)) }
        }
    }
}

@Composable
private fun CenteredMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun leastCommonMultiple(a: Int, b: Int): Int = generateSequence(a) { it + a }.first { it % b == 0 }

/** From this width on there is room for larger cards and pictures. */
internal val TABLET_WIDTH = 600.dp
