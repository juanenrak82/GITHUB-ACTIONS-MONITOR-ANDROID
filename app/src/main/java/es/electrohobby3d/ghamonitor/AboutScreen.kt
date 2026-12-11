// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - About: the version, the licences, who makes the app, and the update from its own releases (only when the person asks).
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import es.electrohobby3d.ghamonitor.core.AvailableUpdate

@Composable
fun AboutScreen(ui: UiState, model: MonitorViewModel) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        ScreenTitle(stringResource(R.string.about_title), stringResource(R.string.about_version, BuildConfig.VERSION_NAME))
        Muted(stringResource(R.string.about_build, BuildConfig.VERSION_CODE))

        Panel(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Text(stringResource(R.string.update_title), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.update_consent))
            UpdateBody(ui.update, model)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { model.checkForUpdate() },
                    enabled = ui.update !is UpdateState.Checking && ui.update !is UpdateState.Downloading,
                    modifier = Modifier.testTag("update-check"),
                ) { Text(stringResource(R.string.btn_update_check)) }
            }
        }

        Panel(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Text(stringResource(R.string.about_made_by), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.about_author))
            Muted(stringResource(R.string.about_license))
            if (ui.repository.isNotEmpty()) {
                OutlinedButton(onClick = { open(context, "https://github.com/" + ui.repository) }, modifier = Modifier.padding(top = 8.dp).testTag("about-source")) { Text(stringResource(R.string.btn_about_source)) }
            }
        }

        Panel(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Text(stringResource(R.string.about_notices_title), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.about_notices))
        }

        OutlinedButton(onClick = { model.showAbout(false) }, modifier = Modifier.padding(vertical = 16.dp).testTag("about-back")) { Text(stringResource(R.string.btn_back)) }
    }
}

@Composable
private fun UpdateBody(state: UpdateState, model: MonitorViewModel) {
    when (state) {
        UpdateState.Idle -> Unit
        UpdateState.Checking -> Text(stringResource(R.string.update_checking), modifier = Modifier.padding(top = 8.dp))
        UpdateState.UpToDate -> Text(stringResource(R.string.update_up_to_date), color = MonitorColors.Ok, modifier = Modifier.padding(top = 8.dp).testTag("update-current"))
        is UpdateState.Available -> Offer(state.update, model)
        is UpdateState.Downloading -> Text(
            if (state.percent == null) stringResource(R.string.update_downloading_unknown, state.update.version) else stringResource(R.string.update_downloading, state.update.version, state.percent),
            modifier = Modifier.padding(top = 8.dp).testTag("update-downloading"),
        )
        is UpdateState.NeedsPermission -> {
            Text(stringResource(R.string.update_permission), modifier = Modifier.padding(top = 8.dp))
            Button(onClick = { model.openInstallPermission() }, modifier = Modifier.padding(top = 8.dp).testTag("update-permission")) { Text(stringResource(R.string.btn_update_permission)) }
        }
        is UpdateState.Installing -> Text(stringResource(R.string.update_installing), modifier = Modifier.padding(top = 8.dp))
        is UpdateState.Failed -> Text(stringResource(state.problem.res()), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp).testTag("update-error"))
    }
}

/** A newer version: what it says of itself (as text, never run) and the one button that downloads it. Nothing is downloaded before the button is pressed. */
@Composable
private fun Offer(update: AvailableUpdate, model: MonitorViewModel) {
    Text(stringResource(R.string.update_available, update.version), color = MonitorColors.Accent, modifier = Modifier.padding(top = 8.dp).testTag("update-offer"))
    if (update.notes.isNotEmpty()) {
        Text(stringResource(R.string.update_notes_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        Muted(update.notes.take(1200))
    }
    Button(onClick = { model.downloadAndInstall() }, modifier = Modifier.padding(top = 8.dp).testTag("update-install")) { Text(stringResource(R.string.btn_update_install)) }
}

/** Opens a link of this app's own repository in the browser; nothing happens when no browser exists. */
private fun open(context: Context, link: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        // no browser on the phone: there is nothing else to do
    }
}
