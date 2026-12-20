package com.shiftkeeper.app

import android.app.Application
import com.shiftkeeper.app.core.AlarmScheduler
import com.shiftkeeper.app.core.AppLogger
import com.shiftkeeper.app.core.ConfigStore
import com.shiftkeeper.app.core.UpdateCheckWorker
import com.shiftkeeper.app.core.VersionSpec
import android.util.Log

class ShiftKeeperApp : Application() {

    lateinit var store: ConfigStore
        private set
    lateinit var logger: AppLogger
        private set

    override fun onCreate() {
        super.onCreate()
        // 最早安装崩溃捕获：必须在任何可能崩溃的初始化之前
        com.shiftkeeper.app.core.CrashHandler.install(this)
        instance = this
        store = ConfigStore(this)
        logger = AppLogger(this)
        AlarmScheduler.ensureChannel(this)
        logger.log("App", "应用启动，版本 ${VersionSpec.VERSION_NAME}")

        // 提醒链路（排闹钟、响铃）同样落盘：
        // 用户反馈「到点没提醒」时，诊断信息里必须能看到排定与触发记录
        AlarmScheduler.attachLogger(logger)
        com.shiftkeeper.app.core.ShiftRingtone.attachLogger(logger)
        logger.log(
            "Reminder",
            "提醒前置条件：" + com.shiftkeeper.app.core.ReminderHealth.summary(this)
        )

        // 注册每日静默更新检查
        UpdateCheckWorker.schedule(this)

        // 上次运行若发生过崩溃，这里记一笔，便于在设置页提示用户导出堆栈
        val crashSummary = com.shiftkeeper.app.core.CrashHandler.summary(this)
        if (crashSummary.isNotBlank()) {
            logger.log("Crash", "检测到上次运行发生崩溃：$crashSummary")
        }
    }

    companion object {
        lateinit var instance: ShiftKeeperApp
            private set

    }
}
