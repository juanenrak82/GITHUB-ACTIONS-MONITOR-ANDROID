// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the connection: pairing with a code, or the address and access token (sealed in the Keystore), signing in when the monitor asks for it, and the other settings.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import es.electrohobby3d.ghamonitor.core.Elapsed

@Composable
fun SettingsScreen(ui: UiState, model: MonitorViewModel) {
    var url by rememberSaveable(ui.settings.baseUrl) { mutableStateOf(ui.settings.baseUrl) }
    var token by remember { mutableStateOf("") }          // not saveable: a token or a password never goes into the saved state of the activity
    var user by rememberSaveable(ui.settings.userName) { mutableStateOf(ui.settings.userName) }
    var password by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        ScreenTitle(stringResource(R.string.settings_title), stringResource(R.string.about_version, BuildConfig.VERSION_NAME))
        UpdateNotice(ui, model)
        ErrorLine(ui, model)
        WaitingLine(ui, true)

        PairPanel(ui, model)

        Panel(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Text(stringResource(R.string.manual_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.manual_hint), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
            if (ui.settings.paired) Text(stringResource(R.string.settings_paired), color = MonitorColors.Ok, modifier = Modifier.padding(top = 4.dp).testTag("paired"))
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(stringResource(R.string.settings_url)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("settings-url"),
            )
            ui.urlProblem?.let { Text(stringResource(it.res()), color = MaterialTheme.colorScheme.error) }
            SecretField(
                value = token,
                onValueChange = { token = it },
                label = stringResource(R.string.settings_token),
                supporting = stringResource(if (ui.settings.token.isEmpty()) R.string.settings_token_empty else R.string.settings_token_kept),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                tag = "settings-token",
            )
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { model.saveSettings(url, token); token = "" }, modifier = Modifier.testTag("settings-save")) { Text(stringResource(R.string.btn_save)) }
                OutlinedButton(onClick = { model.forgetToken() }, enabled = ui.settings.token.isNotEmpty()) { Text(stringResource(R.string.btn_forget_token)) }
            }
            when (ui.notice) {
                Notice.SETTINGS_SAVED -> Text(stringResource(R.string.settings_saved), modifier = Modifier.padding(top = 8.dp))
                Notice.TOKEN_FORGOTTEN -> Text(stringResource(R.string.settings_token_forgotten), modifier = Modifier.padding(top = 8.dp))
                Notice.CONNECTED -> Text(stringResource(R.string.settings_connected), color = MonitorColors.Ok, modifier = Modifier.padding(top = 8.dp).testTag("connected"))
                Notice.SIGNED_OUT -> Text(stringResource(R.string.settings_signed_out), modifier = Modifier.padding(top = 8.dp))
                Notice.CACHE_CLEARED -> Text(stringResource(R.string.cache_cleared), modifier = Modifier.padding(top = 8.dp))
                Notice.PROFILE_SAVED, Notice.PROFILE_DELETED, Notice.CHANNEL_SAVED, null -> Unit      // these are shown by the remote servers section
            }
        }

        if (ui.settings.session.isNotEmpty()) {
            Panel(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text(stringResource(R.string.settings_signed_in, ui.settings.userName))
                OutlinedButton(onClick = { model.signOut() }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.btn_sign_out)) }
            }
        } else if (ui.auth?.needsSignIn == true) {
            Panel(Modifier.fillMaxWidth().padding(top = 12.dp), tint = MonitorColors.Accent) {
                Text(stringResource(R.string.settings_sign_in_needed))
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it.take(64) },
                    label = { Text(stringResource(R.string.settings_user)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("settings-user"),
                )
                SecretField(
                    value = password,
                    onValueChange = { password = it.take(256) },
                    label = stringResource(R.string.settings_password),
                    supporting = stringResource(R.string.settings_password_hint),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    tag = "settings-password",
                )
                Button(onClick = { model.signIn(user, password); password = "" }, modifier = Modifier.padding(top = 8.dp).testTag("settings-signin")) { Text(stringResource(R.string.btn_sign_in)) }
            }
        }

        RemoteSection(ui, model)

        SwitchPanel(R.string.settings_lessons, R.string.settings_lessons_hint, ui.settings.showLessons, "settings-lessons") { model.setShowLessons(it) }
        SwitchPanel(R.string.settings_cache, R.string.settings_cache_hint, ui.settings.cacheEnabled, "settings-cache") { model.setCacheEnabled(it) }
        OutlinedButton(onClick = { model.clearCacheByHand() }, modifier = Modifier.padding(top = 8.dp).testTag("cache-clear")) { Text(stringResource(R.string.btn_cache_clear)) }
        SwitchPanel(R.string.settings_update_check, R.string.settings_update_check_hint, ui.settings.updateCheckOnStart, "settings-update-check") { model.setUpdateCheckOnStart(it) }
        Button(onClick = { model.showAbout(true) }, modifier = Modifier.padding(top = 8.dp).testTag("open-about")) { Text(stringResource(R.string.btn_about)) }

        CallDetails(ui)

        Text(stringResource(R.string.settings_help_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
        Text(stringResource(R.string.settings_help), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
    }
}

@Composable
private fun SwitchPanel(@StringRes title: Int, @StringRes hint: Int, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Panel(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
            }
            Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
        }
    }
}

/** The easy way in: the code (or the link) that the monitor shows with its QR code, spent once; the monitor gives this phone a token of its own. */
@Composable
private fun PairPanel(ui: UiState, model: MonitorViewModel) {
    val draft = ui.pairDraft
    var link by rememberSaveable(draft) { mutableStateOf(draft?.address.orEmpty().ifEmpty { ui.settings.baseUrl }) }
    var code by rememberSaveable(draft) { mutableStateOf(draft?.code.orEmpty()) }
    Panel(Modifier.fillMaxWidth().padding(top = 12.dp), tint = MonitorColors.Accent) {
        Text(stringResource(R.string.pair_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.pair_hint), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
        OutlinedTextField(
            value = link,
            onValueChange = { link = it.take(600) },
            label = { Text(stringResource(R.string.pair_link)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("pair-link"),
        )
        ui.pairUrlProblem?.let { Text(stringResource(it.res()), color = MaterialTheme.colorScheme.error) }
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.take(40) },
            label = { Text(stringResource(R.string.pair_code)) },
            supportingText = { Text(stringResource(R.string.pair_code_hint)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("pair-code"),
        )
        Button(onClick = { model.pair(link, code); code = "" }, modifier = Modifier.padding(top = 8.dp).testTag("pair-go")) { Text(stringResource(R.string.btn_pair)) }
    }
}

/** The last calls with the route of the monitor and how long each took: where the time goes when something is slow. */
@Composable
private fun CallDetails(ui: UiState) {
    Panel(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(stringResource(R.string.calls_title), style = MaterialTheme.typography.titleMedium)
        if (ui.calls.isEmpty()) Muted(stringResource(R.string.calls_empty))
        for (call in ui.calls) {
            val slow = if (call.elapsedMs >= ui.slowAfterMs) stringResource(R.string.call_slow) else ""
            val line = listOf(call.path, Elapsed.text(call.elapsedMs), slow).filter { it.isNotEmpty() }.joinToString(" - ")
            Text(line, style = MaterialTheme.typography.bodySmall, color = if (call.key == null) MonitorColors.Text else MonitorColors.Error)
            call.key?.let { Muted(stringResource(it.res())) }
        }
    }
}
