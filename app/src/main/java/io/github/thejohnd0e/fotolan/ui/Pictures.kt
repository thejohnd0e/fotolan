package io.github.thejohnd0e.fotolan.ui

import androidx.compose.ui.layout.layout
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.browse.FolderPreview
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.PhotoRef
import kotlinx.coroutines.CancellationException

// Pictures of photos and folders for both interfaces; they draw no text of their own.

/**
 * The thumbnail of [photo], filling the cell. Empty while it loads; [failed] is shown instead when there
 * is nothing to show. A change of [attempt] tries a failed one again. Loading stops when the cell goes away.
 */
@Composable
fun PhotoThumbnail(
    app: FotoLanApp,
    photo: PhotoRef,
    attempt: Int,
    modifier: Modifier = Modifier,
    failed: @Composable BoxScope.() -> Unit,
) = key(photo) {
    val thumbnails = app.deps.thumbnails
    var bitmap by remember { mutableStateOf<Bitmap?>(thumbnails.peek(photo)) }
    var complete by remember { mutableStateOf(bitmap != null) }
    var broken by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        if (complete) return@LaunchedEffect
        broken = false
        try {
            thumbnails.load(photo).collect { bitmap = it }
            complete = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            broken = bitmap == null
        }
    }
    val alpha by animateFloatAsState(if (bitmap != null) 1f else 0f, label = "thumbnail")
    Box(modifier) {
        bitmap?.let {
            Image(
                remember(it) { it.asImageBitmap() },
                contentDescription = null, // the cell names the photo
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
            )
        }
        if (broken) failed()
    }
}

/** What is known about the content of a folder card. */
sealed interface PreviewState {
    data object Loading : PreviewState
    data class Found(val preview: FolderPreview) : PreviewState
    data object Failed : PreviewState
}

/** Looks up the cover and the counts of [folder]; again whenever [attempt] changes. */
@Composable
fun folderPreview(app: FotoLanApp, folder: FolderRef, attempt: Int): PreviewState = key(folder) {
    val previews = app.deps.previews
    var state by remember {
        mutableStateOf(previews.recent(folder)?.let { PreviewState.Found(it) } ?: PreviewState.Loading)
    }
    LaunchedEffect(attempt) {
        state = try {
            PreviewState.Found(previews.load(folder))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            PreviewState.Failed
        }
    }
    state
}

/** A folder's cover: its first photo, or a folder icon when there is none. */
@Composable
fun FolderCover(app: FotoLanApp, state: PreviewState, attempt: Int, iconColor: Color, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        val cover = (state as? PreviewState.Found)?.preview?.cover
        when {
            cover != null -> PhotoThumbnail(app, cover, attempt, Modifier.fillMaxSize()) {
                TintedIcon(R.drawable.ic_folder, iconColor, 40.dp, Modifier.align(Alignment.Center))
            }
            state != PreviewState.Loading -> TintedIcon(R.drawable.ic_folder, iconColor, 40.dp)
        }
    }
}

/** A decorative icon; whatever it stands for is said in text or by its parent. */
@Composable
fun TintedIcon(@DrawableRes icon: Int, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Image(painterResource(icon), contentDescription = null, colorFilter = ColorFilter.tint(color), modifier = modifier.size(size))
}

/** "248 photos", "3 folders" for a folder of folders, or "Empty"; blank until known. */
@Composable
fun folderCount(state: PreviewState): String = when (state) {
    PreviewState.Loading, PreviewState.Failed -> ""
    is PreviewState.Found -> folderCount(state.preview.photos, state.preview.folders, both = false)
}

/** Photos and, with [both], folders too: there is room for it in a title. */
@Composable
fun folderCount(photos: Int, folders: Int, both: Boolean): String {
    val photoCount = if (photos > 0) pluralStringResource(R.plurals.photos, photos, photos) else null
    val folderCount = if (folders > 0) pluralStringResource(R.plurals.folders, folders, folders) else null
    return when {
        photoCount != null && folderCount != null && both -> stringResource(R.string.folder_summary, photoCount, folderCount)
        else -> photoCount ?: folderCount ?: stringResource(R.string.folder_nothing)
    }
}

/**
 * The line under a favourite: a nested folder also names its parent, because "Sea" of 2024 and "Sea" of
 * 2025 look the same otherwise.
 */
@Composable
fun favoriteCaption(folder: FolderRef, state: PreviewState): String {
    val count = folderCount(state)
    val parent = folder.parent()?.segments?.lastOrNull() ?: return count
    return if (count.isEmpty()) parent else stringResource(R.string.folder_summary, parent, count)
}

/** Whether thumbnails and covers should be tried again; see [io.github.thejohnd0e.fotolan.home.HomeViewModel.refreshes]. */
@Composable
fun homeAttempt(app: FotoLanApp): Int {
    val attempt by app.home.refreshes.collectAsState()
    return attempt
}

@Composable
fun folderAttempt(app: FotoLanApp): Int {
    val attempt by app.browse.refreshes.collectAsState()
    return attempt
}

/** Undoes the side [margin] of the grid, so that a row scrolls all the way to the edges of the screen. */
internal fun Modifier.toScreenEdges(margin: Dp): Modifier = layout { measurable, constraints ->
    val side = margin.roundToPx()
    val width = constraints.maxWidth + 2 * side
    val row = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, row.height) { row.place(-side, 0) }
}
