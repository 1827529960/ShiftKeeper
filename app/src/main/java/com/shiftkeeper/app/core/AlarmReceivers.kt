package com.shiftkeeper.app.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** 闹钟/提醒广播接收器（与 AlarmScheduler 调度分离，同包 com.shiftkeeper.app.core）。 */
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
        AlarmScheduler.note(
            "Reminder",
            "闹钟触发 date=$date shift=$shiftName start=$startMin"
        )
        if (date == null) {
            AlarmScheduler.note("Reminder", "缺少日期参数，本次提醒忽略")
            return
        }
        try {
            AlarmScheduler.notifyShift(context, date, shiftName ?: "", startMin)
        } catch (e: Exception) {
            AlarmScheduler.note("Reminder", "提醒发送失败：${e.message}")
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

/** 班次提醒「我醒了」按钮：停铃并撤掉该提醒通知 */
class StopRingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ShiftRingtone.stop()
        val nid = intent.getIntExtra(AlarmScheduler.EXTRA_NOTIFY_ID, 0)
        if (nid != 0) {
            try {
                androidx.core.app.NotificationManagerCompat.from(context).cancel(nid)
            } catch (_: Exception) {
            }
        }
        AlarmScheduler.note("Reminder", "用户已确认（我醒了），停止响铃")
    }
}
