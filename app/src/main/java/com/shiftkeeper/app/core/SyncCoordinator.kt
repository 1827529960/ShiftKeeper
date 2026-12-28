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
 * - App 启动后立刻同步一次（不再等 5 分钟一轮）
 * - 之后**挂长轮询**等服务端推送：服务端一改配置 / 点名推给本人，几秒内就到
 * - 断线、网络恢复、手动「立即同步」都会立刻再执行一次
 * - 把用户的称呼与职位上报给服务端
 *
 * 地址解析顺序见 [SyncClient.resolveEndpoint]：
 * 手动填的地址 → 上次成功的地址 → UDP 广播发现；
 * 地址失效时清缓存，下一轮重新发现。
 */
object SyncCoordinator {

    private const val TAG = "SyncCoordinator"

    /** 长轮询单次挂起时长（秒），服务端上限 30 */
    const val WAIT_SECONDS = 25

    /** 出错后的重试间隔（长轮询断开、拉取失败都走这个） */
    private const val RETRY_MS = 15 * 1000L

    /** 启动延迟：只为让网络栈就绪，几乎等于「打开就同步」 */
    private const val INITIAL_DELAY_MS = 300L

    /** 上报间隔（毫秒） */
    private const val REPORT_INTERVAL_MS = 10 * 60 * 1000L

    private var job: Job? = null
    private val mutex = Mutex()

    /** 上次上报时间 */
    private var lastReportAt = 0L

    /** 状态文本，供界面显示 */
    @Volatile
    var lastStatus: String = ""

    /** 上次成功同步的时间（毫秒），0 表示还没成功过 */
    @Volatile
    var lastSyncAt: Long = 0L

    /**
     * 启动后台同步（幂等）。
     *
     * 由常驻前台服务调用 —— 进程活着就一直在等推送，界面关掉也不停。
     */
    fun start(context: Context, app: ShiftKeeperApp) {
        if (job?.isActive == true) return
        val appContext = context.applicationContext
        job = CoroutineScope(Dispatchers.IO).launch {
            delay(INITIAL_DELAY_MS)
            while (isActive) {
                try {
                    // 1. 先主动拉一次（覆盖「刚上线」「刚从离线恢复」）
                    if (syncOnce(appContext, app)) continue
                    // 2. 没变化就挂着等推送，服务端一有更新立刻返回
                    if (waitChange(appContext, app)) continue
                } catch (e: Exception) {
                    Log.w(TAG, "同步循环异常", e)
                }
                delay(RETRY_MS)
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
    suspend fun syncOnce(context: Context, app: ShiftKeeperApp): Boolean = mutex.withLock {
        val config = app.store.config.value

        // 同步已知服务端地址（用户可在设置里改）
        if (SyncClient.knownServer != config.knownServer) {
            SyncClient.knownServer = config.knownServer
        }

        // 找服务端：手动地址 → 上次成功的缓存 → UDP 发现
        val endpoint = SyncClient.resolveEndpoint(context) ?: run {
            lastStatus = "未发现服务端"
            Log.d(TAG, "未发现服务端")
            return@withLock false
        }
        lastEndpoint = endpoint

        // 握手：确认通路可用，并把服务端地址写入本地（下次启动直接连）。
        // 顺手拿回服务端版本，首页顶部就显示这个号。
        val handshakeInfo = SyncClient.handshake(context, endpoint).getOrNull()
        handshakeInfo?.let { info ->
            if (info.serverVersion.isNotBlank() &&
                (info.serverVersion != config.serverVersion || info.site != config.serverSite)
            ) {
                app.store.update {
                    it.copy(serverVersion = info.serverVersion, serverSite = info.site)
                }
                app.logger.log(
                    "Sync",
                    "握手成功：服务端 ${info.serverVersion}（站点 ${info.site}）"
                )
            }
        }

        // 握手成功 → IP 与端口自动配置：写进设置页「服务端连接」两栏。
        // 只在「还没配置过」或「本来就是自动配置的」时写，不覆盖用户手动填的地址。
        if (handshakeInfo != null && handshakeInfo.ok) {
            val ep = "${endpoint.host}:${endpoint.port}"
            val cur = app.store.config.value
            if ((cur.knownServer.isBlank() || cur.knownServerAuto) &&
                (cur.knownServer != ep || !cur.knownServerAuto)
            ) {
                app.store.update {
                    it.copy(knownServer = ep, knownServerAuto = true)
                }
                SyncClient.knownServer = ep
                app.logger.log("Sync", "握手成功，已自动配置服务端地址：$ep")
            }
        }

        // 补注册：首次设密码时服务端不可达，只存了本地摘要（没有 token）。
        // 连上服务端后自动用本地摘要补一次注册，把工号/称呼/职位建到服务端，
        // 否则服务端「工号账号」里永远没有这台手机。
        // 用户主动「退出登录」后不补注册，等他手动登录再说。
        if (AuthManager.hasLocalLogin && !AuthManager.isLoggedIn() && !AuthManager.signedOut) {
            val resp = AuthManager.ensureRegistered(
                context, endpoint,
                config.profile.displayName,
                config.profile.employeeNo,
                config.profile.positionId
            )
            if (resp != null && resp.ok) {
                app.logger.log(
                    "Auth",
                    "补注册成功：${config.profile.displayName.ifBlank { "(未填称呼)" }}" +
                        "（工号 ${config.profile.employeeNo.ifBlank { "未填" }}）"
                )
                if (resp.positions.isNotEmpty() && resp.positions != config.positions) {
                    app.store.update { it.copy(positions = resp.positions) }
                }
            }
        }

        // 上报用户信息（首次或到时间才上报）
        reportProfile(endpoint, config, app)

        // 拉取配置
        val result = SyncClient.fetchConfig(endpoint)
        val remote = result.getOrNull() ?: run {
            // 地址可能失效（换网、服务端重装）：清缓存，下一轮重新发现
            SyncClient.forgetEndpoint(context)
            // 自动配置的地址连不上了（服务端换了 IP / 重装）：清掉它，下一轮恢复广播发现；
            // 用户手动填写的地址保留不动。
            val cur = app.store.config.value
            if (cur.knownServerAuto && cur.knownServer.isNotBlank()) {
                app.store.update { it.copy(knownServer = "", knownServerAuto = false) }
                SyncClient.knownServer = ""
                app.logger.log("Sync", "自动配置的服务端地址已失效，恢复自动发现")
            }
            lastStatus = "拉取配置失败"
            return@withLock false
        }
        lastSyncAt = System.currentTimeMillis()

        // 全局版本与本人推送序号都没变才算「已是最新」
        if (remote.version <= config.remoteVersion &&
            remote.pushId <= config.remotePushId &&
            remote.version != 0L
        ) {
            lastStatus = "已是最新配置"
            return@withLock false
        }

        applyRemote(remote, context, app)
    }

    /**
     * 长轮询等待服务端推送。
     *
     * 等的时候不持锁（否则会把「手动同步」堵住 25 秒），
     * 只在真正应用配置时短暂加锁。
     */
    private suspend fun waitChange(context: Context, app: ShiftKeeperApp): Boolean {
        val config = app.store.config.value
        val endpoint = SyncClient.resolveEndpoint(context) ?: run {
            lastStatus = "未发现服务端"
            return false
        }
        val result = SyncClient.waitChange(
            endpoint = endpoint,
            sinceVersion = config.remoteVersion,
            sincePush = config.remotePushId,
            timeoutSeconds = WAIT_SECONDS
        )
        lastEndpoint = endpoint
        // 注意区分：success(null) = 25 秒内配置没变（正常，保持长轮询不断）；
        //            failure    = 网络/异常（才清地址、重新发现）
        val remote = if (result.isSuccess) {
            result.getOrNull() ?: run {
                lastStatus = "已是最新配置"
                return false
            }
        } else {
            val err = result.exceptionOrNull()
            // 服务端重启或换了 IP：清缓存，下一轮重新发现
            SyncClient.forgetEndpoint(context)
            lastStatus = "等待推送失败：${err?.message ?: "连接中断"}"
            Log.d(TAG, "长轮询失败：${err?.message}")
            return false
        }
        return mutex.withLock { applyRemote(remote, context, app) }
    }

    /** 应用服务端下发的配置（调用方需持有 [mutex]） */
    private suspend fun applyRemote(
        remote: RemoteConfig,
        context: Context,
        app: ShiftKeeperApp
    ): Boolean {
        val config = app.store.config.value
        val applied = SyncClient.applyRemoteConfig(remote, config)
        // 本人本地改过排班周期：服务端下发不覆盖本地周期，只同步其它项
        var updated = if (config.cyclesLocal) applied.copy(
            cycles = config.cycles,
            cycleId = config.cycleId
        ) else applied
        // 本人本地改过班次/倒班方式：同样不覆盖
        if (config.shiftsLocal) updated = updated.copy(shiftTypes = config.shiftTypes)
        app.store.save(updated)
        // 服务端改了职位权限：随配置一起下发的本人权限直接生效（不用重新登录）
        if (remote.myPermissions.isNotEmpty()) {
            AuthManager.updatePermissions(context, remote.myPermissions)
        }


        app.logger.log(
            "Sync",
            "已应用服务端配置 version=${remote.version} push=${remote.pushId}"
        )
        lastStatus = "配置已更新（版本 ${remote.version}）"
        lastSyncAt = System.currentTimeMillis()
        AlarmScheduler.rescheduleAll(context, updated)
        return true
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
            employeeNo = config.profile.employeeNo,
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

    /** 上次成功定位到的服务端地址（内存缓存，供登录/改密等界面直接用） */
    @Volatile
    private var lastEndpoint: SyncClient.Endpoint? = null

    /**
     * 当前已知的服务端地址；还没连上过则返回 null。
     */
    fun currentEndpoint(context: Context? = null): SyncClient.Endpoint? =
        lastEndpoint ?: context?.let { SyncClient.cachedEndpoint(it) }

    /**
     * 用户手动改了服务端地址/端口后调用：清掉上次成功的地址缓存，
     * 下一轮同步立刻按新地址连接（而不是继续复用旧地址）。
     */
    fun clearEndpointCache(context: Context) {
        SyncClient.forgetEndpoint(context)
        lastEndpoint = null
    }

    /**
     * 立即上报用户资料（用户刚修改称呼或职位时调用）。
     *
     * 不阻塞调用方，内部在 IO 线程执行。
     */
    fun reportNow(context: Context, app: ShiftKeeperApp) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val config = app.store.config.value
                val endpoint = SyncClient.resolveEndpoint(context) ?: return@launch
                reportProfile(endpoint, config, app, force = true)
            } catch (e: Exception) {
                Log.d(TAG, "立即上报失败: ${e.message}")
            }
        }
    }

    /**
     * 立即触发一次同步（手动点同步、网络恢复时调用）。
     */
    fun syncNow(context: Context, app: ShiftKeeperApp, onDone: (Boolean) -> Unit = {}) {
        CoroutineScope(Dispatchers.IO).launch {
            val changed = try {
                syncOnce(context.applicationContext, app)
            } catch (e: Exception) {
                Log.w(TAG, "手动同步失败", e)
                false
            }
            onDone(changed)
        }
    }
}
