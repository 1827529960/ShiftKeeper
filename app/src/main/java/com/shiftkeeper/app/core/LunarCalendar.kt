package com.shiftkeeper.app.core

import java.time.LocalDate

/**
 * 农历换算（1900-2100）。
 *
 * 采用通用的压缩表算法：每年一个整数编码闰月位置与各月大小，
 * 纯本地计算，不依赖任何第三方库或网络。
 *
 * 典型用法：
 * ```
 * val l = LunarCalendar.from(LocalDate.of(2026, 2, 17))
 * l.monthText   // "正月"
 * l.dayText     // "初一"
 * l.isFestival  // 是否春节
 * ```
 */
object LunarCalendar {

    /**
     * 1900-2100 年农历数据表。
     *
     * 每个整数的位含义（从低位起）：
     * - bit 0-3   ：闰月月份（0 表示无闰月），闰月为 1-12
     * - bit 4-15  ：正月到十二月的大小月标记，1 = 大月(30天)，0 = 小月(29天)
     * - bit 16    ：闰月是否为大月
     */
    private val LUNAR_INFO = intArrayOf(
        0x04bd8, 0x04ae0, 0x0a570, 0x054d5, 0x0d260, 0x0d950, 0x16554, 0x056a0, 0x09ad0, 0x055d2,
        0x04ae0, 0x0a5b6, 0x0a4d0, 0x0d250, 0x1d255, 0x0b540, 0x0d6a0, 0x0ada2, 0x095b0, 0x14977,
        0x04970, 0x0a4b0, 0x0b4b5, 0x06a50, 0x06d40, 0x1ab54, 0x02b60, 0x09570, 0x052f2, 0x04970,
        0x06566, 0x0d4a0, 0x0ea50, 0x06e95, 0x05ad0, 0x02b60, 0x186e3, 0x092e0, 0x1c8d7, 0x0c950,
        0x0d4a0, 0x1d8a6, 0x0b550, 0x056a0, 0x1a5b4, 0x025d0, 0x092d0, 0x0d2b2, 0x0a950, 0x0b557,
        0x06ca0, 0x0b550, 0x15355, 0x04da0, 0x0a5b0, 0x14573, 0x052b0, 0x0a9a8, 0x0e950, 0x06aa0,
        0x0aea6, 0x0ab50, 0x04b60, 0x0aae4, 0x0a570, 0x05260, 0x0f263, 0x0d950, 0x05b57, 0x056a0,
        0x096d0, 0x04dd5, 0x04ad0, 0x0a4d0, 0x0d4d4, 0x0d250, 0x0d558, 0x0b540, 0x0b6a0, 0x195a6,
        0x095b0, 0x049b0, 0x0a974, 0x0a4b0, 0x0b27a, 0x06a50, 0x06d40, 0x0af46, 0x0ab60, 0x09570,
        0x04af5, 0x04970, 0x064b0, 0x074a3, 0x0ea50, 0x06b58, 0x055c0, 0x0ab60, 0x096d5, 0x092e0,
        0x0c960, 0x0d954, 0x0d4a0, 0x0da50, 0x07552, 0x056a0, 0x0abb7, 0x025d0, 0x092d0, 0x0cab5,
        0x0a950, 0x0b4a0, 0x0baa4, 0x0ad50, 0x055d9, 0x04ba0, 0x0a5b0, 0x15176, 0x052b0, 0x0a930,
        0x07954, 0x06aa0, 0x0ad50, 0x05b52, 0x04b60, 0x0a6e6, 0x0a4e0, 0x0d260, 0x0ea65, 0x0d530,
        0x05aa0, 0x076a3, 0x096d0, 0x04afb, 0x04ad0, 0x0a4d0, 0x1d0b6, 0x0d250, 0x0d520, 0x0dd45,
        0x0b5a0, 0x056d0, 0x055b2, 0x049b0, 0x0a577, 0x0a4b0, 0x0aa50, 0x1b255, 0x06d20, 0x0ada0,
        0x14b63, 0x09370, 0x049f8, 0x04970, 0x064b0, 0x168a6, 0x0ea50, 0x06b20, 0x1a6c4, 0x0aae0,
        0x0a2e0, 0x0d2e3, 0x0c960, 0x0d557, 0x0d4a0, 0x0da50, 0x05d55, 0x056a0, 0x0a6d0, 0x055d4,
        0x052d0, 0x0a9b8, 0x0a950, 0x0b4a0, 0x0b6a6, 0x0ad50, 0x055a0, 0x0aba4, 0x0a5b0, 0x052b0,
        0x0b273, 0x06930, 0x07337, 0x06aa0, 0x0ad50, 0x14b55, 0x04b60, 0x0a570, 0x054e4, 0x0d160,
        0x0e968, 0x0d520, 0x0daa0, 0x16aa6, 0x056d0, 0x04ae0, 0x0a9d4, 0x0a2d0, 0x0d150, 0x0f252,
        0x0d520
    )

    private val MIN_YEAR = 1900
    private val MAX_YEAR = 2100

    /** 农历月名（不含「月」字） */
    private val MONTH_NAMES = arrayOf(
        "正", "二", "三", "四", "五", "六",
        "七", "八", "九", "十", "冬", "腊"
    )

    /** 农历日名 */
    private val DAY_NAMES = arrayOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"
    )

    /** 天干 */
    private val HEAVENLY_STEMS = arrayOf(
        "甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸"
    )

    /** 地支 */
    private val EARTHLY_BRANCHES = arrayOf(
        "子", "丑", "寅", "卯", "辰", "巳", "午", "未", "申", "酉", "戌", "亥"
    )

    /** 生肖 */
    private val ZODIAC = arrayOf(
        "鼠", "牛", "虎", "兔", "龙", "蛇", "马", "羊", "猴", "鸡", "狗", "猪"
    )

    /** 某个农历年的总天数 */
    private fun yearDays(year: Int): Int {
        var sum = 348 // 12 * 29
        var i = 0x8000
        while (i > 0x8) {
            if (LUNAR_INFO[year - MIN_YEAR] and i != 0) sum++
            i = i shr 1
        }
        return sum + leapDays(year)
    }

    /** 某农历年闰月的天数 */
    private fun leapDays(year: Int): Int {
        if (leapMonth(year) == 0) return 0
        return if (LUNAR_INFO[year - MIN_YEAR] and 0x10000 != 0) 30 else 29
    }

    /** 某农历年的闰月月份，0 表示无闰月 */
    private fun leapMonth(year: Int): Int = LUNAR_INFO[year - MIN_YEAR] and 0xf

    /** 某农历年第 n 个普通月的天数，n 从 0 开始 */
    private fun monthDays(year: Int, month: Int): Int =
        if (LUNAR_INFO[year - MIN_YEAR] and (0x10000 shr month) != 0) 30 else 29

    /** 公历某年天数 */
    private fun solarYearDays(year: Int): Int =
        if (isSolarLeap(year)) 366 else 365

    /** 公历闰年判断 */
    private fun isSolarLeap(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

    /**
     * 一个农历日期。
     */
    data class LunarDate(
        val year: Int,
        val month: Int,
        val day: Int,
        /** 是否闰月 */
        val isLeap: Boolean = false
    ) {
        /** 农历月名，如「正月」「闰四月」 */
        val monthText: String
            get() = (if (isLeap) "闰" else "") + MONTH_NAMES[(month - 1).coerceIn(0, 11)] + "月"

        /** 农历日名，如「初一」 */
        val dayText: String
            get() = DAY_NAMES[(day - 1).coerceIn(0, 29)]

        /** 干支纪年，如「丙午」 */
        val ganzhiYear: String
            get() {
                val idx = (year - 4).coerceAtLeast(0)
                return HEAVENLY_STEMS[idx % 10] + EARTHLY_BRANCHES[idx % 12]
            }

        /** 生肖，如「马」 */
        val zodiac: String
            get() = ZODIAC[((year - 4).coerceAtLeast(0)) % 12]

        /** 中文全称，如「丙午年正月初一」 */
        val fullText: String get() = "${ganzhiYear}年$monthText$dayText"

        /** 是否是除夕（腊月最后一天） */
        val isNewYearEve: Boolean
            get() = month == 12 && day == monthDays(year, 12)
    }

    /**
     * 公历转农历。
     *
     * @param date 公历日期
     * @return 农历日期；超出 1900-2100 返回 null
     */
    fun from(date: LocalDate): LunarDate? {
        if (date.year < MIN_YEAR || date.year > MAX_YEAR) return null

        var offset = daysBetweenSolar(date, LocalDate.of(MIN_YEAR, 1, 31))
        var lunarYear = MIN_YEAR
        var temp = 0
        while (lunarYear <= MAX_YEAR) {
            temp = yearDays(lunarYear)
            if (offset < temp) break
            offset -= temp
            lunarYear++
        }
        if (lunarYear > MAX_YEAR) return null

        val leap = leapMonth(lunarYear)
        var isLeap = false
        var lunarMonth = 1
        while (lunarMonth <= 12) {
            // 闰月排在 leap 月之后
            if (leap > 0 && lunarMonth == leap + 1 && !isLeap) {
                temp = leapDays(lunarYear)
                isLeap = true
                if (offset < temp) break
                offset -= temp
                isLeap = false
            }
            temp = monthDays(lunarYear, lunarMonth)
            if (offset < temp) break
            offset -= temp
            lunarMonth++
        }
        if (lunarMonth > 12) return null

        return LunarDate(
            year = lunarYear,
            month = lunarMonth,
            day = offset + 1,
            isLeap = isLeap
        )
    }

    /** 两个公历日期相差天数 */
    private fun daysBetweenSolar(from: LocalDate, to: LocalDate): Int =
        java.time.temporal.ChronoUnit.DAYS.between(to, from).toInt()

    /**
     * 取某年某月的农历初一对应的公历日期。
     */
    fun firstDayOfLunarMonth(lunarYear: Int, lunarMonth: Int, isLeap: Boolean = false): LocalDate? {
        if (lunarYear < MIN_YEAR || lunarYear > MAX_YEAR) return null
        var offset = 0
        for (y in MIN_YEAR until lunarYear) {
            offset += yearDays(y)
        }
        val leap = leapMonth(lunarYear)
        for (m in 1 until lunarMonth) {
            offset += monthDays(lunarYear, m)
            if (leap > 0 && m == leap) offset += leapDays(lunarYear)
        }
        if (isLeap && leap == lunarMonth) offset += monthDays(lunarYear, lunarMonth)

        return LocalDate.of(MIN_YEAR, 1, 31).plusDays(offset.toLong())
    }

    /**
     * 判断公历日期是否落在农历传统节日。
     *
     * 返回节日名，不是传统节日则返回 null。
     */
    fun traditionalFestival(date: LocalDate): String? {
        val l = from(date) ?: return null
        return when {
            l.month == 1 && l.day == 1 -> "春节"
            l.month == 1 && l.day == 15 -> "元宵"
            l.month == 2 && l.day == 2 -> "龙抬头"
            l.month == 5 && l.day == 5 -> "端午"
            l.month == 7 && l.day == 7 -> "七夕"
            l.month == 7 && l.day == 15 -> "中元"
            l.month == 8 && l.day == 15 -> "中秋"
            l.month == 9 && l.day == 9 -> "重阳"
            l.month == 12 && l.day == 8 -> "腊八"
            l.month == 12 && l.day == 23 -> "小年"
            l.isNewYearEve -> "除夕"
            else -> null
        }
    }
}
