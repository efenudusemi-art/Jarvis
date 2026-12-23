package com.example.jarvis.core

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.jarvis.data.JarvisStorage

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        try {
            val action = intent?.action ?: return
            if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
                return
            }
            val settings = runCatching { JarvisStorage(context).loadSettings() }.getOrNull() ?: return
            if (!settings.backgroundListeningEnabled) return
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) return

            // Android 14+ forbids starting a microphone foreground service directly from BOOT_COMPLETED
            // or MY_PACKAGE_REPLACED. Post a tap-to-resume notification instead of crashing in background.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                postTapToResumeNotification(context)
            } else {
                val started = JarvisBackgroundService.start(context)
                if (!started) {
                    postTapToResumeNotification(context)
                }
            }
        } catch (t: Throwable) {
            CrashReporter.recordNonFatal(context, "BootReceiver", t)
        }
    }

    private fun postTapToResumeNotification(context: Context) {
        runCatching {
            val hasNotif = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            if (!hasNotif) return
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    RESUME_CHANNEL_ID,
                    context.getString(R.string.bg_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                )
                mgr.createNotificationChannel(ch)
            }
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                7002,
                launchIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notification = NotificationCompat.Builder(context, RESUME_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_jarvis)
                .setContentTitle("Jarvis ready to resume")
                .setContentText("Tap to re-enable Hey Jarvis background listening.")
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            mgr.notify(7002, notification)
        }
    }

    private companion object {
        const val RESUME_CHANNEL_ID = "jarvis_bg_listen_channel"
    }
}
