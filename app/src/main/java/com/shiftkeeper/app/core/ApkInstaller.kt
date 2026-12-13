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

/**
 * APK 下载与安装。
 *
 * 流程：
 * 1. 用系统 DownloadManager 下载 Release 附件到公共下载目录
 * 2. 下载完成后通过 FileProvider 授权，唤起系统安装界面
 *
 * 依赖 AndroidManifest 里的 FileProvider 配置与
 * REQUEST_INSTALL_PACKAGES 权限。
 */
object ApkInstaller {

    private const val TAG = "ApkInstaller"

    /** 触发下载，返回是否成功发起 */
    fun startDownload(context: Context, url: String, versionName: String): Boolean {
        return try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle("倒班助手 v$versionName")
                .setDescription("正在下载新版本…")
                .setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                .setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    "ShiftKeeper-$versionName.apk"
                )
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
            dm.enqueue(request)
            true
        } catch (e: Throwable) {
            Log.w(TAG, "发起下载失败", e)
            false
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
     * 跳转到「允许安装未知应用」的系统设置页。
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

    /**
     * 下载完成后在 APK 所在目录查找文件，供安装使用。
     */
    suspend fun findDownloadedApk(versionName: String): String? = withContext(Dispatchers.IO) {
        try {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                ""
            )
            val exact = File(dir, "ShiftKeeper-$versionName.apk")
            if (exact.exists()) return@withContext exact.absolutePath
            // 文件名可能被系统追加后缀，退而求其次找最新匹配的
            val candidates = dir.listFiles { f ->
                f.name.startsWith("ShiftKeeper-") && f.name.endsWith(".apk")
            }
            candidates?.maxByOrNull { it.lastModified() }?.absolutePath
        } catch (e: Throwable) {
            null
        }
    }
}
