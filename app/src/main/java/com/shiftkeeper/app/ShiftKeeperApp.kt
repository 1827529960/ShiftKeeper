package com.shiftkeeper.app

import android.app.Application
import com.shiftkeeper.app.core.AdManager
import com.shiftkeeper.app.core.AlarmScheduler
import com.shiftkeeper.app.core.AppLogger
import com.shiftkeeper.app.core.ConfigStore
import com.shiftkeeper.app.core.UpdateCheckWorker
import com.shiftkeeper.app.core.VersionSpec

class ShiftKeeperApp : Application() {

    lateinit var store: ConfigStore
        private set
    lateinit var logger: AppLogger
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        store = ConfigStore(this)
        logger = AppLogger(this)
        // 把广告日志也写进应用内日志，用户导出日志时能带上
        AdManager.attachLogger(logger)
        AlarmScheduler.ensureChannel(this)
        logger.log("App", "应用启动，版本 ${VersionSpec.VERSION_NAME}")
        // 把设备标识记进本地日志，方便在友盟后台添加测试设备
        logger.log("App", com.shiftkeeper.app.core.DeviceIdentifiers.readAll(this))

        // 个性化推荐开关（默认关闭）
        AdManager.setPersonalized(store.config.value.personalizedAds)

        // 用户自定义的广告位（为空则用内置默认值）
        AdManager.applySlots(store.config.value.adSlots)

        // 友盟+ 广告 SDK 初始化（隐私合规：用户同意前只做 preInit）
        AdManager.init(
            context = this,
            appKey = com.shiftkeeper.app.BuildConfig.UMENG_APP_KEY,
            channel = com.shiftkeeper.app.BuildConfig.UMENG_CHANNEL
        )
        // 若此前已同意隐私协议，补一次正式初始化
        if (store.config.value.privacyAccepted) {
            AdManager.onPrivacyAccepted(
                context = this,
                appKey = com.shiftkeeper.app.BuildConfig.UMENG_APP_KEY,
                channel = com.shiftkeeper.app.BuildConfig.UMENG_CHANNEL
            )
        }

        // 注册每日静默更新检查
        UpdateCheckWorker.schedule(this)
    }

    companion object {
        lateinit var instance: ShiftKeeperApp
            private set
    }
}
