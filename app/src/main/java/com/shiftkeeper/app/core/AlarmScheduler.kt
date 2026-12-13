package com.shiftkeeper.app.core

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 闹钟调度：在班次开始前 leadMinutes 分钟触发本地通知。
 *
 * 使用 AlarmManager.setExactAndAllowWhileIdle，保证息屏状态下也能准点提醒。
 */
object AlarmScheduler {

    const val CHANNEL_ID = "shift_alarm"
    const val CHANNEL_NAME = "班次提醒"
    const val EXTRA_DATE = "extra_date"
    const val EXTRA_SHIFT_ID = "extra_shift_id"
    const val EXTRA_SHIFT_NAME = "extra_shift_name"
    const val EXTRA_START_MIN = "extra_start_min"

    private const val REQUEST_BASE = 1000

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "上班前的班次提醒通知"
                    enableVibration(true)
                    setShowBadge(true)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    /**
     * 重新排定未来若干天的所有闹钟。
     * 每次 App 启动、配置变更、开机后都会调用，幂等。
     */
    fun rescheduleAll(context: Context, config: AppConfig) {
        ensureChannel(context)
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        cancelAll(context, am)

        if (!config.alarm.enabled) return

        val now = LocalDateTime.now()
        val horizon = 30
        val from = now.toLocalDate()
        val assignments = ScheduleEngine.expand(config, from, from.plusDays(horizon.toLong()))

        assignments.forEachIndexed { index, a ->
            if (config.alarm.onlyWorkShifts && a.isRest) return@forEachIndexed
            val start = ScheduleEngine.startDateTimeOf(a)
            if (start.isBefore(now)) return@forEachIndexed
            val triggerAt = start.minusMinutes(config.alarm.leadMinutes.toLong())
            if (triggerAt.isBefore(now)) return@forEachIndexed

            val triggerMillis = triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val pi = buildPendingIntent(context, a, REQUEST_BASE + index)
            try {
                if (canScheduleExact(am)) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                }
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            }
        }
    }

    private fun canScheduleExact(am: AlarmManager): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true

    private fun cancelAll(context: Context, am: AlarmManager) {
        // 请求码连续分配，统一取消即可
        for (i in 0 until 200) {
            val pi = PendingIntent.getBroadcast(
                context, REQUEST_BASE + i,
                Intent(context, ShiftAlarmReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
    }

    private fun buildPendingIntent(context: Context, a: ShiftAssignment, requestCode: Int): PendingIntent {
        val intent = Intent(context, ShiftAlarmReceiver::class.java).apply {
            putExtra(EXTRA_DATE, a.date)
            putExtra(EXTRA_SHIFT_ID, a.shiftId)
            putExtra(EXTRA_SHIFT_NAME, a.shiftName)
            putExtra(EXTRA_START_MIN, a.startMinute)
        }
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 发出班次提醒通知 */
    fun notifyShift(context: Context, date: String, shiftName: String, startMinute: Int) {
        ensureChannel(context)
        val timeText = String.format("%02d:%02d", startMinute / 60, startMinute % 60)
        val body = when (shiftName) {
            "白班" -> "$date $timeText 上班，别迟到"
            "夜班" -> "$date $timeText 夜班，注意安全"
            "检修" -> "$date $timeText 检修任务"
            else -> "$date $timeText $shiftName"
        }

        val intent = Intent(context, com.shiftkeeper.app.ui.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.shiftkeeper.app.R.drawable.ic_alarm)
            .setContentTitle("班次提醒 · $shiftName")
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(date.hashCode(), notification)
            android.util.Log.i("ShiftAlarm", "notify() 调用成功 id=${date.hashCode()}")
        } catch (e: SecurityException) {
            android.util.Log.w("ShiftAlarm", "未授予通知权限，无法显示提醒", e)
        } catch (e: Exception) {
            android.util.Log.e("ShiftAlarm", "notify() 异常", e)
        }
    }
}

/** 开机后重新排定闹钟 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == "android.intent.action.QUICKBOOT_POWERON" ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val store = ConfigStore(context.applicationContext)
            AlarmScheduler.rescheduleAll(context.applicationContext, store.config.value)
        }
    }
}

/** 收到闹钟广播后发通知 */
class ShiftAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val date = intent.getStringExtra(AlarmScheduler.EXTRA_DATE)
        val shiftName = intent.getStringExtra(AlarmScheduler.EXTRA_SHIFT_NAME)
        val startMin = intent.getIntExtra(AlarmScheduler.EXTRA_START_MIN, 0)
        android.util.Log.i(
            "ShiftAlarm",
            "onReceive date=$date shift=$shiftName start=$startMin"
        )
        if (date == null) {
            android.util.Log.w("ShiftAlarm", "缺少日期参数，忽略")
            return
        }
        try {
            AlarmScheduler.notifyShift(context, date, shiftName ?: "", startMin)
            android.util.Log.i("ShiftAlarm", "通知已发送")
        } catch (e: Exception) {
            android.util.Log.e("ShiftAlarm", "通知发送失败", e)
        }
    }
}

/**
 * Debug 专用自测入口：通过 adb 触发，验证「闹钟 → 通知」链路是否通畅。
 * 仅在 debug 构建中注册（见 AndroidManifest 的 src/debug 覆盖）。
 */
class SelfTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val shiftName = intent.getStringExtra("shift") ?: "白班"
        val startMin = intent.getIntExtra("start", 8 * 60)
        android.util.Log.i("ShiftAlarm", "SelfTestReceiver 触发 shift=$shiftName")
        AlarmScheduler.notifyShift(context, "2026-12-16", shiftName, startMin)
    }
}
