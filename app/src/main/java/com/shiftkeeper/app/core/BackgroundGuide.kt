package com.shiftkeeper.app.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 各品牌手机的后台运行（自启动）设置指引。
 *
 * 国内厂商的 ROM 都会在后台清理应用进程，导致排班提醒延迟甚至不响。
 * 本类提供两件事：
 * 1. **当前设备该去哪里设置** —— 识别品牌，给出对应的设置路径说明与官方支持链接
 * 2. **一键跳转** —— 尽量直接跳到那个设置页；跳不过就退回应用详情页
 *
 * 说明文字里的路径来自各厂商官方支持文档（见 docs/ 里的链接）。
 */
object BackgroundGuide {

    /**
     * 一个品牌的指引信息。
     *
     * @param brand 品牌名（显示用）
     * @param paths 该品牌下的设置路径
     * @param helpUrl 官方支持页链接
     * @param components 可直接跳转的设置页组件
     */
    data class Guide(
        val brand: String,
        val paths: List<String>,
        val helpUrl: String,
        val components: List<ComponentName>
    )

    /** 小米 / Redmi / POCO */
    private val xiaomi = Guide(
        brand = "小米 / Redmi",
        paths = listOf(
            "设置 → 应用设置 → 应用管理 → 找到「倒班助手」→ 权限管理 → 自启动 → 允许",
            "设置 → 应用设置 → 应用管理 → 找到「倒班助手」→ 省电策略 → 无限制",
            "设置 → 电池 → 电池优化 → 找到「倒班助手」→ 选择「无限制」"
        ),
        helpUrl = "https://www.mi.com/service/",
        components = listOf(
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            ),
            ComponentName(
                "com.miui.powerkeeper",
                "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"
            )
        )
    )

    /** 华为 EMUI / HarmonyOS */
    private val huawei = Guide(
        brand = "华为 / 荣耀",
        paths = listOf(
            "手机管家 → 应用启动管理 → 找到「倒班助手」→ 关掉「自动管理」→ 勾选允许自启动、关联启动、后台活动",
            "设置 → 电池 → 电池优化 → 选「所有应用」→ 找到「倒班助手」→ 设为「不允许」",
            "多任务界面下拉「倒班助手」卡片加锁，防止被一键清理"
        ),
        helpUrl = "https://consumer.huawei.com/cn/support/content/zh-cn00428704/",
        components = listOf(
            ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            ),
            ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.optimize.process.ProtectActivity"
            )
        )
    )

    /** 荣耀 MagicOS */
    private val honor = Guide(
        brand = "荣耀",
        paths = listOf(
            "设置 → 应用和服务 → 应用启动管理 → 找到「倒班助手」→ 关掉「自动管理」→ 允许自启动与后台活动",
            "设置 → 电池 → 电池优化 → 设为「不允许」"
        ),
        helpUrl = "https://www.honor.com/cn/support/",
        components = listOf(
            ComponentName(
                "com.hihonor.systemmanager",
                "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            )
        )
    )

    /** OPPO / 一加 / realme */
    private val oppo = Guide(
        brand = "OPPO / 一加 / realme",
        paths = listOf(
            "手机管家 → 权限隐私 → 自启动管理 → 找到「倒班助手」→ 打开开关",
            "设置 → 电池 → 省电设置 → 应用耗电管理 → 找到「倒班助手」→ 允许后台运行",
            "设置 → 电池 → 后台运行管理 → 选「允许」"
        ),
        helpUrl = "https://www.oppo.com/cn/support/",
        components = listOf(
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity"
            ),
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.startupapp.StartupAppListActivity"
            ),
            ComponentName(
                "com.oplus.safecenter",
                "com.oplus.safecenter.permission.startup.StartupAppListActivity"
            )
        )
    )

    /** vivo / iQOO */
    private val vivo = Guide(
        brand = "vivo / iQOO",
        paths = listOf(
            "设置 → 应用与权限 → 权限管理 → 自启动 → 找到「倒班助手」→ 打开",
            "设置 → 电池 → 后台耗电管理 → 找到「倒班助手」→ 选「允许后台高耗电」",
            "设置 → 电池 → 关闭「后台限制」与省电模式"
        ),
        helpUrl = "https://www.vivo.com.cn/support/",
        components = listOf(
            ComponentName(
                "com.vivo.permissionmanager",
                "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
            ),
            ComponentName(
                "com.vivo.permissionmanager",
                "com.vivo.permissionmanager.activity.SoftPermissionDetailActivity"
            )
        )
    )

    /** 三星 One UI */
    private val samsung = Guide(
        brand = "三星",
        paths = listOf(
            "设置 → 应用程序 → 特殊应用权限 → 不受限制的后台活动 → 找到「倒班助手」→ 允许",
            "设置 → 电池 → 后台使用限制 → 找到「倒班助手」→ 设为「不受限制」",
            "设置 → 电池 → 删除应用未使用的后台数据 → 关闭"
        ),
        helpUrl = "https://www.samsung.com.cn/support/",
        components = listOf(
            ComponentName(
                "com.android.settings",
                "com.android.settings.SpecialAppPowerWhitelistActivity"
            ),
            ComponentName(
                "com.samsung.android.lool",
                "com.samsung.android.sm.battery.ui.BatteryActivity"
            )
        )
    )

    /** 魅族 */
    private val meizu = Guide(
        brand = "魅族",
        paths = listOf(
            "设置 → 应用管理 → 找到「倒班助手」→ 权限管理 → 后台管理 → 允许",
            "设置 → 电池 → 后台耗电管理 → 允许"
        ),
        helpUrl = "https://www.meizu.com/support/",
        components = listOf()
    )

    /** 其他厂商的通用建议 */
    private val generic = Guide(
        brand = "其他品牌",
        paths = listOf(
            "在系统设置里搜索「自启动」「后台运行」「电池优化」，把本应用设为允许",
            "在应用管理里解除本应用的省电限制",
            "在多任务界面给本应用卡片加锁"
        ),
        helpUrl = "https://developer.android.com/topic/performance/background-optimization",
        components = listOf()
    )

    /** 全部品牌（用于展示列表） */
    val ALL: List<Guide> = listOf(
        xiaomi, huawei, honor, oppo, vivo, samsung, meizu, generic
    )

    /**
     * 根据当前设备判断应该用哪份指引。
     */
    fun currentGuide(): Guide {
        val maker = (Build.MANUFACTURER ?: "").lowercase()
        val brand = (Build.BRAND ?: "").lowercase()
        return when {
            maker.contains("xiaomi") || brand.contains("redmi") ||
                brand.contains("poco") -> xiaomi

            maker.contains("huawei") -> huawei
            maker.contains("honor") -> honor
            maker.contains("oppo") || maker.contains("realme") ||
                maker.contains("oneplus") -> oppo

            maker.contains("vivo") || maker.contains("iqoo") -> vivo
            maker.contains("samsung") -> samsung
            maker.contains("meizu") -> meizu
            else -> generic
        }
    }

    /**
     * 尝试跳转到该品牌的自启动/后台管理设置页。
     *
     * 顺序：品牌专属组件 → 系统通用 Intent → 应用详情页。
     *
     * @return 是否成功跳转
     */
    fun jumpToBackgroundSettings(context: Context, guide: Guide = currentGuide()): Boolean {
        // 1. 品牌专属设置页
        for (component in guide.components) {
            val intent = Intent().apply {
                setComponent(component)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(intent) }.isSuccess) return true
        }

        // 2. 系统通用：忽略电池优化
        runCatching {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onSuccess { return true }

        // 3. 兜底：应用详情页
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onSuccess { return true }

        return false
    }

    /**
     * 跳转到应用详情页（用户可在此查看权限）。
     */
    fun jumpToAppDetails(context: Context): Boolean = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        true
    }.getOrDefault(false)
}
