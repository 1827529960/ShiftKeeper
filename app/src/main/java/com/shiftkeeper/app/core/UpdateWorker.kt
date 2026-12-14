package com.shiftkeeper.app.core

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * 每日静默检查更新。
 *
 * - WorkManager 周期任务，24 小时一次；
 * - 有更新才发通知并写日志，没更新完全静默，不打扰用户；
 * - 需要网络，未联网时自动顺延。
 */
class UpdateCheckWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val appContext = applicationContext
        val store = ConfigStore(appContext)
        val logger = AppLogger(appContext)
        val config = store.config.value

        if (!config.autoCheckUpdate) {
            logger.log("Update", "自动检查已关闭，跳过")
            return Result.success()
        }

        val result = GiteeClient.checkUpdate(
            owner = BuiltInConfig.GITEE_OWNER,
            repo = BuiltInConfig.GITEE_REPO,
            token = "",
            currentVersion = VersionSpec.VERSION_NAME,
            beta = config.joinBeta
        )

        result.error?.let {
            logger.log("Update", "检查失败：$it")
            return Result.success() // 网络问题不重试，等下个周期
        }

        val latest = result.latest
        if (result.hasUpdate && latest != null) {
            logger.log("Update", "发现新版本 ${latest.tagName}")
            UpdateNotifier.notifyUpdate(appContext, latest)
        } else {
            logger.log("Update", "已是最新版本")
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "shiftkeeper_update_check"

        fun schedule(context: Context) {
            // 这里在 Application.onCreate 里调用，WorkManager 的自动初始化
            // 若因任何原因失败，异常会一路抛到 Application.onCreate，
            // 导致进程起不来 —— 表现就是「App 再也打不开」。
            // 定时更新检查只是附加功能，失败不应影响 App 启动。
            try {
                val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(24, TimeUnit.HOURS)
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build()
                    )
                    .build()

                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            } catch (e: Throwable) {
                android.util.Log.w("UpdateWorker", "排定定时更新检查失败（不影响 App 使用）", e)
            }
        }

        fun cancel(context: Context) {
            try {
                WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
            } catch (e: Throwable) {
                android.util.Log.w("UpdateWorker", "取消定时更新检查失败", e)
            }
        }
    }
}

/** 更新提示通知（与班次提醒分开通道，互不影响） */
object UpdateNotifier {

    const val CHANNEL_ID = "shift_update"
    const val EXTRA_URL = "extra_update_url"
    const val EXTRA_TAG = "extra_update_tag"

    fun notifyUpdate(context: Context, release: GiteeClient.ReleaseInfo) {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    android.app.NotificationChannel(
                        CHANNEL_ID, "版本更新", android.app.NotificationManager.IMPORTANCE_DEFAULT
                    )
                )
            }
        }

        val intent = android.content.Intent(
            android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse(release.htmlUrl)
        ).apply {
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pi = android.app.PendingIntent.getActivity(
            context, release.tagName.hashCode(), intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )

        val body = release.body.take(120).ifBlank { "点击查看更新内容" }
        val notification = androidx.core.app.NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.shiftkeeper.app.R.drawable.ic_update)
            .setContentTitle("发现新版本 ${release.tagName}")
            .setContentText(body)
            .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(release.body))
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        try {
            androidx.core.app.NotificationManagerCompat.from(context)
                .notify(release.tagName.hashCode(), notification)
        } catch (e: SecurityException) {
        }
    }
}
