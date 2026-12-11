package com.bubu.agentworkspace.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.R

/**
 * Settings page (v1.2, Group C item 16) — the 5th bottom-nav tab.
 * Sections: Language, Mode, Room ID + PIN, Notebook, Network
 * (added with item 15), Skills (added with item 9), Briefing time,
 * App Lock shortcut, About.
 *
 * What is NOT here, honestly: Remote mode is not configured, the
 * Room ID + PIN join flow does not exist yet, and there is no VPN
 * tunnel (the Network section says so). Nothing is faked.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenNotebook: () -> Unit,
    onOpenSkills: (() -> Unit)? = null,
    onOpenNetwork: (() -> Unit)? = null,
    onOpenSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()

    LazyColumn(modifier.padding(16.dp)) {
        item {
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineSmall)
            state.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(12.dp))
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.titleMedium)
                    LanguageOption("system", stringResource(R.string.settings_language_system), state.language) { viewModel.setLanguage(it) }
                    LanguageOption("id", stringResource(R.string.settings_language_indonesian), state.language) { viewModel.setLanguage(it) }
                    LanguageOption("en", stringResource(R.string.settings_language_english), state.language) { viewModel.setLanguage(it) }
                    Text(
                        stringResource(R.string.settings_language_note),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(stringResource(R.string.settings_mode), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.settings_mode_solo), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.settings_mode_remote_not_configured), style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(stringResource(R.string.settings_room), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.settings_room_not_set_up), style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(stringResource(R.string.settings_notebook), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.settings_notebook_blurb), style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Text(stringResource(R.string.settings_notebook_ai_append_default), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(checked = state.notebookAiAppendDefault, onCheckedChange = { viewModel.setNotebookAiAppendDefault(it) })
                    }
                    Button(onClick = onOpenNotebook, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.settings_open_notebook))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (onOpenSkills != null) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.settings_skills), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.settings_skills_blurb), style = MaterialTheme.typography.bodySmall)
                        Button(onClick = onOpenSkills, modifier = Modifier.padding(top = 8.dp)) {
                            Text(stringResource(R.string.settings_open_skills))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        if (onOpenNetwork != null) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.settings_network), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.settings_network_blurb), style = MaterialTheme.typography.bodySmall)
                        Button(onClick = onOpenNetwork, modifier = Modifier.padding(top = 8.dp)) {
                            Text(stringResource(R.string.settings_open_network))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(stringResource(R.string.settings_briefing), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.settings_briefing_blurb), style = MaterialTheme.typography.bodySmall)
                    if (state.briefingRows.isEmpty()) {
                        Text(stringResource(R.string.settings_briefing_no_rooms), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        items(state.briefingRows, key = { it.roomId }) { row ->
            BriefingRowCard(row, onSave = { enabled, time -> viewModel.setBriefing(row.roomId, enabled, time) })
        }
        item { Spacer(Modifier.height(12.dp)) }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(stringResource(R.string.settings_app_lock), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.settings_app_lock_blurb), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = onOpenSession, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.settings_open_session))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.settings_about_version), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.design_by), style = MaterialTheme.typography.bodySmall)
                    Text("https://github.com/switchchange/Agent-Workspace", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun LanguageOption(value: String, label: String, selected: String, onSelect: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        RadioButton(selected = selected == value, onClick = { onSelect(value) })
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun BriefingRowCard(row: BriefingRow, onSave: (Boolean, String) -> Unit) {
    var enabled by remember(row.roomId, row.enabled) { mutableStateOf(row.enabled) }
    var time by remember(row.roomId, row.timeWib) { mutableStateOf(row.timeWib) }
    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(row.roomName, style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Briefing", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = time,
                    onValueChange = { time = it },
                    label = { Text("Time (HH:mm WIB)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { onSave(enabled, time) }, modifier = Modifier.padding(start = 8.dp)) { Text("Save") }
            }
        }
    }
}
