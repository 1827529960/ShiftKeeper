package com.shiftkeeper.app.core

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.URL
import java.util.UUID

/**
 * 服务端同步客户端。
 *
 * 架构（局域网内，无需公网）：
 * 1. **发现**：手机端周期性发送 UDP 广播包 `SK_DISCOVER:<siteId>`，
 *    服务端收到后把自己的 IP 通过 UDP 单播回给手机。
 * 2. **拉取**：拿到服务端地址后，用 HTTP GET 拉取配置 JSON。
 * 3. **上报**：把称呼与职位上报给服务端。
 *
 * 配置对用户不可见：换场站时清除本地数据即可（设置页「清除所有本地数据」）。
 *
 * 所有方法都是 suspend，内部切到 IO 线程。
 */
object SyncClient {

    private const val TAG = "SyncClient"

    /** UDP 广播端口 */
    const val DISCOVERY_PORT = 45678

    /** 广播探测报文前缀 */
    const val DISCOVER_PREFIX = "SK_DISCOVER"

    /** 服务端应答报文前缀 */
    const val ANNOUNCE_PREFIX = "SK_ANNOUNCE"

    /** 默认的 HTTP 端口（服务端可在应答里告知真实端口） */
    const val DEFAULT_HTTP_PORT = 45679

    /** 站点标识：用于区分不同场站，换场站时改这里即可 */
    var siteId: String = "default"

    /**
     * 已知服务端地址（可选）。
     *
     * 留空则完全依赖 UDP 广播发现。
     * 某些网络环境（企业 WiFi 的 AP 隔离、部分虚拟机）会阻断广播，
     * 此时把服务端地址写死即可，例如 "192.168.1.50:45679"。
     * 换场站时改这里或清空即可。
     */
    var knownServer: String = ""

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * 发现结果。
     */
    data class Endpoint(
        val host: String,
        val port: Int = DEFAULT_HTTP_PORT,
        /** 服务端站点标识 */
        val site: String = ""
    )

    /**
     * 生成本机设备 ID（首次调用时生成并持久化）。
     */
    fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences("sk_sync", Context.MODE_PRIVATE)
        val existing = prefs.getString("device_id", null)
        if (existing != null) return existing
        val generated = UUID.randomUUID().toString().replace("-", "").take(16)
        prefs.edit().putString("device_id", generated).apply()
        return generated
    }

    /**
     * 发送广播探测，等待服务端应答。
     *
     * @param timeoutMs 等待应答的时长
     * @return 找到的服务端地址；没找到返回 null
     */
    suspend fun discover(timeoutMs: Int = 3000): Endpoint? = withContext(Dispatchers.IO) {
        // 配置了固定地址就直接用，不再广播
        if (knownServer.isNotBlank()) {
            val parts = knownServer.split(":")
            if (parts.size >= 1 && parts[0].isNotBlank()) {
                val ep = Endpoint(
                    host = parts[0],
                    port = parts.getOrNull(1)?.toIntOrNull() ?: DEFAULT_HTTP_PORT,
                    site = siteId
                )
                Log.i(TAG, "使用已知服务端地址 $ep")
                return@withContext ep
            }
        }

        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                soTimeout = timeoutMs
                broadcast = true
                reuseAddress = true
            }

            val request = "$DISCOVER_PREFIX:$siteId".toByteArray()
            // 广播到 255.255.255.255，同时尝试每个网卡的定向广播地址
            val targets = broadcastAddresses()
            targets.forEach { addr ->
                try {
                    socket.send(DatagramPacket(request, request.size, addr, DISCOVERY_PORT))
                } catch (e: Exception) {
                    Log.d(TAG, "广播到 $addr 失败: ${e.message}")
                }
            }

            // 等待应答
            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(1024)
            while (System.currentTimeMillis() < deadline) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val text = String(packet.data, 0, packet.length)
                    if (text.startsWith(ANNOUNCE_PREFIX)) {
                        val endpoint = parseAnnounce(text)
                        if (endpoint != null) {
                            Log.i(TAG, "发现服务端 $endpoint")
                            return@withContext endpoint
                        }
                    }
                } catch (e: java.net.SocketTimeoutException) {
                    break
                } catch (e: Exception) {
                    Log.d(TAG, "接收应答异常: ${e.message}")
                }
            }
            null
        } catch (e: Exception) {
            Log.w(TAG, "发现服务端失败", e)
            null
        } finally {
            try { socket?.close() } catch (e: Exception) { }
        }
    }

    /**
     * 解析服务端应答报文。
     *
     * 格式：`SK_ANNOUNCE:<host>:<httpPort>:<siteId>[:<version>]`
     */
    private fun parseAnnounce(text: String): Endpoint? {
        // 服务端格式：SK_ANNOUNCE:<host>:<port>:<site>:<version>
        // 去掉前缀后紧跟一个冒号，必须一并去掉：
        // 否则 split(":") 的第一段是空串，会被判成无效应答 → 永远「未发现服务端」。
        val body = text.trim()
            .removePrefix(ANNOUNCE_PREFIX)
            .trim()
            .trimStart(':')
        val parts = body.split(":").filter { it.isNotBlank() }
        if (parts.isEmpty() || parts[0].isBlank()) return null
        val host = parts[0]
        val port = parts.getOrNull(1)?.toIntOrNull() ?: DEFAULT_HTTP_PORT
        val site = parts.getOrNull(2) ?: ""
        return Endpoint(host, port, site)
    }

    /**
     * 构造服务端应答报文（服务端实现参考）。
     */
    fun buildAnnounce(endpoint: Endpoint, version: Long = 0): String =
        "$ANNOUNCE_PREFIX:${endpoint.host}:${endpoint.port}:${endpoint.site}:$version"

    /**
     * 获取本机的广播地址列表。
     */
    private fun broadcastAddresses(): List<InetAddress> {
        val result = ArrayList<InetAddress>()
        // 全局广播
        try {
            result.add(InetAddress.getByName("255.255.255.255"))
        } catch (e: Exception) { }
        // 每个网卡的定向广播地址
        try {
            NetworkInterface.getNetworkInterfaces()?.toList()?.forEach { nic ->
                if (nic.isLoopback || !nic.isUp) return@forEach
                nic.interfaceAddresses.toList().forEach { ia ->
                    val broadcast = ia.broadcast ?: return@forEach
                    if (broadcast != null) result.add(broadcast)
                }
            }
        } catch (e: Exception) { }
        return result
    }

    /**
     * 握手：确认「这台手机 ↔ 这台服务端」通路可用。
     *
     * 握手成功即把服务端地址写进本地（下次启动直接用，不必重新广播），
     * 同时拿回服务端版本给首页显示。
     */
    suspend fun handshake(context: Context, endpoint: Endpoint): Result<ServerInfo> =
        withContext(Dispatchers.IO) {
            try {
                val url = "http://${endpoint.host}:${endpoint.port}/handshake"
                val body = json.encodeToString(
                    HandshakeRequest.serializer(),
                    HandshakeRequest(
                        deviceId = deviceId(context),
                        appVersion = VersionSpec.VERSION_NAME
                    )
                )
                val text = httpPost(url, body, authToken = AuthManager.account.token)
                val info = json.decodeFromString(ServerInfo.serializer(), text)
                if (info.ok) rememberEndpoint(context, endpoint)
                Result.success(info)
            } catch (e: Exception) {
                Log.w(TAG, "握手失败", e)
                Result.failure(e)
            }
        }

    /**
     * 从服务端拉取配置。
     */
    suspend fun fetchConfig(endpoint: Endpoint): Result<RemoteConfig> = withContext(Dispatchers.IO) {
        try {
            val url = "http://${endpoint.host}:${endpoint.port}/config"
            val text = httpGet(url, authToken = AuthManager.account.token)
            Result.success(json.decodeFromString(RemoteConfig.serializer(), text))
        } catch (e: Exception) {
            Log.w(TAG, "拉取配置失败", e)
            Result.failure(e)
        }
    }

    /**
     * 长轮询：等服务端配置变化或点名推送。
     *
     * 服务端 `/wait` 会把请求挂住，直到有人改了配置（或点名推给本人），
     * 或者超时。这样「一键下发」不用等下一次轮询，几秒内就到手机。
     *
     * @return 有变化返回最新配置；超时无变化返回 null
     */
    suspend fun waitChange(
        endpoint: Endpoint,
        sinceVersion: Long,
        sincePush: Long,
        timeoutSeconds: Int = 25
    ): Result<RemoteConfig?> = withContext(Dispatchers.IO) {
        try {
            val url = "http://${endpoint.host}:${endpoint.port}/wait" +
                "?since=$sinceVersion&push=$sincePush&timeout=$timeoutSeconds"
            // 读超时要比服务端的挂起时间长，否则自己先断
            val text = httpGet(
                url,
                authToken = AuthManager.account.token,
                readTimeoutMs = (timeoutSeconds + 15) * 1000
            )
            val cfg = json.decodeFromString(RemoteConfig.serializer(), text)
            val changed = cfg.version > sinceVersion || cfg.pushId > sincePush
            Result.success(if (changed) cfg else null)
        } catch (e: Exception) {
            Log.w(TAG, "长轮询失败", e)
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------- 地址缓存
    // UDP 广播在部分 WiFi（AP 隔离）、后台限制下会被丢包，
    // 记住上次成功的地址后就不再依赖广播；地址失效时清掉重发现。

    private fun syncPrefs(context: Context) =
        context.getSharedPreferences("sk_sync", Context.MODE_PRIVATE)

    fun rememberEndpoint(context: Context, endpoint: Endpoint) {
        try {
            syncPrefs(context).edit()
                .putString("last_endpoint", "${endpoint.host}:${endpoint.port}")
                .apply()
        } catch (e: Exception) {
        }
    }

    fun cachedEndpoint(context: Context): Endpoint? = try {
        val raw = syncPrefs(context).getString("last_endpoint", null)
        val parts = raw?.split(":") ?: emptyList()
        if (parts.isEmpty() || parts[0].isBlank()) null
        else Endpoint(parts[0], parts.getOrNull(1)?.toIntOrNull() ?: DEFAULT_HTTP_PORT)
    } catch (e: Exception) {
        null
    }

    fun forgetEndpoint(context: Context) {
        try {
            syncPrefs(context).edit().remove("last_endpoint").apply()
        } catch (e: Exception) {
        }
    }

    /**
     * 解析服务端地址：手动地址 → 上次成功的缓存 → UDP 广播发现。
     *
     * 纯广播的方式在部分网络下不可靠，所以缓存优先；
     * 缓存地址失效时由调用方 [forgetEndpoint] 后重试发现。
     */
    suspend fun resolveEndpoint(context: Context, preferCache: Boolean = true): Endpoint? {
        if (knownServer.isNotBlank()) {
            val parts = knownServer.split(":")
            if (parts[0].isNotBlank()) {
                return Endpoint(parts[0], parts.getOrNull(1)?.toIntOrNull() ?: DEFAULT_HTTP_PORT)
            }
        }
        if (preferCache) {
            cachedEndpoint(context)?.let {
                Log.i(TAG, "复用上次的服务端地址 $it")
                return it
            }
        }
        return discover()?.also { rememberEndpoint(context, it) }
    }

    /**
     * 向服务端上报用户信息。
     */
    suspend fun report(endpoint: Endpoint, report: ClientReport): Result<ClientReportResponse> =
        withContext(Dispatchers.IO) {
            try {
                val url = "http://${endpoint.host}:${endpoint.port}/report"
                val body = json.encodeToString(ClientReport.serializer(), report)
                val text = httpPost(url, body, authToken = AuthManager.account.token)
                Result.success(json.decodeFromString(ClientReportResponse.serializer(), text))
            } catch (e: Exception) {
                Log.w(TAG, "上报失败", e)
                Result.failure(e)
            }
        }

    private fun httpGet(
        url: String,
        authToken: String? = null,
        readTimeoutMs: Int = 10000
    ): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            if (!authToken.isNullOrBlank()) {
                setRequestProperty("X-Auth-Token", authToken)
            }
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

    private fun httpPost(url: String, body: String, authToken: String? = null): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            if (!authToken.isNullOrBlank()) {
                setRequestProperty("X-Auth-Token", authToken)
            }
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code: ${text.take(200)}")
            return text
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 注册或登录。
     *
     * @param path 接口路径，如 "/auth/register" 或 "/auth/login"
     */
    suspend fun auth(
        endpoint: Endpoint,
        request: AuthRequest,
        path: String
    ): Result<AuthResponse> = withContext(Dispatchers.IO) {
        try {
            val url = "http://${endpoint.host}:${endpoint.port}$path"
            val body = json.encodeToString(AuthRequest.serializer(), request)
            val text = httpPost(url, body, authToken = null)
            Result.success(json.decodeFromString(AuthResponse.serializer(), text))
        } catch (e: Exception) {
            Log.w(TAG, "认证请求失败", e)
            Result.failure(e)
        }
    }

    /**
     * 修改密码。
     */
    suspend fun changePassword(
        endpoint: Endpoint,
        request: PasswordChangeRequest
    ): Result<AuthResponse> = withContext(Dispatchers.IO) {
        try {
            val url = "http://${endpoint.host}:${endpoint.port}/auth/password"
            val body = json.encodeToString(PasswordChangeRequest.serializer(), request)
            val text = httpPost(url, body, authToken = AuthManager.account.token)
            Result.success(json.decodeFromString(AuthResponse.serializer(), text))
        } catch (e: Exception) {
            Log.w(TAG, "改密请求失败", e)
            Result.failure(e)
        }
    }

    /**
     * 把服务端下发的排班配置转成本地配置。
     */
    fun applyRemoteConfig(remote: RemoteConfig, current: AppConfig): AppConfig {
        // 服务端接管的设置：只覆盖它明确下发的字段，没下发的保持本地值
        val s = remote.settings
        val withSettings = if (s == null) current else current.copy(
            alarm = current.alarm.copy(
                enabled = s.alarmEnabled ?: current.alarm.enabled,
                leadMinutes = s.leadMinutes ?: current.alarm.leadMinutes,
                onlyWorkShifts = s.onlyWorkShifts ?: current.alarm.onlyWorkShifts,
                vibrate = s.vibrate ?: current.alarm.vibrate
            ),
            showForegroundNotification = s.showForegroundNotification
                ?: current.showForegroundNotification
        )

        val schedule = remote.schedule ?: return withSettings.copy(
            positions = remote.positions,
            remoteVersion = remote.version,
            remotePushId = remote.pushId,
            serverVersion = remote.serverVersion.ifBlank { withSettings.serverVersion }
        )

        // 班次类型
        val shiftTypes = schedule.shifts.map { s ->
            ShiftType(
                id = s.id,
                name = s.name,
                kind = runCatching { ShiftKind.valueOf(s.kind) }.getOrDefault(ShiftKind.DAY),
                startMinute = s.startMinute,
                endMinute = s.endMinute,
                colorIndex = s.colorIndex
            )
        }

        // 周期
        val cycle = Cycle(
            id = schedule.cycleId,
            name = schedule.cycleName,
            pattern = schedule.pattern,
            anchorDate = schedule.anchorDate,
            cycleLength = schedule.cycleLength
        )

        // 保留原有的班次类型定义（服务端没给全时兜底）
        val mergedShifts = if (shiftTypes.isEmpty()) current.shiftTypes else shiftTypes

        // 已注册但不在排班表里：清空周期 → 首页/日历/提醒按「未排班」显示，
        // 不能沿用本地旧周期或服务端默认周期（否则会误显示成夜班等）
        if (schedule.unassigned) {
            return withSettings.copy(
                shiftTypes = mergedShifts,
                cycles = emptyList(),
                cycleId = "",
                positions = remote.positions,
                remoteVersion = remote.version,
                remotePushId = remote.pushId,
                scheduleFrom = "",
                scheduleTo = "",
                serverVersion = remote.serverVersion.ifBlank { withSettings.serverVersion }
            )
        }

        return withSettings.copy(
            shiftTypes = mergedShifts,
            cycles = listOf(cycle),
            cycleId = cycle.id,
            positions = remote.positions,
            remoteVersion = remote.version,
            remotePushId = remote.pushId,
            scheduleFrom = schedule.dateFrom,
            scheduleTo = schedule.dateTo,
            serverVersion = remote.serverVersion.ifBlank { withSettings.serverVersion }
        )
    }
}
