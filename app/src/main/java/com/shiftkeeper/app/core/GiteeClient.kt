package com.shiftkeeper.app.core

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Gitee 集成：更新检查（读 Release）+ 日志反馈（写 Issue）。
 *
 * 仓库地址写死在 [BuiltInConfig]，用户不可修改。
 * 仓库为公开仓库，更新检查无需任何凭据即可工作；
 * Token 仅在提交反馈（写 Issue）时需要，由用户在设置页填写。
 */
object GiteeClient {

    private const val TAG = "GiteeClient"

    data class ReleaseInfo(
        val tagName: String,
        val name: String,
        val body: String,
        val htmlUrl: String,
        val publishedAt: String,
        /** APK 附件的下载地址，为空表示该 Release 未附安装包 */
        val apkUrl: String = ""
    )

    data class CheckResult(
        val hasUpdate: Boolean,
        val latest: ReleaseInfo?,
        val currentVersion: String,
        val error: String? = null
    )

    /**
     * 静默检查更新：读取仓库最新 Release，与当前 versionName 比较。
     *
     * 策略：先用用户令牌（若已填）→ 失败则用匿名 → 仍失败则用内置兜底令牌。
     * Gitee 匿名 API 限流较严，会返回 403，内置令牌可绕过。
     */
    /**
     * 检查更新。
     *
     * 用的是 **releases 列表接口**而不是 latest 接口 ——
     * 因为 latest 只返回最新发布的那一个。若最新的是内测版（v0.0.1.11），
     * 普通用户在 latest 里拿不到正式版（v0.0.1.9）。
     * 列表接口能同时看到所有版本，再按用户是否加入内测筛选。
     *
     * @param beta 是否加入内测。true 时所有版本都算；false 时只认 A.B.C.0
     */
    suspend fun checkUpdate(
        owner: String,
        repo: String,
        token: String,
        currentVersion: String,
        beta: Boolean = false
    ): CheckResult = withContext(Dispatchers.IO) {
        if (owner.isBlank() || repo.isBlank()) {
            return@withContext CheckResult(false, null, currentVersion, "未配置 Gitee 仓库")
        }
        val url = "https://gitee.com/api/v5/repos/$owner/$repo/releases?per_page=50"

        // 按优先级尝试各凭据：用户令牌 → 匿名 → 内置兜底令牌
        val attempts = buildList {
            if (token.isNotBlank()) add(token)
            add("")
            // 兜底令牌来自 local.properties（构建期注入），源码里没有明文
            val fallback = com.shiftkeeper.app.BuildConfig.GITEE_TOKEN
            if (fallback.isNotBlank()) {
                add(fallback)
            }
        }

        var lastError: String? = null
        for (t in attempts) {
            try {
                val body = get(url, t)
                val arr = JSONArray(body)
                // 收集所有 Release 的 tag
                val releases = ArrayList<ReleaseInfo>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    // 草稿不参与
                    if (obj.optBoolean("draft", false)) continue
                    val info = obj.toReleaseInfo(owner, repo)
                    // 只认带 APK 附件的 Release：同一个仓库里还有服务端的 server-v*
                    // 版本（只有 .exe 安装包），不能拿来提示手机更新
                    if (info.apkUrl.isBlank()) continue
                    releases.add(info)
                }
                // 按版本规则挑出该用户可见的最新版本
                val visibleTag = VersionRule.pickLatest(
                    releases.map { it.tagName },
                    beta
                )
                val latest = releases.firstOrNull { it.tagName == visibleTag }
                    ?: return@withContext CheckResult(false, null, currentVersion, null)

                val hasUpdate = VersionRule.compare(latest.tagName, currentVersion) > 0
                return@withContext CheckResult(hasUpdate, latest, currentVersion, null)
            } catch (e: Exception) {
                lastError = e.message ?: "网络异常"
                Log.w(TAG, "checkUpdate 用 ${if (t.isBlank()) "匿名" else "令牌"} 请求失败，尝试下一种", e)
            }
        }
        CheckResult(false, null, currentVersion, lastError ?: "检查失败")
    }

    /** 从 Release 的 JSON 中提取信息 */
    private fun JSONObject.toReleaseInfo(owner: String, repo: String): ReleaseInfo {
        val tag = optString("tag_name", "") ?: ""
        return ReleaseInfo(
            tagName = tag,
            name = optString("name", tag) ?: tag,
            body = optString("body", "") ?: "",
            // Gitee 的 Release 接口不返回 html_url，用固定规则拼接
            htmlUrl = "https://gitee.com/$owner/$repo/releases/tag/$tag",
            // Gitee 把发布时间放在 assets[].created_at，顶层没有该字段
            publishedAt = (optString("created_at", "") ?: "").ifBlank { parseAssetTime(this) },
            // 找出 APK 附件的下载地址
            apkUrl = findApkUrl(this)
        )
    }

    /**
     * 从 Release 的附件里找出 APK 的下载地址。
     * 匹配 .apk 后缀，取第一个。
     */
    private fun findApkUrl(obj: JSONObject): String {
        return try {
            val assets = obj.optJSONArray("assets") ?: return ""
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "") ?: ""
                if (name.endsWith(".apk", ignoreCase = true)) {
                    val url = asset.optString("browser_download_url", "") ?: ""
                    if (url.isNotBlank()) return url
                }
            }
            ""
        } catch (e: Exception) {
            ""
        }
    }

    /**
     * Gitee 的 Release 把发布时间放在 assets[].created_at 里，取第一个非空值。
     */
    private fun parseAssetTime(obj: JSONObject): String {
        return try {
            val assets = obj.optJSONArray("assets") ?: return ""
            for (i in 0 until assets.length()) {
                val t = assets.optJSONObject(i)?.optString("created_at", "") ?: ""
                if (t.isNotBlank()) return t
            }
            ""
        } catch (e: Exception) {
            ""
        }
    }

    /** 读取仓库 Issues 列表（用于在应用内展示反馈处理状态） */
    suspend fun listIssues(owner: String, repo: String, token: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            try {
                val url = "https://gitee.com/api/v5/repos/$owner/$repo/issues?state=all&per_page=20"
                val arr = org.json.JSONArray(get(url, token))
                val out = ArrayList<String>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    out += "#${o.optInt("number")} ${o.optString("title")}"
                }
                Result.success(out)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    // ---------- HTTP ----------

    private fun get(url: String, token: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ShiftKeeper-Android")
            if (token.isNotBlank()) setRequestProperty("Authorization", "token $token")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code: ${text.take(200)}")
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun postJson(url: String, json: String, token: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ShiftKeeper-Android")
            if (token.isNotBlank()) setRequestProperty("Authorization", "token $token")
        }
        try {
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code: ${text.take(200)}")
            return text
        } finally {
            conn.disconnect()
        }
    }

    /** 比较语义化版本：a > b 返回正数 */
    fun compareVersion(a: String, b: String): Int {
        fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V")
            .split(".", "-", "_")
            .map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val pa = parts(a)
        val pb = parts(b)
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x - y
        }
        return 0
    }
}

/**
 * 应用内日志：写文件，可导出，也可一键打包进反馈正文。
 * 日志只存在本地，卸载即清除。
 */
class AppLogger(private val context: Context) {

    private val logDir: File get() = java.io.File(context.filesDir, "logs").apply { mkdirs() }

    /** 当前日期（yyyy-MM-dd），用于按天分文件 */
    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())

    /** 当前写入的日志文件 */
    private val current: File get() = java.io.File(logDir, "app-${today()}.log")

    fun log(tag: String, message: String) {
        try {
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
            current.appendText("[$ts] $tag: $message\n")
            // 限制单文件大小，避免无限增长
            if (current.length() > 512 * 1024) {
                val old = java.io.File(logDir, "app-${today()}.old.log")
                old.delete()
                current.renameTo(old)
            }
            // 每次写入都顺手清理过期日志（成本很低，文件数很少）
            purgeExpired()
        } catch (e: Exception) {
        }
    }

    /**
     * 清理超过保留期的日志文件。
     *
     * 保留期 [RETENTION_DAYS] 天，按文件名中的日期判断。
     */
    fun purgeExpired() {
        try {
            // 保留今天在内的最近 RETENTION_DAYS 天：今天、昨天、前天
            val cutoff = java.time.LocalDate.now()
                .minusDays((RETENTION_DAYS - 1).toLong())
            logDir.listFiles { f ->
                f.name.startsWith("app-") && f.name.endsWith(".log")
            }?.forEach { f ->
                val datePart = f.name.removePrefix("app-").removeSuffix(".log")
                // 处理 app-2026-12-13.old.log 这种轮转出来的名字
                val dateStr = datePart.removeSuffix(".old")
                try {
                    val d = java.time.LocalDate.parse(dateStr)
                    if (d.isBefore(cutoff)) f.delete()
                } catch (e: Exception) {
                    // 文件名不是日期格式，保留
                }
            }
        } catch (e: Exception) {
        }
    }

    /**
     * 导出最近日志尾部，用于反馈正文。
     * 会把保留期内的所有日志文件按时间顺序拼接。
     */
    fun tail(lines: Int = 200): String {
        return try {
            // 崩溃记录单独附在最前面 —— 用户导出日志时才能看到堆栈
            val crashFile = java.io.File(logDir, "crash.log")
            val crashText = try {
                if (crashFile.exists()) "\n===== 崩溃记录 =====\n" + crashFile.readText() else ""
            } catch (e: Exception) {
                ""
            }
            val files = logDir.listFiles { f ->
                f.name.startsWith("app-") && f.name.endsWith(".log")
            }?.sortedBy { it.name } ?: return "（无日志）"

            val all = ArrayList<String>()
            files.forEach { f ->
                try {
                    all.addAll(f.readLines())
                } catch (e: Exception) {
                }
            }
            val body = if (all.isEmpty()) "（无日志）"
            else all.takeLast(lines).joinToString("\n")
            crashText + body
        } catch (e: Exception) {
            "（读取日志失败：${e.message}）"
        }
    }

    /** 收集诊断信息（设备信息 + 自动抓取的日志），用于反馈提交 */
    fun diagnostics(appVersion: String): String {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        return buildString {
            appendLine("### 应用诊断信息")
            appendLine()
            appendLine("- 应用版本：$appVersion")
            appendLine("- 设备：${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            appendLine("- 系统：Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            appendLine("- 采集时间：$ts")
            appendLine()
            appendLine("### 运行日志（自动抓取，保留 $RETENTION_DAYS 天）")
            appendLine("```")
            appendLine(tail(MAX_UPLOAD_LINES))
            appendLine("```")
        }
    }

    fun clear() {
        try {
            logDir.listFiles()?.forEach { it.delete() }
        } catch (e: Exception) {
        }
    }

    companion object {
        /** 日志保留天数 */
        const val RETENTION_DAYS = 3

        /** 反馈时附带的日志最大行数 */
        const val MAX_UPLOAD_LINES = 500
    }
}
