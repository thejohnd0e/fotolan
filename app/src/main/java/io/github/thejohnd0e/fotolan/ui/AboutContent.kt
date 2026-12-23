package io.github.thejohnd0e.fotolan.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.update.UpdateCheck
import io.github.thejohnd0e.fotolan.update.UpdateOffer
import io.github.thejohnd0e.fotolan.update.UpdateSources
import io.github.thejohnd0e.fotolan.update.Updater
import io.github.thejohnd0e.fotolan.update.installUpdate

/**
 * About: the version and a check for updates, the update settings, links to the project. With
 * [focusFirst] (TV) the check button takes focus.
 */
@Composable
fun AboutContent(app: FotoLanApp, modifier: Modifier = Modifier, focusFirst: Boolean = false) {
    val updater = app.deps.updater
    val check by updater.state.collectAsStateWithLifecycle()
    val auto by updater.auto.collectAsStateWithLifecycle()
    val beta by updater.beta.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    var firstFocused by remember { mutableStateOf(false) }
    if (focusFirst) {
        // The screen may still be coming in on the first frame: ask again until the button has focus.
        LaunchedEffect(Unit) {
            repeat(30) {
                withFrameNanos { }
                if (firstFocused) return@LaunchedEffect
                runCatching { first.requestFocus() }
            }
        }
    }
    val row = RoundedCornerShape(12.dp)
    // On a TV, focusable even in touch mode (an air mouse, a test): the remote must still reach every row.
    val tv = if (focusFirst) Modifier.focusProperties { canFocus = true } else Modifier
    Column(
        modifier.widthIn(max = 720.dp).verticalScroll(rememberScrollState()).testTag(TestTags.ABOUT),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(R.string.about_version, updater.currentVersion),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(TestTags.ABOUT_VERSION),
        )
        Text(stringResource(R.string.about_summary), style = MaterialTheme.typography.bodyMedium)

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            val ready = check as? UpdateCheck.Ready
            // One button that never goes away or gets disabled: on a TV it must keep the focus. A press
            // during a check does nothing.
            Button(
                onClick = { if (ready != null) startInstall(context, updater, ready.offer) else updater.check() },
                colors = if (ready != null) ButtonDefaults.buttonColors() else ButtonDefaults.outlinedButtonColors(),
                border = if (ready != null) null else ButtonDefaults.outlinedButtonBorder(enabled = true),
                modifier = tv.focusRequester(first).onFocusChanged { firstFocused = it.isFocused }.focusRing(row)
                    .testTag(if (ready != null) TestTags.ABOUT_INSTALL else TestTags.ABOUT_CHECK),
            ) {
                Text(if (ready != null) stringResource(R.string.update_install_version, ready.offer.version) else stringResource(R.string.update_check))
            }
            val status = when (val now = check) {
                UpdateCheck.Idle -> null
                UpdateCheck.Checking -> stringResource(R.string.update_checking)
                is UpdateCheck.Downloading ->
                    if (now.percent == null) stringResource(R.string.update_downloading, now.version)
                    else stringResource(R.string.update_downloading_percent, now.version, now.percent)
                UpdateCheck.Latest -> stringResource(R.string.update_latest)
                UpdateCheck.Failed -> stringResource(R.string.update_failed)
                is UpdateCheck.Ready -> stringResource(R.string.update_ready)
            }
            status?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag(TestTags.ABOUT_STATUS))
            }
        }

        (check as? UpdateCheck.Downloading)?.let { loading ->
            val bar = Modifier.fillMaxWidth().padding(top = 4.dp).testTag(TestTags.ABOUT_PROGRESS)
            val percent = loading.percent
            if (percent == null) LinearProgressIndicator(bar) else LinearProgressIndicator(progress = { percent / 100f }, modifier = bar)
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SwitchRow(stringResource(R.string.update_auto), stringResource(R.string.update_auto_note), auto, updater::setAuto, tv.testTag(TestTags.ABOUT_AUTO))
        SwitchRow(stringResource(R.string.update_beta), stringResource(R.string.update_beta_note), beta, updater::setBeta, tv.testTag(TestTags.ABOUT_BETA))

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        LinkRow(stringResource(R.string.about_github), UpdateSources.REPOSITORY, tv.testTag(TestTags.ABOUT_GITHUB))
        LinkRow(stringResource(R.string.about_issues), UpdateSources.ISSUES, tv)
        LinkRow(stringResource(R.string.about_license), UpdateSources.LICENSE, tv)
        Text(
            stringResource(R.string.about_privacy),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun SwitchRow(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .focusRing(shape)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A link; a device without a browser (many TVs) says the address instead, which is also written under it. */
@Composable
private fun LinkRow(title: String, url: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .focusRing(shape)
            .clickable { openLink(context, url) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(url.removePrefix("https://"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(painterResource(R.drawable.ic_open), contentDescription = null, modifier = Modifier.size(20.dp))
    }
}

private fun openLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, context.getString(R.string.about_no_browser, url), Toast.LENGTH_LONG).show()
    }
}

/** Installs [offer]; when Android first wants the permission for it, [updater] remembers to go on after that. */
fun startInstall(context: Context, updater: Updater, offer: UpdateOffer) {
    if (!installUpdate(context, offer, onPermissionAsked = { updater.awaitPermission(offer) })) Toast.makeText(context, R.string.update_install_failed, Toast.LENGTH_LONG).show()
}

/** "Version … is ready": Install or Later. Shown on the home screen while there is an offer. */
@Composable
fun UpdateOfferDialog(app: FotoLanApp, tv: Boolean = false) {
    val focus = if (tv) Modifier.focusProperties { canFocus = true } else Modifier
    val updater = app.deps.updater
    val offer by updater.offer.collectAsStateWithLifecycle()
    val shown = offer ?: return
    val context = LocalContext.current
    val install = remember { FocusRequester() }
    LaunchedEffect(shown) {
        withFrameNanos { }
        runCatching { install.requestFocus() }
    }
    val shape = RoundedCornerShape(20.dp)
    AlertDialog(
        onDismissRequest = { updater.later(shown) },
        title = { Text(stringResource(R.string.update_title)) },
        text = { Text(stringResource(R.string.update_text, shown.version)) },
        confirmButton = {
            Button(
                onClick = {
                    updater.later(shown)
                    startInstall(context, updater, shown)
                },
                modifier = focus.focusRequester(install).focusRing(shape).testTag(TestTags.UPDATE_INSTALL),
            ) { Text(stringResource(R.string.update_install)) }
        },
        dismissButton = {
            TextButton(onClick = { updater.later(shown) }, modifier = focus.focusRing(shape).testTag(TestTags.UPDATE_LATER)) {
                Text(stringResource(R.string.update_later))
            }
        },
        modifier = Modifier.testTag(TestTags.UPDATE_OFFER),
    )
}
