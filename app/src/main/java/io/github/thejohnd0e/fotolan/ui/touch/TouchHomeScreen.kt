package io.github.thejohnd0e.fotolan.ui.touch

import io.github.thejohnd0e.fotolan.library.ShareId
import androidx.compose.runtime.remember
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.home.HomeServer
import io.github.thejohnd0e.fotolan.home.ServerState
import io.github.thejohnd0e.fotolan.home.homeShelf
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.windowViewport
import io.github.thejohnd0e.fotolan.ui.FrameOrigin
import io.github.thejohnd0e.fotolan.ui.HomeKeys
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.failureMessage
import io.github.thejohnd0e.fotolan.ui.favoriteCaption
import io.github.thejohnd0e.fotolan.ui.folderCount
import io.github.thejohnd0e.fotolan.ui.folderPreview
import io.github.thejohnd0e.fotolan.ui.homeAttempt
import kotlinx.coroutines.launch

/** Favourites in a row, then the folders of every server. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TouchHomeScreen(app: FotoLanApp) {
    val servers by app.home.servers.collectAsStateWithLifecycle()
    val saved by app.deps.frameSettings.savedFolders.collectAsStateWithLifecycle(initialValue = null)
    val refreshing by app.home.refreshing.collectAsStateWithLifecycle()
    LifecycleStartEffect(app) {
        app.home.shown()
        onStopOrDispose { }
    }
    var settings by rememberSaveable { mutableStateOf(false) }
    if (settings) {
        SlideshowSheet(
            app,
            onAbout = {
                settings = false
                app.navigator.about()
            },
        ) { settings = false }
    }
    val topBar = @Composable {
        TopAppBar(
            title = { Text(stringResource(R.string.app_name)) },
            actions = {
                LabeledAction(
                    R.drawable.ic_settings,
                    stringResource(R.string.settings),
                    onClick = { settings = true },
                    modifier = Modifier.testTag(TestTags.HOME_SETTINGS),
                )
            },
        )
    }
    Scaffold(topBar = topBar) { padding ->
        val known = servers ?: return@Scaffold
        val favorites = saved ?: return@Scaffold
        if (known.isEmpty()) return@Scaffold Welcome(app, Modifier.padding(padding))
        val direction = LocalLayoutDirection.current
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = app.home::refresh,
            modifier = Modifier.fillMaxSize().padding(
                start = padding.calculateStartPadding(direction),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(direction),
            ),
        ) {
            Shelves(
                app,
                known,
                // A favourite of a removed server cannot be opened; removing a server also forgets its favourites.
                favorites.filter { folder -> known.any { it.profile.id == folder.shareId } },
                bottom = padding.calculateBottomPadding(),
            )
        }
    }
}

@Composable
private fun Welcome(app: FotoLanApp, modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.size(12.dp))
        Text(
            stringResource(R.string.welcome_text),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Spacer(Modifier.size(24.dp))
        Button(onClick = app.navigator::addShare, modifier = Modifier.testTag(TestTags.SHARES_ADD)) { AddServerLabel() }
    }
}

@Composable
private fun AddServerLabel() {
    Icon(painterResource(R.drawable.ic_add), contentDescription = null)
    Spacer(Modifier.size(8.dp))
    Text(stringResource(R.string.share_add))
}

@Composable
private fun Shelves(app: FotoLanApp, servers: List<HomeServer>, favorites: List<FolderRef>, bottom: Dp) = BoxWithConstraints {
    val scope = rememberCoroutineScope()
    val attempt = homeAttempt(app)
    val viewport = windowViewport()
    val fullWidth: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

    @Composable
    fun Card(folder: FolderRef, key: String, title: String, inFavorites: Boolean, modifier: Modifier = Modifier) {
        val preview = folderPreview(app, folder, attempt)
        val favorite = folder in favorites
        TouchFolderCard(
            app,
            title = title,
            caption = if (inFavorites) favoriteCaption(folder, preview) else folderCount(preview),
            preview = preview,
            attempt = attempt,
            favorite = favorite,
            onClick = { app.navigator.openFromHome(folder, key) },
            onFavorite = { scope.launch { app.deps.frameSettings.setSaved(folder, it) } },
            onSlideshow = { app.navigator.startFrame(folder, viewport, FrameOrigin.Home(key)) },
            modifier = modifier.testTag(TestTags.home(key)),
            showStar = favorite && !inFavorites,
        )
    }

    fun shareName(folder: FolderRef) = servers.first { it.profile.id == folder.shareId }.profile.title

    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (maxWidth < TABLET_WIDTH) 150.dp else 190.dp),
        contentPadding = PaddingValues(start = MARGIN, end = MARGIN, bottom = bottom + MARGIN),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize().testTag(TestTags.HOME),
    ) {
        if (favorites.isNotEmpty()) {
            item(key = "favorites-title", span = fullWidth) { SectionTitle(stringResource(R.string.home_favorites)) }
            item(key = "favorites", span = fullWidth) {
                LazyRow(
                    Modifier.toScreenEdges(MARGIN),
                    contentPadding = PaddingValues(horizontal = MARGIN),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(favorites, key = { HomeKeys.favorite(it) }) { folder ->
                        Box(Modifier.width(210.dp)) {
                            Card(folder, HomeKeys.favorite(folder), folder.segments.lastOrNull() ?: shareName(folder), inFavorites = true)
                        }
                    }
                }
            }
        }
        servers.forEach { server ->
            val id = server.profile.id
            item(key = HomeKeys.server(id), span = fullWidth) {
                SectionTitle(server.profile.title, server.profile.place) {
                    ServerActions(app, id)
                }
            }
            when (val state = server.state) {
                ServerState.Loading -> items(PLACEHOLDERS, key = { "loading:${id.value}:$it" }) { TouchCardPlaceholder() }
                is ServerState.Failed -> item(key = HomeKeys.retry(id), span = fullWidth) {
                    Column {
                        Text(failureMessage(state.failure), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { app.home.load(id) }, modifier = Modifier.testTag(TestTags.home(HomeKeys.retry(id)))) {
                                Text(stringResource(R.string.retry))
                            }
                            TextButton(onClick = { app.navigator.editShare(id) }) { Text(stringResource(R.string.browse_edit_share)) }
                        }
                    }
                }
                is ServerState.Loaded -> {
                    val shelf = homeShelf(server.root, state.contents)
                    if (state.contents.isEmpty) {
                        item(key = "empty:${id.value}", span = fullWidth) {
                            Text(stringResource(R.string.browse_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(listOfNotNull(shelf.root) + shelf.folders, key = { HomeKeys.folder(it) }) { folder ->
                        Card(folder, HomeKeys.folder(folder), folder.segments.lastOrNull() ?: server.profile.title, inFavorites = false)
                    }
                    if (shelf.total > 0) {
                        val key = HomeKeys.allFolders(id)
                        item(key = key) {
                            TouchAllFoldersCard(
                                folderCount(photos = 0, folders = shelf.total, both = false),
                                onClick = { app.navigator.openFromHome(server.root, key) },
                                modifier = Modifier.testTag(TestTags.home(key)),
                            )
                        }
                    }
                }
            }
        }
        item(key = HomeKeys.ADD, span = fullWidth) {
            Box(Modifier.padding(top = 12.dp)) {
                FilledTonalButton(
                    onClick = app.navigator::addShare,
                    shape = CardShape,
                    modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 56.dp).testTag(TestTags.SHARES_ADD),
                ) { AddServerLabel() }
            }
        }
    }
}

/** The trash and the settings of a server: side by side, or in a menu where there is no room for their names. */
@Composable
private fun ServerActions(app: FotoLanApp, id: ShareId) {
    val trash = stringResource(R.string.trash)
    val settings = stringResource(R.string.browse_edit_share)
    val trashTag = Modifier.testTag(TestTags.home(HomeKeys.trash(id)))
    val settingsTag = Modifier.testTag(TestTags.home(HomeKeys.settings(id)))
    if (roomForLabels()) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        LabeledAction(R.drawable.ic_trash, trash, onClick = { app.navigator.trash(id) }, modifier = trashTag, color = color)
        LabeledAction(R.drawable.ic_edit, settings, onClick = { app.navigator.editShare(id) }, modifier = settingsTag, color = color)
        return
    }
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag(TestTags.serverMenu(id))) {
            Icon(
                painterResource(R.drawable.ic_more),
                contentDescription = stringResource(R.string.server_menu),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(trash) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_trash), contentDescription = null) },
                onClick = {
                    open = false
                    app.navigator.trash(id)
                },
                modifier = trashTag,
            )
            DropdownMenuItem(
                text = { Text(settings) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
                onClick = {
                    open = false
                    app.navigator.editShare(id)
                },
                modifier = settingsTag,
            )
        }
    }
}

@Composable
private fun SectionTitle(title: String, note: String? = null, action: @Composable () -> Unit = {}) {
    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (note != null) {
                Spacer(Modifier.width(8.dp))
                Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        action()
    }
}

/** Undoes the side [margin] of the grid, so that a row scrolls all the way to the edges of the screen. */
private fun Modifier.toScreenEdges(margin: Dp): Modifier = layout { measurable, constraints ->
    val side = margin.roundToPx()
    val width = constraints.maxWidth + 2 * side
    val row = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, row.height) { row.place(-side, 0) }
}

private val MARGIN = 16.dp
private const val PLACEHOLDERS = 4
