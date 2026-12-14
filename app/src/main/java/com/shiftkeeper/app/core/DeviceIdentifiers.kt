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
 *
 * 这里把能读到的全部读出来，写进**本地日志**，由用户自己查看与使用，
 * 不上传任何服务器。
 */
object DeviceIdentifiers {

    private const val TAG = "DeviceId"

    /**
     * 读取全部标识并返回可读文本。
     */
    fun readAll(context: Context): String {
        val app = context.applicationContext
        val sb = StringBuilder()

        val androidId = runCatching {
            Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()

        val imei = readImei(app)
        val oaid = readOaid(app)
        val aaid = readAaid(app)
        val friendId = readUmengUuid(app)

        sb.appendLine("—— 设备标识（填友盟后台测试设备用）——")
        sb.appendLine("机型：${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE}")
        sb.appendLine("ANDROID_ID：${androidId ?: "无"}")
        sb.appendLine("IMEI：${imei ?: "无（系统限制或无 telephony）"}")
        sb.appendLine("OAID：${oaid ?: "无（设备未集成 OAID SDK 或被关闭）"}")
        sb.appendLine("AAID：${aaid ?: "无（无 Play Services 或未登录 Google 账号）"}")
        sb.appendLine("友盟设备标识(uuid)：${friendId ?: "无"}")
        sb.append("——")

        return sb.toString()
    }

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
     * 各厂商通过不同的 ContentProvider 暴露，实现方式不统一，
     * 这里把常见的几家都试一遍。
     */
    private fun readOaid(context: Context): String? {
        // 小米 / Redmi
        readOaidFromProvider(context, "content://com.miui.deviceidadvertisingid")?.let { return it }
        // 华为 / 荣耀
        readOaidFromProvider(context, "content://com.huawei.hwid.pps.apiprovider")?.let { return it }
        // OPPO / 一加 / realme
        readOaidFromProvider(context, "content://com.heytap.openid")?.let { return it }
        // vivo
        readOaidFromProvider(context, "content://com.vivo.advertising.openid")?.let { return it }
        // 三星
        readOaidFromProvider(context, "content://com.samsung.android.deviceidservice")?.let { return it }
        return null
    }

    /** 从厂商的 ContentProvider 里取 OAID */
    private fun readOaidFromProvider(context: Context, uri: String): String? = runCatching {
        context.contentResolver.query(
            Uri.parse(uri),
            null, null, null, null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val index = cursor.getColumnIndex("OAID")
            if (index < 0) return@use null
            cursor.getString(index)
        }
    }.getOrNull()?.takeIf { !it.isNullOrBlank() }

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

    /** 读取友盟自己生成的设备标识 uuid */
    private fun readUmengUuid(context: Context): String? = runCatching {
        context.getSharedPreferences("umzid_general_config", Context.MODE_PRIVATE)
            .getString("uuid", null)
    }.getOrNull()
}
