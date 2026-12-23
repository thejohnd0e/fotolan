package io.github.thejohnd0e.fotolan.ui.touch

import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.settings.SlideshowSettings
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.TestTags
import kotlinx.coroutines.launch

/**
 * Time per photo and order of every slideshow, as a bottom sheet. A change applies at once, also to
 * a slideshow that is playing. With [onAbout] it is the settings of the whole app, opened from the home
 * screen: About and updates are there too.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SlideshowSheet(app: FotoLanApp, onAbout: (() -> Unit)? = null, onDismiss: () -> Unit) {
    val settings by app.slideshow.collectAsStateWithLifecycle(initialValue = null)
    val companions by app.deps.frameSettings.deleteCompanions.collectAsStateWithLifecycle(initialValue = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val current = settings ?: SlideshowSettings()
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (onAbout != null) R.string.settings else R.string.slideshow_settings),
                style = MaterialTheme.typography.titleLarge,
            )
            if (onAbout != null) Text(stringResource(R.string.frame_start), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.slideshow_every), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SlideshowSettings.CHOICES.forEach { seconds ->
                    FilterChip(
                        selected = settings != null && current.seconds == seconds,
                        onClick = { scope.launch { app.setSlideSeconds(seconds) } },
                        label = { Text(stringResource(R.string.slideshow_seconds, seconds)) },
                        modifier = Modifier.testTag(TestTags.slideSeconds(seconds)),
                    )
                }
            }
            Text(stringResource(R.string.slideshow_order), style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = settings != null && !current.shuffle,
                    onClick = { scope.launch { app.setShuffle(false) } },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.testTag(TestTags.SLIDE_SHUFFLE_OFF),
                ) { Text(stringResource(R.string.slideshow_in_order)) }
                SegmentedButton(
                    selected = settings != null && current.shuffle,
                    onClick = { scope.launch { app.setShuffle(true) } },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.testTag(TestTags.SLIDE_SHUFFLE_ON),
                ) { Text(stringResource(R.string.slideshow_random)) }
            }
            if (onAbout != null) {
                val showFolders by app.deps.frameSettings.showFolders.collectAsStateWithLifecycle(initialValue = true)
                Text(stringResource(R.string.settings_folders), style = MaterialTheme.typography.titleSmall)
                SwitchRow(stringResource(R.string.show_folders), showFolders, Modifier.testTag(TestTags.SHOW_FOLDERS)) { on ->
                    scope.launch { app.deps.frameSettings.setShowFolders(on) }
                }
            }
            Text(stringResource(R.string.settings_deleting), style = MaterialTheme.typography.titleSmall)
            SwitchRow(stringResource(R.string.delete_companions), companions, Modifier.testTag(TestTags.DELETE_COMPANIONS)) { on ->
                scope.launch { app.deps.frameSettings.setDeleteCompanions(on) }
            }
            if (onAbout != null) {
                HorizontalDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button, onClick = onAbout)
                        .heightIn(min = 48.dp)
                        .testTag(TestTags.HOME_ABOUT),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_info), contentDescription = null)
                    Text(stringResource(R.string.settings_about))
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    Row(
        modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}
