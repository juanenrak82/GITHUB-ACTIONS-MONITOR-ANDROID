// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the remote access part of the settings: the master switch, the choice of route and the saved remote servers.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import es.electrohobby3d.ghamonitor.core.ChannelLink
import es.electrohobby3d.ghamonitor.core.ConnectionPlan
import es.electrohobby3d.ghamonitor.core.LinkCheck
import es.electrohobby3d.ghamonitor.core.NotifyChannel
import es.electrohobby3d.ghamonitor.core.ProfileKind
import es.electrohobby3d.ghamonitor.core.RemoteProfile

/** The name of a route in the language of the phone: "home" is the home address, anything else is the name the person gave. */
@Composable
fun routeLabel(id: String, ui: UiState): String = when (id) {
    "" -> ""
    ConnectionPlan.HOME -> stringResource(R.string.route_home)
    else -> ui.profiles.firstOrNull { it.id == id }?.name ?: id
}

@Composable
fun RemoteSection(ui: UiState, model: MonitorViewModel) {
    var editing by remember { mutableStateOf<RemoteProfile?>(null) }
    var adding by remember { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_remote_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.settings_remote_hint), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
            }
            Switch(checked = ui.settings.remoteEnabled, onCheckedChange = { model.setRemoteEnabled(it) }, modifier = Modifier.testTag("settings-remote"))
        }
        if (ui.settings.remoteEnabled) {
            Text(stringResource(R.string.settings_route_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
            RouteChoice(ConnectionPlan.AUTO, stringResource(R.string.route_auto), ui, model)
            RouteChoice(ConnectionPlan.HOME, stringResource(R.string.route_home), ui, model)
            for (profile in ui.profiles) RouteChoice(profile.id, profile.name, ui, model)
            if (ui.activeRoute.isNotEmpty()) {
                Text(stringResource(R.string.route_active, routeLabel(ui.activeRoute, ui)), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Ok, modifier = Modifier.testTag("active-route"))
            }

            Text(stringResource(R.string.profile_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
            if (ui.profiles.isEmpty()) Text(stringResource(R.string.profile_none), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
            for (profile in ui.profiles) {
                Text("${profile.name} - ${stringResource(profile.kind.res())}", modifier = Modifier.padding(top = 6.dp))
                Text(profile.baseUrl, style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { editing = profile; adding = false }) { Text(stringResource(R.string.btn_profile_edit)) }
                    OutlinedButton(onClick = { model.deleteProfile(profile.id); editing = null }) { Text(stringResource(R.string.btn_profile_delete)) }
                }
            }
            when (ui.notice) {
                Notice.PROFILE_SAVED -> Text(stringResource(R.string.profile_saved), modifier = Modifier.padding(top = 8.dp))
                Notice.PROFILE_DELETED -> Text(stringResource(R.string.profile_deleted), modifier = Modifier.padding(top = 8.dp))
                else -> Unit
            }
            if (editing == null && !adding) {
                Button(onClick = { adding = true }, modifier = Modifier.padding(top = 8.dp).testTag("profile-add")) { Text(stringResource(R.string.btn_profile_add)) }
            } else {
                ProfileForm(editing, ui, model) { editing = null; adding = false }
            }
            Text(stringResource(R.string.settings_remote_help), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted, modifier = Modifier.padding(top = 8.dp))
        }
    }
    ChannelPanel(ui, model)
    // The relay of notifications is a design only: the monitor has no push service, so the switch is off and cannot be turned on.
    Panel(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_relay), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.settings_relay_hint), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
            }
            Switch(checked = false, onCheckedChange = null, enabled = false, modifier = Modifier.testTag("settings-relay"))
        }
    }
}

@Composable
private fun RouteChoice(id: String, label: String, ui: UiState, model: MonitorViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = ui.settings.route == id, onClick = { model.setRoute(id) })
        Text(label)
    }
}

@Composable
private fun ProfileForm(profile: RemoteProfile?, ui: UiState, model: MonitorViewModel, close: () -> Unit) {
    var name by remember(profile?.id) { mutableStateOf(profile?.name ?: "") }
    var kind by remember(profile?.id) { mutableStateOf(profile?.kind ?: ProfileKind.VPN) }
    var url by remember(profile?.id) { mutableStateOf(profile?.baseUrl ?: "") }
    var token by remember(profile?.id) { mutableStateOf("") }          // never saved in the state of the activity
    var pin by remember(profile?.id) { mutableStateOf(profile?.pin ?: "") }
    var headerName by remember(profile?.id) { mutableStateOf(profile?.headerName ?: "") }
    var headerValue by remember(profile?.id) { mutableStateOf("") }
    var headerName2 by remember(profile?.id) { mutableStateOf(profile?.headerName2 ?: "") }
    var headerValue2 by remember(profile?.id) { mutableStateOf("") }
    LaunchedEffect(ui.notice) { if (ui.notice == Notice.PROFILE_SAVED) close() }
    val hasToken = profile != null && profile.id in ui.profilesWithToken
    OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, label = { Text(stringResource(R.string.profile_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("profile-name"))
    for (option in ProfileKind.values()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = kind == option, onClick = { kind = option })
            Text(stringResource(option.res()))
        }
    }
    OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text(stringResource(R.string.profile_url)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth().testTag("profile-url"))
    ui.profileUrlProblem?.let { Text(stringResource(it.res()), color = MaterialTheme.colorScheme.error) }
    SecretField(
        value = token,
        onValueChange = { token = it },
        label = stringResource(R.string.profile_token),
        supporting = stringResource(if (hasToken) R.string.settings_token_kept else R.string.settings_token_empty),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        tag = "profile-token",
    )
    OutlinedTextField(
        value = pin,
        onValueChange = { pin = it.take(100) },
        label = { Text(stringResource(R.string.profile_pin)) },
        supportingText = { Text(stringResource(R.string.profile_pin_hint)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("profile-pin"),
    )
    OutlinedTextField(
        value = headerName,
        onValueChange = { headerName = it.take(60) },
        label = { Text(stringResource(R.string.profile_header_name)) },
        supportingText = { Text(stringResource(R.string.profile_header_hint)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    SecretField(
        value = headerValue,
        onValueChange = { headerValue = it.take(300) },
        label = stringResource(R.string.profile_header_value),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        tag = "profile-header-value",
    )
    OutlinedTextField(
        value = headerName2,
        onValueChange = { headerName2 = it.take(60) },
        label = { Text(stringResource(R.string.profile_header_name)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    SecretField(
        value = headerValue2,
        onValueChange = { headerValue2 = it.take(300) },
        label = stringResource(R.string.profile_header_value),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        tag = "profile-header-value2",
    )
    ui.profileProblem?.let { Text(stringResource(it.res()), color = MaterialTheme.colorScheme.error) }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { model.saveProfile(profile?.id ?: "", name, kind, url, token, pin, headerName, headerValue, headerName2, headerValue2); token = ""; headerValue = ""; headerValue2 = "" },
            modifier = Modifier.testTag("profile-save"),
        ) { Text(stringResource(R.string.btn_profile_save)) }
        OutlinedButton(onClick = close) { Text(stringResource(R.string.btn_back)) }
    }
}

/** The chat the monitor sends its alerts to: remembered here and opened with one tap; the app sends nothing to it. */
@Composable
private fun ChannelPanel(ui: UiState, model: MonitorViewModel) {
    val context = LocalContext.current
    var channel by remember(ui.settings.channel) { mutableStateOf(ui.settings.channel) }
    var link by remember(ui.settings.channelLink) { mutableStateOf(ui.settings.channelLink) }
    var failed by remember { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(stringResource(R.string.channel_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.channel_hint), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
        for (option in NotifyChannel.values()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = channel == option, onClick = { channel = option })
                Text(stringResource(option.res()))
            }
        }
        if (channel != NotifyChannel.NONE) {
            OutlinedTextField(
                value = link,
                onValueChange = { link = it.take(ChannelLink.MAX_LENGTH) },
                label = { Text(stringResource(R.string.channel_link)) },
                supportingText = { Text(stringResource(R.string.channel_link_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().testTag("channel-link"),
            )
        }
        if (ui.channelLinkBad) Text(stringResource(R.string.channel_link_invalid), color = MaterialTheme.colorScheme.error)
        if (failed) Text(stringResource(R.string.channel_open_failed), color = MaterialTheme.colorScheme.error)
        if (ui.notice == Notice.CHANNEL_SAVED) Text(stringResource(R.string.channel_saved))
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { model.saveChannel(channel, link) }, modifier = Modifier.testTag("channel-save")) { Text(stringResource(R.string.btn_channel_save)) }
            OutlinedButton(
                onClick = { failed = !openLink(context, ui.settings.channelLink) },
                enabled = ui.settings.channel != NotifyChannel.NONE && ui.settings.channelLink.isNotEmpty(),
            ) { Text(stringResource(R.string.btn_channel_open)) }
        }
    }
}

/** Opens a link that [ChannelLink] accepted, in the app that handles it; false when nothing can open it. */
private fun openLink(context: Context, link: String): Boolean {
    if (link.isEmpty() || ChannelLink.check(link) !is LinkCheck.Good) return false
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}
