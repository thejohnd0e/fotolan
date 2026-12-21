package io.github.thejohnd0e.fotolan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.settings.AddServerState
import io.github.thejohnd0e.fotolan.settings.AddServerViewModel
import io.github.thejohnd0e.fotolan.settings.AddStep
import io.github.thejohnd0e.fotolan.discovery.FoundServer

@Composable
fun addServerViewModel(app: FotoLanApp, screen: Screen.AddServer): AddServerViewModel =
    viewModel(key = screen.key) { AddServerViewModel(app.deps.serverFinder, app.deps.shareLister, app.deps.folderLister, app.deps.connectionStore) }

/**
 * Adding a server step by step (see [AddServerViewModel]). Back goes one step back, and from the first
 * step leaves. With [focusFirst] (TV) the first choice of each step takes focus.
 */
@Composable
fun AddServerContent(app: FotoLanApp, screen: Screen.AddServer, modifier: Modifier = Modifier, focusFirst: Boolean = false) {
    val vm = addServerViewModel(app, screen)
    val state by vm.state.collectAsStateWithLifecycle()
    BackHandler(enabled = state.step != AddStep.FIND) { vm.back() }
    LaunchedEffect(state.saved) { state.saved?.let { app.addServerDone(it) } }
    val first = remember { FocusRequester() }
    if (focusFirst) {
        LaunchedEffect(state.step, state.finder.servers.isNotEmpty(), state.browsing) {
            withFrameNanos { }
            runCatching { first.requestFocus() }
        }
    }
    val name = state.server?.label.orEmpty()
    Column(
        modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).testTag(TestTags.ADD_SERVER),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val (title, note) = when (state.step) {
            AddStep.FIND -> stringResource(R.string.add_find_title) to stringResource(R.string.add_find_note)
            AddStep.HOW -> stringResource(R.string.add_how_title, name) to stringResource(R.string.add_how_note)
            AddStep.PASSWORD -> stringResource(R.string.add_password_title, name) to stringResource(R.string.add_password_note)
            AddStep.SHARES -> stringResource(R.string.add_shares_title) to
                stringResource(if (state.shares == null) R.string.add_shares_unlisted else R.string.add_shares_note)
            AddStep.FOLDER -> stringResource(R.string.add_folder_title, state.browsing.firstOrNull().orEmpty()) to
                state.browsing.joinToString(" › ")
        }
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(4.dp))
        when (state.step) {
            AddStep.FIND -> FindStep(state, vm, first)
            AddStep.HOW -> HowStep(state, vm, first)
            AddStep.PASSWORD -> PasswordStep(state, vm, first)
            AddStep.SHARES -> SharesStep(state, vm, first)
            AddStep.FOLDER -> FolderStep(state, vm, first)
        }
    }
}

@Composable
private fun FindStep(state: AddServerState, vm: AddServerViewModel, first: FocusRequester) {
    val servers = state.finder.servers
    servers.forEachIndexed { i, server ->
        ChoiceRow(
            title = server.label,
            subtitle = server.address.takeIf { server.name != null },
            icon = R.drawable.ic_server,
            tag = TestTags.found(server.address),
            onClick = { vm.choose(server) },
            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
        )
    }
    if (state.finder.searching) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.add_searching), modifier = Modifier.padding(start = 12.dp))
        }
    } else if (servers.isEmpty()) {
        Text(stringResource(R.string.add_none), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = vm::search, modifier = Modifier.focusRing(CircleShape).testTag(TestTags.ADD_SEARCH)) {
            Text(stringResource(R.string.add_search_again))
        }
    }
    var manual by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    ChoiceRow(
        title = stringResource(R.string.add_manual),
        icon = R.drawable.ic_edit,
        tag = TestTags.ADD_MANUAL,
        onClick = { manual = true },
        modifier = if (servers.isEmpty()) Modifier.focusRequester(first) else Modifier,
    )
    if (manual) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { focus.requestFocus() }
        }
        FormField(
            value = address,
            onValueChange = { address = it; invalid = false },
            label = stringResource(R.string.form_host),
            error = invalid,
            errorText = stringResource(R.string.form_error_host),
            keyboardType = KeyboardType.Uri,
            modifier = Modifier.focusRequester(focus).testTag(TestTags.FORM_HOST),
        )
        Button(
            onClick = {
                val host = address.trim()
                invalid = host.isEmpty() || host.any { it.isWhitespace() || it == '/' || it == '\\' }
                if (!invalid) vm.choose(FoundServer(host))
            },
            modifier = Modifier.focusRing(CircleShape).testTag(TestTags.ADD_NEXT),
        ) { Text(stringResource(R.string.add_next)) }
    }
}

@Composable
private fun HowStep(state: AddServerState, vm: AddServerViewModel, first: FocusRequester) {
    ChoiceRow(
        title = stringResource(R.string.add_with_password),
        tag = TestTags.ADD_WITH_PASSWORD,
        onClick = { vm.signIn(guest = false) },
        modifier = Modifier.focusRequester(first),
    )
    ChoiceRow(
        title = stringResource(R.string.add_guest),
        subtitle = stringResource(R.string.add_guest_note),
        tag = TestTags.ADD_GUEST,
        onClick = { vm.signIn(guest = true) },
    )
    if (state.connecting) Connecting()
    state.failure?.let { failure ->
        Failure(if (failure == LibraryFailure.AUTH || failure == LibraryFailure.DENIED) stringResource(R.string.add_guest_refused) else failureMessage(failure))
    }
}

@Composable
private fun PasswordStep(state: AddServerState, vm: AddServerViewModel, first: FocusRequester) {
    FormField(
        value = state.username,
        onValueChange = { vm.update(username = it) },
        label = stringResource(R.string.form_username),
        error = state.incomplete && state.username.isBlank(),
        errorText = stringResource(R.string.form_error_username),
        modifier = Modifier.focusRequester(first).testTag(TestTags.ADD_USERNAME),
    )
    PasswordField(
        value = state.password,
        onValueChange = { vm.update(password = it) },
        error = state.incomplete && state.password.isEmpty(),
        supporting = null,
        modifier = Modifier.testTag(TestTags.ADD_PASSWORD),
    )
    state.failure?.let { Failure(failureMessage(it)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Button(
            onClick = vm::connect,
            enabled = !state.connecting,
            modifier = Modifier.focusRing(CircleShape).testTag(TestTags.ADD_CONNECT),
        ) { Text(stringResource(R.string.add_connect)) }
        if (state.connecting) Connecting(Modifier.padding(start = 16.dp))
    }
}

@Composable
private fun SharesStep(state: AddServerState, vm: AddServerViewModel, first: FocusRequester) {
    val shares = state.shares.orEmpty()
    // Folders picked inside a share stand under it; any other (typed earlier) at the end.
    val inside = state.chosen.filter { '/' in it }.sortedWith(String.CASE_INSENSITIVE_ORDER)
    shares.forEachIndexed { i, share ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CheckRow(
                text = share,
                checked = share in state.chosen,
                onToggle = { vm.toggle(share) },
                tag = TestTags.addShare(share),
                modifier = Modifier.weight(1f).then(if (i == 0) Modifier.focusRequester(first) else Modifier),
            )
            TextButton(
                onClick = { vm.browse(share) },
                modifier = Modifier.focusRing(CircleShape).testTag(TestTags.addBrowse(share)),
            ) {
                Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.add_browse))
            }
        }
        inside.filter { it.startsWith("$share/") }.forEach { path ->
            CheckRow(
                text = path.removePrefix("$share/").replace("/", " › "),
                checked = true,
                onToggle = { vm.toggle(path) },
                tag = TestTags.addShare(path),
                modifier = Modifier.padding(start = 36.dp),
            )
        }
    }
    inside.filter { path -> shares.none { path.startsWith("$it/") } }.forEach { path ->
        CheckRow(path.replace("/", " › "), checked = true, onToggle = { vm.toggle(path) }, tag = TestTags.addShare(path))
    }
    FormField(
        value = state.otherShare,
        onValueChange = vm::updateOther,
        label = stringResource(R.string.add_other_share),
        error = state.otherInvalid,
        errorText = stringResource(R.string.form_error_share),
        modifier = (if (state.shares.isNullOrEmpty()) Modifier.focusRequester(first) else Modifier).testTag(TestTags.ADD_OTHER),
    )
    Button(
        onClick = vm::save,
        enabled = state.chosen.isNotEmpty() || state.otherShare.isNotBlank(),
        modifier = Modifier.focusRing(CircleShape).testTag(TestTags.ADD_DONE),
    ) { Text(stringResource(R.string.add_done)) }
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onToggle: () -> Unit, tag: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .focusRing(RoundedCornerShape(8.dp))
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .testTag(tag)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(text, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Going through the folders of a share to the one to add; Back goes one folder up. */
@Composable
private fun FolderStep(state: AddServerState, vm: AddServerViewModel, first: FocusRequester) {
    Button(
        onClick = vm::pickHere,
        modifier = Modifier.focusRequester(first).focusRing(CircleShape).testTag(TestTags.ADD_PICK),
    ) { Text(stringResource(R.string.add_folder_pick, state.browsing.lastOrNull().orEmpty())) }
    val folders = state.folders
    when {
        folders == null -> Connecting()
        state.browseFailure != null -> Failure(failureMessage(state.browseFailure))
        folders.isEmpty() -> Text(stringResource(R.string.add_folder_empty), style = MaterialTheme.typography.bodyMedium)
        else -> folders.forEach { name ->
            ChoiceRow(title = name, icon = R.drawable.ic_folder, tag = TestTags.addFolder(name), onClick = { vm.enter(name) })
        }
    }
}

@Composable
private fun ChoiceRow(
    title: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: Int? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxWidth().focusRing(shape).testTag(tag).clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(painterResource(icon), contentDescription = null)
                Spacer(Modifier.size(16.dp))
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Connecting(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(stringResource(R.string.home_connecting), modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Failure(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(TestTags.ADD_FAILURE))
}
