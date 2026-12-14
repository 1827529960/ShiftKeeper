package com.shiftkeeper.app.core

import android.content.Context
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 提醒状态计算。
 *
 * 把「下一次提醒是什么、还有多久」集中在一处，
 * 首页卡片、通知栏常驻通知都用它，避免各处重复算逻辑。
 */
object ReminderStatus {

    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * 一条提醒信息。
     *
     * @param title 标题，如「白班」
     * @param dateLabel 日期描述，如「12月15日」
     * @param lunarLabel 农历描述，如「农历十一月初七」
     * @param timeText 班次时间，如「08:00-20:00」
     * @param startAt 班次开始时刻
     * @param isToday 是否就是今天
     */
    data class Reminder(
        val title: String,
        val dateLabel: String,
        val lunarLabel: String,
        val timeText: String,
        val startAt: LocalDateTime,
        val isToday: Boolean
    ) {
        /** 距离开始还有多久 */
        fun countdown(now: LocalDateTime): Duration = Duration.between(now, startAt)

        /** 「还有 1 天 6 小时」这样的倒计时文本 */
        fun countdownText(now: LocalDateTime): String {
            val d = countdown(now)
            if (d.isNegative) return "已开始"
            val totalMinutes = d.toMinutes()
            val days = totalMinutes / (60 * 24)
            val hours = (totalMinutes % (60 * 24)) / 60
            val minutes = totalMinutes % 60
            return when {
                days > 0 -> "$days 天 $hours 小时后"
                hours > 0 -> "$hours 小时 $minutes 分钟后"
                else -> "$minutes 分钟后"
            }
        }

        /** 通知栏用的简短文本 */
        fun shortText(now: LocalDateTime): String {
            val whenText = if (isToday) "今天" else dateLabel
            return "$whenText $title $timeText · ${countdownText(now)}"
        }
    }

    /**
     * 计算下一次提醒。
     *
     * @param config 配置
     * @param now 当前时刻
     * @param selectedDate 用户在日历上选中的日期；非空时优先返回那天的班次
     * @return 找不到时返回 null
     */
    fun nextOf(
        config: AppConfig,
        now: LocalDateTime,
        selectedDate: java.time.LocalDate? = null
    ): Reminder? {
        // 用户明确选中了某一天，就显示那天的班次
        if (selectedDate != null) {
            val a = ScheduleEngine.assignmentAt(config, selectedDate) ?: return null
            val start = ScheduleEngine.startDateTimeOf(a)
            return buildReminder(a, selectedDate, start, now)
        }

        // 否则找下一个还没开始的班次
        val next = ScheduleEngine.nextWorkShift(config, now) ?: return null
        val date = java.time.LocalDate.parse(next.date, ScheduleEngine.ISO)
        val start = ScheduleEngine.startDateTimeOf(next)
        return buildReminder(next, date, start, now)
    }

    /**
     * 计算某个具体日期的班次信息（用于日历点选）。
     */
    fun ofDate(
        config: AppConfig,
        date: java.time.LocalDate,
        now: LocalDateTime
    ): Reminder? {
        val a = ScheduleEngine.assignmentAt(config, date) ?: return null
        val start = ScheduleEngine.startDateTimeOf(a)
        return buildReminder(a, date, start, now)
    }

    private fun buildReminder(
        a: ShiftAssignment,
        date: java.time.LocalDate,
        start: LocalDateTime,
        now: LocalDateTime
    ): Reminder {
        val lunar = LunarCalendar.from(date)
        val lunarLabel = buildString {
            append("农历")
            append(lunar?.monthText ?: "")
            append(lunar?.dayText ?: "")
        }
        val timeText = if (a.isRest) {
            "休息"
        } else {
            val end = ScheduleEngine.endDateTimeOf(a)
            // 跨天班次（夜班 20:00-次日08:00）要标出「次日」，
            // 否则光看 20:00-08:00 分不清是当天还是次日结束
            val endText = if (end.toLocalDate() == start.toLocalDate()) {
                end.format(TIME_FMT)
            } else {
                "次日${end.format(TIME_FMT)}"
            }
            "${start.format(TIME_FMT)}-$endText"
        }
        return Reminder(
            title = a.shiftName,
            dateLabel = "${date.monthValue}月${date.dayOfMonth}日",
            lunarLabel = lunarLabel,
            timeText = timeText,
            startAt = start,
            isToday = date == now.toLocalDate()
        )
    }

    /**
     * 刷新常驻通知。
     *
     * 没有下一次提醒时停止服务，避免留一条没用的通知。
     */
    fun refreshForeground(context: Context, config: AppConfig, now: LocalDateTime = LocalDateTime.now()) {
        val reminder = nextOf(config, now)
        // 提醒总开关关闭，或用户关掉了通知栏常驻 → 停掉前台服务
        if (reminder == null || !config.alarm.enabled || !config.showForegroundNotification) {
            AlarmForegroundService.stop(context)
            return
        }
        AlarmForegroundService.start(
            context,
            "下次提醒：${reminder.title}",
            reminder.shortText(now)
        )
    }
}
