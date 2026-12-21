package io.github.thejohnd0e.fotolan.ui

import androidx.lifecycle.ViewModel
import io.github.thejohnd0e.fotolan.frame.FrameStop
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.ShareId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface Screen {
    /** Stable, saveable identity used to keep per-screen UI state such as scroll position. */
    val key: String

    data object Home : Screen {
        override val key = "home"
    }

    data class EditShare(val id: ShareId?) : Screen {
        override val key get() = "edit:${id?.value ?: "new"}"
    }

    /** Adding a server step by step; [visit] makes each visit start afresh. */
    data class AddServer(val visit: Long = System.nanoTime()) : Screen {
        override val key get() = "add:$visit"
    }

    /** Version, updates and links to the project. */
    data object About : Screen {
        override val key = "about"
    }

    /** The trash of a share. */
    data class Trash(val id: ShareId) : Screen {
        override val key get() = "trash:${id.value}"
    }

    data class Folder(val folder: FolderRef) : Screen {
        override val key get() = "folder:${folder.shareId.value}/${folder.segments.joinToString("/")}"
    }

    data class Viewer(val folder: FolderRef) : Screen {
        override val key = "viewer"
    }

    /** TV photo frame; [startup] marks the slideshow started on a fresh launch. */
    data class Frame(val folder: FolderRef, val startup: Boolean) : Screen {
        override val key = "frame"
    }
}

/** Shown on the home screen when the startup slideshow could not start. */
data class StartupNotice(val folder: FolderRef, val reason: FrameStop)

/** The screen stack; survives configuration changes. A fresh process starts at [Screen.Home]. */
class NavigationViewModel : ViewModel() {
    private val _stack = MutableStateFlow<List<Screen>>(listOf(Screen.Home))
    val stack: StateFlow<List<Screen>> = _stack.asStateFlow()

    /** The home-screen card (see [HomeKeys]) that gets focus when the home screen is shown again. */
    var homeFocusKey: String? = null

    private val _notice = MutableStateFlow<StartupNotice?>(null)
    val notice: StateFlow<StartupNotice?> = _notice.asStateFlow()

    private var startupConsumed = false

    /** True only the first time it is asked in this ViewModel's life: one startup attempt per launch. */
    fun consumeStartup(): Boolean {
        if (startupConsumed) return false
        startupConsumed = true
        return true
    }

    fun showNotice(notice: StartupNotice?) {
        _notice.value = notice
    }

    fun push(screen: Screen) {
        _stack.update { it + screen }
    }

    /** Closes everything above the home screen. */
    fun home() {
        _stack.value = listOf(Screen.Home)
    }

    /** Pops the top screen and returns it, or returns null on the first screen. */
    fun back(): Screen? {
        val current = _stack.value
        if (current.size <= 1) return null
        _stack.value = current.dropLast(1)
        return current.last()
    }
}
