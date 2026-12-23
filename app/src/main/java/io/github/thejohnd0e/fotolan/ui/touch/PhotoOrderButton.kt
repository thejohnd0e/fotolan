package io.github.thejohnd0e.fotolan.ui.touch

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.browse.PhotoOrder
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.photoOrderName
import kotlinx.coroutines.launch

/** The order of photos in force; opens the choice of another. One for all folders, the viewer and slideshows. */
@Composable
internal fun PhotoOrderButton(app: FotoLanApp) {
    PhotoOrderMenu(app) { current, open ->
        LabeledAction(
            R.drawable.ic_sort,
            current?.let { photoOrderName(it) } ?: stringResource(R.string.photo_order),
            onClick = open,
            modifier = Modifier.testTag(TestTags.PHOTO_ORDER),
        )
    }
}

/** The choice of the order of photos, opened by [button]. */
@Composable
internal fun PhotoOrderMenu(
    app: FotoLanApp,
    modifier: Modifier = Modifier,
    button: @Composable (current: PhotoOrder?, open: () -> Unit) -> Unit,
) {
    val current by app.photoOrder.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        button(current) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            PhotoOrder.entries.forEach { order ->
                DropdownMenuItem(
                    text = { Text(photoOrderName(order)) },
                    trailingIcon = if (order == current) {
                        { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        open = false
                        scope.launch { app.setPhotoOrder(order) }
                    },
                    modifier = Modifier.testTag(TestTags.photoOrder(order)).semantics { selected = order == current },
                )
            }
        }
    }
}
