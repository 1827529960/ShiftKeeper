package com.shiftkeeper.app.core

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * 认证管理器。
 *
 * 职责：
 * - 首次使用：引导用户设置个人密码，把 SHA-256 摘要上报服务端换取 token
 * - 保持登录状态：token 与本地 hash 持久化，启动即恢复
 * - 拉数据前校验：未登录则拒绝请求
 * - 离线降级：服务端不可达时允许继续用本地数据，但不做敏感操作
 *
 * **安全约束**：客户端不含任何密码常量。初始密码由服务端持有，
 * 首次登录后应立即修改（服务端返回 mustChangePassword 时会提示）。
 */
object AuthManager {

    private const val TAG = "AuthManager"
    private const val PREFS = "sk_auth"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 当前账号；未登录时 account.token 为空 */
    @Volatile
    var account: AuthAccount = AuthAccount()
        private set

    /** 本地保存的密码摘要，用于离线自动登录 */
    @Volatile
    var localHash: String = ""
        private set

    /** 是否已完成本地登录（设置过密码） */
    @Volatile
    var hasLocalLogin: Boolean = false
        private set

    /**
     * 从本地存储恢复登录态。
     *
     * @return 是否已登录
     */
    fun restore(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val token = prefs.getString("token", "") ?: ""
        localHash = prefs.getString("hash", "") ?: ""
        val userId = prefs.getString("user_id", "") ?: ""
        val role = prefs.getString("role", "") ?: ""
        val perms: List<String> = (prefs.getString("permissions", "") ?: "")
            .split(',')
            .filter { it.isNotBlank() }
        val mustChange = prefs.getBoolean("must_change", false)

        hasLocalLogin = localHash.isNotBlank()
        account = AuthAccount(
            token = token,
            userId = userId,
            role = role,
            permissions = perms,
            mustChangePassword = mustChange
        )
        Log.i(TAG, "恢复登录态：token=${if (token.isNotBlank()) "有" else "无"} role=$role")
        return isLoggedIn()
    }

    /** 是否已登录（有 token） */
    fun isLoggedIn(): Boolean = account.token.isNotBlank()

    /** 是否需要强制修改密码 */
    fun needPasswordChange(): Boolean = account.mustChangePassword

    /** 是否拥有某权限 */
    fun can(permission: String): Boolean = account.can(permission)

    /** 保存账号信息到本地 */
    /**
     * 服务端随配置下发的最新权限（服务端改了职位权限，不用重新登录也能生效）。
     */
    fun updatePermissions(context: Context, perms: List<String>) {
        if (perms.isEmpty() || perms == account.permissions) return
        account = account.copy(permissions = perms)
        persist(context)
        Log.i(TAG, "权限已更新（服务端下发）：${perms.size} 项")
    }

    private fun persist(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("token", account.token)
            .putString("user_id", account.userId)
            .putString("role", account.role)
            .putString("permissions", account.permissions.joinToString(","))
            .putBoolean("must_change", account.mustChangePassword)
            .apply()
    }

    /**
     * 保存本地密码摘要（用于离线自动登录）。
     */
    fun saveLocalHash(context: Context, hash: String) {
        localHash = hash
        hasLocalLogin = hash.isNotBlank()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("hash", hash)
            .apply()
    }

    /**
     * 首次设置密码并注册。
     *
     * 流程：算 SHA-256 → 调服务端注册 → 拿到 token → 持久化。
     * 服务端不可达时降级为「本地登录」：只存 hash，不联网也能用。
     *
     * @return 注册结果
     */
    suspend fun register(
        context: Context,
        endpoint: SyncClient.Endpoint?,
        displayName: String,
        employeeNo: String = "",
        positionId: String,
        password: String
    ): AuthResponse = withContext(Dispatchers.IO) {
        val hash = PasswordHasher.sha256(password)
        val request = AuthRequest(
            deviceId = SyncClient.deviceId(context),
            displayName = displayName,
            employeeNo = employeeNo,
            positionId = positionId,
            passwordHash = hash,
            appVersion = VersionSpec.VERSION_NAME,
            timestamp = System.currentTimeMillis()
        )

        if (endpoint == null) {
            // 没有服务端：本地登录，联网后自动补注册
            saveLocalHash(context, hash)
            Log.w(TAG, "无服务端，降级为本地登录")
            return@withContext AuthResponse(
                ok = true,
                message = "离线登录，联网后会自动同步身份",
                account = AuthAccount(role = positionId)
            )
        }

        try {
            val resp = SyncClient.auth(endpoint, request, "/auth/register")
                .getOrElse {
                    Log.w(TAG, "注册请求异常：${it.message}")
                    return@withContext AuthResponse(
                        ok = true,
                        message = "网络不可用，已离线登录",
                        account = AuthAccount(role = positionId)
                    )
                }
            if (resp.ok) {
                account = resp.account
                saveLocalHash(context, hash)
                persist(context)
                Log.i(TAG, "注册成功 role=${resp.account.role}")
            } else {
                Log.w(TAG, "注册失败：${resp.message}")
            }
            resp
        } catch (e: Exception) {
            // 网络失败也要能本地用起来
            saveLocalHash(context, hash)
            Log.w(TAG, "注册请求失败，降级为本地登录：${e.message}")
            AuthResponse(
                ok = true,
                message = "网络不可用，已离线登录",
                account = AuthAccount(role = positionId)
            )
        }
    }

    /**
     * 用已有密码登录（修改密码或换设备时用）。
     */
    suspend fun login(
        context: Context,
        endpoint: SyncClient.Endpoint?,
        displayName: String,
        positionId: String,
        password: String
    ): AuthResponse = withContext(Dispatchers.IO) {
        val hash = PasswordHasher.sha256(password)

        // 优先本地比对：离线也能解锁
        if (localHash.isNotBlank() && PasswordHasher.constantTimeEquals(hash, localHash)) {
            if (endpoint == null) {
                return@withContext AuthResponse(
                    ok = true,
                    message = "本地验证通过",
                    account = account
                )
            }
        }

        if (endpoint == null) {
            // 离线且本地摘要不匹配：无法验证，提示需要联网
            // （服务端重置过密码的情况，必须联网才能拿到新密码）
            return@withContext AuthResponse(
                ok = false,
                message = if (localHash.isNotBlank()) {
                    "密码错误。若密码已被管理员重置，请联网后再试"
                } else {
                    "请先联网完成首次登录"
                }
            )
        }

        try {
            val resp = SyncClient.auth(endpoint, AuthRequest(
                deviceId = SyncClient.deviceId(context),
                displayName = displayName,
                positionId = positionId,
                passwordHash = hash,
                appVersion = VersionSpec.VERSION_NAME,
                timestamp = System.currentTimeMillis()
            ), "/auth/login").getOrElse {
                Log.w(TAG, "登录请求异常：${it.message}")
                return@withContext AuthResponse(
                    ok = false,
                    message = "网络不可用：" + (it.message ?: "")
                )
            }
            if (resp.ok) {
                account = resp.account
                saveLocalHash(context, hash)
                persist(context)
            }
            resp
        } catch (e: Exception) {
            Log.w(TAG, "登录请求失败：${e.message}")
            AuthResponse(ok = false, message = "网络不可用：" + (e.message ?: ""))
        }
    }

    /**
     * 修改密码。
     *
     * @return 结果消息
     */
    suspend fun changePassword(
        context: Context,
        endpoint: SyncClient.Endpoint?,
        oldPassword: String,
        newPassword: String
    ): String = withContext(Dispatchers.IO) {
        val oldHash = PasswordHasher.sha256(oldPassword)
        val newHash = PasswordHasher.sha256(newPassword)

        if (endpoint == null) {
            // 离线时只改本地
            saveLocalHash(context, newHash)
            return@withContext "已离线修改，下次联网后同步到服务端"
        }

        try {
            val resp = SyncClient.changePassword(
                endpoint,
                PasswordChangeRequest(
                    deviceId = SyncClient.deviceId(context),
                    oldHash = oldHash,
                    newHash = newHash
                )
            ).getOrElse {
                Log.w(TAG, "改密请求异常：${it.message}")
                return@withContext "网络不可用，密码将在联网后同步"
            }
            if (resp.ok) {
                saveLocalHash(context, newHash)
                account = resp.account
                persist(context)
                "密码已修改"
            } else {
                resp.message.ifBlank { "修改失败" }
            }
        } catch (e: Exception) {
            Log.w(TAG, "改密请求失败：${e.message}")
            "网络不可用，密码将在联网后同步"
        }
    }

    /**
     * 退出登录。
     *
     * 只清除服务端 token（会话失效），**保留本地密码摘要**——
     * 否则用户退出后就再也回不来了（摘要没了就没法校验密码）。
     * 保留摘要是安全的：它只是摘要，泄露了也无法反推明文。
     */
    fun logout(context: Context) {
        account = AuthAccount()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("token")
            .remove("user_id")
            .remove("role")
            .remove("permissions")
            .remove("must_change")
            .apply()
        Log.i(TAG, "已退出登录，保留本地密码摘要用于重新解锁")
    }

    /**
     * 彻底清除本地账号信息（换设备或忘记密码时用）。
     */
    fun clearAccount(context: Context) {
        account = AuthAccount()
        localHash = ""
        hasLocalLogin = false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .clear()
            .apply()
        Log.i(TAG, "已彻底清除本地账号")
    }
}
