package com.shiftkeeper.app.core

import kotlinx.serialization.Serializable

/**
 * 用户身份信息。
 *
 * 首次安装或版本更新时询问；之后可随时修改称呼与职位。
 */
@Serializable
data class UserProfile(
    /** 称呼，如「张师傅」 */
    val displayName: String = "",
    /** 工号（服务端按工号在排班表里认人，账号栏也显示它） */
    val employeeNo: String = "",
    /** 职位 id，对应服务端下发的 [Position] 列表 */
    val positionId: String = "",
    /** 职位名称（本地缓存，服务端更新时会被覆盖） */
    val positionName: String = "",
    /** 设备唯一标识，服务端据此识别本机 */
    val deviceId: String = "",
    /** 上次确认信息时的应用版本，用于判断是否需要重新询问 */
    val lastSeenVersion: String = ""
) {
    val isComplete: Boolean get() = displayName.isNotBlank()
}

/**
 * 职位（由值班长在服务端设置，下发到每台手机）。
 */
@Serializable
data class Position(
    /** 职位 id */
    val id: String,
    /** 职位名称，如「值长」「运行值班员」 */
    val name: String,
    /** 排序号，越小越靠前 */
    val order: Int = 0,
    /** 是否启用 */
    val enabled: Boolean = true,
    /** 该职位的权限清单（服务端下发；改权限后手机同步即生效） */
    val perms: List<String> = emptyList()
)

/**
 * 服务端下发的排班配置。
 *
 * 字段与本地 [Cycle] / [ShiftType] 对应，但结构更扁平，方便服务端生成。
 */
@Serializable
data class RemoteSchedule(
    /** 周期 id */
    val cycleId: String,
    /** 周期名称 */
    val cycleName: String,
    /** 周期长度（天） */
    val cycleLength: Int,
    /** 周期第一天的公历日期 */
    val anchorDate: String,
    /** 每天对应的班次，数组长度应等于 cycleLength */
    val pattern: List<String>,
    /** 班次定义 */
    val shifts: List<RemoteShift>,
    /** 配置版本号，服务端每次变更递增；客户端据此判断是否需要更新 */
    val version: Long = 0,
    /** 排班表覆盖范围（导入数据的首尾日期，空=不限）：范围外不排班 */
    val dateFrom: String = "",
    val dateTo: String = "",
    /**
     * 已注册但不在排班表里（或表里没有班次）：客户端清空周期、显示「未排班」。
     *
     * 旧服务端不下发该字段时为 false，保持原来的按周期显示。
     */
    val unassigned: Boolean = false
)

/**
 * 服务端下发的班次定义。
 */
@Serializable
data class RemoteShift(
    val id: String,
    val name: String,
    /** DAY / NIGHT / REST / MAINTENANCE */
    val kind: String = "DAY",
    /** 开始时间（当天 0 点起的分钟数） */
    val startMinute: Int = 0,
    /** 结束时间（当天 0 点起的分钟数） */
    val endMinute: Int = 0,
    /** 颜色索引 0-3 */
    val colorIndex: Int = 0
)

/**
 * 登录账号。
 *
 * 服务端返回，客户端持久化。
 */
@Serializable
data class AuthAccount(
    /** 服务端签发的会话令牌，拉取数据时放在 X-Auth-Token 头 */
    val token: String = "",
    /** 服务端分配的用户 id */
    val userId: String = "",
    /** 角色/职位 id */
    val role: String = "",
    /** 拥有的权限项列表（见 docs/PERMISSIONS.md） */
    val permissions: List<String> = emptyList(),
    /** 是否要求首次登录后立即修改密码 */
    val mustChangePassword: Boolean = false
) {
    /** 是否拥有指定权限 */
    fun can(permission: String): Boolean = permissions.contains(permission)

    /** 是否拥有任意一个指定权限 */
    fun canAny(vararg permission: String): Boolean =
        permissions.any { permissions.contains(it) }
}

/**
 * 注册/登录请求体。
 */
@Serializable
data class AuthRequest(
    val deviceId: String,
    val displayName: String,
    /** 工号（注册时填写，服务端账号栏与排班匹配都用它） */
    val employeeNo: String = "",
    val positionId: String,
    /** SHA-256 摘要，绝不是明文 */
    val passwordHash: String,
    val appVersion: String,
    val timestamp: Long = 0
)

/**
 * 注册/登录响应体。
 */
@Serializable
data class AuthResponse(
    /** 是否成功 */
    val ok: Boolean = false,
    /** 失败原因 */
    val message: String = "",
    /** 账号信息 */
    val account: AuthAccount = AuthAccount(),
    /** 服务端当前的职位列表 */
    val positions: List<Position> = emptyList()
)

/**
 * 修改密码请求体。
 */
@Serializable
data class PasswordChangeRequest(
    val deviceId: String,
    /** 旧密码的 SHA-256 摘要 */
    val oldHash: String,
    /** 新密码的 SHA-256 摘要 */
    val newHash: String
)

/**
 * 握手请求：手机 UDP 发现服务端后确认一次。
 */
@Serializable
data class HandshakeRequest(
    val deviceId: String,
    val appVersion: String = ""
)

/**
 * 握手结果：含服务端版本，供首页显示。
 */
@Serializable
data class ServerInfo(
    val ok: Boolean = false,
    val site: String = "",
    /** 配置版本 */
    val version: Long = 0,
    /** 服务端程序版本（A.B.C.D，与客户端一致） */
    val serverVersion: String = "",
    val serverVersionCode: Long = 0,
    val timestamp: Long = 0
)

/**
 * 服务端下发的完整配置包。
 */
@Serializable
data class RemoteConfig(
    /** 排班配置 */
    val schedule: RemoteSchedule? = null,
    /** 可选职位列表（每条带 perms） */
    val positions: List<Position> = emptyList(),
    /** 本人最新权限（已登录才下发）：服务端改职位权限后，手机同步即生效，不用重新登录 */
    val myPermissions: List<String> = emptyList(),
    /** 服务端配置版本 */
    val version: Long = 0,
    /** 点名推送给本人的序号（只对本人递增） */
    val pushId: Long = 0,
    /** 服务端程序版本（A.B.C.D），与下面的配置版本（YYYYMMDDXX）分开显示 */
    val serverVersion: String = "",
    /** 服务端版本码 */
    val serverVersionCode: Long = 0,
    /** 服务端接管的客户端设置；字段缺失表示这一项不下发 */
    val settings: RemoteSettings? = null,
    /** 服务端时间戳（毫秒） */
    val timestamp: Long = 0
)

/**
 * 服务端可以接管的客户端设置。
 *
 * 全部可空：为 null 表示服务端没有下发这一项，客户端保持本地值不动。
 * 只包含提醒/展示类开关，不含隐私授权与账号类设置。
 */
@Serializable
data class RemoteSettings(
    /** 按排班自动提醒 */
    val alarmEnabled: Boolean? = null,
    /** 提前多少分钟提醒 */
    val leadMinutes: Int? = null,
    /** 只提醒上班班次 */
    val onlyWorkShifts: Boolean? = null,
    /** 提醒时震动 */
    val vibrate: Boolean? = null,
    /** 通知栏常驻「下次提醒」 */
    val showForegroundNotification: Boolean? = null,
)

/**
 * 手机端上报给服务端的信息。
 */
@Serializable
data class ClientReport(
    /** 设备唯一标识 */
    val deviceId: String,
    /** 称呼 */
    val displayName: String,
    /** 工号（服务端账号栏显示这个） */
    val employeeNo: String = "",
    /** 职位 id */
    val positionId: String,
    /** 职位名称 */
    val positionName: String,
    /** 应用版本 */
    val appVersion: String,
    /** 上报时刻（毫秒） */
    val timestamp: Long = 0
)

/**
 * 服务端对上报的响应。
 */
@Serializable
data class ClientReportResponse(
    /** 是否接受本次上报 */
    val accepted: Boolean = true,
    /** 服务端告知的配置版本，客户端可据此判断是否需要拉取 */
    val configVersion: Long = 0,
    /** 可选的职位列表（服务端可在此下发最新职位） */
    val positions: List<Position> = emptyList(),
    /** 提示信息 */
    val message: String = ""
)
