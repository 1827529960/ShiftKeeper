package com.shiftkeeper.app

import android.app.Application
import com.shiftkeeper.app.core.AlarmScheduler
import com.shiftkeeper.app.core.AppLogger
import com.shiftkeeper.app.core.ConfigStore
import com.shiftkeeper.app.core.UpdateCheckWorker
import com.shiftkeeper.app.core.VersionSpec
import com.umeng.commonsdk.UMConfigure
import com.umeng.message.PushAgent
import com.umeng.message.api.UPushRegisterCallback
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

        // 广告 SDK（union）：需要先 attach 日志器，出问题时能写进用户可见的日志
        com.shiftkeeper.app.core.AdManager.attachLogger(logger)

        // 友盟统计 SDK 初始化。
        //
        // 合规要求：用户同意隐私政策之前只能 preInit（不采集设备信息），
        // 正式 init 必须等到用户明确同意之后再调用 —— 见 initUmengAfterConsent()。
        UMConfigure.setLogEnabled(true)
        UMConfigure.preInit(this, UMENG_APP_KEY, UMENG_CHANNEL)

        // 此前已同意过隐私政策的用户（从旧版本升级而来），
        // 冷启动时补一次正式初始化与隐私授权上报
        if (store.config.value.privacyAccepted) {
            initUmengAfterConsent()
        }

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

        /** 友盟 AppKey */
        const val UMENG_APP_KEY = "6b1e20e476a4c90049befa0c"

        /** 友盟渠道 */
        const val UMENG_CHANNEL = "appstore"
    }

    /**
     * 用户同意隐私政策后，正式初始化友盟 SDK 并注册推送。
     *
     * 在此之前只做过 preInit，不采集任何设备信息。
     * 已同意过的用户（升级上来的）在下次冷启动时也会补一次正式初始化。
     *
     * Message Secret 不写在源码里 —— 构建期由 Gradle 从环境变量
     * UMENG_PUSH_MESSAGE_SECRET 取值，注入到 BuildConfig.UMENG_MESSAGE_SECRET。
     */
    fun initUmengAfterConsent() {
        try {
            UMConfigure.submitPolicyGrantResult(this, true)

            // 广告组件初始化（统计与推送的初始化在下面单独做）
            com.shiftkeeper.app.core.AdManager.onPrivacyAccepted(
                context = this,
                appKey = UMENG_APP_KEY,
                channel = UMENG_CHANNEL
            )

            Thread {
                UMConfigure.init(
                    this,
                    UMENG_APP_KEY,
                    UMENG_CHANNEL,
                    UMConfigure.DEVICE_TYPE_PHONE,
                    BuildConfig.UMENG_MESSAGE_SECRET
                )

                // 注册推送
                val mPushAgent = PushAgent.getInstance(getApplicationContext())
                mPushAgent.register(object : UPushRegisterCallback {
                    override fun onSuccess(deviceToken: String) {
                        android.util.Log.i("UmengPush", "deviceToken: " + deviceToken)
                        logger.log("Push", "推送注册成功")
                    }

                    override fun onFailure(errCode: String, errDesc: String) {
                        android.util.Log.e("UmengPush", "register failed: $errCode $errDesc")
                        logger.log("Push", "推送注册失败：$errCode $errDesc")
                    }
                })
            }.start()
        } catch (e: Throwable) {
            android.util.Log.w("Umeng", "友盟 SDK 初始化失败", e)
            logger.log("Umeng", "友盟 SDK 初始化失败：${e.message}")
        }
    }
}
