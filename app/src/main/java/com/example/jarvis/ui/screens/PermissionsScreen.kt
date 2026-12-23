package com.example.jarvis.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.jarvis.data.OrbMode
import com.example.jarvis.ui.components.ArcReactorOrb
import com.example.jarvis.ui.components.starkHudBackdrop
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.HudBorder
import com.example.ui.theme.HudSurface
import com.example.ui.theme.SuccessEmerald

@Composable
fun PermissionsScreen(
    micGranted: Boolean,
    notificationsGranted: Boolean,
    accessibilityEnabled: Boolean,
    notificationListenerEnabled: Boolean,
    batteryOptimizedExempt: Boolean,
    overlayGranted: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onContinueTextMode: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .starkHudBackdrop()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.brand_mark),
            style = MaterialTheme.typography.displaySmall,
            color = ArcCyan,
        )
        Text(
            text = stringResource(R.string.permissions_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(18.dp))
        ArcReactorOrb(
            mode = OrbMode.WAKE_STANDBY,
            audioLevel = 0.25f,
            orbSize = 154.dp,
            onClick = onRequestPermissions,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.permissions_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 460.dp),
        )
        Spacer(Modifier.height(20.dp))

        Column(
            modifier = Modifier.widthIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PermissionRow(
                icon = Icons.Default.Mic,
                title = "Microphone & Background Listening",
                description = "Push-to-talk and foreground service listening for \"Hey Jarvis\" with boot auto-restart.",
                granted = micGranted,
            )
            PermissionRow(
                icon = Icons.Default.NotificationsActive,
                title = "Notifications, Contacts, Calls & SMS",
                description = "Timer/reminder alerts plus direct phone calls (CALL_PHONE), SMS (SEND_SMS), and contacts.",
                granted = notificationsGranted,
            )
            PermissionRow(
                icon = Icons.Default.Security,
                title = "Screen Control (Accessibility)",
                description = "Tap to open Android Accessibility Settings to read screens, swipe, scroll, tap, type & automate loops.",
                granted = accessibilityEnabled,
                onClick = onOpenAccessibilitySettings,
            )
            PermissionRow(
                icon = Icons.Default.NotificationsActive,
                title = "Notification Reader",
                description = "Tap to allow Jarvis to read incoming phone notifications aloud when you ask.",
                granted = notificationListenerEnabled,
                onClick = onOpenNotificationListenerSettings,
            )
            PermissionRow(
                icon = Icons.Default.Vibration,
                title = "Battery Exemption & Overlay",
                description = if (batteryOptimizedExempt && overlayGranted) {
                    "Unrestricted background operation and overlay ready."
                } else {
                    "Tap to exempt Jarvis from battery killing so background listening stays active."
                },
                granted = batteryOptimizedExempt,
                onClick = onRequestBatteryExemption,
            )
            PermissionRow(
                icon = Icons.Default.Security,
                title = "Draw Over Other Apps (Optional)",
                description = "Tap to open overlay permission settings.",
                granted = overlayGranted,
                onClick = onOpenOverlaySettings,
            )
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onRequestPermissions,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .height(54.dp)
                .testTag("grant_permissions_button"),
        ) {
            Text(
                text = if (micGranted && notificationsGranted) "Initialize Jarvis" else stringResource(R.string.permissions_grant_btn),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(Modifier.height(8.dp))
        TextButton(
            onClick = onContinueTextMode,
            modifier = Modifier.testTag("skip_permissions_button"),
        ) {
            Text(
                text = stringResource(R.string.permissions_skip_btn),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    onClick: (() -> Unit)? = null,
) {
    val border = BorderStroke(1.dp, if (granted) SuccessEmerald.copy(alpha = 0.55f) else HudBorder)
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) SuccessEmerald else ArcCyan,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (granted) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Ready",
                    tint = SuccessEmerald,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(16.dp),
            color = HudSurface.copy(alpha = 0.85f),
            border = border,
            modifier = Modifier.fillMaxWidth(),
        ) { content() }
    } else {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = HudSurface.copy(alpha = 0.85f),
            border = border,
            modifier = Modifier.fillMaxWidth(),
        ) { content() }
    }
}
