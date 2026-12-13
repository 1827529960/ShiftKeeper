package com.shiftkeeper.app.core

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * APK 下载与安装。
 *
 * 自己用 HttpURLConnection 下载（不依赖系统 DownloadManager）：
 * 部分定制 ROM 与模拟器镜像没有 DownloadManager 服务，
 * 用系统服务会静默卡在「等待下载」。
 *
 * 流程：
 * 1. 在后台线程下载 Release 附件到应用私有目录
 * 2. 通过 FileProvider 授权，唤起系统安装界面
 */
object ApkInstaller {

    private const val TAG = "ApkInstaller"

    /**
     * 下载 APK 到应用私有目录。
     *
     * @param onProgress 进度回调（0-100）
     * @return 下载完成后的文件路径，失败返回 null
     */
    suspend fun downloadApk(
        context: Context,
        url: String,
        versionName: String,
        onProgress: (Int) -> Unit = {}
    ): String? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        var out: java.io.FileOutputStream? = null
        try {
            val baseDir: File = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: File(context.filesDir, "downloads")
            val dir = File(baseDir, "")
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, "ShiftKeeper-$versionName.apk")

            Log.i(TAG, "开始下载: $url")
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "ShiftKeeper-Android")
            }
            conn.connect()

            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "下载失败 HTTP $code")
                return@withContext null
            }

            val total = conn.contentLength
            val input = conn.inputStream
            val fos = java.io.FileOutputStream(target)
            out = fos
            val buffer = ByteArray(64 * 1024)
            var downloaded = 0L
            var lastPercent = -1

            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                fos.write(buffer, 0, read)
                downloaded += read
                if (total > 0) {
                    val percent = (downloaded * 100 / total).toInt()
                    if (percent != lastPercent) {
                        lastPercent = percent
                        onProgress(percent)
                    }
                }
            }
            fos.flush()

            Log.i(TAG, "下载完成: ${target.absolutePath} (${downloaded} 字节)")
            target.absolutePath
        } catch (e: Throwable) {
            Log.w(TAG, "下载异常", e)
            null
        } finally {
            try { out?.close() } catch (e: Throwable) { }
            try { conn?.disconnect() } catch (e: Throwable) { }
        }
    }

    /**
     * 打开已下载的 APK 触发系统安装界面。
     *
     * @param apkPath 下载完成的 APK 路径
     */
    fun installFrom(context: Context, apkPath: String): Boolean {
        return try {
            val file = File(apkPath)
            if (!file.exists()) return false

            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            } else {
                Uri.fromFile(file)
            }

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Throwable) {
            Log.w(TAG, "唤起安装失败", e)
            false
        }
    }

    /**
     * 检查是否被允许安装未知来源应用。
     * Android 8.0+ 需要用户在系统设置里开启。
     */
    fun canInstallPackages(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
            context.packageManager.canRequestPackageInstalls()
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * 跳转到「允许安装未知来源应用」的系统设置页。
     */
    fun openInstallPermissionSettings(context: Context) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val intent = Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Throwable) {
            Log.w(TAG, "打开安装权限设置失败", e)
        }
    }
}
