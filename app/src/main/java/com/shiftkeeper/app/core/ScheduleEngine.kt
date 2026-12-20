package com.shiftkeeper.app.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 排班引擎：把「周期模板」展开成任意日期的班次。
 *
 * 核心算法：
 *   index = floorMod(daysBetween(anchorDate, targetDate), cycleLength)
 *   shift = pattern[index]
 */
object ScheduleEngine {

    val ISO: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    /** 计算目标日期在周期中的下标（0 起） */
    fun indexOf(cycle: Cycle, date: LocalDate): Int {
        val anchor = LocalDate.parse(cycle.anchorDate, ISO)
        val days = ChronoUnit.DAYS.between(anchor, date)
        val len = cycle.cycleLength.coerceAtLeast(1)
        // floorMod，保证向前回溯时也能正确取模
        return Math.floorMod(days.toInt(), len)
    }

    /** 计算目标日期对应的班次 id，周期长度可能大于 pattern.size（此时循环取模） */
    fun shiftIdFor(cycle: Cycle, date: LocalDate): String {
        if (cycle.pattern.isEmpty()) return "rest"
        val idx = indexOf(cycle, date)
        return cycle.pattern[idx % cycle.pattern.size]
    }

    /** 是否在排班表覆盖范围内（未下发范围时视为都在范围内） */
    fun inScheduleRange(config: AppConfig, date: LocalDate): Boolean {
        val f = config.scheduleFrom
        val t = config.scheduleTo
        if (f.isBlank() || t.isBlank()) return true
        val ds = date.toString()
        return ds >= f && ds <= t
    }

    /** 展开成具体班次对象（范围外返回 null = 未排班） */
    fun assignmentAt(config: AppConfig, date: LocalDate): ShiftAssignment? {
        if (!inScheduleRange(config, date)) return null
        val cycle = config.currentCycle ?: return null
        val shiftId = shiftIdFor(cycle, date)
        val type = config.shiftById[shiftId] ?: config.shiftById["rest"] ?: return null
        return ShiftAssignment(
            date = date.toString(),
            shiftId = type.id,
            shiftName = type.name,
            kind = type.kind,
            startMinute = type.startMinute,
            endMinute = type.endMinute,
            colorIndex = type.colorIndex
        )
    }

    /** 展开 [from] 到 [to]（含端点）的班次表 */
    fun expand(config: AppConfig, from: LocalDate, to: LocalDate): List<ShiftAssignment> {
        val out = ArrayList<ShiftAssignment>()
        var d = from
        while (!d.isAfter(to)) {
            assignmentAt(config, d)?.let(out::add)
            d = d.plusDays(1)
        }
        return out
    }

    /**
     * 计算某班次当天的实际开始时刻。
     * 夜班跨天（start > end），结束时间落到次日。
     */
    fun startDateTimeOf(assignment: ShiftAssignment): java.time.LocalDateTime {
        val date = LocalDate.parse(assignment.date, ISO)
        return date.atTime(assignment.startMinute / 60, assignment.startMinute % 60)
    }

    fun endDateTimeOf(assignment: ShiftAssignment): java.time.LocalDateTime {
        val date = LocalDate.parse(assignment.date, ISO)
        val end = java.time.LocalTime.of(assignment.endMinute / 60, assignment.endMinute % 60)
        return date.atTime(end).let { if (assignment.endMinute <= assignment.startMinute) it.plusDays(1) else it }
    }

    /** 当前是否在班中（用于首页显示"值班中"） */
    fun isOnDutyNow(config: AppConfig, now: java.time.LocalDateTime): Boolean {
        val a = assignmentAt(config, now.toLocalDate()) ?: return false
        if (a.isRest) return false
        val start = startDateTimeOf(a)
        val end = endDateTimeOf(a)
        return !now.isBefore(start) && now.isBefore(end)
    }

    /** 找出下一个非休息班次（含今天） */
    fun nextWorkShift(
        config: AppConfig,
        from: java.time.LocalDateTime,
        horizonDays: Int = 60
    ): ShiftAssignment? {
        var d = from.toLocalDate()
        repeat(horizonDays) {
            val a = assignmentAt(config, d)
            if (a != null && !a.isRest) {
                val start = startDateTimeOf(a)
                if (start.isAfter(from) || start.isEqual(from)) return a
            }
            d = d.plusDays(1)
        }
        return null
    }

    /** 统计区间内各班次天数，用于设置页展示 */
    fun stats(config: AppConfig, from: LocalDate, days: Int): Map<String, Int> {
        val map = LinkedHashMap<String, Int>()
        expand(config, from, from.plusDays(days - 1L)).forEach {
            map[it.shiftName] = (map[it.shiftName] ?: 0) + 1
        }
        return map
    }

    /**
     * 自定义周期编辑器的辅助：把 pattern 按班次 id 切分成连续块，
     * 用于 UI 上展示「第1~14天 白班」这类可读描述。
     */
    fun describePattern(pattern: List<String>, names: Map<String, String>): String {
        if (pattern.isEmpty()) return "空"
        val parts = ArrayList<String>()
        var i = 0
        while (i < pattern.size) {
            var j = i
            while (j + 1 < pattern.size && pattern[j + 1] == pattern[i]) j++
            val name = names[pattern[i]] ?: pattern[i]
            parts += if (i == j) name else "$name×${j - i + 1}"
            i = j + 1
        }
        return parts.joinToString(" → ")
    }
}
