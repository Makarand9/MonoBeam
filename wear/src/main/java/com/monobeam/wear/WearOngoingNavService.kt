package com.monobeam.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status

class WearOngoingNavService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val etaClock = intent?.getStringExtra("eta_clock").orEmpty().ifBlank { "--:--" }
        val instruction = intent?.getStringExtra("instruction").orEmpty().ifBlank { "Navigating" }

        val channelId = "monobeam_ongoing_nav_v2"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "Active navigation", NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }

        val tapIntent = Intent(this, WearMainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("open_map", true)
        }
        val pi = PendingIntent.getActivity(
            this, 202, tapIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notifBuilder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_wear_nav_arrow)
            .setContentTitle("$etaClock ETA")
            .setContentText(instruction)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setContentIntent(pi)

        runCatching {
            val ongoingStatus = Status.Builder()
                .addTemplate("#time# ETA")
                .addPart("time", Status.TextPart(etaClock))
                .build()
            val ongoingActivity = OngoingActivity.Builder(applicationContext, NOTIF_ID, notifBuilder)
                .setAnimatedIcon(R.drawable.ic_wear_nav_arrow)
                .setStaticIcon(R.drawable.ic_wear_nav_arrow)
                .setTouchIntent(pi)
                .setStatus(ongoingStatus)
                .build()
            ongoingActivity.apply(applicationContext)
        }

        val notification = notifBuilder.build()
        val startedFg = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIF_ID, notification)
            }
            true
        }.getOrDefault(false)
        if (!startedFg) {
            runCatching { nm.notify(NOTIF_ID, notification) }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.cancel(NOTIF_ID)
            nm.cancel(1001)
            nm.cancelAll()
        }
        super.onDestroy()
    }

    companion object {
        private const val NOTIF_ID = 4099

        fun startOrUpdate(context: Context, etaClock: String, instruction: String) {
            runCatching {
                val i = Intent(context, WearOngoingNavService::class.java).apply {
                    putExtra("eta_clock", etaClock)
                    putExtra("instruction", instruction)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(i)
                } else {
                    context.startService(i)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, WearOngoingNavService::class.java))
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.cancel(NOTIF_ID)
                nm.cancel(1001)
                nm.cancelAll()
            }
        }
    }
}
