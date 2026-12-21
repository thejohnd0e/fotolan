package io.github.thejohnd0e.fotolan.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.library.TrashItem
import io.github.thejohnd0e.fotolan.trash.TrashViewModel
import java.text.DateFormat
import java.util.Date

/**
 * The trash of a share: each deletion with where it came from, "Restore" for each, and "Empty trash"
 * behind a confirmation that names the count and size. With [focusFirst] (TV) the first button takes focus.
 */
@Composable
fun TrashContent(app: FotoLanApp, screen: Screen.Trash, modifier: Modifier = Modifier, focusFirst: Boolean = false) {
    val vm: TrashViewModel = viewModel(key = screen.key) {
        TrashViewModel(app.deps.trash, screen.id, changed = { app.trashRestored(screen.id) })
    }
    // The model outlives the screen; list again each time the trash is opened, after deletions elsewhere.
    LaunchedEffect(vm) { vm.load() }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val title = savedShares(app)?.firstOrNull { it.id == screen.id }?.title.orEmpty()
    val first = remember { FocusRequester() }
    if (focusFirst) {
        LaunchedEffect(state.items != null, state.confirming, state.items?.size) {
            withFrameNanos { }
            runCatching { first.requestFocus() }
        }
    }
    Column(
        modifier.widthIn(max = 720.dp).verticalScroll(rememberScrollState()).testTag(TestTags.TRASH),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.trash_title, title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.trash_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.failure?.let { Text(failureMessage(it), color = MaterialTheme.colorScheme.error) }
        val items = state.items
        when {
            items == null -> CircularProgressIndicator(Modifier.padding(8.dp))
            items.isEmpty() -> Text(stringResource(R.string.trash_none), modifier = Modifier.padding(vertical = 8.dp))
            state.confirming -> {
                Text(pluralStringResource(R.plurals.trash_confirm, state.count, state.count, Formatter.formatShortFileSize(context, state.bytes)))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = vm::empty,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.focusRequester(first).testTag(TestTags.TRASH_ERASE),
                    ) { Text(stringResource(R.string.trash_erase)) }
                    OutlinedButton(onClick = vm::cancelEmpty) { Text(stringResource(R.string.form_cancel)) }
                }
            }
            else -> {
                items.forEachIndexed { i, item ->
                    TrashRow(item, enabled = !state.working, onRestore = { vm.restore(item) }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier)
                }
                Spacer(Modifier.size(4.dp))
                TextButton(onClick = vm::askEmpty, enabled = !state.working, modifier = Modifier.testTag(TestTags.TRASH_EMPTY)) {
                    Text(stringResource(R.string.trash_empty), color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (state.working) Text(stringResource(R.string.trash_working), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TrashRow(item: TrashItem, enabled: Boolean, onRestore: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val name = if (item.names.size == 1) item.names.first() else pluralStringResource(R.plurals.trash_more, item.names.size - 1, item.names.first(), item.names.size - 1)
    val place = if (item.place.isEmpty()) stringResource(R.string.trash_root) else item.place.joinToString(" › ")
    val details = listOfNotNull(
        place,
        Formatter.formatShortFileSize(context, item.bytes),
        item.deletedAt?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it)) },
    ).joinToString("  ·  ")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
        OutlinedButton(onClick = onRestore, enabled = enabled, modifier = modifier.testTag(TestTags.trashRestore(item.batch))) {
            Text(stringResource(R.string.trash_restore))
        }
    }
}
