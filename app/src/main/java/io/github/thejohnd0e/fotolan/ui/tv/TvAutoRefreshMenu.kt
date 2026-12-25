package io.github.thejohnd0e.fotolan.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.browse.AutoRefresh
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.ui.Brand
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.autoRefresh
import io.github.thejohnd0e.fotolan.ui.durationName
import kotlinx.coroutines.launch

/** How often [folder] refreshes by itself. A time of one's own is set with Left and Right, without a keyboard. */
@Composable
internal fun TvAutoRefreshMenu(app: FotoLanApp, folder: FolderRef, onDismiss: () -> Unit) {
    val current = autoRefresh(app, folder)
    val scope = rememberCoroutineScope()
    var custom by remember { mutableStateOf(false) }
    val choose: (Int?) -> Unit = { seconds ->
        scope.launch {
            app.deps.frameSettings.setAutoRefresh(folder, seconds)
            onDismiss()
        }
    }
    val first = remember(custom) { FocusRequester() }
    MenuPanel(
        stringResource(if (custom) R.string.auto_refresh_custom_title else R.string.auto_refresh),
        first,
        onDismiss = { if (custom) custom = false else onDismiss() },
    ) {
        if (custom) {
            TimeStepper(current ?: AutoRefresh.CUSTOM_START, onSave = choose, Modifier.focusRequester(first))
            Text(stringResource(R.string.auto_refresh_stepper), style = MaterialTheme.typography.bodySmall, color = Brand.Muted)
            return@MenuPanel
        }
        val own = current?.takeIf { it !in AutoRefresh.CHOICES }
        val chosen: (Boolean) -> Modifier = { if (it) Modifier.focusRequester(first) else Modifier }
        (listOf<Int?>(null) + AutoRefresh.CHOICES).forEach { seconds ->
            MenuItem(
                if (seconds == current) R.drawable.ic_check else null,
                if (seconds == null) stringResource(R.string.auto_refresh_off) else durationName(seconds),
                onClick = { choose(seconds) },
                modifier = chosen(seconds == current).testTag(TestTags.autoRefresh(seconds)),
            )
        }
        MenuItem(
            if (own != null) R.drawable.ic_check else null,
            if (own != null) stringResource(R.string.auto_refresh_custom_value, durationName(own)) else stringResource(R.string.auto_refresh_custom),
            onClick = { custom = true },
            modifier = chosen(own != null).testTag(TestTags.AUTO_REFRESH_CUSTOM),
        )
    }
}

@Composable
private fun TimeStepper(start: Int, onSave: (Int) -> Unit, modifier: Modifier) {
    var seconds by remember { mutableIntStateOf(start) }
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val color = if (focused) Brand.Ink else Brand.Silver
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) Color.White else Brand.SurfaceHigh)
            .testTag(TestTags.AUTO_REFRESH_NUMBER)
            .onKeyEvent { event ->
                val next = when (event.key) {
                    Key.DirectionLeft -> AutoRefresh.shorter(seconds)
                    Key.DirectionRight -> AutoRefresh.longer(seconds)
                    else -> return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) seconds = next
                true
            }
            .focusProperties { canFocus = true }
            .clickable(interactionSource = interactions, indication = null) { onSave(seconds) }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("−", color = color, style = MaterialTheme.typography.titleLarge)
        Text(durationName(seconds), color = color, style = MaterialTheme.typography.titleLarge)
        Text("+", color = color, style = MaterialTheme.typography.titleLarge)
    }
}
