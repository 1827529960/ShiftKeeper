package com.shiftkeeper.app.core

/**
 * 权限项。
 *
 * 与服务端 `docs/server_reference.py` 里的 `ALL_PERMISSIONS` 一一对应，
 * 也与 `docs/PERMISSIONS.md` 的设计一致，共 24 项。
 *
 * 权限跟随职位；管理员由服务端按姓名指定，直接获得全部权限。
 * 客户端只按服务端返回的权限做**界面级显隐**，真正的拦截在服务端。
 */
object Perms {

    // 排班数据
    const val SCHEDULE_READ = "schedule:read"
    const val SCHEDULE_SYNC = "schedule:sync"
    const val SCHEDULE_WRITE = "schedule:write"
    const val SCHEDULE_PUBLISH = "schedule:publish"
    const val SCHEDULE_EXPORT = "schedule:export"

    // 职位与成员
    const val POSITION_READ = "position:read"
    const val POSITION_CREATE = "position:create"
    const val POSITION_UPDATE = "position:update"
    const val POSITION_DELETE = "position:delete"
    const val POSITION_ASSIGN = "position:assign"
    const val MEMBER_READ = "member:read"
    const val MEMBER_MOVE = "member:move"

    // 提醒与闹钟
    const val REMINDER_PERSONAL = "reminder:personal"
    const val REMINDER_CONFIG = "reminder:config"
    const val REMINDER_OTHERS = "reminder:others"

    // 个人信息
    const val PROFILE_SELF = "profile:self"
    const val PROFILE_READ_ALL = "profile:read_all"
    const val PROFILE_RESET_PWD = "profile:reset_pwd"

    // 系统与运维
    const val SYSTEM_LOG = "system:log"
    const val SYSTEM_CLEAR_LOG = "system:clear_log"
    const val SYSTEM_CLEAR_DATA = "system:clear_data"
    const val SYSTEM_SERVICE = "system:service"

    // 版本与反馈
    const val APP_UPDATE = "app:update"
    const val APP_FEEDBACK = "app:feedback"

    /** 全部权限项 */
    val ALL: List<String> = listOf(
        SCHEDULE_READ, SCHEDULE_SYNC, SCHEDULE_WRITE, SCHEDULE_PUBLISH, SCHEDULE_EXPORT,
        POSITION_READ, POSITION_CREATE, POSITION_UPDATE, POSITION_DELETE,
        POSITION_ASSIGN, MEMBER_READ, MEMBER_MOVE,
        REMINDER_PERSONAL, REMINDER_CONFIG, REMINDER_OTHERS,
        PROFILE_SELF, PROFILE_READ_ALL, PROFILE_RESET_PWD,
        SYSTEM_LOG, SYSTEM_CLEAR_LOG, SYSTEM_CLEAR_DATA, SYSTEM_SERVICE,
        APP_UPDATE, APP_FEEDBACK
    )

    /**
     * 是否拥有某项权限。
     *
     * 关键：**没有服务端时必须一切照旧。**
     *
     * 单机使用（没连服务端、也没登录）时给全部权限 ——
     * 排班、班次、提醒参数都能正常改，不能因为没有服务端就残废。
     *
     * 权限体系只在**联机协作**时生效：一旦登录了服务端，
     * 就按服务端返回的权限清单判定 —— 这时服务端负责裁决，
     * 客户端只做界面级显隐。
     */
    fun can(permission: String): Boolean {
        val account = AuthManager.account
        if (account.token.isBlank()) {
            // 未登录 = 单机模式，全部权限
            return true
        }
        if (account.permissions.isEmpty()) {
            // 登录了但服务端没下发权限（老服务端没实现权限体系）：
            // 同样按单机处理，不限制使用
            return true
        }
        return account.can(permission)
    }

    /** 是否为管理员（拥有全部权限） */
    fun isAdmin(): Boolean {
        val account = AuthManager.account
        if (account.token.isBlank()) return false
        return account.permissions.isNotEmpty() &&
                account.permissions.containsAll(ALL)
    }
}
