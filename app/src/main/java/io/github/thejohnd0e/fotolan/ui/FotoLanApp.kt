package io.github.thejohnd0e.fotolan.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.thejohnd0e.fotolan.AppDependencies
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.browse.BrowseViewModel
import io.github.thejohnd0e.fotolan.browse.CullingViewModel
import io.github.thejohnd0e.fotolan.browse.FolderState
import io.github.thejohnd0e.fotolan.browse.PhotoOrder
import io.github.thejohnd0e.fotolan.frame.FrameViewModel
import io.github.thejohnd0e.fotolan.home.HomeViewModel
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.ShareFormViewModel
import io.github.thejohnd0e.fotolan.settings.ShareProfile
import io.github.thejohnd0e.fotolan.settings.SlideshowSettings
import io.github.thejohnd0e.fotolan.viewer.PhotoPlayerViewModel
import io.github.thejohnd0e.fotolan.viewer.PhotoError
import io.github.thejohnd0e.fotolan.viewer.Viewport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** The activity-scoped state both interfaces share. */
class FotoLanApp(
    val deps: AppDependencies,
    val navigation: NavigationViewModel,
    val browse: BrowseViewModel,
    val viewer: PhotoPlayerViewModel<Bitmap>,
    val frame: FrameViewModel<Bitmap>,
    val home: HomeViewModel,
    val culling: CullingViewModel,
) {
    val navigator = FotoLanNavigator(navigation, browse, viewer, frame)

    /** The add-server steps stored [saved]: show them on the home screen, focus on the first. */
    fun addServerDone(saved: List<ShareId>) {
        saved.forEach(home::load)
        saved.firstOrNull()?.let { navigation.homeFocusKey = HomeKeys.server(it) }
        navigator.back()
    }

    /** Something came back from the trash of [id]: list its folders again. */
    fun trashRestored(id: ShareId) {
        deps.listings.forget(id)
        browse.shareChanged(id)
        home.load(id)
    }

    /** Order and time per photo of every slideshow. */
    val slideshow: Flow<SlideshowSettings> get() = deps.frameSettings.slideshow

    suspend fun setSlideSeconds(seconds: Int) {
        deps.frameSettings.setSlideSeconds(seconds)
        viewer.settingsChanged()
    }

    suspend fun setShuffle(shuffle: Boolean) {
        deps.frameSettings.setShuffle(shuffle)
        viewer.settingsChanged()
    }

    /** The order of photos in folders, the viewer and slideshows. */
    val photoOrder: Flow<PhotoOrder> get() = deps.frameSettings.photoOrder

    suspend fun setPhotoOrder(order: PhotoOrder) {
        deps.frameSettings.setPhotoOrder(order)
        viewer.reorder(order)
    }

    /** The server form is done: [saved] is the stored server, null when [edited] was deleted instead. */
    fun shareFormDone(edited: ShareId?, saved: ShareId?) {
        (saved ?: edited)?.let { id ->
            deps.listings.forget(id) // listed with the old address or password
            browse.shareChanged(id)
        }
        if (saved == null) return navigation.home() // below the form may be a folder of the deleted server
        home.load(saved)
        if (edited == null) navigation.homeFocusKey = HomeKeys.server(saved)
        navigator.back()
    }
}

@Composable
fun rememberFotoLanApp(deps: AppDependencies): FotoLanApp {
    val navigation: NavigationViewModel = viewModel()
    val browse: BrowseViewModel = viewModel { BrowseViewModel(deps.listings, deps.frameSettings.photoOrder) }
    val viewer: PhotoPlayerViewModel<Bitmap> = viewModel {
        PhotoPlayerViewModel(
            { photo, viewport -> deps.loader.load(photo, viewport.widthPx, viewport.heightPx) },
            settings = { deps.frameSettings.slideshow.first() },
            delete = { photo ->
                deps.trash.trash(photo, deps.frameSettings.deleteCompanions.first()).also {
                    val drop: (FolderContents) -> FolderContents = { c -> c.copy(photos = c.photos - photo) }
                    deps.listings.edit(photo.folder, drop)
                    browse.edit(photo.folder, drop)
                }
            },
            restore = { receipt ->
                deps.trash.restore(receipt)
                val folder = receipt.folder
                try {
                    val fresh = deps.listings.reload(folder)
                    browse.edit(folder) { fresh }
                } catch (e: LibraryException) {
                    // Put back all the same; the folder shows it when it is listed next.
                }
            },
        )
    }
    val frame: FrameViewModel<Bitmap> = viewModel {
        FrameViewModel(
            deps.library,
            { photo, viewport -> deps.loader.load(photo, viewport.widthPx, viewport.heightPx) },
            settings = { deps.frameSettings.slideshow.first() },
            order = { deps.frameSettings.photoOrder.first() },
        )
    }
    val home: HomeViewModel = viewModel { HomeViewModel(deps.connectionStore.shares, deps.listings) }
    val culling: CullingViewModel = viewModel {
        CullingViewModel(
            deps.trash,
            companions = { deps.frameSettings.deleteCompanions.first() },
            removed = { folder, names ->
                val drop: (FolderContents) -> FolderContents = { c ->
                    c.copy(folders = c.folders.filterNot { it.segments.last() in names }, photos = c.photos.filterNot { it.name in names })
                }
                val folders = deps.listings.cached(folder)?.folders.orEmpty().any { it.segments.last() in names }
                deps.listings.edit(folder, drop)
                browse.edit(folder, drop)
                if (folders || folder.isRoot) home.load(folder.shareId) // its covers may show what went
            },
            restored = { folder ->
                try {
                    val fresh = deps.listings.reload(folder)
                    browse.edit(folder) { fresh }
                } catch (e: LibraryException) {
                    // Put back all the same; the folder shows it when it is listed next.
                }
                home.load(folder.shareId)
            },
        )
    }
    return remember(deps, navigation, browse, viewer, frame, home, culling) {
        FotoLanApp(deps, navigation, browse, viewer, frame, home, culling)
    }
}

/**
 * Hosts the current screen. Each screen keeps its own saveable UI state (scroll position) while it
 * is covered by another screen; popped screens drop it. Back is routed through the navigator.
 */
@Composable
fun ScreenHost(app: FotoLanApp, content: @Composable (Screen) -> Unit) {
    val stack by app.navigation.stack.collectAsStateWithLifecycle()
    val holder: SaveableStateHolder = rememberSaveableStateHolder()
    val previousKeys = remember { mutableSetOf<String>() }
    LaunchedEffect(stack) {
        val current = stack.map { it.key }.toSet()
        (previousKeys - current).forEach(holder::removeState)
        previousKeys.clear()
        previousKeys += current
    }
    BackHandler(enabled = stack.size > 1) { app.navigator.back() }
    val top = stack.last()
    holder.SaveableStateProvider(top.key) { content(top) }
}

/** Starts listing [folder] and returns its state; shows Loading until the listing is for [folder]. */
@Composable
fun folderState(app: FotoLanApp, folder: FolderRef): FolderState {
    LaunchedEffect(folder) { app.browse.openFolder(folder) }
    val state by app.browse.state.collectAsStateWithLifecycle()
    val forThisFolder = when (val s = state) {
        is FolderState.Loading -> s.folder == folder
        is FolderState.Loaded -> s.folder == folder
        is FolderState.Failed -> s.folder == folder
        FolderState.Idle -> false
    }
    return if (forThisFolder) state else FolderState.Loading(folder)
}

@Composable
fun shareFormViewModel(app: FotoLanApp, screen: Screen.EditShare): ShareFormViewModel {
    val vm: ShareFormViewModel = viewModel(key = screen.key) {
        ShareFormViewModel(app.deps.connectionStore, onRemoved = { id ->
            app.deps.frameSettings.forgetShare(id)
            app.deps.thumbnails.forget(id)
        })
    }
    LaunchedEffect(vm) { vm.start(screen.id) }
    return vm
}

/** Saved profiles, or null while they load. */
@Composable
fun savedShares(app: FotoLanApp): List<ShareProfile>? {
    val shares by app.deps.connectionStore.shares.collectAsStateWithLifecycle(initialValue = null)
    return shares
}

/** Title for a folder: the share name at the root, otherwise the folder name. */
@Composable
fun folderTitle(app: FotoLanApp, folder: FolderRef): String {
    if (!folder.isRoot) return folder.segments.last()
    return savedShares(app)?.firstOrNull { it.id == folder.shareId }?.title.orEmpty()
}

/** The window size, used to decode photos no larger than the screen. */
@Composable
fun windowViewport(): Viewport {
    val size = LocalWindowInfo.current.containerSize
    return Viewport(size.width.coerceAtLeast(1), size.height.coerceAtLeast(1))
}

@Composable
fun failureMessage(failure: LibraryFailure): String = stringResource(
    when (failure) {
        LibraryFailure.AUTH -> R.string.error_auth
        LibraryFailure.UNREACHABLE -> R.string.error_unreachable
        LibraryFailure.MISSING -> R.string.error_missing
        LibraryFailure.DENIED -> R.string.error_denied
        LibraryFailure.TOO_LARGE -> R.string.error_too_large
        LibraryFailure.IO -> R.string.error_io
    },
)

@Composable
fun photoErrorMessage(error: PhotoError): String = when (error) {
    is PhotoError.Library -> failureMessage(error.failure)
    PhotoError.Undecodable -> stringResource(R.string.error_undecodable)
}

@Composable
fun photoOrderName(order: PhotoOrder): String = stringResource(
    when (order) {
        PhotoOrder.NEWEST -> R.string.order_newest
        PhotoOrder.OLDEST -> R.string.order_oldest
        PhotoOrder.NAME -> R.string.order_name
        PhotoOrder.NAME_REVERSED -> R.string.order_name_reversed
    },
)

object TestTags {
    const val HOME = "home"
    const val SHARES_ADD = "shares-add"
    const val ENTRIES = "entries"
    const val VIEWER = "viewer"
    const val VIEWER_POSITION = "viewer-position"
    const val FRAME = "frame"
    const val FRAME_START = "action:frame"
    const val FRAME_RETRY = "frame-retry"
    const val FRAME_PLAY = "frame-play"
    const val VIEWER_PLAY = "viewer-play"
    const val VIEWER_DELETE = "viewer-delete"
    const val VIEWER_UNDO = "viewer-undo"
    const val VIEWER_DELETION = "viewer-deletion"
    const val FOLDER_TRASH = "folder-trash"
    const val FOLDER_EMPTY = "folder-empty"
    const val FOLDER_REFRESH = "folder-refresh"
    const val AUTO_REFRESH = "auto-refresh"
    fun autoRefresh(seconds: Int?) = "auto-refresh:${seconds ?: "off"}"
    const val AUTO_REFRESH_CUSTOM = "auto-refresh-custom"
    const val AUTO_REFRESH_NUMBER = "auto-refresh-number"
    const val AUTO_REFRESH_SECONDS = "auto-refresh-seconds"
    const val AUTO_REFRESH_MINUTES = "auto-refresh-minutes"
    const val AUTO_REFRESH_SAVE = "auto-refresh-save"
    const val FOLDERS_TOGGLE = "folders-toggle"
    const val SHOW_FOLDERS = "show-folders"
    const val SELECT = "select"
    const val PHOTO_ORDER = "photo-order"
    fun photoOrder(order: PhotoOrder) = "photo-order:$order"
    const val HOME_ABOUT = "home-about"
    fun serverMenu(id: ShareId) = "server-menu:${id.value}"
    const val ABOUT = "about"
    const val ABOUT_VERSION = "about-version"
    const val ABOUT_CHECK = "about-check"
    const val ABOUT_INSTALL = "about-install"
    const val ABOUT_STATUS = "about-status"
    const val ABOUT_PROGRESS = "about-progress"
    const val ABOUT_AUTO = "about-auto"
    const val ABOUT_BETA = "about-beta"
    const val ABOUT_GITHUB = "about-github"
    const val UPDATE_OFFER = "update-offer"
    const val UPDATE_INSTALL = "update-install"
    const val UPDATE_LATER = "update-later"
    const val SELECT_ALL = "select-all"
    const val SELECTION_DELETE = "selection-delete"
    const val SELECTION_CLEAR = "selection-clear"
    const val MENU_DELETE = "menu:delete"
    const val MENU_OPEN = "menu:open"
    const val CULLING = "culling"
    const val CULLING_UNDO = "culling-undo"
    const val TRASH = "trash"
    const val TRASH_EMPTY = "trash-empty"
    const val TRASH_ERASE = "trash-erase"
    const val DELETE_COMPANIONS = "delete-companions"
    fun trashRestore(batch: String) = "trash-restore:$batch"
    const val FRAME_PAUSED = "frame-paused"
    const val ADD_SERVER = "add-server"
    const val ADD_SEARCH = "add-search"
    const val ADD_MANUAL = "add-manual"
    const val ADD_NEXT = "add-next"
    const val ADD_WITH_PASSWORD = "add-with-password"
    const val ADD_GUEST = "add-guest"
    const val ADD_USERNAME = "add-username"
    const val ADD_PASSWORD = "add-password"
    const val ADD_CONNECT = "add-connect"
    const val ADD_OTHER = "add-other"
    const val ADD_DONE = "add-done"
    const val ADD_PICK = "add-pick"
    const val ADD_FAILURE = "add-failure"
    fun found(address: String) = "found:$address"
    fun addShare(name: String) = "add-share:$name"
    fun addBrowse(share: String) = "add-browse:$share"
    fun addFolder(name: String) = "add-folder:$name"
    const val VIEWER_SETTINGS = "viewer-settings"
    const val HOME_SETTINGS = "home-slideshow-settings"
    const val SLIDE_SHUFFLE_ON = "slide-shuffle-on"
    const val SLIDE_SHUFFLE_OFF = "slide-shuffle-off"
    fun slideSeconds(seconds: Int) = "slide-seconds:$seconds"
    const val FOLDER_FAVORITE = "action:favorite"
    const val MENU_SLIDESHOW = "menu:slideshow"
    const val MENU_FAVORITE = "menu:favorite"
    const val MENU_STARTUP = "menu:startup"
    const val STARTUP_NOTICE = "startup-notice"
    const val SLIDE_ORDER = "slide-order"
    const val SLIDE_TIME = "slide-time"
    const val FORM_HOST = "form-host"
    const val FORM_SHARE = "form-share"
    const val FORM_MODE_ACCOUNT = "form-mode-account"
    const val FORM_MODE_GUEST = "form-mode-guest"
    const val FORM_SAVE = "form-save"

    /** A home-screen card by its [HomeKeys] key. */
    fun home(key: String) = "home:$key"
    fun entry(key: String) = "entry:$key"
}
