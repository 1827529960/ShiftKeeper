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
 * 闹钟调度：
 * 1. 班次提醒——在班次开始前 leadMinutes 分钟触发本地通知
 * 2. 自定义闹钟——用户手动创建的一次性提醒，到点响过后 1 小时自动清除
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

    /** 自定义闹钟的 Intent extra */
    const val EXTRA_CUSTOM_ALARM_ID = "extra_custom_alarm_id"
    const val EXTRA_CUSTOM_ALARM_LABEL = "extra_custom_alarm_label"
    const val EXTRA_CUSTOM_ALARM_TIME = "extra_custom_alarm_time"

    private const val REQUEST_BASE = 1000

    /** 自定义闹钟的请求码起点，与班次提醒区分开 */
    private const val REQUEST_CUSTOM_BASE = 5000

    /** 自定义闹钟响过后多久自动清除（1 小时） */
    private const val CUSTOM_ALARM_TTL_MILLIS = 60L * 60L * 1000L

    /** 清理任务的请求码偏移，避免与闹钟本身的请求码冲突 */
    private const val CLEANUP_REQUEST_OFFSET = 10000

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
                    // 通知本身也带声音（即使播放铃声失败也能听到）
                    setSound(
                        android.media.RingtoneManager.getDefaultUri(
                            android.media.RingtoneManager.TYPE_ALARM
                        ),
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                            .setContentType(
                                android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION
                            )
                            .build()
                    )
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    /**
     * 重新排定未来若干天的所有闹钟 + 自定义闹钟。
     * 每次 App 启动、配置变更、开机后都会调用，幂等。
     */
    fun rescheduleAll(context: Context, config: AppConfig) {
        ensureChannel(context)
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        cancelAll(context, am)

        scheduleShiftAlarms(context, am, config)
        scheduleCustomAlarms(context, am, config)
    }

    private fun scheduleShiftAlarms(context: Context, am: AlarmManager, config: AppConfig) {
        if (!config.alarm.enabled) return

        val now = LocalDateTime.now()
        val horizon = 30
        val from = now.toLocalDate()
        val assignments = ScheduleEngine.expand(config, from, from.plusDays(horizon.toLong()))

        // 找出最近的一次提醒，用「闹钟」方式排定，状态栏会显示闹钟图标
        var nearestMillis = Long.MAX_VALUE
        var nearestAssignment: ShiftAssignment? = null

        assignments.forEachIndexed { index, a ->
            // 只提醒上班班次：休息不提醒，检修要提醒
            if (config.alarm.onlyWorkShifts && !a.isWorkShift) return@forEachIndexed
            val start = ScheduleEngine.startDateTimeOf(a)
            if (start.isBefore(now)) return@forEachIndexed
            val triggerAt = start.minusMinutes(config.alarm.leadMinutes.toLong())
            if (triggerAt.isBefore(now)) return@forEachIndexed

            val triggerMillis = triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (triggerMillis < nearestMillis) {
                nearestMillis = triggerMillis
                nearestAssignment = a
            }

            val pi = buildPendingIntent(context, a, REQUEST_BASE + index)
            scheduleExact(am, triggerMillis, pi)
        }

        // 最近的一次单独用闹钟方式排（系统视为用户可见闹钟）
        nearestAssignment?.let { a ->
            try {
                val showPi = PendingIntent.getActivity(
                    context, 0,
                    Intent(context, com.shiftkeeper.app.ui.MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val pi = buildPendingIntent(context, a, REQUEST_BASE + 199)
                scheduleAsAlarm(am, nearestMillis, pi, showPi)
            } catch (e: Exception) {
                android.util.Log.w("ShiftAlarm", "排定闹钟失败", e)
            }
        }
    }

    /**
     * 排定自定义闹钟，并为每个闹钟安排「响过后 1 小时自动清除」的任务。
     */
    private fun scheduleCustomAlarms(context: Context, am: AlarmManager, config: AppConfig) {
        val now = LocalDateTime.now()
        config.pendingCustomAlarms.forEachIndexed { index, alarm ->
            val triggerAt = try {
                LocalDateTime.parse(alarm.triggerAt)
            } catch (e: Exception) {
                return@forEachIndexed
            }
            // 已经过去太久的（超过 TTL）直接跳过，等待下次清理
            if (triggerAt.isBefore(now.minusHours(2))) return@forEachIndexed

            val requestCode = REQUEST_CUSTOM_BASE + index
            val triggerMillis = triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

            // 到点提醒
            if (triggerAt.isAfter(now)) {
                val pi = PendingIntent.getBroadcast(
                    context, requestCode,
                    customAlarmIntent(context, alarm),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                scheduleExact(am, triggerMillis, pi)
            }

            // 响过后 1 小时清除该闹钟
            val cleanupAt = triggerMillis + CUSTOM_ALARM_TTL_MILLIS
            if (cleanupAt > System.currentTimeMillis()) {
                val cleanupPi = PendingIntent.getBroadcast(
                    context, requestCode + CLEANUP_REQUEST_OFFSET,
                    cleanupIntent(context, alarm.id),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                scheduleExact(am, cleanupAt, cleanupPi)
            }
        }
    }

    private fun scheduleExact(am: AlarmManager, triggerMillis: Long, pi: PendingIntent) {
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

    /**
     * 以「闹钟」方式排定。
     *
     * 与 setExactAndAllowWhileIdle 的区别：setAlarmClock 会让系统把这次排定
     * 当作用户可见的闹钟处理——状态栏出现闹钟图标，且在省电模式下
     * 不会被延迟或合并。这是在 Android 上能做到的最接近「系统闹钟」的效果。
     *
     * 说明：第三方应用无法把闹钟写进系统自带闹钟应用（ACTION_SET_ALARM
     * 需要 SET_ALARM 签名级权限），这是 Android 的平台限制。
     */
    private fun scheduleAsAlarm(
        am: AlarmManager,
        triggerMillis: Long,
        pi: PendingIntent,
        showIntent: PendingIntent
    ) {
        try {
            val info = AlarmManager.AlarmClockInfo(triggerMillis, showIntent)
            am.setAlarmClock(info, pi)
        } catch (e: Exception) {
            // 设备不支持或权限不足时退回普通精确闹钟
            android.util.Log.w("ShiftAlarm", "setAlarmClock 失败，退回精确闹钟", e)
            scheduleExact(am, triggerMillis, pi)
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
        // 自定义闹钟及其清理任务
        for (i in 0 until 100) {
            for (cls in listOf(
                CustomAlarmReceiver::class.java,
                CustomAlarmCleanupReceiver::class.java
            )) {
                // 清理任务的请求码有 +10000 的偏移，要一并取消
                for (offset in intArrayOf(0, CLEANUP_REQUEST_OFFSET)) {
                    val pi = PendingIntent.getBroadcast(
                        context, REQUEST_CUSTOM_BASE + i + offset,
                        Intent(context, cls),
                        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                    )
                    if (pi != null) {
                        am.cancel(pi)
                        pi.cancel()
                    }
                }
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

    private fun customAlarmIntent(context: Context, alarm: CustomAlarm): Intent =
        Intent(context, CustomAlarmReceiver::class.java).apply {
            putExtra(EXTRA_CUSTOM_ALARM_ID, alarm.id)
            putExtra(EXTRA_CUSTOM_ALARM_LABEL, alarm.label)
            putExtra(EXTRA_CUSTOM_ALARM_TIME, alarm.triggerAt)
        }

    private fun cleanupIntent(context: Context, alarmId: String): Intent =
        Intent(context, CustomAlarmCleanupReceiver::class.java).apply {
            putExtra(EXTRA_CUSTOM_ALARM_ID, alarmId)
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
            // 上班提醒要出声：播放系统铃声
            ShiftRingtone.play(context, looping = true)
        } catch (e: SecurityException) {
            android.util.Log.w("ShiftAlarm", "未授予通知权限，无法显示提醒", e)
        } catch (e: Exception) {
            android.util.Log.e("ShiftAlarm", "notify() 异常", e)
        }
    }

    /** 发出自定义闹钟通知 */
    fun notifyCustomAlarm(context: Context, alarmId: String, label: String, timeText: String) {
        ensureChannel(context)
        val title = if (label.isBlank()) "闹钟" else "闹钟 · $label"
        val body = "$timeText 到点了"

        val intent = Intent(context, com.shiftkeeper.app.ui.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, alarmId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.shiftkeeper.app.R.drawable.ic_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(alarmId.hashCode(), notification)
            android.util.Log.i("CustomAlarm", "notify() 调用成功 id=$alarmId")
        } catch (e: SecurityException) {
            android.util.Log.w("CustomAlarm", "未授予通知权限，无法显示提醒", e)
        } catch (e: Exception) {
            android.util.Log.e("CustomAlarm", "notify() 异常", e)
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

/** 自定义闹钟到点 */
class CustomAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(AlarmScheduler.EXTRA_CUSTOM_ALARM_ID)
        val label = intent.getStringExtra(AlarmScheduler.EXTRA_CUSTOM_ALARM_LABEL) ?: ""
        val time = intent.getStringExtra(AlarmScheduler.EXTRA_CUSTOM_ALARM_TIME) ?: ""
        android.util.Log.i("CustomAlarm", "onReceive id=$id label=$label time=$time")
        if (id == null) return

        val timeText = try {
            val dt = LocalDateTime.parse(time)
            String.format("%d月%d日 %02d:%02d", dt.monthValue, dt.dayOfMonth, dt.hour, dt.minute)
        } catch (e: Exception) {
            ""
        }
        try {
            AlarmScheduler.notifyCustomAlarm(context, id, label, timeText)
        } catch (e: Exception) {
            android.util.Log.e("CustomAlarm", "通知发送失败", e)
        }
    }
}

/**
 * 自定义闹钟响过后 1 小时自动清除。
 * 从配置里移除该闹钟，并重新排定剩余闹钟。
 */
class CustomAlarmCleanupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(AlarmScheduler.EXTRA_CUSTOM_ALARM_ID) ?: return
        android.util.Log.i("CustomAlarm", "清理到期闹钟 id=$id")
        try {
            val store = ConfigStore(context.applicationContext)
            store.update { cfg ->
                cfg.copy(customAlarms = cfg.customAlarms.filterNot { it.id == id })
            }
            AlarmScheduler.rescheduleAll(context.applicationContext, store.config.value)
        } catch (e: Exception) {
            android.util.Log.e("CustomAlarm", "清理失败", e)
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
