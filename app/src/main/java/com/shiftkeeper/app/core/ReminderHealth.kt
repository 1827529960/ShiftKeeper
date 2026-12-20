package com.shiftkeeper.app.core

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationManagerCompat

/**
 * 提醒能不能正常响的前置条件。
 *
 * 两个开关任一不满足，提醒都会「静默失效」——不崩溃、不报错，可能也没有任何通知：
 *
 * 1. **通知权限**（Android 13+）：被拒之后 `notify()` 不抛异常，系统直接丢弃。
 * 2. **精确闹钟**（Android 12+ 引入，14+ 默认不授予）：拿不到只能退化成
 *    `setAndAllowWhileIdle`，息屏/厂商省电策略下可能延迟数小时甚至整夜不触发。
 *
 * 检查结果会写进应用内日志，也用于提醒分区顶部的红条提示。
 */
object ReminderHealth {

    /** 通知总开关 + 「班次提醒」渠道是否被人为关掉 */
    fun notificationsOk(context: Context): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return true
            val channel = nm.getNotificationChannel(AlarmScheduler.CHANNEL_ID) ?: return true
            // 渠道重要性被调到 NONE，等价于这个渠道的通知全部被丢弃
            if (channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        return true
    }

    /** 是否能排「精确」闹钟 */
    fun exactAlarmOk(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(AlarmManager::class.java) ?: return true
        return am.canScheduleExactAlarms()
    }

    /** 一行摘要，写进日志用 */
    fun summary(context: Context): String {
        val notify = if (notificationsOk(context)) "可用" else "不可用（通知会被系统丢弃）"
        val exact = if (exactAlarmOk(context)) "可用" else "不可用（会退化为不精确闹钟）"
        return "通知=$notify，精确闹钟=$exact"
    }
}
