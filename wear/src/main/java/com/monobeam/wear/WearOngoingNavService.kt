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

        val channelId = "monobeam_ongoing_nav"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "Active navigation", NotificationManager.IMPORTANCE_LOW)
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
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle("ETA $etaClock")
            .setContentText(instruction)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setContentIntent(pi)

        runCatching {
            val ongoingStatus = Status.Builder()
                .addTemplate("ETA #time#")
                .addPart("time", Status.TextPart(etaClock))
                .build()
            val ongoingActivity = OngoingActivity.Builder(applicationContext, NOTIF_ID, notifBuilder)
                .setAnimatedIcon(android.R.drawable.ic_menu_directions)
                .setStaticIcon(android.R.drawable.ic_menu_directions)
                .setTouchIntent(pi)
                .setStatus(ongoingStatus)
                .build()
            ongoingActivity.apply(applicationContext)
        }

        val notification = notifBuilder.build()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        }
        return START_STICKY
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
            }
        }
    }
}
