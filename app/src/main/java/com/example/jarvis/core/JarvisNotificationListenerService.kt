package com.example.jarvis.core

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class JarvisNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        JarvisRuntimeBridge.setNotificationListenerActive(true)
    }

    override fun onListenerDisconnected() {
        JarvisRuntimeBridge.setNotificationListenerActive(false)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        runCatching {
            sbn ?: return
            if (sbn.packageName == packageName) return
            val extras = sbn.notification?.extras ?: return
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
            if (title.isBlank() && text.isBlank()) return

            val appLabel = runCatching {
                val info = packageManager.getApplicationInfo(sbn.packageName, 0)
                packageManager.getApplicationLabel(info).toString()
            }.getOrDefault(sbn.packageName.substringAfterLast('.'))

            JarvisRuntimeBridge.addNotification(
                CapturedNotification(
                    key = sbn.key,
                    appLabel = appLabel,
                    packageName = sbn.packageName,
                    title = title.ifBlank { appLabel },
                    text = text.take(220),
                    timestampMs = sbn.postTime,
                )
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        runCatching {
            sbn ?: return
            JarvisRuntimeBridge.removeNotification(sbn.key)
        }
    }
}
