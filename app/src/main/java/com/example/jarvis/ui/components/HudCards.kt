package com.example.jarvis.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.jarvis.data.ChatMessage
import com.example.jarvis.data.ChatRole
import com.example.jarvis.data.JarvisTimer
import com.example.jarvis.data.PendingActionStatus
import com.example.jarvis.ui.JarvisViewModel
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.HudBorder
import com.example.ui.theme.HudSurface
import com.example.ui.theme.HudSurfaceElevated
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ReactorAmber
import com.example.ui.theme.ReactorAmberContainer
import com.example.ui.theme.SignalRed
import com.example.ui.theme.StarkCobaltContainer
import com.example.ui.theme.SuccessEmerald
import com.example.ui.theme.VoidNavy

fun Modifier.starkHudBackdrop(): Modifier = this.drawBehind {
    drawRect(color = VoidNavy)
    // Top arc radial ambience
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF072B47).copy(alpha = 0.72f), Color.Transparent),
            center = Offset(size.width / 2f, size.height * 0.22f),
            radius = size.maxDimension * 0.6f,
        )
    )
    // Subtle blueprint grid lines
    val step = 36.dp.toPx()
    val gridColor = ArcCyan.copy(alpha = 0.045f)
    var x = 0f
    while (x <= size.width) {
        drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
        x += step
    }
    var y = 0f
    while (y <= size.height) {
        drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        y += step
    }
}

@Composable
fun ActiveTimerStrip(
    timers: List<JarvisTimer>,
    nowMs: Long,
    onExtend: (String) -> Unit,
    onCancel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = timers.filter { !it.isCompleted }
    if (active.isEmpty()) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        active.take(2).forEach { timer ->
            val remaining = ((timer.endTimeMs - nowMs) / 1000L).coerceAtLeast(0L).toInt()
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ReactorAmberContainer.copy(alpha = 0.78f),
                border = BorderStroke(1.dp, ReactorAmber.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Timer,
                        contentDescription = null,
                        tint = ReactorAmber,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = timer.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = JarvisViewModel.formatDuration(remaining),
                            style = MaterialTheme.typography.labelLarge,
                            color = ReactorAmber,
                        )
                    }
                    IconButton(onClick = { onExtend(timer.id) }) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add 1 minute",
                            tint = ReactorAmber,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = { onCancel(timer.id) }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel timer",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun QuickCommandRow(
    onCommand: (String) -> Unit,
    onTorchToggle: () -> Unit,
    torchOn: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HudQuickChip("Time", Icons.Default.Schedule) { onCommand("What time and date is it?") }
        HudQuickChip("Battery", Icons.Default.BatteryChargingFull) { onCommand("Check battery status") }
        HudQuickChip(if (torchOn) "Torch ON" else "Torch", Icons.Default.FlashlightOn, highlighted = torchOn, onClick = onTorchToggle)
        HudQuickChip("1m Timer", Icons.Default.Timer) { onCommand("Set a 1 minute timer") }
        HudQuickChip("Notes", Icons.Outlined.Description) { onCommand("List my notes") }
        HudQuickChip("Maps", Icons.Outlined.Map) { onCommand("Open Google Maps directions to the nearest coffee shop") }
    }
}

@Composable
private fun HudQuickChip(
    label: String,
    icon: ImageVector,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else HudSurface.copy(alpha = 0.88f),
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) ArcCyan else HudBorder,
        ),
        modifier = Modifier.testTag("quick_chip_${label.lowercase().replace(" ", "_")}"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) ArcCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (highlighted) ArcCyan else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun ChatMessageCard(
    message: ChatMessage,
    onSpeak: (String) -> Unit,
    onApproveAction: (String) -> Unit,
    onCancelAction: (String) -> Unit,
    onApproveTool: (String) -> Unit,
    onRejectTool: (String) -> Unit,
) {
    val isUser = message.role == ChatRole.USER
    val isSystem = message.role == ChatRole.SYSTEM
    val alignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = alignment,
    ) {
        val bgColor = when {
            isUser -> StarkCobaltContainer.copy(alpha = 0.85f)
            message.isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
            isSystem -> HudSurface.copy(alpha = 0.65f)
            else -> HudSurfaceElevated.copy(alpha = 0.88f)
        }
        val borderColor = when {
            isUser -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
            message.isError -> SignalRed.copy(alpha = 0.7f)
            message.pendingAction?.status == PendingActionStatus.PENDING -> ReactorAmber.copy(alpha = 0.8f)
            message.proposedTool?.status == PendingActionStatus.PENDING -> ArcCyan.copy(alpha = 0.85f)
            isSystem -> HudBorder.copy(alpha = 0.5f)
            else -> HudBorder
        }

        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp,
            ),
            color = bgColor,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier
                .widthIn(max = 320.dp)
                .animateContentSize(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = when {
                            isUser -> "YOU · ${JarvisViewModel.formatTimestamp(message.timestampMs)}"
                            isSystem -> message.toolBadge ?: "SYSTEM"
                            else -> message.toolBadge ?: "JARVIS · ${JarvisViewModel.formatTimestamp(message.timestampMs)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            message.isError -> SignalRed
                            message.pendingAction?.status == PendingActionStatus.PENDING -> ReactorAmber
                            isUser -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> ArcCyan
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (message.role == ChatRole.JARVIS && !message.isError) {
                        IconButton(
                            onClick = { onSpeak(message.text) },
                            modifier = Modifier.testTag("speak_message_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = stringResource(R.string.replay_speech_desc),
                                tint = ArcCyan.copy(alpha = 0.85f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                // Confirmation card for calls / SMS / WhatsApp / links / apps / delete
                message.pendingAction?.let { action ->
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = VoidNavy.copy(alpha = 0.72f),
                        border = BorderStroke(
                            1.dp,
                            when (action.status) {
                                PendingActionStatus.PENDING -> ReactorAmber.copy(alpha = 0.7f)
                                PendingActionStatus.APPROVED -> SuccessEmerald.copy(alpha = 0.7f)
                                PendingActionStatus.CANCELLED -> HudBorder
                            }
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Security,
                                    contentDescription = null,
                                    tint = ReactorAmber,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = action.summary,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            if (action.detail.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = action.detail,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            when (action.status) {
                                PendingActionStatus.PENDING -> Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = { onApproveAction(message.id) },
                                        colors = ButtonDefaults.buttonColors(containerColor = ReactorAmber, contentColor = VoidNavy),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("approve_action_button"),
                                    ) {
                                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.approve_action), style = MaterialTheme.typography.labelLarge)
                                    }
                                    OutlinedButton(
                                        onClick = { onCancelAction(message.id) },
                                        border = BorderStroke(1.dp, HudBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("cancel_action_button"),
                                    ) {
                                        Text(stringResource(R.string.cancel_action), style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                                PendingActionStatus.APPROVED -> Text(
                                    text = "APPROVED & EXECUTED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SuccessEmerald,
                                )
                                PendingActionStatus.CANCELLED -> Text(
                                    text = "CANCELLED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // Self-programming code proposal approval card
                message.proposedTool?.let { tool ->
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = VoidNavy.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, ArcCyan.copy(alpha = 0.65f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Code,
                                    contentDescription = null,
                                    tint = ArcCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = tool.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ArcCyan,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = tool.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (tool.parametersHint.isNotBlank()) {
                                Text(
                                    text = "Inputs: ${tool.parametersHint}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF020812), RoundedCornerShape(8.dp))
                                    .padding(10.dp),
                            ) {
                                Text(
                                    text = tool.code,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFF9EF0FF),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            when (tool.status) {
                                PendingActionStatus.PENDING -> Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = { onApproveTool(message.id) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("approve_tool_button"),
                                    ) {
                                        Text(stringResource(R.string.approve_tool), style = MaterialTheme.typography.labelMedium)
                                    }
                                    OutlinedButton(
                                        onClick = { onRejectTool(message.id) },
                                        border = BorderStroke(1.dp, HudBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("reject_tool_button"),
                                    ) {
                                        Text(stringResource(R.string.reject_tool), style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                PendingActionStatus.APPROVED -> Text(
                                    text = "APPROVED · REGISTERED IN SANDBOX",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SuccessEmerald,
                                )
                                PendingActionStatus.CANCELLED -> Text(
                                    text = "DECLINED · NOT RUN",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
