package io.github.thejohnd0e.fotolan.ui

import io.github.thejohnd0e.fotolan.browse.BrowseViewModel
import io.github.thejohnd0e.fotolan.browse.FolderEntry
import io.github.thejohnd0e.fotolan.frame.FrameState
import io.github.thejohnd0e.fotolan.frame.FrameViewModel
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.FrameSettingsStore
import io.github.thejohnd0e.fotolan.viewer.PhotoPlayerViewModel
import io.github.thejohnd0e.fotolan.viewer.Viewport

/** User actions that span screens: opening folders and photos, server settings, and Back. */
class FotoLanNavigator<T : Any>(
    val navigation: NavigationViewModel,
    val browse: BrowseViewModel,
    val viewer: PhotoPlayerViewModel<T>,
    val frame: FrameViewModel<T>,
) {
    /** Opens [folder] from the home screen; Back returns focus to the card [homeKey]. */
    fun openFromHome(folder: FolderRef, homeKey: String) {
        navigation.homeFocusKey = homeKey
        navigation.showNotice(null)
        navigation.push(Screen.Folder(folder))
    }

    fun addShare() {
        navigation.homeFocusKey = HomeKeys.ADD
        navigation.showNotice(null)
        navigation.push(Screen.AddServer())
    }

    fun trash(id: ShareId) {
        navigation.push(Screen.Trash(id))
    }

    fun about() {
        navigation.homeFocusKey = HomeKeys.ABOUT
        navigation.showNotice(null)
        navigation.push(Screen.About)
    }

    fun editShare(id: ShareId) {
        if (navigation.stack.value.last() == Screen.Home) navigation.homeFocusKey = HomeKeys.settings(id)
        navigation.showNotice(null)
        navigation.push(Screen.EditShare(id))
    }

    /** Starts the slideshow on [folder]; Back returns focus to [origin]. */
    fun startFrame(folder: FolderRef, viewport: Viewport, origin: FrameOrigin) {
        when (origin) {
            is FrameOrigin.Folder -> browse.rememberFocus(origin.folder, origin.key)
            is FrameOrigin.Home -> navigation.homeFocusKey = origin.key
        }
        navigation.showNotice(null)
        frame.start(folder, viewport)
        navigation.push(Screen.Frame(folder, startup = false))
    }

    /**
     * Called on a fresh launch with the saved startup folder (null when startup is off). Starts at most
     * once per launch, so Back, rotation or a return from background never restart it.
     */
    fun launchStartup(folder: FolderRef?, viewport: Viewport) {
        if (!navigation.consumeStartup() || folder == null) return
        frame.start(folder, viewport)
        navigation.push(Screen.Frame(folder, startup = true))
    }

    /**
     * The frame stopped. A startup slideshow that never showed a photo returns to the home screen
     * with an explanation instead of waiting or retrying; any other stop stays for the user to decide.
     */
    fun frameStopped(state: FrameState.Stopped<T>) {
        val top = navigation.stack.value.last()
        if (top is Screen.Frame && top.startup && top.folder == state.folder && state.beforeFirstPhoto) {
            frame.stop()
            navigation.back()
            navigation.showNotice(StartupNotice(state.folder, state.reason))
        }
    }

    /** Opens a subfolder or a photo of [from]; never starts a slideshow. */
    fun open(from: FolderRef, entry: FolderEntry, contents: FolderContents, viewport: Viewport) {
        browse.rememberFocus(from, entry.key)
        when (entry) {
            is FolderEntry.Folder -> navigation.push(Screen.Folder(entry.ref))
            is FolderEntry.Photo -> {
                viewer.open(contents.photos, entry.ref, viewport)
                navigation.push(Screen.Viewer(from))
            }
        }
    }

    /**
     * Back: from the viewer to its folder with focus on the photo last shown, from a folder to where it
     * was opened, from a form to the home screen. Returns false on the first screen (leave the app).
     */
    fun back(): Boolean {
        val top = navigation.stack.value.last()
        if (top is Screen.Viewer) {
            viewer.state.value?.let { browse.rememberFocus(top.folder, FolderEntry.photoKey(it.photo)) }
            viewer.close()
        }
        if (top is Screen.Frame) frame.stop()
        return navigation.back() != null
    }
}

/** Where focus goes when the slideshow ends. */
sealed interface FrameOrigin {
    data class Folder(val folder: FolderRef, val key: String) : FrameOrigin
    data class Home(val key: String) : FrameOrigin
}

/** Focus keys of home-screen cards. One folder can have two cards: among the favourites and at its server. */
object HomeKeys {
    const val ADD = "add"
    const val ABOUT = "about"
    fun favorite(folder: FolderRef) = "f:${FrameSettingsStore.encode(folder)}"
    fun folder(folder: FolderRef) = "d:${FrameSettingsStore.encode(folder)}"
    fun allFolders(id: ShareId) = "a:${id.value}"
    fun settings(id: ShareId) = "e:${id.value}"
    fun trash(id: ShareId) = "t:${id.value}"
    fun retry(id: ShareId) = "r:${id.value}"

    /** Stands for whichever card comes first at this server: a new server has none yet. */
    fun server(id: ShareId) = "s:${id.value}"
}
