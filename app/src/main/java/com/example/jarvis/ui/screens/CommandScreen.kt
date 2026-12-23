package com.example.jarvis.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.jarvis.data.OrbMode
import com.example.jarvis.ui.JarvisUiState
import com.example.jarvis.ui.components.ActiveTimerStrip
import com.example.jarvis.ui.components.ArcReactorOrb
import com.example.jarvis.ui.components.ChatMessageCard
import com.example.jarvis.ui.components.QuickCommandRow
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanBright
import com.example.ui.theme.HudBorder
import com.example.ui.theme.HudSurface
import com.example.ui.theme.ReactorAmber
import com.example.ui.theme.SignalRed
import com.example.ui.theme.StarkCobalt
import com.example.ui.theme.VoidNavy

@Composable
fun CommandScreen(
    state: JarvisUiState,
    onMicClick: () -> Unit,
    onToggleWakeWord: () -> Unit,
    onStopSpeaking: () -> Unit,
    onStopEverything: () -> Unit,
    onTorchToggle: () -> Unit,
    onSendCommand: (String) -> Unit,
    onSpeakMessage: (String) -> Unit,
    onApproveAction: (String) -> Unit,
    onCancelAction: (String) -> Unit,
    onApproveTool: (String) -> Unit,
    onRejectTool: (String) -> Unit,
    onExtendTimer: (String) -> Unit,
    onCancelTimer: (String) -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    val canSend by remember { derivedStateOf { draft.isNotBlank() } }
    val statusLabel = when (state.orbMode) {
        OrbMode.IDLE -> stringResource(R.string.status_idle)
        OrbMode.WAKE_STANDBY -> stringResource(R.string.status_standby)
        OrbMode.LISTENING -> stringResource(R.string.status_listening)
        OrbMode.THINKING -> "Thinking..."
        OrbMode.SPEAKING -> stringResource(R.string.status_speaking)
        OrbMode.CONFIRM -> stringResource(R.string.status_confirm)
        OrbMode.ERROR -> stringResource(R.string.status_error)
    }
    val statusColor = remember(state.orbMode) {
        when (state.orbMode) {
            OrbMode.IDLE, OrbMode.LISTENING, OrbMode.SPEAKING -> ArcCyan
            OrbMode.WAKE_STANDBY, OrbMode.THINKING -> StarkCobalt
            OrbMode.CONFIRM -> ReactorAmber
            OrbMode.ERROR -> SignalRed
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top HUD Status Bar
        Row(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = stringResource(R.string.brand_mark),
                    style = MaterialTheme.typography.headlineSmall,
                    color = ArcCyan,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.battery.percentage >= 0) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = HudSurface.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, HudBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.BatteryChargingFull,
                                contentDescription = "Battery percentage",
                                tint = ArcCyan,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "${state.battery.percentage}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onTorchToggle,
                    modifier = Modifier.testTag("top_torch_button"),
                ) {
                    Icon(
                        imageVector = if (state.torchOn) Icons.Default.FlashlightOn else Icons.Default.FlashlightOff,
                        contentDescription = stringResource(R.string.torch_content_desc),
                        tint = if (state.torchOn) ReactorAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    onClick = onStopEverything,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, SignalRed),
                    modifier = Modifier.testTag("stop_everything_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Stop everything",
                            tint = SignalRed,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "STOP",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalRed,
                        )
                    }
                }
            }
        }

        // Arc Reactor Stage
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(vertical = 2.dp),
        ) {
            ArcReactorOrb(
                mode = state.orbMode,
                audioLevel = state.audioLevel,
                orbSize = 158.dp,
                onClick = onMicClick,
            )
            if (state.isBusy) {
                CircularProgressIndicator(
                    color = ArcCyanBright,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(170.dp),
                )
            }
        }

        // Live Partial Transcript
        AnimatedVisibility(visible = state.partialTranscript.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, ArcCyan.copy(alpha = 0.6f)),
                modifier = Modifier
                    .padding(bottom = 6.dp)
                    .widthIn(max = 560.dp),
            ) {
                Text(
                    text = "“${state.partialTranscript}”",
                    style = MaterialTheme.typography.labelLarge,
                    color = ArcCyanBright,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }

        // Active Timer Banner
        ActiveTimerStrip(
            timers = state.timers,
            nowMs = state.currentTimeMs,
            onExtend = onExtendTimer,
            onCancel = onCancelTimer,
            modifier = Modifier
                .widthIn(max = 720.dp)
                .padding(bottom = 6.dp),
        )

        // Scrolling Chat Log
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .testTag("chat_log_list"),
            contentPadding = PaddingValues(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(state.messages, key = { it.id }) { msg ->
                ChatMessageCard(
                    message = msg,
                    onSpeak = onSpeakMessage,
                    onApproveAction = onApproveAction,
                    onCancelAction = onCancelAction,
                    onApproveTool = onApproveTool,
                    onRejectTool = onRejectTool,
                )
            }
            if (state.isBusy) {
                item(key = "thinking_indicator") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = HudSurface.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, ArcCyan.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .padding(vertical = 4.dp)
                            .testTag("thinking_indicator"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                color = ArcCyan,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Thinking...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ArcCyanBright,
                            )
                        }
                    }
                }
            }
        }

        // Quick Action Chips
        QuickCommandRow(
            onCommand = onSendCommand,
            onTorchToggle = onTorchToggle,
            torchOn = state.torchOn,
            modifier = Modifier
                .widthIn(max = 720.dp)
                .padding(vertical = 6.dp),
        )

        // Bottom Voice + Text Command Dock
        Row(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Wake Word Toggle
            Surface(
                onClick = onToggleWakeWord,
                shape = CircleShape,
                color = if (state.settings.wakeWordEnabled) MaterialTheme.colorScheme.primaryContainer else HudSurface,
                border = BorderStroke(1.dp, if (state.settings.wakeWordEnabled) ArcCyan else HudBorder),
                modifier = Modifier.testTag("wake_word_toggle_button"),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Hearing,
                        contentDescription = stringResource(R.string.wake_word_label),
                        tint = if (state.settings.wakeWordEnabled) ArcCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            // Text Fallback Input
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = {
                    Text(
                        text = stringResource(R.string.input_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(26.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ArcCyan,
                    unfocusedBorderColor = HudBorder,
                    focusedContainerColor = HudSurface.copy(alpha = 0.9f),
                    unfocusedContainerColor = HudSurface.copy(alpha = 0.78f),
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (draft.isNotBlank()) {
                            onSendCommand(draft)
                            draft = ""
                        }
                    }
                ),
                trailingIcon = {
                    IconButton(
                        onClick = {
                            if (draft.isNotBlank()) {
                                onSendCommand(draft)
                                draft = ""
                            }
                        },
                        modifier = Modifier.testTag("send_command_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.send_content_desc),
                            tint = if (canSend) ArcCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("command_text_input"),
            )

            // Large Push-to-Talk Hero Mic / Stop Speaking FAB
            FloatingActionButton(
                onClick = {
                    if (state.isSpeaking) onStopSpeaking() else onMicClick()
                },
                shape = CircleShape,
                containerColor = when {
                    state.isSpeaking -> ReactorAmber
                    state.orbMode == OrbMode.LISTENING -> SignalRed
                    else -> ArcCyan
                },
                contentColor = VoidNavy,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
                modifier = Modifier
                    .size(56.dp)
                    .testTag("mic_fab_button"),
            ) {
                Icon(
                    imageVector = when {
                        state.isSpeaking -> Icons.Default.Stop
                        state.orbMode == OrbMode.LISTENING -> Icons.Default.GraphicEq
                        else -> Icons.Default.Mic
                    },
                    contentDescription = if (state.isSpeaking) {
                        stringResource(R.string.stop_speech_desc)
                    } else {
                        stringResource(R.string.mic_content_desc)
                    },
                    tint = Color(0xFF030711),
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}
