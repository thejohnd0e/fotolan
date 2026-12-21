package io.github.thejohnd0e.fotolan.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.thejohnd0e.fotolan.browse.Culling
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.viewer.Deletion
import kotlinx.coroutines.delay

/** What the viewer says about a deletion. */
@Composable
fun deletionMessage(deletion: Deletion): String = when (deletion) {
    is Deletion.Working -> stringResource(R.string.deleting)
    is Deletion.Done -> stringResource(R.string.deleted, deletion.photo.name)
    is Deletion.Undoing -> stringResource(R.string.undoing)
    is Deletion.Failed -> when {
        deletion.failure == LibraryFailure.DENIED && !deletion.undo -> stringResource(R.string.delete_denied)
        deletion.undo -> stringResource(R.string.undo_failed, failureMessage(deletion.failure))
        else -> stringResource(R.string.delete_failed, failureMessage(deletion.failure))
    }
}

/** Undo is offered, and a failure shown, for [UNDO_MILLIS]; then they go away. */
@Composable
fun DeletionTimeout(app: FotoLanApp, deletion: Deletion?) {
    LaunchedEffect(deletion) {
        if (deletion is Deletion.Done || deletion is Deletion.Failed) {
            delay(UNDO_MILLIS)
            app.viewer.dismissDeletion()
        }
    }
}

const val UNDO_MILLIS = 8_000L

/** What a folder screen says about a deletion from it. */
@Composable
fun cullingMessage(culling: Culling): String = when (culling) {
    is Culling.Working -> stringResource(R.string.deleting)
    is Culling.Done -> if (culling.count == 1) {
        stringResource(R.string.deleted, culling.first)
    } else {
        pluralStringResource(R.plurals.deleted_more, culling.count - 1, culling.first, culling.count - 1)
    }
    is Culling.Undoing -> stringResource(R.string.undoing)
    is Culling.Failed -> when {
        culling.failure == LibraryFailure.DENIED && !culling.undo -> stringResource(R.string.delete_denied)
        culling.undo -> stringResource(R.string.undo_failed, failureMessage(culling.failure))
        else -> stringResource(R.string.delete_failed, failureMessage(culling.failure))
    }
}
