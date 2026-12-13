package com.shiftkeeper.app.core

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.shiftkeeper.app.ShiftKeeperApp

/**
 * 服务端同步协调器。
 *
 * 职责：
 * - 周期性探测局域网内的服务端
 * - 发现服务端后拉取配置，与本地版本比对，有变化就应用
 * - 把用户的称呼与职位上报给服务端
 *
 * 配置对用户不可见：换场站时清除本地数据即可。
 */
object SyncCoordinator {

    private const val TAG = "SyncCoordinator"

    /** 探测间隔（毫秒）——手机端常驻后台，间隔不宜太短 */
    const val INTERVAL_MS = 5 * 60 * 1000L

    /** 首次探测延迟，等网络就绪 */
    private const val INITIAL_DELAY_MS = 8 * 1000L

    /** 上报间隔（毫秒） */
    private const val REPORT_INTERVAL_MS = 10 * 60 * 1000L

    private var job: Job? = null
    private val mutex = Mutex()

    /** 缓存的服务端地址，避免每次都广播发现 */
    private var cachedEndpoint: SyncClient.Endpoint? = null

    /** 上次上报时间 */
    private var lastReportAt = 0L

    /** 状态回调，供界面显示（可选） */
    @Volatile
    var lastStatus: String = ""

    /**
     * 启动后台同步（在 App 启动时调用，幂等）。
     */
    fun start(context: Context, app: ShiftKeeperApp) {
        if (job?.isActive == true) return
        val appContext = context.applicationContext
        job = CoroutineScope(Dispatchers.IO).launch {
            delay(INITIAL_DELAY_MS)
            while (isActive) {
                try {
                    syncOnce(appContext, app)
                } catch (e: Exception) {
                    Log.w(TAG, "同步循环异常", e)
                }
                delay(INTERVAL_MS)
            }
        }
    }

    /** 停止后台同步 */
    fun stop() {
        job?.cancel()
        job = null
    }

    /**
     * 执行一次完整的同步流程。
     *
     * @return 是否发生了配置更新
     */
    suspend fun syncOnce(context: Context, app: ShiftKeeperApp): Boolean =
        mutex.withLock {
            val config = app.store.config.value

            // 同步已知服务端地址（用户可在设置里改）
            if (SyncClient.knownServer != config.knownServer) {
                SyncClient.knownServer = config.knownServer
            }

            // 1. 找到服务端
            val endpoint = cachedEndpoint ?: SyncClient.discover().also {
                cachedEndpoint = it
            }
            if (endpoint == null) {
                lastStatus = "未发现服务端"
                Log.d(TAG, "未发现服务端")
                return@withLock false
            }

            // 2. 上报用户信息（首次或到时间才上报）
            reportProfile(endpoint, config, app)

            // 3. 拉取配置并比对版本
            val result = SyncClient.fetchConfig(endpoint)
            val remote = result.getOrNull() ?: run {
                lastStatus = "拉取配置失败"
                return@withLock false
            }

            // 4. 版本相同则无需更新
            if (remote.version <= config.remoteVersion && remote.version != 0L) {
                lastStatus = "已是最新配置"
                return@withLock false
            }

            // 5. 应用新配置
            val updated = SyncClient.applyRemoteConfig(remote, config)
            app.store.save(updated)
            app.logger.log("Sync", "已应用服务端配置 version=${remote.version}")
            lastStatus = "配置已更新"
            AlarmScheduler.rescheduleAll(context, updated)
            true
        }

    /**
     * 上报用户称呼与职位。
     *
     * @param force true 时忽略上报间隔，立即上报（用于用户刚修改资料后）
     */
    suspend fun reportProfile(
        endpoint: SyncClient.Endpoint,
        config: AppConfig,
        app: ShiftKeeperApp,
        force: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        if (!force && lastReportAt != 0L && now - lastReportAt <= REPORT_INTERVAL_MS) {
            return
        }
        lastReportAt = now

        val report = ClientReport(
            deviceId = SyncClient.deviceId(app),
            displayName = config.profile.displayName,
            positionId = config.profile.positionId,
            positionName = config.profile.positionName,
            appVersion = VersionSpec.VERSION_NAME,
            timestamp = System.currentTimeMillis()
        )
        SyncClient.report(endpoint, report)
            .onSuccess { resp ->
                // 服务端可在此下发最新职位列表
                if (resp.positions.isNotEmpty() && resp.positions != config.positions) {
                    app.store.update { cfg -> cfg.copy(positions = resp.positions) }
                    app.logger.log("Sync", "已更新职位列表，共 ${resp.positions.size} 项")
                }
                app.logger.log("Sync", "已上报身份信息")
            }
            .onFailure {
                Log.d(TAG, "上报失败：${it.message}")
            }
    }

    /**
     * 当前已知的服务端地址；还没发现过则返回 null。
     */
    fun currentEndpoint(): SyncClient.Endpoint? = cachedEndpoint

    /**
     * 立即上报用户资料（用户刚修改称呼或职位时调用）。
     *
     * 不阻塞调用方，内部在 IO 线程执行。
     */
    fun reportNow(context: Context, app: ShiftKeeperApp) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val config = app.store.config.value
                val endpoint = cachedEndpoint ?: SyncClient.discover().also { cachedEndpoint = it }
                    ?: return@launch
                reportProfile(endpoint, config, app, force = true)
            } catch (e: Exception) {
                Log.d(TAG, "立即上报失败: ${e.message}")
            }
        }
    }

    /**
     * 立即触发一次同步（供手动调用）。
     */
    fun syncNow(context: Context, app: ShiftKeeperApp, onDone: (Boolean) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            val changed = syncOnce(context.applicationContext, app)
            onDone(changed)
        }
    }
}
