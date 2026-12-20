package com.shiftkeeper.app.core

/**
 * 倒班预设。
 *
 * 每个预设给出一组班次的默认起止时间，全部以早上 8:00 为起点顺排，覆盖 24 小时。
 * 用户点选预设后会立即套用这些时间，之后仍可逐个班次微调。
 *
 * 设计原则：**照顾到所有人，且保留最大自由度**——
 * - 白班、中班、前夜、后夜、检修 的时间都可自由修改；
 * - 只有休息是固定的，不参与倒班计算。
 */
object ShiftPresets {

    /**
     * 一个预设。
     *
     * @param id 预设 id
     * @param name 显示名
     * @param summary 一句话说明
     * @param schedule 班次 id → 起止分钟数
     */
    data class Preset(
        val id: String,
        val name: String,
        val summary: String,
        val schedule: Map<String, IntRange>
    ) {
        /** 建议的排班循环（每天依次排的班次 id） */
        val suggestedPattern: List<String>
            get() = when (id) {
                "two" -> listOf("day", "night")
                "three" -> listOf("day", "mid", "night2")
                "four" -> listOf("day", "mid", "night", "night2")
                else -> listOf("day", "night")
            }

        /** 建议的周期长度（天） */
        val suggestedLength: Int
            get() = when (id) {
                "two" -> 2
                "three" -> 3
                "four" -> 4
                else -> 2
            }
    }

    /**
     * 两班倒：白班 12 小时 + 前夜 12 小时。
     *
     * 白班 08:00-20:00，前夜 20:00-次日 08:00
     */
    val TWO: Preset = Preset(
        id = "two",
        name = "两班倒",
        summary = "白班 08:00-20:00 · 夜班 20:00-08:00",
        schedule = mapOf(
            "day" to (8 * 60..20 * 60),
            "night" to (20 * 60..8 * 60)
        )
    )

    /**
     * 三班倒：白班 / 中班 / 后夜 各 8 小时。
     *
     * 白班 08:00-16:00，中班 16:00-24:00，后夜 00:00-08:00
     */
    val THREE: Preset = Preset(
        id = "three",
        name = "三班倒",
        summary = "白班 08:00-16:00 · 中班 16:00-24:00 · 夜班 00:00-08:00",
        schedule = mapOf(
            "day" to (8 * 60..16 * 60),
            "mid" to (16 * 60..24 * 60),
            "night2" to (0..8 * 60)
        )
    )

    /**
     * 四班倒：四个班次各 6 小时。
     *
     * 白班 08:00-14:00，中班 14:00-20:00，前夜 20:00-02:00，后夜 02:00-08:00
     */
    val FOUR: Preset = Preset(
        id = "four",
        name = "四班倒",
        summary = "白班 08:00-14:00 · 中班 14:00-20:00 · 前夜 20:00-02:00 · 后夜 02:00-08:00",
        schedule = mapOf(
            "day" to (8 * 60..14 * 60),
            "mid" to (14 * 60..20 * 60),
            "night" to (20 * 60..2 * 60),
            "night2" to (2 * 60..8 * 60)
        )
    )

    /** 全部预设，按常用程度排序 */
    val ALL: List<Preset> = listOf(TWO, THREE, FOUR)

    /**
     * 该制度下实际要显示的班次（id → 显示名）。
     *
     * 两班倒只有白班/夜班（内部的 night 即前夜，显示成「夜班」）；
     * 三班倒只有白/中/夜（内部的 night2 即后夜，显示成「夜班」）；
     * 四班倒才是白/中/前夜/后夜。检修与休息每套都有。
     */
    fun visibleRows(preset: Preset): List<Pair<String, String>> = when (preset.id) {
        "three" -> listOf(
            "day" to "白班", "mid" to "中班", "night2" to "夜班",
            "maint" to "检修", "rest" to "休息"
        )
        "four" -> listOf(
            "day" to "白班", "mid" to "中班", "night" to "前夜", "night2" to "后夜",
            "maint" to "检修", "rest" to "休息"
        )
        else -> listOf("day" to "白班", "night" to "夜班", "maint" to "检修", "rest" to "休息")
    }

    /**
     * 找当前班次时间最接近的制度（用于决定显示哪些班次）。
     */
    fun current(types: List<ShiftType>): Preset =
        ALL.firstOrNull { matches(types, it) } ?: DEFAULT

    /** 按 id 查找 */
    fun byId(id: String): Preset? = ALL.firstOrNull { it.id == id }

    /** 默认预设（两班倒） */
    val DEFAULT: Preset get() = TWO

    /**
     * 把预设套用到一组班次上。
     *
     * 只修改预设里出现的班次，其余班次保持原样；
     * 检修与休息永远不动。
     *
     * @param types 现有班次
     * @param preset 预设
     * @return 套用后的班次列表
     */
    fun apply(types: List<ShiftType>, preset: Preset): List<ShiftType> =
        types.map { t ->
            val range = preset.schedule[t.id] ?: return@map t
            // 只有休息的时间固定，检修与各上班班次都可被预设覆盖
            if (t.kind == ShiftKind.REST) {
                t
            } else {
                t.copy(startMinute = range.first, endMinute = range.last)
            }
        }

    /**
     * 预设是否与当前班次时间完全一致（用于界面高亮）。
     */
    fun matches(types: List<ShiftType>, preset: Preset): Boolean =
        types.all { t ->
            val range = preset.schedule[t.id]
            when {
                range == null -> true
                t.kind == ShiftKind.REST -> true
                else -> t.startMinute == range.first && t.endMinute == range.last
            }
        }
}
