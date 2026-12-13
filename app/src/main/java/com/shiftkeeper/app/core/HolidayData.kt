package com.shiftkeeper.app.core

import java.time.LocalDate

/**
 * 国家法定节假日。
 *
 * 数据来源：国务院办公厅《关于 20XX 年部分节假日安排的通知》。
 *
 * 每年国务院在 11 月发布次年的安排，因此这里内置 2026 与 2027 两年。
 * 超出范围时 [holidayOf] 返回 null，界面只显示农历。
 *
 * 术语：
 * - 放假（holiday）：法定假期，休息
 * - 调休上班（workday）：周末但要上班
 */
object HolidayData {

    /** 节日类型 */
    enum class Kind {
        /** 法定假日 */
        HOLIDAY,

        /** 调休上班（周末但上班） */
        MAKEUP_WORKDAY
    }

    /**
     * 一条节假日记录。
     *
     * @param name 节日名称，如「春节」「国庆」
     * @param kind 放假还是调休上班
     */
    data class Holiday(
        val name: String,
        val kind: Kind,
        /** 该节日的第一天 */
        val start: LocalDate,
        /** 该节假日的最后一天（含） */
        val end: LocalDate
    ) {
        fun contains(date: LocalDate): Boolean =
            !date.isBefore(start) && !date.isAfter(end)
    }

    /**
     * 2026 年节假日安排（国办发明电〔2025〕7 号）。
     */
    private val HOLIDAYS_2026: List<Holiday> = listOf(
        // 元旦：1月1日（周四）至3日（周六）放假调休，共3天。1月4日（周日）上班。
        Holiday("元旦", Kind.HOLIDAY, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 3)),
        Holiday("元旦", Kind.MAKEUP_WORKDAY, LocalDate.of(2026, 1, 4), LocalDate.of(2026, 1, 4)),
        // 春节：2月15日（农历腊月二十八、周日）至23日（农历正月初七、周一）放假调休，共9天。
        // 2月14日（周六）、2月28日（周六）上班。
        Holiday("春节", Kind.HOLIDAY, LocalDate.of(2026, 2, 15), LocalDate.of(2026, 2, 23)),
        Holiday("春节", Kind.MAKEUP_WORKDAY, LocalDate.of(2026, 2, 14), LocalDate.of(2026, 2, 14)),
        Holiday("春节", Kind.MAKEUP_WORKDAY, LocalDate.of(2026, 2, 28), LocalDate.of(2026, 2, 28)),
        // 清明节：4月4日（周六）至6日（周一）放假，共3天。
        Holiday("清明", Kind.HOLIDAY, LocalDate.of(2026, 4, 4), LocalDate.of(2026, 4, 6)),
        // 劳动节：5月1日（周五）至5日（周二）放假调休，共5天。5月9日（周六）上班。
        Holiday("劳动节", Kind.HOLIDAY, LocalDate.of(2026, 5, 1), LocalDate.of(2026, 5, 5)),
        Holiday("劳动节", Kind.MAKEUP_WORKDAY, LocalDate.of(2026, 5, 9), LocalDate.of(2026, 5, 9)),
        // 端午节：6月19日（周五）至21日（周日）放假，共3天。
        Holiday("端午", Kind.HOLIDAY, LocalDate.of(2026, 6, 19), LocalDate.of(2026, 6, 21)),
        // 中秋节：9月25日（周五）至27日（周日）放假，共3天。
        Holiday("中秋", Kind.HOLIDAY, LocalDate.of(2026, 9, 25), LocalDate.of(2026, 9, 27)),
        // 国庆节：10月1日（周四）至7日（周三）放假调休，共7天。9月20日（周日）、10月10日（周六）上班。
        Holiday("国庆", Kind.HOLIDAY, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 7)),
        Holiday("国庆", Kind.MAKEUP_WORKDAY, LocalDate.of(2026, 9, 20), LocalDate.of(2026, 9, 20)),
        Holiday("国庆", Kind.MAKEUP_WORKDAY, LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 10))
    )

    /**
     * 2027 年节假日安排（国办发明电〔2026〕10 号）。
     */
    private val HOLIDAYS_2027: List<Holiday> = listOf(
        // 元旦：1月1日（周五）至3日（周日）放假，共3天。
        Holiday("元旦", Kind.HOLIDAY, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 3)),
        // 春节：2月5日（农历除夕、周五）至13日（农历正月初八、周六）放假调休，共9天。
        // 1月31日（周日）、2月14日（周日）上班。
        Holiday("春节", Kind.HOLIDAY, LocalDate.of(2027, 2, 5), LocalDate.of(2027, 2, 13)),
        Holiday("春节", Kind.MAKEUP_WORKDAY, LocalDate.of(2027, 1, 31), LocalDate.of(2027, 1, 31)),
        Holiday("春节", Kind.MAKEUP_WORKDAY, LocalDate.of(2027, 2, 14), LocalDate.of(2027, 2, 14)),
        // 清明节：4月3日（周六）至5日（周一）放假，共3天。
        Holiday("清明", Kind.HOLIDAY, LocalDate.of(2027, 4, 3), LocalDate.of(2027, 4, 5)),
        // 劳动节：5月1日（周六）至5日（周三）放假调休，共5天。5月8日（周六）上班。
        Holiday("劳动节", Kind.HOLIDAY, LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 5)),
        Holiday("劳动节", Kind.MAKEUP_WORKDAY, LocalDate.of(2027, 5, 8), LocalDate.of(2027, 5, 8)),
        // 端午节：6月9日（周三）放假，共1天。
        Holiday("端午", Kind.HOLIDAY, LocalDate.of(2027, 6, 9), LocalDate.of(2027, 6, 9)),
        // 中秋节：9月15日（周三）放假，共1天。
        Holiday("中秋", Kind.HOLIDAY, LocalDate.of(2027, 9, 15), LocalDate.of(2027, 9, 15)),
        // 国庆节：10月1日（周五）至7日（周四）放假调休，共7天。9月26日（周日）、10月9日（周六）上班。
        Holiday("国庆", Kind.HOLIDAY, LocalDate.of(2027, 10, 1), LocalDate.of(2027, 10, 7)),
        Holiday("国庆", Kind.MAKEUP_WORKDAY, LocalDate.of(2027, 9, 26), LocalDate.of(2027, 9, 26)),
        Holiday("国庆", Kind.MAKEUP_WORKDAY, LocalDate.of(2027, 10, 9), LocalDate.of(2027, 10, 9))
    )

    /** 全部内置数据 */
    private val ALL: List<Holiday> = HOLIDAYS_2026 + HOLIDAYS_2027

    /**
     * 查询某天的法定节假日。
     *
     * @return 命中则返回该记录，否则 null
     */
    fun holidayOf(date: LocalDate): Holiday? =
        ALL.firstOrNull { it.contains(date) }

    /** 是否法定假日（放假） */
    fun isHoliday(date: LocalDate): Boolean =
        holidayOf(date)?.kind == Kind.HOLIDAY

    /** 是否调休上班（周末但要上班） */
    fun isMakeupWorkday(date: LocalDate): Boolean =
        holidayOf(date)?.kind == Kind.MAKEUP_WORKDAY

    /**
     * 某月的全部节假日（用于设置页展示）。
     */
    fun inMonth(year: Int, month: Int): List<Holiday> =
        ALL.filter { it.start.year == year && it.start.monthValue == month }

    /** 内置数据覆盖的年份 */
    val supportedYears: List<Int> = listOf(2026, 2027)
}
