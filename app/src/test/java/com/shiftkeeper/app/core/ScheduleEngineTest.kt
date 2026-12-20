package com.shiftkeeper.app.core

import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 排班引擎单测（纯 Kotlin，无 Android 依赖）：
 * 周期取模、范围内/外排班（服务端下发 dateFrom/dateTo）、下一班跳过休息。
 */
class ScheduleEngineTest {

    private val day = ShiftType("day", "白班", ShiftKind.DAY, 8 * 60, 20 * 60)
    private val night = ShiftType("night", "夜班", ShiftKind.NIGHT, 20 * 60, 8 * 60)
    private val rest = ShiftType("rest", "休息", ShiftKind.REST)

    private val cycle = Cycle(
        id = "c",
        name = "4 天一轮",
        pattern = listOf("day", "night", "day", "rest"),
        anchorDate = "2026-12-01",
    )
    private val base = AppConfig(
        shiftTypes = listOf(day, night, rest),
        cycleId = "c",
        cycles = listOf(cycle),
    )

    @Test
    fun indexOf_wraps_both_directions() {
        assertEquals(0, ScheduleEngine.indexOf(cycle, LocalDate.of(2026, 12, 1)))
        assertEquals(1, ScheduleEngine.indexOf(cycle, LocalDate.of(2026, 12, 2)))
        assertEquals(0, ScheduleEngine.indexOf(cycle, LocalDate.of(2026, 12, 5)))
        // 锚点之前向前回溯：-1 天 → floorMod(-1, 4) = 3
        assertEquals(3, ScheduleEngine.indexOf(cycle, LocalDate.of(2026, 11, 30)))
    }

    @Test
    fun assignmentAt_within_cycle() {
        val a = ScheduleEngine.assignmentAt(base, LocalDate.of(2026, 12, 2))!!
        assertEquals("night", a.shiftId)
        assertEquals("夜班", a.shiftName)
        assertEquals(ShiftKind.NIGHT, a.kind)
        assertEquals("night", ScheduleEngine.shiftIdFor(cycle, LocalDate.of(2026, 12, 6)))
    }

    @Test
    fun assignmentAt_outside_roster_range_is_null() {
        val cfg = base.copy(scheduleFrom = "2026-12-01", scheduleTo = "2026-12-31")
        assertEquals("day", ScheduleEngine.assignmentAt(cfg, LocalDate.of(2026, 12, 1))!!.shiftId)
        assertNull("超出终点不排班", ScheduleEngine.assignmentAt(cfg, LocalDate.of(2027, 1, 1)))
        assertNull("早于起点不排班", ScheduleEngine.assignmentAt(cfg, LocalDate.of(2026, 11, 30)))
        assertFalse(ScheduleEngine.inScheduleRange(cfg, LocalDate.of(2027, 1, 1)))
        assertTrue(ScheduleEngine.inScheduleRange(cfg, LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun empty_range_means_unlimited() {
        assertTrue(ScheduleEngine.inScheduleRange(base, LocalDate.of(2030, 1, 1)))
        assertTrue(ScheduleEngine.inScheduleRange(base.copy(scheduleFrom = "", scheduleTo = ""), LocalDate.of(2030, 1, 1)))
    }

    @Test
    fun nextWorkShift_skips_rest_and_out_of_range() {
        // 12-03 day → 12-04 rest → 12-05 day ...
        val bounded = base.copy(scheduleFrom = "2026-12-01", scheduleTo = "2026-12-04")
        val afterLast = LocalDateTime.of(2026, 12, 3, 21, 0)
        assertNull("范围外（12-05 起）不排班", ScheduleEngine.nextWorkShift(bounded, afterLast, horizonDays = 60))

        val n = ScheduleEngine.nextWorkShift(base, afterLast, horizonDays = 60)!!
        assertEquals("2026-12-05", n.date)     // 跳过 12-04 休息
        assertEquals("day", n.shiftId)
    }

    @Test
    fun isOnDutyNow_respects_range() {
        val cfg = base.copy(scheduleFrom = "2026-12-01", scheduleTo = "2026-12-03")
        assertTrue(ScheduleEngine.isOnDutyNow(cfg, LocalDateTime.of(2026, 12, 3, 9, 0)))
        assertFalse("范围外不当班", ScheduleEngine.isOnDutyNow(cfg, LocalDateTime.of(2026, 12, 5, 9, 0)))
    }
}
