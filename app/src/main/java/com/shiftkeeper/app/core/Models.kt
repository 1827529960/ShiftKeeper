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
    /**
     * 用户在本机改过排班周期（新建/修改/删除/换周期第一天）。
     *
     * 任何职位都可以改自己的周期，改完只存本机、不上报服务端；
     * 标记后服务端再下发配置时不会覆盖本地周期（班次、提醒等其它项照常同步）。
     */
    val cyclesLocal: Boolean = false,
    /**
     * 用户在本机改过班次（倒班方式 / 班次时间）。
     *
     * 同 [cyclesLocal]：任何职位都能改，只存本机、不上报服务端；
     * 服务端后续下发配置时不会覆盖本地班次。
     */
    val shiftsLocal: Boolean = false,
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
    val privacyAccepted: Boolean = false,
    /** 首次启动的「权限与保活」引导是否已看过（看过才进入填写信息） */
    val firstRunGuideDone: Boolean = false,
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
    /**
     * 已应用的「定向推送」序号。
     *
     * 服务端可以只推给某一个人（一键推送给指定人员）：那时全局版本可能没变，
     * 只有这个人的 pushId +1。客户端凭它判断「这份配置是点名给我的」。
     */
    val remotePushId: Long = 0,
    /** 排班表覆盖范围（服务端下发）；非空时范围外按无排班处理 */
    val scheduleFrom: String = "",
    val scheduleTo: String = "",
    /**
     * 当前连着服务端程序的版本（A.B.C.D，与客户端同规则，如 0.0.1.26）。
     *
     * 握手或同步时由服务端告知，首页顶部显示；空串表示还没连过服务端。
     */
    val serverVersion: String = "",
    /** 服务端站点标识（用于确认连的是不是本场站） */
    val serverSite: String = "",
    /** 是否已完成首次信息采集（称呼） */
    val profileConfirmed: Boolean = false,
    /**
     * 服务端地址与端口，如 "192.168.1.50:45679"（设置页「服务端连接」两栏）。
     *
     * 两种来源：
     * - 用户手动填写（[knownServerAuto] = false）
     * - 客户端与服务端握手成功后自动写入（[knownServerAuto] = true）
     *
     * 留空则依赖局域网广播自动发现。
     */
    val knownServer: String = "",
    /** [knownServer] 是否由握手成功自动配置（自动配置的地址失效时会自动清掉并恢复广播发现） */
    val knownServerAuto: Boolean = false
) {
    val currentCycle: Cycle? get() = cycles.firstOrNull { it.id == cycleId } ?: cycles.firstOrNull()
    val shiftById: Map<String, ShiftType> get() = shiftTypes.associateBy { it.id }
    /** 尚未到点的自定义闹钟，按时间升序 */
    val pendingCustomAlarms: List<CustomAlarm>
        get() = customAlarms.sortedBy { it.triggerAt }
    /**
     * 可选职位（仅启用项，且排除管理员）。
     *
     * 管理员由服务端按姓名指定并直接授予全部权限，
     * 不作为可选项出现在普通用户的职位列表里。
     */
    val enabledPositions: List<Position>
        get() = positions.filter { it.enabled && it.id != POSITION_ADMIN }.sortedBy { it.order }
}

/**
 * 写死在应用内的常量配置（用户不可修改）。
 *
 * - Gitee 仓库：更新检查的固定目标
 */
object BuiltInConfig {

    /** Gitee 仓库（用于检查更新与提交反馈） */
    const val GITEE_OWNER = "Alabatens"
    const val GITEE_REPO = "ShiftKeeper"

    /**
     * Gitee 访问令牌（兜底用）—— **从 local.properties 注入，不再硬编码**。
     *
     * Gitee 的匿名 API 有较严格的限流，触发后返回 403，
     * 更新检查会失败。此时自动改用本令牌重试。
     *
     * 令牌是账号级凭据，绝不能进版本库。配置方式：
     *
     * 在项目根目录的 `local.properties` 里加一行（该文件已被 .gitignore 忽略）：
     *
     *     gitee.token=你的私人令牌
     *
     * 构建时由 Gradle 读入并生成 `BuildConfig.GITEE_TOKEN`。
     * 没配置时为空字符串，App 走匿名访问 —— 更新检查通常仍然可用，
     * 只是更容易碰到限流。
     *
     * 注意：令牌打进 APK 后仍可被逆向提取。要彻底消除风险，
     * 在 Gitee 后台「设置 → 私人令牌」吊销并重建即可。
     */
    const val GITEE_FALLBACK_TOKEN = ""

}

/**
 * 客户端内置的职位。
 *
 * **只有管理员一个**。值班长等其他职位由服务端下发并维护，
 * 客户端不硬编码，避免与服务端定义不一致。
 */
/**
 * 客户端内置职位。
 *
 * 刻意留空：**普通用户不应该看到「管理员」**。
 * 管理员由服务端按姓名指定并授予全部权限，不出现在职位选择列表里；
 * 其他职位（值长、运行值班员等）也全部由服务端下发。
 * 服务端还没建立时，用户就是「无职位」状态。
 */
val DEFAULT_POSITIONS: List<Position> = emptyList()

/** 管理员职位 id —— 只用于服务端判定，客户端不把它展示给普通用户 */
const val POSITION_ADMIN = "admin"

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
