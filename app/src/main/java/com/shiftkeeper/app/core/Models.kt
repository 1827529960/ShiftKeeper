package com.shiftkeeper.app.core

import kotlinx.serialization.Serializable

/** 班次类型：白班 / 夜班 / 休息 / 检修 等 */
enum class ShiftKind { DAY, NIGHT, REST, MAINTENANCE }

/**
 * 一个班次定义。包含显示名、起止时间、颜色索引。
 * [startMinute]/[endMinute] 为当天 0 点起的分钟数。
 */
@Serializable
data class ShiftType(
    val id: String,
    val name: String,
    val kind: ShiftKind,
    val startMinute: Int = 0,
    val endMinute: Int = 0,
    val colorIndex: Int = 0
) {
    val isRest: Boolean get() = kind == ShiftKind.REST
}

/**
 * 一个循环周期内的班次排布。
 *
 * 数据模型采用「序列 + 起点日期」：
 * - [pattern] 描述一个完整周期内每天的班次 id，例如 ["day","night","day","night","rest","rest"]
 * - [cycleLength] 是周期天数（可选，不填时取 pattern.size）
 * - [anchorDate] 是周期第 0 天对应的日期，决定整个排班的展开
 *
 * 这样既能表达「上2休2」（day,day,rest,rest），
 * 也能表达「上20休10」「上14休7 三人两倒」这类长周期。
 */
@Serializable
data class Cycle(
    val id: String,
    val name: String,
    val pattern: List<String>,
    val anchorDate: String,
    val cycleLength: Int = pattern.size
)

/** 某个具体日期上的一班 */
@Serializable
data class ShiftAssignment(
    val date: String,
    val shiftId: String,
    val shiftName: String,
    val kind: ShiftKind,
    val startMinute: Int = 0,
    val endMinute: Int = 0,
    val colorIndex: Int = 0
) {
    val isRest: Boolean get() = kind == ShiftKind.REST
}

/** 闹钟配置：提前多少分钟提醒、是否只对非休息班生效 */
@Serializable
data class AlarmConfig(
    val enabled: Boolean = true,
    val leadMinutes: Int = 60,
    val onlyWorkShifts: Boolean = true,
    val vibrate: Boolean = true
)

/** 应用内保存的全部配置（本地存储，无登录） */
@Serializable
data class AppConfig(
    val shiftTypes: List<ShiftType> = DEFAULT_SHIFT_TYPES,
    val cycleId: String = "c_shang2xiu2",
    val cycles: List<Cycle> = DEFAULT_CYCLES,
    val alarm: AlarmConfig = AlarmConfig(),
    val giteeToken: String = "",
    val autoCheckUpdate: Boolean = true,
    val personalizedAds: Boolean = false,
    val privacyAccepted: Boolean = false
) {
    val currentCycle: Cycle? get() = cycles.firstOrNull { it.id == cycleId } ?: cycles.firstOrNull()
    val shiftById: Map<String, ShiftType> get() = shiftTypes.associateBy { it.id }
}

/**
 * 写死在应用内的常量配置（用户不可修改）。
 *
 * - Gitee 仓库：更新检查的固定目标
 * - 广告位 ID：友盟后台创建的代码位 ID
 */
object BuiltInConfig {

    /** Gitee 仓库（用于检查更新与提交反馈） */
    const val GITEE_OWNER = "Alabatens"
    const val GITEE_REPO = "ShiftKeeper"

    /**
     * Gitee 访问令牌（兜底用）。
     *
     * Gitee 的匿名 API 有较严格的限流，触发后返回 403，
     * 更新检查会失败。此时自动改用本令牌重试。
     *
     * 该令牌属于账号级凭据，APK 被逆向时可被提取。
     * 如需彻底消除风险，在 Gitee 后台「设置 → 私人令牌」吊销并重建，
     * 再修改此处即可。功能仅限「读取 Release」与「提交 Issue」。
     */
    const val GITEE_FALLBACK_TOKEN = "00a859b4da64f0f26321b735403357a0"

    /** 友盟广告位 ID */
    const val AD_SLOT_SPLASH = "106550317"
    const val AD_SLOT_FEED = "106550318"
    const val AD_SLOT_INTERSTITIAL = "106550319"
    const val AD_SLOT_BANNER = "106550320"
    const val AD_SLOT_REWARD = "106550321"
}

/** 内置班次类型 */
val DEFAULT_SHIFT_TYPES: List<ShiftType> = listOf(
    ShiftType("day", "白班", ShiftKind.DAY, 8 * 60, 20 * 60, 0),
    ShiftType("night", "夜班", ShiftKind.NIGHT, 20 * 60, 8 * 60, 1),
    ShiftType("rest", "休息", ShiftKind.REST, 0, 0, 2),
    ShiftType("maint", "检修", ShiftKind.MAINTENANCE, 8 * 60, 17 * 60, 3)
)

/**
 * 内置周期模板。
 *
 * 名称只写排班规律本身，不带任何括号备注。
 * anchorDate 统一用 2024-01-01，实际使用时会由用户设定为「周期第一天」，
 * 引擎负责把它平移到任意日期。
 */
val DEFAULT_CYCLES: List<Cycle> = listOf(
    Cycle(
        id = "c_shang2xiu2",
        name = "上2休2",
        pattern = listOf("day", "day", "rest", "rest"),
        anchorDate = "2024-01-01"
    ),
    Cycle(
        id = "c_shang4xiu3",
        name = "上4休3",
        pattern = listOf("day", "day", "night", "night", "rest", "rest", "rest"),
        anchorDate = "2024-01-01"
    ),
    Cycle(
        id = "c_shang20xiu10",
        name = "上20休10",
        pattern = List(20) { "day" } + List(10) { "rest" },
        anchorDate = "2024-01-01"
    ),
    Cycle(
        id = "c_shang14xiu7",
        name = "上14休7",
        // 三人两倒：A 的排法为 白班→夜班→休息→白班→夜班→休息→白班
        // 对应用户描述：第1天白班、第2天夜班、第4天白班
        pattern = listOf("day", "night", "rest", "day", "night", "rest", "day") +
            List(7) { "maint" } +
            List(7) { "rest" },
        anchorDate = "2024-01-01"
    ),
    Cycle(
        id = "c_custom",
        name = "自定义周期",
        pattern = listOf("day", "night", "rest"),
        anchorDate = "2024-01-01"
    )
)
