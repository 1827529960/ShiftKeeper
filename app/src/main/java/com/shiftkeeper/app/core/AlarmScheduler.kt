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
    const val EXTRA_NOTIFY_ID = "extra_notify_id"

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

    /**
     * 应用内日志。
     *
     * 提醒链路以前只写 logcat，用户反馈「到点没响」时诊断信息里一条线索都没有，
     * 只能靠猜。这里把排定、触发、发通知、退化权限全部落盘。
     */
    @Volatile
    private var appLogger: AppLogger? = null

    /** 本轮重排是否已提示过「退化为不精确闹钟」，避免每条闹钟刷屏 */
    private var warnedInexact = false

    fun attachLogger(logger: AppLogger) {
        appLogger = logger
    }

    /** 写一条提醒日志（logcat + 应用内日志文件） */
    internal fun note(tag: String, message: String) {
        android.util.Log.i("ShiftAlarm", "$tag: $message")
        appLogger?.log(tag, message)
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            // 每次都 create：同 id 会更新可改字段（震动 pattern 等），声音仅首次生效
            run {
                val channel = NotificationChannel(
                    CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "上班前的班次提醒通知"
                    enableVibration(true)
                    // 强震动（1.2 秒震 + 0.6 秒停，重复），喊醒更稳
                    vibrationPattern = longArrayOf(0, 1200, 600, 1200, 600, 1200)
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
        warnedInexact = false
        note(
            "Reminder",
            "重排提醒：开关=${if (config.alarm.enabled) "开" else "关"}，" +
                "提前=${config.alarm.leadMinutes} 分钟，" +
                "仅工作班=${config.alarm.onlyWorkShifts}；${ReminderHealth.summary(context)}"
        )

        scheduleShiftAlarms(context, am, config)
        scheduleCustomAlarms(context, am, config)
    }

    private fun scheduleShiftAlarms(context: Context, am: AlarmManager, config: AppConfig) {
        if (!config.alarm.enabled) {
            note("Reminder", "提醒总开关关闭，本次未排任何班次闹钟")
            return
        }

        val now = LocalDateTime.now()
        val horizon = 30
        val from = now.toLocalDate()
        val assignments = ScheduleEngine.expand(config, from, from.plusDays(horizon.toLong()))

        // 找出最近的一次提醒，用「闹钟」方式排定，状态栏会显示闹钟图标
        var nearestMillis = Long.MAX_VALUE
        var nearestAssignment: ShiftAssignment? = null
        var scheduled = 0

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
            scheduled++
        }

        val nearest = nearestAssignment
        if (nearest != null && scheduled > 0) {
            val at = java.time.Instant.ofEpochMilli(nearestMillis)
                .atZone(ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
            note(
                "Reminder",
                "已排定 $scheduled 条班次提醒（未来 $horizon 天），" +
                    "最近一条：${nearest.date} ${nearest.shiftName}，$at 触发"
            )
        } else {
            note(
                "Reminder",
                "未来 $horizon 天没有需要提醒的班次" +
                    "（可能全是休息、今天的班次已过、或没开启「只提醒上班班次」）"
            )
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
                noteInexactFallback()
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            }
        } catch (e: SecurityException) {
            noteInexactFallback()
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
        }
    }

    /** 权限不足退化时记一次日志，不要每条闹钟都刷一遍 */
    private fun noteInexactFallback() {
        if (warnedInexact) return
        warnedInexact = true
        note(
            "Reminder",
            "没有精确闹钟权限，已退化为不精确闹钟：" +
                "息屏或厂商省电策略下可能延迟数小时，甚至不触发"
        )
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
            note("Reminder", "最近一次提醒已按系统闹钟方式排定（状态栏会出现闹钟图标）")
        } catch (e: Exception) {
            // 设备不支持或权限不足时退回普通精确闹钟
            note("Reminder", "setAlarmClock 失败（${e.javaClass.simpleName}），退回精确闹钟")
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
        // 息屏/锁屏直接亮屏的「全屏闹钟页」（把人喊醒的核心）
        val alertIntent = Intent(context, com.shiftkeeper.app.ui.AlarmAlertActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("date", date)
            putExtra("shift", shiftName)
            putExtra("startMin", startMinute)
        }
        val fullPi = PendingIntent.getActivity(
            context, date.hashCode(), alertIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // 通知上的「我醒了（停止响铃）」按钮
        val stopPi = PendingIntent.getBroadcast(
            context, 7000 + date.hashCode(),
            Intent(context, StopRingReceiver::class.java).apply {
                putExtra(EXTRA_NOTIFY_ID, date.hashCode())
            },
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
            .setFullScreenIntent(fullPi, true)
            .addAction(0, "我醒了（停止响铃）", stopPi)
            .setVibrate(longArrayOf(0, 1200, 600, 1200, 600, 1200))
            .build()

        try {
            NotificationManagerCompat.from(context).notify(date.hashCode(), notification)
            // 通知权限被拒时 notify() 不抛异常，系统直接丢弃 —— 这里必须自己判一次
            val suffix = if (ReminderHealth.notificationsOk(context)) ""
            else "（通知权限或渠道不可用，系统会丢弃这条通知）"
            note("Reminder", "班次提醒已发出：$date $shiftName $timeText$suffix")
            // 上班提醒要出声：播放系统铃声
            ShiftRingtone.play(context, looping = true)
        } catch (e: SecurityException) {
            note("Reminder", "未授予通知权限，无法显示提醒：${e.message}")
        } catch (e: Exception) {
            note("Reminder", "发通知异常：${e.message}")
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
