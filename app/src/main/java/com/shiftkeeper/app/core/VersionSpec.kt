package com.shiftkeeper.app.core

/**
 * 版本号规则：A.B.C.D
 * - A：大版本更新（不兼容的较大改动）
 * - B：小版本更新（新增功能）
 * - C：Bug 修复
 * - D：测试版序号，仅测试版本才有，正式发布时为 0
 *
 * 全部为纯数字。测试阶段从 0.0.0.1 开始递增。
 */
object VersionSpec {

    /**
     * 基础版本号（去掉 debug 后缀），规则 A.B.C.D。
     * 与 build.gradle.kts 的 versionName 保持一致。
     */
    val VERSION_NAME: String = com.shiftkeeper.app.BuildConfig.VERSION_NAME
        .substringBefore('-')

    /** versionCode 必须是单调递增的整数，用于应用市场判断新旧。 */
    const val VERSION_CODE: Int = com.shiftkeeper.app.BuildConfig.VERSION_CODE

    /** 解析版本号字符串 */
    fun parse(version: String): IntArray {
        val parts = version.trim().split(".").map { it.trim().toIntOrNull() ?: 0 }
        return intArrayOf(
            parts.getOrElse(0) { 0 },
            parts.getOrElse(1) { 0 },
            parts.getOrElse(2) { 0 },
            parts.getOrElse(3) { 0 }
        )
    }

    /** 版本号转 versionCode：A*10000000 + B*100000 + C*1000 + D（0.1.0.0 -> 100000） */
    fun toVersionCode(version: String): Int {
        val (a, b, c, d) = parse(version)
        return a * 10_000_000 + b * 100_000 + c * 1_000 + d
    }

    /** 递增指定层级，返回新的版本号字符串 */
    fun bump(version: String, level: Char): String {
        val p = parse(version).toMutableList()
        when (level.uppercaseChar()) {
            'A' -> { p[0] += 1; p[1] = 0; p[2] = 0; p[3] = 0 }
            'B' -> { p[1] += 1; p[2] = 0; p[3] = 0 }
            'C' -> { p[2] += 1; p[3] = 0 }
            'D' -> p[3] += 1
            else -> p[3] += 1
        }
        return p.joinToString(".")
    }

    /** 版本号说明文案，用于设置页展示 */
    fun describe(version: String): String {
        val (a, b, c, d) = parse(version)
        return "A=$a 大版本 · B=$b 小版本 · C=$c 修复 · D=$d 测试序号"
    }

    /** 是否为测试版（D > 0） */
    fun isTestBuild(version: String): Boolean = parse(version)[3] > 0
}
