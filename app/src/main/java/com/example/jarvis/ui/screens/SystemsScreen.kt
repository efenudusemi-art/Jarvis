package com.example.jarvis.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.jarvis.data.CustomTool
import com.example.jarvis.data.SystemsSubTab
import com.example.jarvis.ui.JarvisUiState
import com.example.jarvis.ui.JarvisViewModel
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.HudBorder
import com.example.ui.theme.HudSurface
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ReactorAmber
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SuccessEmerald

@Composable
fun SystemsScreen(
    state: JarvisUiState,
    onSelectSubTab: (SystemsSubTab) -> Unit,
    onAddNote: (String) -> Unit,
    onDeleteNote: (String) -> Unit,
    onAddTimer: (label: String, seconds: Int) -> Unit,
    onExtendTimer: (String) -> Unit,
    onRemoveTimer: (String) -> Unit,
    onRemoveReminder: (String) -> Unit,
    onToggleTool: (String) -> Unit,
    onDeleteTool: (String) -> Unit,
    onTestTool: (CustomTool, String) -> Unit,
    onDismissTestOutput: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "SYSTEMS & MEMORY",
            style = MaterialTheme.typography.headlineSmall,
            color = ArcCyan,
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 10.dp),
        )

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .padding(bottom = 12.dp),
        ) {
            val tabs = listOf(
                SystemsSubTab.NOTES to "Notes (${state.notes.size})",
                SystemsSubTab.TIMERS to "Timers",
                SystemsSubTab.TOOLS to "Tools (${state.customTools.size})",
            )
            tabs.forEachIndexed { index, (tab, label) ->
                SegmentedButton(
                    selected = state.systemsSubTab == tab,
                    onClick = { onSelectSubTab(tab) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                    modifier = Modifier.testTag("systems_tab_${tab.name.lowercase()}"),
                ) {
                    Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }

        Box(modifier = Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth()) {
            when (state.systemsSubTab) {
                SystemsSubTab.NOTES -> NotesPanel(state, onAddNote, onDeleteNote)
                SystemsSubTab.TIMERS -> TimersPanel(state, onAddTimer, onExtendTimer, onRemoveTimer, onRemoveReminder)
                SystemsSubTab.TOOLS -> ToolsPanel(state, onToggleTool, onDeleteTool, onTestTool)
            }
        }
    }

    state.customToolTestOutput?.let { (toolName, output) ->
        AlertDialog(
            onDismissRequest = onDismissTestOutput,
            title = { Text("Sandbox Result · $toolName", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    text = output,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ArcCyan,
                )
            },
            confirmButton = {
                TextButton(onClick = onDismissTestOutput) { Text("Close") }
            },
        )
    }
}

@Composable
private fun NotesPanel(
    state: JarvisUiState,
    onAddNote: (String) -> Unit,
    onDeleteNote: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Write a new note…") },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("new_note_input"),
            )
            Button(
                onClick = {
                    if (draft.isNotBlank()) {
                        onAddNote(draft)
                        draft = ""
                    }
                },
                modifier = Modifier.height(54.dp).testTag("add_note_button"),
            ) {
                Icon(Icons.Default.Add, contentDescription = "Save note")
            }
        }
        if (state.notes.isEmpty()) {
            EmptyHudState(Icons.Outlined.Description, "No saved notes yet.", "Tell Jarvis \"save a note to buy arc cells\" or type one above.")
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(state.notes, key = { it.id }) { note ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = HudSurface.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, HudBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(note.content, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    text = JarvisViewModel.formatTimestamp(note.createdAtMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onDeleteNote(note.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete note", tint = SignalRed)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimersPanel(
    state: JarvisUiState,
    onAddTimer: (String, Int) -> Unit,
    onExtendTimer: (String) -> Unit,
    onRemoveTimer: (String) -> Unit,
    onRemoveReminder: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        ) {
            listOf(60 to "+1m", 300 to "+5m", 900 to "+15m", 1800 to "+30m").forEach { (sec, label) ->
                Surface(
                    onClick = { onAddTimer("$label Focus Timer", sec) },
                    shape = RoundedCornerShape(14.dp),
                    color = HudSurface.copy(alpha = 0.9f),
                    border = BorderStroke(1.dp, ArcCyan.copy(alpha = 0.45f)),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text(label, style = MaterialTheme.typography.labelLarge, color = ArcCyan)
                    }
                }
            }
        }

        if (state.timers.isEmpty() && state.reminders.isEmpty()) {
            EmptyHudState(Icons.Outlined.Notifications, "No active timers or reminders.", "Say \"set a 5 minute timer\" or tap a preset above.")
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(state.timers, key = { it.id }) { timer ->
                    val remaining = ((timer.endTimeMs - state.currentTimeMs) / 1000L).coerceAtLeast(0L).toInt()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = HudSurface.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, if (timer.isCompleted) SuccessEmerald else ReactorAmber.copy(alpha = 0.65f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Timer, contentDescription = null, tint = if (timer.isCompleted) SuccessEmerald else ReactorAmber)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(timer.label, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (timer.isCompleted) "COMPLETE" else JarvisViewModel.formatDuration(remaining),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (timer.isCompleted) SuccessEmerald else ReactorAmber,
                                )
                            }
                            if (!timer.isCompleted) {
                                IconButton(onClick = { onExtendTimer(timer.id) }) {
                                    Icon(Icons.Default.Add, contentDescription = "Add 1 minute", tint = ArcCyan)
                                }
                            }
                            IconButton(onClick = { onRemoveTimer(timer.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove timer", tint = SignalRed)
                            }
                        }
                    }
                }
                items(state.reminders, key = { it.id }) { rem ->
                    val remainSec = ((rem.triggerAtMs - state.currentTimeMs) / 1000L).coerceAtLeast(0L).toInt()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = HudSurface.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, HudBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rem.label, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (rem.isFired) "FIRED" else "In ${JarvisViewModel.formatDuration(remainSec)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArcCyan,
                                )
                            }
                            IconButton(onClick = { onRemoveReminder(rem.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete reminder", tint = SignalRed)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolsPanel(
    state: JarvisUiState,
    onToggleTool: (String) -> Unit,
    onDeleteTool: (String) -> Unit,
    onTestTool: (CustomTool, String) -> Unit,
) {
    var toolToTest by remember { mutableStateOf<CustomTool?>(null) }
    var testInputJson by remember { mutableStateOf("{}") }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        item {
            Text(
                text = "APPROVED SELF-PROGRAMMED TOOLS",
                style = MaterialTheme.typography.labelMedium,
                color = ArcCyan,
            )
        }
        if (state.customTools.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = HudSurface.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, HudBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Outlined.Build, contentDescription = null, tint = ArcCyan, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.height(6.dp))
                        Text("No custom tools installed yet.", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Ask Jarvis to build a custom utility (e.g., \"Create a tip splitter tool\") — he will show the code and ask your approval first.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(state.customTools, key = { it.id }) { tool ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = HudSurface.copy(alpha = 0.9f),
                    border = BorderStroke(1.dp, if (tool.enabled) ArcCyan.copy(alpha = 0.55f) else HudBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Code, contentDescription = null, tint = ArcCyan, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tool.name, style = MaterialTheme.typography.labelLarge, color = ArcCyan, modifier = Modifier.weight(1f))
                            Switch(checked = tool.enabled, onCheckedChange = { onToggleTool(tool.id) })
                        }
                        Text(tool.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (tool.parametersHint.isNotBlank()) {
                            Text("Inputs: ${tool.parametersHint}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF020812), RoundedCornerShape(8.dp))
                                .padding(10.dp),
                        ) {
                            Text(tool.code, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall, color = Color(0xFF9EF0FF))
                        }
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            IconButton(onClick = {
                                toolToTest = tool
                                testInputJson = "{}"
                            }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Test run tool", tint = SuccessEmerald)
                            }
                            IconButton(onClick = { onDeleteTool(tool.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete tool", tint = SignalRed)
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "BUILT-IN DEVICE TOOLS (PERSONAL MODE)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val builtins = listOf(
            "Background Wake Word Service" to "Foreground microphone service listens for \"Hey Jarvis\" even when switching apps.",
            "Screen Control (Accessibility)" to "Back, Home, Recents, Notifications, Screenshot, Lock, read text, tap by label, scroll, and type.",
            "Direct Call & Direct SMS" to "Places calls (CALL_PHONE) and sends SMS (SEND_SMS) directly after approval.",
            "WhatsApp & Web Links" to "Opens wa.me chats and sanitized https websites.",
            "Maps & YouTube" to "Opens Google Maps directions and YouTube search results.",
            "Full App Launcher" to "Finds and launches any installed app by name (QUERY_ALL_PACKAGES).",
            "Timers & Reminders" to "Live countdowns and local notifications inside the app.",
            "Time, Math & Notes" to "Local clock, recursive math evaluator, and persistent notes.",
            "Torch, Haptics & Battery" to "CameraManager flashlight, vibration patterns, and BatteryManager telemetry.",
        )
        items(builtins) { (name, desc) ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = HudSurface.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, HudBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    toolToTest?.let { tool ->
        AlertDialog(
            onDismissRequest = { toolToTest = null },
            title = { Text("Run ${tool.name}") },
            text = {
                Column {
                    Text(
                        text = if (tool.parametersHint.isNotBlank()) "JSON inputs (${tool.parametersHint}):" else "JSON inputs:",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = testInputJson,
                        onValueChange = { testInputJson = it },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onTestTool(tool, testInputJson)
                    toolToTest = null
                }) { Text("Run in Sandbox") }
            },
            dismissButton = {
                TextButton(onClick = { toolToTest = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun EmptyHudState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = ArcCyan.copy(alpha = 0.65f), modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
