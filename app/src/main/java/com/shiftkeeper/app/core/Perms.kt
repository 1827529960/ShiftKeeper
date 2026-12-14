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
     * 未登录（服务端还没建立）时给一组「基础权限」——
     * 自己的排班、自己的提醒、自己的资料、更新与反馈。
     * 这些功能不涉及他人数据，不该因为没有服务端就不可用。
     */
    private val OFFLINE_BASE = setOf(
        SCHEDULE_READ, REMINDER_PERSONAL, REMINDER_CONFIG,
        PROFILE_SELF, APP_UPDATE, APP_FEEDBACK, SYSTEM_LOG
    )

    fun can(permission: String): Boolean {
        val account = AuthManager.account
        if (account.token.isBlank()) {
            // 未登录：只给基础权限
            return permission in OFFLINE_BASE
        }
        if (account.permissions.isEmpty()) {
            // 已登录但服务端没给权限（老服务端）：同样按基础权限处理
            return permission in OFFLINE_BASE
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
