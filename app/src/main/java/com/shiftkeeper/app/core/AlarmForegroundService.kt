package com.shiftkeeper.app.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.shiftkeeper.app.R
import com.shiftkeeper.app.ui.MainActivity

/**
 * 常驻后台服务。
 *
 * 存在的理由：
 * 1. 让排班提醒在息屏、长时间不打开 App 时仍能准点响；
 * 2. 在通知栏常驻一条「下次提醒」信息，用户随时能看到还有多久上班；
 * 3. Android 8 以后后台进程容易被系统回收，前台服务是保证闹钟可靠的关键。
 *
 * 采用 `specialUse` 类型：这不是标准的三类前台服务场景，
 * 但它允许应用声明「非标准但必要的常驻需求」，审核时需说明用途。
 */
class AlarmForegroundService : android.app.Service() {

    companion object {
        const val CHANNEL_ID = "shift_foreground"
        const val NOTIFICATION_ID = 1001

        const val EXTRA_NEXT_TITLE = "extra_next_title"
        const val EXTRA_NEXT_TEXT = "extra_next_text"

        /** 启动或更新常驻通知 */
        fun start(context: Context, title: String, text: String) {
            val intent = Intent(context, AlarmForegroundService::class.java).apply {
                putExtra(EXTRA_NEXT_TITLE, title)
                putExtra(EXTRA_NEXT_TEXT, text)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                // 厂商 ROM 可能限制后台启动，忽略即可，不影响闹钟本身
                android.util.Log.w("AlarmService", "启动前台服务失败", e)
            }
        }

        /** 停止常驻通知 */
        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, AlarmForegroundService::class.java))
            } catch (e: Exception) {
            }
        }

        /** 创建通知渠道 */
        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "排班常驻提醒",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "在通知栏常驻显示下一次班次提醒，息屏时也能准点响铃"
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_NEXT_TITLE) ?: "排班助手"
        val text = intent?.getStringExtra(EXTRA_NEXT_TEXT) ?: "保持后台运行，闹钟才能准时响"

        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(contentIntent)
            .build()

        try {
            startForeground(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            // Android 14 对前台服务类型有严格校验，失败时退回普通通知
            android.util.Log.w("AlarmService", "startForeground 失败", e)
            try {
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, notification)
            } catch (e2: Exception) {
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): android.os.IBinder? = null
}
