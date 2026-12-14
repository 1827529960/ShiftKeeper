package com.shiftkeeper.app.core

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import android.util.Log

/**
 * 设备标识读取。
 *
 * 用途：在友盟后台「添加测试设备」时需要填 aaid / imei / oaid。
 * 这些标识在不同设备上的可得性差别很大：
 * - IMEI：Android 15 起系统限制，第三方应用通常读不到
 * - OAID：需要设备厂商集成 OAID SDK，且用户未在系统里关闭「广告标识」
 * - AAID：需要 Google Play Services 且设备登录了 Google 账号
 * - ANDROID_ID：系统关闭广告标识追踪时会返回全零
 *
 * 这里把能读到的全部读出来，写进**本地日志**，由用户自己查看与使用，
 * 不上传任何服务器。
 */
object DeviceIdentifiers {

    private const val TAG = "DeviceId"

    /**
     * 读取全部标识并返回可读文本。
     *
     * 字段与友盟广告 SDK 请求时携带的标识一一对应：
     * android_id / imei / oaid / idfa / umid / zid
     */
    fun readAll(context: Context): String {
        val app = context.applicationContext
        val sb = StringBuilder()

        val androidId = readAndroidId(app)
        val imei = readImei(app)
        val oaid = readOaid(app)
        val aaid = readAaid(app)
        val umid = readUmengPref(app, "umeng_common_config", "UMID")
        val zid = readUmengPref(app, "umzid_general_config", "uuid")

        sb.appendLine("—— 设备标识（填友盟后台测试设备用）——")
        sb.appendLine("机型：${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE}")
        sb.appendLine("android_id：${androidId ?: "无"}")
        sb.appendLine("imei：${imei ?: "无（Android 15+ 系统限制）"}")
        sb.appendLine("oaid：${oaid ?: "无（设备未集成 OAID SDK，或系统关闭了广告标识）"}")
        sb.appendLine("idfa / aaid：${aaid ?: "无（无 Play Services 或未登录 Google 账号）"}")
        sb.appendLine("umid：${umid ?: "无"}")
        sb.appendLine("zid：${zid ?: "无"}")

        // ANDROID_ID 全零是「系统关闭了广告标识追踪」的典型表现
        if (androidId != null && androidId.all { it == '0' }) {
            sb.appendLine()
            sb.appendLine("! android_id 全零，说明系统已关闭广告标识追踪。")
            sb.appendLine("  小米：设置 -> 隐私与安全 -> 广告服务 -> 广告标识管理，" +
                    "把「倒班助手」打开。")
            sb.appendLine("  打开后重启应用，这里就能读到真实的 android_id 与 oaid。")
        }
        sb.append("——")

        return sb.toString()
    }

    /** 读取 ANDROID_ID */
    private fun readAndroidId(context: Context): String? = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
    }.getOrNull()

    /**
     * 读取 IMEI。
     *
     * Android 15 起需要系统权限，普通调用会抛 SecurityException。
     */
    @SuppressLint("HardwareIds")
    private fun readImei(context: Context): String? = runCatching {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val method = TelephonyManager::class.java.getMethod("getImei", Int::class.javaPrimitiveType)
        (method.invoke(tm, 0) as? String)?.takeIf { it.isNotBlank() && !it.startsWith("0") }
    }.getOrNull()

    /**
     * 读取 OAID。
     *
     * 各厂商通过不同的 ContentProvider 暴露，实现方式不统一：
     * 有的必须显式指定列名，有的还要带包名作为查询条件，
     * 所以这里每家都试两种查法。
     */
    private fun readOaid(context: Context): String? {
        // 小米 / Redmi
        readOaidFromProvider(context, "content://com.miui.deviceidadvertisingid")?.let { return it }
        // 华为 / 荣耀
        readOaidFromProvider(context, "content://com.huawei.hwid.pps.apiprovider")?.let { return it }
        // OPPO / 一加 / realme
        readOaidFromProvider(context, "content://com.heytap.openid")?.let { return it }
        // vivo / iQOO
        readOaidFromProvider(context, "content://com.vivo.advertising.openid")?.let { return it }
        // 三星
        readOaidFromProvider(context, "content://com.samsung.android.deviceidservice")?.let { return it }
        return null
    }

    /**
     * 从厂商的 ContentProvider 里取 OAID。
     *
     * 先按「显式列名 + 不带条件」查（多数厂商支持），
     * 再按「显式列名 + 带包名条件」查（部分厂商要求）。
     */
    private fun readOaidFromProvider(context: Context, uri: String): String? {
        val columns = arrayOf("OAID", "oaid", "VAID", "AAID", "device_id", "id")
        val packageName = context.packageName

        // 查法一：不带条件
        runCatching {
            context.contentResolver.query(Uri.parse(uri), columns, null, null, null)?.use { c ->
                extractOaid(c, packageName)
            }
        }.getOrNull()?.let { if (!it.isNullOrBlank()) return it }

        // 查法二：带包名条件
        return runCatching {
            context.contentResolver.query(
                Uri.parse(uri), columns,
                "package_name=?", arrayOf(packageName), null
            )?.use { c ->
                extractOaid(c, packageName)
            }
        }.getOrNull()
    }

    /** 从游标里挑出 OAID 值 */
    private fun extractOaid(cursor: android.database.Cursor, packageName: String): String? {
        if (!cursor.moveToFirst()) return null
        // 如果有多行（按包名过滤），找与本应用匹配的那行
        do {
            val nameIndex = cursor.getColumnIndex("package_name")
            val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
            if (name == null || name == packageName) {
                for (col in arrayOf("OAID", "oaid", "VAID", "AAID", "device_id", "id")) {
                    val idx = cursor.getColumnIndex(col)
                    if (idx >= 0) {
                        val v = cursor.getString(idx)
                        if (!v.isNullOrBlank()) return v
                    }
                }
            }
        } while (cursor.moveToNext())
        return null
    }

    /**
     * 读取 AAID（Google 广告 ID）。
     *
     * 通过反射调用 Play Services 的 AdvertisingIdClient，
     * 避免为此引入 GMS 依赖。
     */
    private fun readAaid(context: Context): String? = runCatching {
        val clazz = Class.forName("com.google.android.gms.ads.identifier.AdvertisingIdClient")
        val info = clazz.getMethod("getAdvertisingIdInfo", Context::class.java)
            .invoke(null, context) as android.os.Parcelable
        val getId = info.javaClass.getMethod("getId")
        val isLimit = info.javaClass.getMethod("isLimitAdTrackingEnabled").invoke(info) as Boolean
        val id = getId.invoke(info) as? String
        if (isLimit) null else id
    }.getOrNull()

    /** 读取友盟 SDK 自己缓存的标识 */
    private fun readUmengPref(context: Context, prefName: String, key: String): String? = runCatching {
        context.getSharedPreferences(prefName, Context.MODE_PRIVATE).getString(key, null)
    }.getOrNull()

    /**
     * 让友盟 SDK 报告它实际使用的 zid。
     *
     * SDK 读到的设备标识可能比我们直接读到的更多
     *（它内部有更完整的厂商适配与权限处理），
     * 所以这个值最接近广告请求实际携带的。
     */
    fun readUmengZid(context: Context): String? {
        // 优先问 SDK 本身要（它内部读到的可能比我们直接读到的更多）
        val fromSdk = runCatching {
            val clazz = Class.forName("com.umeng.umzid.ZIDManager")
            val instance = clazz.getMethod("getInstance").invoke(null)
            val getZid = clazz.getMethod("getZID", Context::class.java)
            (getZid.invoke(instance, context) as? String)?.takeIf { it.isNotBlank() }
        }.getOrNull()
        if (fromSdk != null) return fromSdk

        // SDK 还没完成初始化时退回读它缓存的 uuid
        return readUmengPref(context, "umzid_general_config", "uuid")
    }
}
