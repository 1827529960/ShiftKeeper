package com.shiftkeeper.app.core

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.umeng.commonsdk.UMConfigure
import com.umeng.union.UMNativeAD
import com.umeng.union.UMRewardAD
import com.umeng.union.UMSplashAD
import com.umeng.union.UMUnionSdk
import com.umeng.union.api.UMAdConfig
import com.umeng.union.api.UMUnionApi
import com.umeng.union.widget.UMNativeLayout

/**
 * 友盟+ 广告管理器（智能变现 U-AppWin）。
 *
 * 设计原则：
 * 1. **广告位写死**：slotId 直接来自 [BuiltInConfig]，用户不可修改、不可关闭。
 * 2. **检测到广告才启动**：所有展示前都先判断 `isReady()` / `isValid()`，
 *    没有可用素材时静默跳过，绝不空弹窗、不卡流程。
 * 3. **SDK 不可用时完全降级**：整个类用 try/catch 包裹，
 *    即使 SDK 初始化失败也不影响排班主功能。
 * 4. **个性化推荐可关闭**：关闭后不传 userId / customData，
 *    由友盟侧按非个性化方式填充。
 */
object AdManager {

    /**
     * 广告诊断状态。
     *
     * 用户在手机上看不到 logcat，所以关键信息必须能在应用里看到。
     * 设置页的「广告诊断」区块直接展示这里的内容。
     */
    object Diag {
        /** SDK 是否已正式初始化 */
        @Volatile var sdkReady: Boolean = false

        /** 隐私协议是否已同意 */
        @Volatile var privacyAccepted: Boolean = false

        /** 设备标识是否拿到了（zid） */
        @Volatile var zidReady: Boolean = false

        /** 上一次各广告位的请求结果 */
        @Volatile var lastResult: String = "尚未请求"

        /** 各广告位最后一次的明细 */
        @Volatile var details: Map<String, String> = emptyMap()

        /** 最近一次错误码（0 表示无） */
        @Volatile var lastErrorCode: Int = 0

        /** 重置（每次进入诊断页时调用，便于观察最新一轮） */
        fun reset() {
            lastResult = "尚未请求"
            details = emptyMap()
            lastErrorCode = 0
        }
    }

    /** 应用内日志（写进用户能导出的日志文件） */
    @Volatile
    private var appLogger: AppLogger? = null

    /** 用户自定义的广告位（为空表示用内置默认值） */
    @Volatile
    private var customSlots: AdSlots = AdSlots()

    /**
     * 应用自定义广告位配置。
     *
     * 运营在友盟后台调整广告位后，用户可自行填新的 ID，
     * 不必等应用发版。
     */
    fun applySlots(slots: AdSlots) {
        customSlots = slots
        log(
            "Ad",
            "广告位已更新：开屏=${slots.splashId(BuiltInConfig.AD_SLOT_SPLASH)} " +
                    "信息流=${slots.feedId(BuiltInConfig.AD_SLOT_FEED)} " +
                    "插屏=${slots.interstitialId(BuiltInConfig.AD_SLOT_INTERSTITIAL)} " +
                    "Banner=${slots.bannerId(BuiltInConfig.AD_SLOT_BANNER)}"
        )
    }

    /** 当前实际使用的开屏广告位 */
    fun splashSlot(): String = customSlots.splashId(BuiltInConfig.AD_SLOT_SPLASH)
    fun feedSlot(): String = customSlots.feedId(BuiltInConfig.AD_SLOT_FEED)
    fun interstitialSlot(): String = customSlots.interstitialId(BuiltInConfig.AD_SLOT_INTERSTITIAL)
    fun bannerSlot(): String = customSlots.bannerId(BuiltInConfig.AD_SLOT_BANNER)
    fun rewardSlot(): String = customSlots.rewardId(BuiltInConfig.AD_SLOT_REWARD)

    fun attachLogger(logger: AppLogger) {
        appLogger = logger
    }

    /** 同时写进 logcat 与应用内日志 */
    private fun log(tag: String, message: String) {
        android.util.Log.i(TAG, "$tag: $message")
        appLogger?.log(tag, message)
    }

    private const val TAG = "AdManager"

    /** 当前是否允许个性化推荐（默认关闭） */
    @Volatile
    private var personalized: Boolean = false

    /** 应用初始化时调用：预初始化 + 正式初始化 */
    fun init(context: android.content.Context, appKey: String, channel: String) {
        try {
            appContext = context.applicationContext
            // 隐私合规预初始化（用户同意隐私协议前调用）
            UMConfigure.preInit(context, appKey, channel)
            Diag.privacyAccepted = privacyGranted(context)
            if (Diag.privacyAccepted) {
                // 已经同意过的用户也要补报一次隐私授权，
                // 否则 SDK 会一直提示「未调用隐私授权API」，影响广告请求
                runCatching {
                    UMConfigure.submitPolicyGrantResult(context, true)
                }.onFailure {
                    android.util.Log.w(TAG, "补报隐私授权失败", it)
                }
                doInit(context, appKey, channel)
            }
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "友盟预初始化失败", e)
        }
    }

    /** 用户同意隐私协议后调用，完成正式初始化并启动广告组件 */
    fun onPrivacyAccepted(context: android.content.Context, appKey: String, channel: String) {
        try {
            UMConfigure.submitPolicyGrantResult(context, true)
            doInit(context, appKey, channel)
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "友盟正式初始化失败", e)
        }
    }

    private fun doInit(context: android.content.Context, appKey: String, channel: String) {
        try {
            // 友盟要求：正式初始化函数每次冷启动都必须调用，不能遗漏。
            // init 本身是幂等的，重复调用无害。
            // 这里不再用 getInitStatus() 跳过 —— 那个判断在 preInit 之后
            // 可能一直为 true，导致正式初始化被永久跳过。
            UMConfigure.init(
                context, appKey, channel,
                UMConfigure.DEVICE_TYPE_PHONE, null
            )
            UMUnionSdk.init(context)
            Diag.sdkReady = true
            log("Ad", "友盟广告 SDK 初始化完成")
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "友盟广告初始化失败", e)
            appLogger?.log("Ad", "友盟广告初始化失败：${e.message}")
        }
    }

    /**
     * 把友盟错误码翻译成人能看懂的话，写进日志。
     *
     * 官方错误码见：
     * https://developer.umeng.com/docs/119267/detail/2922351
     */
    private fun explainError(code: Int, message: String): String = when (code) {
        1000 -> "媒体不允许该地域"
        1001 -> "媒体不允许该设备"
        1002 -> "媒体不允许的时间段"
        1003 -> "设备广告填充次数达到上限"
        1004 -> "广告填充时间间隔过短（同一广告主最短间隔：Banner 10 分钟）"
        1005 -> "应用广告填充次数达到上限"
        1006 -> "没有拿到设备标识 zid（模拟器缺少 x86_64 的 libumeng-spy.so 时会这样；真机正常）"
        1007 -> "不允许媒体请求广告，需在友盟后台确认合作状态已开启"
        1008 -> "请求编码错误"
        1009 -> "该广告位当前没有可展示的广告（与设备无关：广告位无库存或命中频控，需联系友盟运营）"
        else -> message
    }

    /**
     * 各广告位上次请求的时刻（毫秒）。
     *
     * 友盟对同一广告主的展示间隔有频控（官方说明：banner 间隔 10 分钟，
     * 浮窗 10 分钟，通知栏 120 分钟），请求太频繁会命中频控而返回
     * 1004/1005/1009。请求前先节流，避免白白消耗请求配额。
     */
    private val lastRequestAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** 各广告位的最小请求间隔（毫秒） */
    private fun minInterval(slotId: String): Long = when (slotId) {
        // 友盟官方频控：同一广告主展示间隔默认 banner 10 分钟、浮窗 10 分钟、
        // 通知栏 120 分钟。间隔太短会命中频控而返回 1004/1005/1009，
        // 所以统一按 10 分钟保守取值。
        BuiltInConfig.AD_SLOT_BANNER -> 10 * 60 * 1000L
        BuiltInConfig.AD_SLOT_SPLASH -> 10 * 60 * 1000L
        BuiltInConfig.AD_SLOT_INTERSTITIAL -> 10 * 60 * 1000L
        else -> 10 * 60 * 1000L
    }

    /**
     * 节流判断：距上次请求不足最小间隔就跳过。
     *
     * @return true 表示可以请求
     */
    private fun allowRequest(slotId: String): Boolean {
        val now = System.currentTimeMillis()
        val last = lastRequestAt[slotId] ?: 0L
        val gap = minInterval(slotId)
        if (now - last < gap) {
            log(
                "Ad",
                "slot=$slotId 距上次请求不足 ${gap / 60000} 分钟，本次跳过"
            )
            return false
        }
        lastRequestAt[slotId] = now
        return true
    }

    /**
     * 打印友盟 SDK 实际使用的设备标识。
     *
     * SDK 内部读到的标识可能比我们直接读到的更多
     *（它有更完整的厂商适配），所以这个最接近广告请求实际携带的值。
     */
    private fun logDeviceIdInfo(context: android.content.Context) {
        val zid = DeviceIdentifiers.readUmengZid(context)
        log("Ad", "本次请求携带的设备标识 zid=$zid")
    }

    /**
     * 判断某个错误是否值得重试。
     *
     * 1006（没拿到 zid）多半是**时序问题**：zid 由 UMConfigure.init 异步采集，
     * App 刚启动就请求广告时它还没就绪。等几秒再试一次通常就能拿到广告。
     */
    private fun isRetryable(code: Int): Boolean = code == 1006 || code == 1008

    /**
     * 延迟后重试一次。
     *
     * @param retry 具体的重试动作
     */
    private fun retryLater(code: Int, kind: String, retry: () -> Unit) {
        if (!isRetryable(code)) return
        log("Ad", "$kind 将在 6 秒后重试一次")
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            runCatching { retry() }
                .onFailure { log("Ad", "$kind 重试仍失败：${it.message}") }
        }, 6000)
    }

    /** 记录一次广告加载成功 */
    private fun logOk(kind: String, slotId: String) {
        log("Ad", "$kind 请求成功 slot=$slotId")
        Diag.details = Diag.details + (kind to "成功")
    }

    /** 记录一次广告加载失败 */
    private fun logFail(kind: String, slotId: String, message: String): Int {
        // 友盟的错误消息形如 {"code":1006,"msg":"无效的ID"}
        val code = Regex("\"code\"\\s*:\\s*(\\d+)").find(message)
            ?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val text = "$kind 加载失败 slot=$slotId code=$code ${explainError(code, message)}"
        android.util.Log.w(TAG, text)
        appLogger?.log("Ad", text)
        Diag.lastErrorCode = code
        Diag.lastResult = text
        Diag.details = Diag.details + (kind to "失败 code=$code ${explainError(code, message)}")
        return code
    }

    /** 设置个性化推荐开关 */
    fun setPersonalized(enabled: Boolean) {
        personalized = enabled
        android.util.Log.i(TAG, "个性化推荐：${if (enabled) "开启" else "关闭"}")
    }

    fun isPersonalized(): Boolean = personalized

    /**
     * 构造广告请求配置。
     * 关闭个性化推荐时不传 userId / customData，由 SDK 按非个性化方式填充。
     */
    private fun buildConfig(slotId: String): UMAdConfig {
        val builder = UMAdConfig.Builder().setSlotId(slotId)
        if (personalized) {
            val ctx = appContext
            if (ctx != null) {
                builder.setUserId(
                    android.provider.Settings.Secure.getString(
                        ctx.contentResolver,
                        android.provider.Settings.Secure.ANDROID_ID
                    ) ?: ""
                )
            }
        }
        return builder.build()
    }

    /** 保存应用 Context，供个性化参数取设备标识 */
    @Volatile
    private var appContext: android.content.Context? = null

    private fun privacyGranted(context: android.content.Context): Boolean {
        return try {
            context.getSharedPreferences("shiftkeeper_privacy", android.content.Context.MODE_PRIVATE)
                .getBoolean("accepted", false)
        } catch (e: Throwable) {
            false
        }
    }

    fun setPrivacyAccepted(context: android.content.Context, accepted: Boolean) {
        Diag.privacyAccepted = accepted
        try {
            context.getSharedPreferences("shiftkeeper_privacy", android.content.Context.MODE_PRIVATE)
                .edit().putBoolean("accepted", accepted).apply()
        } catch (e: Throwable) {
        }
    }

    // ---------------------------------------------------------------
    // 开屏广告
    // ---------------------------------------------------------------

    /**
     * 开屏广告：启动时加载，就绪后自动展示；超时或加载失败则直接放行。
     * [container] 为承载广告的容器（覆盖全屏）。
     */
    fun loadAndShowSplash(
        activity: Activity,
        container: ViewGroup,
        slotId: String,
        timeoutMs: Int = 4000,
        onDismiss: () -> Unit
    ) {
        if (slotId.isBlank()) {
            onDismiss()
            return
        }
        if (!allowRequest(slotId)) {
            onDismiss()
            return
        }
        try {
            val config = buildConfig(slotId)
            logDeviceIdInfo(activity)
            UMUnionSdk.loadSplashAd(
                config,
                object : UMUnionApi.AdRenderListener<UMSplashAD> {
                    override fun onSuccess(type: UMUnionApi.AdType, display: UMSplashAD) = Unit

                    override fun onFailure(type: UMUnionApi.AdType, message: String) {
                        logFail("开屏广告", slotId, message)
                        onDismiss()
                    }

                    override fun onRenderSuccess(type: UMUnionApi.AdType, display: UMSplashAD) {
                        // 只有素材就绪才展示
                        if (!display.isValid) {
                            onDismiss()
                            return
                        }
                        display.setAdEventListener(object : UMUnionApi.SplashAdListener {
                            override fun onDismissed() = onDismiss()
                            override fun onExposed() = Unit
                            override fun onClicked(view: View) = Unit
                            override fun onError(code: Int, msg: String) {
                                android.util.Log.i(TAG, "开屏广告错误：$msg")
                                onDismiss()
                            }
                        })
                        try {
                            display.show(container)
                        } catch (e: Throwable) {
                            android.util.Log.w(TAG, "开屏广告展示异常", e)
                            onDismiss()
                        }
                    }

                    override fun onRenderFailure(type: UMUnionApi.AdType, message: String) {
                        logFail("开屏广告渲染", slotId, message)
                        onDismiss()
                    }
                },
                timeoutMs
            )
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "开屏广告调用异常", e)
            onDismiss()
        }
    }

    // ---------------------------------------------------------------
    // 插屏广告
    // ---------------------------------------------------------------

    /** 插屏广告：加载后就绪则立即展示 */
    fun showInterstitial(activity: Activity, slotId: String) {
        if (!allowRequest(slotId)) return
        if (slotId.isBlank()) return
        try {
            val config = buildConfig(slotId)
            UMUnionSdk.getApi().loadInterstitialAd(
                activity, config,
                object : UMUnionApi.AdRenderListener<UMUnionApi.AdDisplay> {
                    override fun onSuccess(type: UMUnionApi.AdType, display: UMUnionApi.AdDisplay) = Unit

                    override fun onFailure(type: UMUnionApi.AdType, message: String) {
                        val code = logFail("插屏广告", slotId, message)
                        retryLater(code, "插屏广告") {
                            runCatching { showInterstitial(activity, slotId) }
                        }
                    }

                    override fun onRenderSuccess(type: UMUnionApi.AdType, display: UMUnionApi.AdDisplay) {
                        if (!display.isReady) return
                        display.setAdEventListener(object : UMUnionApi.AdEventListener {
                            override fun onExposed() = Unit
                            override fun onClicked(view: View) = Unit
                            override fun onError(code: Int, msg: String) = Unit
                        })
                        try {
                            display.show(activity)
                        } catch (e: Throwable) {
                            android.util.Log.w(TAG, "插屏广告展示异常", e)
                        }
                    }

                    override fun onRenderFailure(type: UMUnionApi.AdType, message: String) {
                        logFail("插屏广告渲染", slotId, message)
                    }
                }
            )
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "插屏广告调用异常", e)
        }
    }

    // ---------------------------------------------------------------
    // 信息流 / banner（原生广告，两者共用 UMNativeAD）
    // ---------------------------------------------------------------

    /**
     * 加载原生广告（信息流或 banner，取决于用哪个 slotId）。
     * 就绪后回调 [onReady]，由调用方创建容器并完成绑定。
     */
    fun loadNative(
        slotId: String,
        isFeed: Boolean,
        onReady: (UMNativeAD) -> Unit,
        onFailed: (String) -> Unit
    ) {
        if (slotId.isBlank()) {
            onFailed("广告位ID未配置")
            return
        }
        if (!allowRequest(slotId)) {
            onFailed("请求间隔过短，本次跳过")
            return
        }
        try {
            val config = buildConfig(slotId)
            appContext?.let { logDeviceIdInfo(it) }
            val listener = object : UMUnionApi.AdRenderListener<UMNativeAD> {
                override fun onSuccess(type: UMUnionApi.AdType, display: UMNativeAD) {
                    logOk("原生广告", slotId)
                }

                override fun onFailure(type: UMUnionApi.AdType, message: String) {
                    val code = logFail("原生广告", slotId, message)
                    // zid 还没就绪时，延迟重试一次
                    retryLater(code, "原生广告") {
                        loadNative(slotId, isFeed, onReady, onFailed)
                    }
                }

                override fun onRenderSuccess(type: UMUnionApi.AdType, display: UMNativeAD) {
                    if (!display.isValid) {
                        onFailed("素材无效")
                        return
                    }
                    onReady(display)
                }

                override fun onRenderFailure(type: UMUnionApi.AdType, message: String) {
                    logFail("原生广告渲染", slotId, message)
                    onFailed(message)
                }
            }
            if (isFeed) {
                UMUnionSdk.loadFeedAd(config, listener)
            } else {
                UMUnionSdk.loadNativeBannerAd(config, listener)
            }
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "原生广告调用异常", e)
            onFailed(e.message ?: "未知错误")
        }
    }

    /**
     * 把原生广告绑定到容器视图。
     * 调用方需提供一个 UMNativeLayout 作为容器。
     */
    fun bindNative(
        context: android.content.Context,
        ad: UMNativeAD,
        container: UMNativeLayout,
        clickViews: List<View>
    ) {
        try {
            ad.bindView(context, container, clickViews)
            ad.setAdEventListener(object : UMUnionApi.AdEventListener {
                override fun onExposed() = Unit
                override fun onClicked(view: View) = Unit
                override fun onError(code: Int, msg: String) = Unit
            })
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "原生广告绑定异常", e)
        }
    }

    // ---------------------------------------------------------------
    // 激励视频
    // ---------------------------------------------------------------

    /** 激励视频：加载后就绪才展示，奖励回调返回 true 表示有效 */
    fun showReward(
        activity: Activity,
        slotId: String,
        onReward: (Boolean) -> Unit
    ) {
        if (slotId.isBlank()) return
        try {
            val config = buildConfig(slotId)
            UMUnionSdk.loadRewardAd(
                config,
                object : UMUnionApi.AdRenderListener<UMRewardAD> {
                    override fun onSuccess(type: UMUnionApi.AdType, display: UMRewardAD) = Unit

                    override fun onFailure(type: UMUnionApi.AdType, message: String) {
                        logFail("激励广告", slotId, message)
                    }

                    override fun onRenderSuccess(type: UMUnionApi.AdType, display: UMRewardAD) {
                        if (!display.isValid) return
                        display.setAdEventListener(object : UMUnionApi.RewardAdListener {
                            override fun onReward(valid: Boolean, extra: Map<String, Any>) {
                                onReward(valid)
                            }

                            override fun onDismissed() = Unit
                            override fun onExposed() = Unit
                            override fun onClicked(view: View) = Unit
                            override fun onError(code: Int, msg: String) = Unit
                        })
                        try {
                            display.show(activity)
                        } catch (e: Throwable) {
                            android.util.Log.w(TAG, "激励广告展示异常", e)
                        }
                    }

                    override fun onRenderFailure(type: UMUnionApi.AdType, message: String) {
                        logFail("激励广告渲染", slotId, message)
                    }
                }
            )
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "激励广告调用异常", e)
        }
    }

    /** 悬浮球广告位已预留，暂不接入 UI */
    fun loadFloatingIcon(activity: Activity, slotId: String) {
        if (slotId.isBlank()) return
        try {
            val config = buildConfig(slotId)
            UMUnionSdk.loadFloatingIconAd(activity, config, null)
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "悬浮球广告调用异常", e)
        }
    }
}
