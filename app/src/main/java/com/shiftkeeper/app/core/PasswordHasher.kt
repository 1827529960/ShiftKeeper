package com.shiftkeeper.app.core

import java.security.MessageDigest

/**
 * 密码哈希工具。
 *
 * 客户端只做一件事：把用户输入的明文密码算成 SHA-256 摘要后上报。
 *
 * **客户端不保存任何明文密码，也不包含任何账号的初始密码**——
 * 初始密码由服务端持有。用户首次登录后应立即修改。
 */
object PasswordHasher {

    /**
     * 计算 SHA-256 摘要，返回小写十六进制字符串。
     */
    fun sha256(password: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(password.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (v < 16) sb.append('0')
            sb.append(Integer.toHexString(v))
        }
        return sb.toString()
    }

    /**
     * 常量时间比较，避免时序攻击。
     */
    fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }
}
