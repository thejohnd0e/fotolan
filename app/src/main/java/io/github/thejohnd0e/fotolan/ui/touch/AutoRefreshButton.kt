package io.github.thejohnd0e.fotolan.ui.touch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.browse.AutoRefresh
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.autoRefresh
import io.github.thejohnd0e.fotolan.ui.autoRefreshLabel
import io.github.thejohnd0e.fotolan.ui.durationName
import kotlinx.coroutines.launch

/** The choice of how often [folder] refreshes by itself, opened by [button]. */
@Composable
internal fun AutoRefreshMenu(app: FotoLanApp, folder: FolderRef, button: @Composable (label: String, on: Boolean, open: () -> Unit) -> Unit) {
    val current = autoRefresh(app, folder)
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var custom by rememberSaveable { mutableStateOf(false) }
    val choose: (Int?) -> Unit = { seconds ->
        open = false
        custom = false
        scope.launch { app.deps.frameSettings.setAutoRefresh(folder, seconds) }
    }
    Box {
        button(autoRefreshLabel(app, current), current != null) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Choice(stringResource(R.string.auto_refresh_off), current == null, TestTags.autoRefresh(null)) { choose(null) }
            AutoRefresh.CHOICES.forEach { seconds ->
                Choice(durationName(seconds), current == seconds, TestTags.autoRefresh(seconds)) { choose(seconds) }
            }
            val own = current?.takeIf { it !in AutoRefresh.CHOICES }
            Choice(
                if (own != null) stringResource(R.string.auto_refresh_custom_value, durationName(own)) else stringResource(R.string.auto_refresh_custom),
                own != null,
                TestTags.AUTO_REFRESH_CUSTOM,
            ) {
                open = false
                custom = true
            }
        }
    }
    if (custom) CustomTimeDialog(current ?: AutoRefresh.CUSTOM_START, onDismiss = { custom = false }, onSave = choose)
}

@Composable
private fun Choice(name: String, chosen: Boolean, tag: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(name) },
        trailingIcon = if (chosen) {
            { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
        } else {
            null
        },
        onClick = onClick,
        modifier = Modifier.testTag(tag).semantics { selected = chosen },
    )
}

/** A time of one's own, in seconds or minutes. Out of range it is not saved, and the range turns red. */
@Composable
private fun CustomTimeDialog(start: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var minutes by rememberSaveable { mutableStateOf(start % 60 == 0) }
    var number by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val text = (if (start % 60 == 0) start / 60 else start).toString()
        mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) // selected: typing replaces it
    }
    var refused by rememberSaveable { mutableStateOf(false) }
    val save = {
        val seconds = AutoRefresh.parse(number.text, minutes)
        if (seconds != null) onSave(seconds) else refused = true
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        focus.requestFocus()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.auto_refresh_custom_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = number,
                    onValueChange = { typed ->
                        if (typed.text.length <= MAX_DIGITS && typed.text.all { it in '0'..'9' }) {
                            if (typed.text != number.text) refused = false
                            number = typed
                        }
                    },
                    label = { Text(stringResource(if (minutes) R.string.unit_minutes else R.string.unit_seconds)) },
                    supportingText = { Text(stringResource(R.string.auto_refresh_range)) },
                    isError = refused,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(TestTags.AUTO_REFRESH_NUMBER),
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(false, true).forEachIndexed { index, inMinutes ->
                        SegmentedButton(
                            selected = minutes == inMinutes,
                            onClick = {
                                minutes = inMinutes
                                refused = false
                            },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                            modifier = Modifier.testTag(if (inMinutes) TestTags.AUTO_REFRESH_MINUTES else TestTags.AUTO_REFRESH_SECONDS),
                        ) { Text(stringResource(if (inMinutes) R.string.unit_minutes else R.string.unit_seconds)) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = save, modifier = Modifier.testTag(TestTags.AUTO_REFRESH_SAVE)) { Text(stringResource(R.string.form_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.form_cancel)) } },
    )
}

private const val MAX_DIGITS = 5
