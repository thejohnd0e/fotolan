package io.github.thejohnd0e.fotolan.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.settings.FormError
import io.github.thejohnd0e.fotolan.settings.ShareForm
import io.github.thejohnd0e.fotolan.settings.ShareFormState

/**
 * Add/edit share form (Material 3). Works with touch and with a remote: D-pad Up/Down leave a text
 * field instead of moving its cursor. With [focusFirstField] (TV) the host field starts focused.
 */
@Composable
fun ShareFormContent(
    state: ShareFormState,
    onChange: ((ShareForm) -> ShareForm) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    focusFirstField: Boolean = false,
) {
    val form = state.form
    val first = remember { FocusRequester() }
    // Down from the last control above the buttons goes to Save, not to whichever button is nearer.
    val save = remember { FocusRequester() }
    val downToSave = Modifier.focusProperties { down = save }
    if (focusFirstField) {
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
    Column(
        modifier = modifier
            .widthIn(max = 640.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(if (state.editing) R.string.form_title_edit else R.string.form_title_new),
            style = MaterialTheme.typography.headlineSmall,
        )
        FormField(
            value = form.host,
            onValueChange = { v -> onChange { it.copy(host = v) } },
            label = stringResource(R.string.form_host),
            error = FormError.HOST in state.errors,
            errorText = stringResource(R.string.form_error_host),
            keyboardType = KeyboardType.Uri,
            modifier = Modifier.focusRequester(first).testTag(TestTags.FORM_HOST),
        )
        FormField(
            value = form.shareName,
            onValueChange = { v -> onChange { it.copy(shareName = v) } },
            label = stringResource(R.string.form_share),
            error = FormError.SHARE in state.errors,
            errorText = stringResource(R.string.form_error_share),
            modifier = Modifier.testTag(TestTags.FORM_SHARE),
        )

        Column(Modifier.selectableGroup()) {
            ModeOption(stringResource(R.string.form_mode_account), !form.guest, TestTags.FORM_MODE_ACCOUNT, onSelect = { onChange { it.copy(guest = false) } })
            ModeOption(
                stringResource(R.string.form_mode_guest), form.guest, TestTags.FORM_MODE_GUEST,
                onSelect = { onChange { it.copy(guest = true) } },
                modifier = if (form.guest) downToSave else Modifier,
            )
        }

        if (form.guest) {
            Text(stringResource(R.string.form_guest_note), style = MaterialTheme.typography.bodyMedium)
        } else {
            FormField(
                value = form.username,
                onValueChange = { v -> onChange { it.copy(username = v) } },
                label = stringResource(R.string.form_username),
                error = FormError.USERNAME in state.errors,
                errorText = stringResource(R.string.form_error_username),
            )
            PasswordField(
                value = form.password,
                onValueChange = { v -> onChange { it.copy(password = v) } },
                error = FormError.PASSWORD in state.errors,
                supporting = if (state.hasSavedPassword) stringResource(R.string.form_password_keep) else null,
            )
            FormField(
                value = form.domain,
                onValueChange = { v -> onChange { it.copy(domain = v) } },
                label = stringResource(R.string.form_domain),
                error = false,
                errorText = "",
                modifier = downToSave,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onSave, modifier = Modifier.focusRequester(save).focusRing(CircleShape).testTag(TestTags.FORM_SAVE)) { Text(stringResource(R.string.form_save)) }
            OutlinedButton(onClick = onCancel, modifier = Modifier.focusRing(CircleShape)) { Text(stringResource(R.string.form_cancel)) }
        }
        if (state.editing) {
            TextButton(onClick = onDelete, modifier = Modifier.focusRing(CircleShape)) {
                Text(
                    stringResource(if (state.deleteArmed) R.string.form_delete_confirm else R.string.form_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
internal fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    error: Boolean,
    errorText: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = error,
        supportingText = if (error) ({ Text(errorText) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        modifier = modifier.fillMaxWidth().dpadLeavesField(),
    )
}

/**
 * Masked password field. Its text lives in a plain remembered state (not saveable), mirrored into the
 * ViewModel, so the password never reaches the saved-instance-state bundle.
 */
@Composable
internal fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    error: Boolean,
    supporting: String?,
    modifier: Modifier = Modifier,
) {
    val fieldState = remember { TextFieldState(value) }
    LaunchedEffect(value) {
        if (fieldState.text.toString() != value) fieldState.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(fieldState) {
        snapshotFlow { fieldState.text.toString() }.collect { if (it != value) onValueChange(it) }
    }
    OutlinedSecureTextField(
        state = fieldState,
        label = { Text(stringResource(R.string.form_password)) },
        isError = error,
        supportingText = when {
            error -> ({ Text(stringResource(R.string.form_error_password)) })
            supporting != null -> ({ Text(supporting) })
            else -> null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
        modifier = modifier.fillMaxWidth().dpadLeavesField(),
    )
}

@Composable
private fun ModeOption(label: String, selected: Boolean, tag: String, onSelect: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .focusRing(RoundedCornerShape(8.dp))
            .testTag(tag)
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, modifier = Modifier.padding(start = 12.dp))
    }
}

/**
 * A single-line text field swallows D-pad Up/Down (they move its cursor), which traps a remote.
 * Move focus to the neighbouring control instead.
 */
@Composable
internal fun Modifier.dpadLeavesField(): Modifier {
    val focusManager = LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        val direction = when (event.key) {
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionUp -> FocusDirection.Up
            else -> return@onPreviewKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
        true
    }
}

/** A clear outline while focused: Material 3's own focus tint is too faint across a room on a TV. */
@Composable
internal fun Modifier.focusRing(shape: Shape): Modifier {
    var focused by remember { mutableStateOf(false) }
    val color = if (focused) MaterialTheme.colorScheme.onSurface else Color.Transparent
    return onFocusChanged { focused = it.isFocused }.border(3.dp, color, shape)
}
