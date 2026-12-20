package com.shiftkeeper.app.core

/**
 * 版本规则。
 *
 * 项目的版本号形如 `A.B.C.D`：
 * - `A.B.C.0` —— 正式版，只面向普通用户发布
 * - `A.B.C.D`（D 为非 0 整数）—— 内测版，只面向加入内测的用户发布
 *
 * 例如 `0.0.1.10` 就是内测版，`0.0.2.0` 才是正式版。
 *
 * 判定规则：
 * - **普通用户**：只接受 `D == 0` 的版本
 * - **内测用户**：接受所有版本（含 `D == 0` 与 `D != 0`）
 */
object VersionRule {

    /**
     * 合法的客户端版本号：可带 v 前缀，1-4 段纯数字（`0.0.1.26` / `v0.0.2` / `1.2.3.4`）。
     *
     * 必须严格匹配：仓库里还有服务端的 `server-v2026121501` 这类 tag，
     * 以前它会被拆成 [0, 2026121501, 0, 0]，第 4 段为 0 反而被判定为「稳定版」，
     * 数值又比 0.0.1.26 大，于是普通用户也被提示更新 —— 实际上那不是 App 安装包。
     */
    private val VERSION_PATTERN = Regex("""^[vV]?\d+(?:\.\d+){0,3}$""")

    /** 是否是客户端版本号（排除 server-v 等其它 tag） */
    fun isValid(version: String): Boolean = VERSION_PATTERN.matches(version.trim())

    /**
     * 解析版本号为各段数字。
     *
     * 非法版本（如 `server-v2026121501`）返回全 0，避免被当成更新。
     */
    fun parse(version: String): IntArray {
        val raw = version.trim()
        if (!isValid(raw)) return IntArray(4)
        val cleaned = raw.removePrefix("v").removePrefix("V")
        val nums = cleaned.split(".")
            .map { it.toIntOrNull() ?: 0 }
            .toMutableList()
        // 补齐到 4 段
        while (nums.size < 4) nums.add(0)
        return nums.toIntArray()
    }

    /**
     * 判断某个版本是否属于「正式版」（D == 0）。
     */
    fun isStable(version: String): Boolean = parse(version).getOrElse(3) { 0 } == 0

    /**
     * 判断某个版本对该用户是否可见。
     *
     * @param version 服务端版本号
     * @param beta 是否加入内测
     */
    fun isVisibleTo(version: String, beta: Boolean): Boolean {
        // 不是客户端版本号（比如服务端的 server-v2026121501）一律不参与更新
        if (!isValid(version)) return false
        if (!beta) return isStable(version)
        return true
    }

    /**
     * 比较两个版本号，返回正数表示 a 更新。
     */
    fun compare(a: String, b: String): Int {
        val pa = parse(a)
        val pb = parse(b)
        for (i in 0 until 4) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x - y
        }
        return 0
    }

    /**
     * 从一组版本号里挑出对该用户可见且最新的一个。
     *
     * @param versions 候选版本（通常是服务端所有 Release 的 tag）
     * @param beta 是否加入内测
     * @return 最新可见版本；没有则返回 null
     */
    fun pickLatest(versions: List<String>, beta: Boolean): String? =
        versions
            .filter { isVisibleTo(it, beta) }
            .maxWithOrNull { a, b -> compare(a, b) }
}
