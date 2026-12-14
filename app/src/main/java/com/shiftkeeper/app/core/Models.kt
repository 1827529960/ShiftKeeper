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

    /**
     * 是否属于「上班班次」。
     *
     * 白班、中班、前夜、后夜、检修都算上班，只有休息不算。
     * 「只提醒上班班次」用的就是这个判定。
     */
    val isWorkShift: Boolean get() = kind != ShiftKind.REST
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

    /** 是否上班班次（含检修，只有休息不算） */
    val isWorkShift: Boolean get() = kind != ShiftKind.REST
}

/**
 * 闹钟配置。
 *
 * [onlyWorkShifts] 为 true 时只提醒上班班次（含检修），休息日不打扰。
 */
@Serializable
data class AlarmConfig(
    val enabled: Boolean = true,
    val leadMinutes: Int = 60,
    val onlyWorkShifts: Boolean = true,
    val vibrate: Boolean = true
)

/**
 * 一个手动创建的闹钟。
 *
 * 与班次提醒不同，这是用户自己指定的一次性提醒，
 * 到点响过后 1 小时自动从列表移除。
 */
@Serializable
data class CustomAlarm(
    val id: String,
    /** 触发时刻，形如 2026-12-20T08:30 */
    val triggerAt: String,
    /** 备注，如「开会」「交班」 */
    val label: String = ""
)

/** 应用内保存的全部配置（本地存储，无登录） */
@Serializable
data class AppConfig(
    val shiftTypes: List<ShiftType> = DEFAULT_SHIFT_TYPES,
    val cycleId: String = "",
    val cycles: List<Cycle> = emptyList(),
    val alarm: AlarmConfig = AlarmConfig(),
    val customAlarms: List<CustomAlarm> = emptyList(),
    val giteeToken: String = "",
    /**
     * 是否自动检查更新。
     *
     * 强制常开，不提供关闭入口 —— 用户可在「更新与反馈」里手动检查。
     */
    val autoCheckUpdate: Boolean = true,
    /** 是否在通知栏常驻「下次提醒」。默认开启 */
    val showForegroundNotification: Boolean = true,
    /** 上次提示更新的日期，用于「每日首次打开才弹窗」 */
    val lastUpdatePromptDate: String = "",
    /**
     * 是否加入内测。
     *
     * 开启后接收所有版本（含 A.B.C.D，D≠0 的内测版）；
     * 关闭时只接收 A.B.C.0 的正式版。
     */
    val joinBeta: Boolean = false,
    val personalizedAds: Boolean = true,
    /**
     * 自定义广告位 ID。
     *
     * 留空表示用内置的默认广告位。运营在友盟后台调整广告位
     * （改类型、换 ID）后，用户可以自己在这里填新的 ID，
     * 不必等应用发版。
     */
    val adSlots: AdSlots = AdSlots(),
    val privacyAccepted: Boolean = false,
    /** 用户身份：称呼与职位 */
    val profile: UserProfile = UserProfile(),
    /**
     * 职位列表。
     *
     * 默认只有「管理员」——其余职位（值班长等）全部由服务端下发。
     * 客户端不内置其他职位，避免与服务端定义不一致。
     */
    val positions: List<Position> = DEFAULT_POSITIONS,
    /** 已同步的服务端配置版本 */
    val remoteVersion: Long = 0,
    /** 是否已完成首次信息采集（称呼） */
    val profileConfirmed: Boolean = false,
    /**
     * 已知服务端地址，如 "192.168.1.50:45679"。
     * 留空则依赖局域网广播自动发现。多数情况下不需要填。
     */
    val knownServer: String = ""
) {
    val currentCycle: Cycle? get() = cycles.firstOrNull { it.id == cycleId } ?: cycles.firstOrNull()
    val shiftById: Map<String, ShiftType> get() = shiftTypes.associateBy { it.id }
    /** 尚未到点的自定义闹钟，按时间升序 */
    val pendingCustomAlarms: List<CustomAlarm>
        get() = customAlarms.sortedBy { it.triggerAt }
    /** 可选职位（仅启用项） */
    val enabledPositions: List<Position>
        get() = positions.filter { it.enabled }.sortedBy { it.order }
}

/**
 * 写死在应用内的常量配置（用户不可修改）。
 *
 * - Gitee 仓库：更新检查的固定目标
 * - 广告位 ID：友盟后台创建的代码位 ID
 */
/**
 * 自定义广告位 ID。
 *
 * 空字符串表示沿用 [BuiltInConfig] 里的默认值。
 */
@Serializable
data class AdSlots(
    /** 开屏 */
    val splash: String = "",
    /** 信息流 */
    val feed: String = "",
    /** 插屏 */
    val interstitial: String = "",
    /** Banner */
    val banner: String = "",
    /** 激励互动 */
    val reward: String = ""
) {
    /** 取实际使用的广告位：自定义优先，否则用默认值 */
    fun splashId(default: String) = splash.ifBlank { default }
    fun feedId(default: String) = feed.ifBlank { default }
    fun interstitialId(default: String) = interstitial.ifBlank { default }
    fun bannerId(default: String) = banner.ifBlank { default }
    fun rewardId(default: String) = reward.ifBlank { default }
}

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
    /**
     * 友盟广告位 ID（正式属性，合作状态已开启）。
     *
     * 按广告类型匹配，勿按数字顺序套用：
     * - 开屏 Splash        100015508
     * - 信息流 Feed       100015509
     * - 插屏 Interstitial  100015510
     * - Banner            100015511
     * - 激励互动 Reward    100015512
     */
    const val AD_SLOT_SPLASH = "100015508"
    const val AD_SLOT_FEED = "100015509"
    const val AD_SLOT_INTERSTITIAL = "100015510"
    const val AD_SLOT_BANNER = "100015511"
    const val AD_SLOT_REWARD = "100015512"
}

/**
 * 客户端内置的职位。
 *
 * **只有管理员一个**。值班长等其他职位由服务端下发并维护，
 * 客户端不硬编码，避免与服务端定义不一致。
 */
val DEFAULT_POSITIONS: List<Position> = listOf(
    Position(id = "admin", name = "管理员", order = 1, enabled = true)
)

/**
 * 内置班次类型。
 *
 * 四个可轮班的班次（白班、中班、前夜、后夜）时间都能改，
 * 检修与休息是固定时长，不参与倒班计算。
 *
 * id 说明（id 保持稳定，老配置里的周期 pattern 依赖它）：
 * - day    白班
 * - mid    中班
 * - night  前夜（沿用旧版的 night id）
 * - night2 后夜
 * - maint  检修
 * - rest   休息
 */
val DEFAULT_SHIFT_TYPES: List<ShiftType> = listOf(
    ShiftType("day", "白班", ShiftKind.DAY, 8 * 60, 20 * 60, 0),
    ShiftType("mid", "中班", ShiftKind.DAY, 16 * 60, 24 * 60, 1),
    ShiftType("night", "前夜", ShiftKind.NIGHT, 20 * 60, 8 * 60, 2),
    ShiftType("night2", "后夜", ShiftKind.NIGHT, 2 * 60, 8 * 60, 3),
    ShiftType("maint", "检修", ShiftKind.MAINTENANCE, 8 * 60, 17 * 60, 4),
    ShiftType("rest", "休息", ShiftKind.REST, 0, 0, 5)
)
