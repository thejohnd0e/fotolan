package io.github.thejohnd0e.fotolan.ui.tv

import androidx.annotation.DrawableRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.home.HomeServer
import io.github.thejohnd0e.fotolan.home.ServerState
import io.github.thejohnd0e.fotolan.home.homeShelf
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.settings.SlideshowSettings
import io.github.thejohnd0e.fotolan.ui.Brand
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.FrameOrigin
import io.github.thejohnd0e.fotolan.ui.HomeKeys
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.failureMessage
import io.github.thejohnd0e.fotolan.ui.favoriteCaption
import io.github.thejohnd0e.fotolan.ui.folderCount
import io.github.thejohnd0e.fotolan.ui.folderPreview
import io.github.thejohnd0e.fotolan.ui.homeAttempt
import io.github.thejohnd0e.fotolan.ui.windowViewport
import kotlinx.coroutines.launch

/** Favourites, then the folders of every server: one row of covers each. */
@Composable
internal fun TvHomeScreen(app: FotoLanApp) {
    val servers by app.home.servers.collectAsStateWithLifecycle()
    val saved by app.deps.frameSettings.savedFolders.collectAsStateWithLifecycle(initialValue = null)
    LifecycleStartEffect(app) {
        app.home.shown()
        onStopOrDispose { }
    }
    val known = servers ?: return
    val favorites = saved ?: return
    if (known.isEmpty()) {
        Welcome(app)
    } else {
        // A favourite of a removed server cannot be opened; removing a server also forgets its favourites.
        Shelves(app, known, favorites.filter { folder -> known.any { it.profile.id == folder.shareId } })
    }
}

@Composable
private fun Welcome(app: FotoLanApp) {
    val focus = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(ScreenPadding), verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.welcome_text), color = Brand.Muted, modifier = Modifier.widthIn(max = 460.dp))
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = app.navigator::addShare, modifier = Modifier.focusRequester(focus).testTag(TestTags.SHARES_ADD)) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.share_add))
            }
            // Updates and the project's links before any server is added.
            Button(onClick = app.navigator::about, modifier = Modifier.testTag(TestTags.HOME_ABOUT)) {
                Icon(painterResource(R.drawable.ic_info), contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.about))
            }
        }
    }
    RequestFocusOnShow(focus, Unit)
}

/** Something to choose on the home screen. [key] identifies it for focus, see [HomeKeys]. */
private sealed interface HomeCard {
    val key: String

    class Folder(override val key: String, val folder: FolderRef, val title: String) : HomeCard
    class Action(
        override val key: String,
        @DrawableRes val icon: Int,
        val title: String,
        val caption: String? = null,
        val tag: String = TestTags.home(key),
        val onClick: () -> Unit,
    ) : HomeCard
}

/** [cards] side by side or, when [plain], buttons after the [message]. No cards: still loading. */
private class HomeRow(
    val key: String,
    val title: String,
    val note: String? = null,
    val message: String? = null,
    val plain: Boolean = false,
    val cards: List<HomeCard> = emptyList(),
)

@Composable
private fun Shelves(app: FotoLanApp, servers: List<HomeServer>, favorites: List<FolderRef>) {
    val settings = app.deps.frameSettings
    val startup by settings.startupFolder.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val viewport = windowViewport()
    val attempt = homeAttempt(app)
    var menu by remember { mutableStateOf<FolderMenu?>(null) }
    val focus = remember { TvFocus { app.navigation.homeFocusKey = it } }
    val column = rememberLazyListState()
    val rowStates = remember { HashMap<String, LazyListState>() }

    val rows = buildList {
        if (favorites.isNotEmpty()) {
            val cards = favorites.map { HomeCard.Folder(HomeKeys.favorite(it), it, folderLabel(servers, it).last()) }
            add(HomeRow(FAVORITES, stringResource(R.string.home_favorites), cards = cards))
        }
        servers.forEach { add(serverRow(app, it)) }
        add(moreRow(app))
    }

    // Give focus to the card the user left, or to the first one; also when the focused card is gone.
    // While a server is being asked, the first place in its row has focus under the key of the row.
    val focusRows = rows.map { row -> FocusRow(row.key, row.cards.map { it.key }.ifEmpty { listOf(row.key) }) }
    // Already here and not in an effect: the system moves focus as soon as the card is removed.
    if (focus.current != null && focusRows.none { focus.current in it.cards }) focus.leave()
    LaunchedEffect(focusRows, menu == null) {
        if (menu != null || focusRows.any { focus.current in it.cards }) return@LaunchedEffect
        val target = focusTarget(focusRows, app.navigation.homeFocusKey) ?: return@LaunchedEffect
        val row = focusRows.indexOfFirst { target in it.cards }
        column.show(row + 1) // the title comes first
        withFrameNanos { }
        rowStates[focusRows[row].key]?.show(focusRows[row].cards.indexOf(target))
        focus.request(target)
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = column,
            contentPadding = PaddingValues(vertical = 27.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.fillMaxSize().testTag(TestTags.HOME),
        ) {
            item(key = "title") { Title(app, servers) }
            items(rows, key = { it.key }) { row ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.padding(horizontal = 48.dp), verticalAlignment = Alignment.Bottom) {
                        Text(row.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (row.note != null) {
                            Spacer(Modifier.width(10.dp))
                            Text(row.note, style = MaterialTheme.typography.bodyMedium, color = Brand.Muted, maxLines = 1)
                        }
                    }
                    if (row.plain) {
                        Buttons(row, focus)
                    } else {
                        Cards(app, row, focus, favorites, startup, attempt, rowStates) { card ->
                            focus.leave()
                            menu = FolderMenu(card.folder, card.title)
                        }
                    }
                }
            }
        }
        menu?.let { open ->
            TvFolderMenu(
                app,
                open,
                onSlideshow = {
                    menu = null
                    val origin = app.navigation.homeFocusKey ?: HomeKeys.folder(open.folder)
                    app.navigator.startFrame(open.folder, viewport, FrameOrigin.Home(origin))
                },
                onFavorite = { favorite ->
                    // The card itself may be about to disappear: go on from the one next to it.
                    if (!favorite) {
                        app.navigation.homeFocusKey =
                            neighbour(focusRows, HomeKeys.favorite(open.folder), app.navigation.homeFocusKey)
                    }
                    menu = null
                    scope.launch { settings.setSaved(open.folder, favorite) }
                },
                onDismiss = { menu = null },
            )
        }
    }
}

@Composable
private fun Title(app: FotoLanApp, servers: List<HomeServer>) {
    val notice by app.navigation.notice.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(horizontal = 48.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.home_menu_hint), style = MaterialTheme.typography.bodyMedium, color = Brand.Muted)
        }
        notice?.let {
            Text(
                stringResource(R.string.startup_failed, folderLabel(servers, it.folder).joinToString(" / "), frameStopMessage(it.reason)),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp).testTag(TestTags.STARTUP_NOTICE),
            )
        }
    }
}

@Composable
private fun Cards(
    app: FotoLanApp,
    row: HomeRow,
    focus: TvFocus,
    favorites: List<FolderRef>,
    startup: FolderRef?,
    attempt: Int,
    rowStates: MutableMap<String, LazyListState>,
    onMenu: (HomeCard.Folder) -> Unit,
) {
    val state = rememberLazyListState()
    DisposableEffect(state) {
        rowStates[row.key] = state
        onDispose { rowStates.remove(row.key, state) }
    }
    LazyRow(
        modifier = Modifier.focusRow(),
        state = state,
        contentPadding = PaddingValues(horizontal = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        if (row.cards.isEmpty()) {
            item { TvConnectingCard(focus.modifier(row.key).width(TvFolderCardWidth).testTag(TestTags.home(row.key))) }
            items(PLACEHOLDERS) { TvCardPlaceholder() }
        }
        items(row.cards, key = { it.key }) { card ->
            val modifier = focus.modifier(card.key).width(TvFolderCardWidth)
            when (card) {
                is HomeCard.Action -> TvActionCard(card.icon, card.title, card.caption, card.onClick, modifier.testTag(card.tag))
                is HomeCard.Folder -> {
                    val preview = folderPreview(app, card.folder, attempt)
                    val isFavorite = row.key == FAVORITES
                    TvFolderCard(
                        app,
                        title = card.title,
                        caption = if (isFavorite) favoriteCaption(card.folder, preview) else folderCount(preview),
                        preview = preview,
                        attempt = attempt,
                        onClick = { app.navigator.openFromHome(card.folder, card.key) },
                        onLongClick = { onMenu(card) },
                        modifier = modifier.testTag(TestTags.home(card.key)),
                        favorite = !isFavorite && card.folder in favorites,
                        startup = card.folder == startup,
                    )
                }
            }
        }
    }
}

@Composable
private fun Buttons(row: HomeRow, focus: TvFocus) {
    Row(
        Modifier.focusRow().horizontalScroll(rememberScrollState()).padding(horizontal = 48.dp), // long with a large font
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.message != null) Text(row.message, color = Brand.Muted, modifier = Modifier.widthIn(max = 400.dp).padding(end = 4.dp))
        row.cards.filterIsInstance<HomeCard.Action>().forEach { card ->
            Button(onClick = card.onClick, modifier = focus.modifier(card.key).testTag(card.tag)) { Text(card.title, maxLines = 1) }
        }
    }
}

@Composable
private fun serverRow(app: FotoLanApp, server: HomeServer): HomeRow {
    val id = server.profile.id
    val settings = HomeCard.Action(HomeKeys.settings(id), R.drawable.ic_edit, stringResource(R.string.browse_edit_share)) {
        app.navigator.editShare(id)
    }
    val trash = HomeCard.Action(HomeKeys.trash(id), R.drawable.ic_delete, stringResource(R.string.trash)) {
        app.navigator.trash(id)
    }
    fun row(cards: List<HomeCard>, message: String? = null) =
        HomeRow(HomeKeys.server(id), server.profile.title, server.profile.place, message, plain = message != null, cards)
    return when (val state = server.state) {
        ServerState.Loading -> row(emptyList())
        is ServerState.Failed -> {
            val retry = HomeCard.Action(HomeKeys.retry(id), R.drawable.ic_server, stringResource(R.string.retry)) {
                app.navigation.homeFocusKey = HomeKeys.server(id) // this button goes away while it loads
                app.home.load(id)
            }
            row(listOf(retry, settings, trash), failureMessage(state.failure))
        }
        is ServerState.Loaded -> {
            if (state.contents.isEmpty) return row(listOf(settings, trash), stringResource(R.string.browse_empty))
            val shelf = homeShelf(server.root, state.contents)
            val cards = buildList {
                shelf.root?.let { add(HomeCard.Folder(HomeKeys.folder(it), it, server.profile.title)) }
                shelf.folders.forEach { add(HomeCard.Folder(HomeKeys.folder(it), it, it.segments.last())) }
                if (shelf.total > 0) {
                    val key = HomeKeys.allFolders(id)
                    val count = folderCount(photos = 0, folders = shelf.total, both = false)
                    add(
                        HomeCard.Action(key, R.drawable.ic_folder, stringResource(R.string.home_all_folders), count) {
                            app.navigator.openFromHome(server.root, key)
                        },
                    )
                }
                add(settings)
                add(trash)
            }
            row(cards)
        }
    }
}

@Composable
private fun moreRow(app: FotoLanApp): HomeRow {
    val settings = app.deps.frameSettings
    val slideshow by settings.slideshow.collectAsStateWithLifecycle(initialValue = SlideshowSettings())
    val companions by settings.deleteCompanions.collectAsStateWithLifecycle(initialValue = true)
    val scope = rememberCoroutineScope()
    val order = stringResource(if (slideshow.shuffle) R.string.slideshow_order_random else R.string.slideshow_order_name)
    return HomeRow(
        key = MORE,
        title = stringResource(R.string.home_more),
        plain = true,
        cards = listOf(
            HomeCard.Action(HomeKeys.ADD, R.drawable.ic_add, stringResource(R.string.share_add), tag = TestTags.SHARES_ADD) {
                app.navigator.addShare()
            },
            HomeCard.Action("order", R.drawable.ic_play, order, tag = TestTags.SLIDE_ORDER) {
                scope.launch { settings.setShuffle(!slideshow.shuffle) }
            },
            HomeCard.Action("time", R.drawable.ic_play, stringResource(R.string.slideshow_time, slideshow.seconds), tag = TestTags.SLIDE_TIME) {
                scope.launch { settings.setSlideSeconds(slideshow.nextSeconds()) }
            },
            HomeCard.Action(
                "companions",
                R.drawable.ic_delete,
                stringResource(if (companions) R.string.delete_companions_on else R.string.delete_companions_off),
                tag = TestTags.DELETE_COMPANIONS,
            ) {
                scope.launch { settings.setDeleteCompanions(!companions) }
            },
            HomeCard.Action(HomeKeys.ABOUT, R.drawable.ic_info, stringResource(R.string.about), tag = TestTags.HOME_ABOUT) {
                app.navigator.about()
            },
        ),
    )
}

/** The share name and the folders down to [folder]. */
private fun folderLabel(servers: List<HomeServer>, folder: FolderRef): List<String> =
    listOf(servers.firstOrNull { it.profile.id == folder.shareId }?.profile?.title ?: "?") + folder.segments

private suspend fun LazyListState.show(index: Int) {
    val shown = layoutInfo.visibleItemsInfo.any {
        it.index == index && it.offset >= layoutInfo.viewportStartOffset && it.offset + it.size <= layoutInfo.viewportEndOffset
    }
    if (!shown) scrollToItem(index)
}

private const val FAVORITES = "favorites"
private const val MORE = "more"
private const val PLACEHOLDERS = 3
