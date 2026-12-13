package com.shiftkeeper.app.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log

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
        val components: List<ComponentName>,
        /** 详细步骤说明（四级页用），逐条列出 */
        val details: List<String> = emptyList(),
        /** 补充说明 */
        val notes: List<String> = emptyList()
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
        ),
        details = listOf(
            "第 1 步：打开「设置」→「应用设置」→「应用管理」，找到「倒班助手」",
            "第 2 步：点进「权限管理」→「自启动」，把开关打开",
            "第 3 步：回到应用信息页，点「省电策略」，选择「无限制」",
            "第 4 步：设置 → 电池 → 电池优化 → 下拉选择「所有应用」，" +
                    "找到「倒班助手」，设为「无限制」",
            "第 5 步：设置 → 通知与控制中心 → 通知 → 找到「倒班助手」，" +
                    "允许通知、允许声音、允许浮窗"
        ),
        notes = listOf(
            "MIUI / HyperOS 的「省电策略」不设为无限制，息屏后应用会被冻结",
            "如果找不到「自启动」，在应用管理页右上角搜索框搜「自启动」"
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
        ),
        details = listOf(
            "第 1 步：打开「手机管家」，或在设置里搜索「应用启动管理」",
            "第 2 步：在「应用启动管理」里找到「倒班助手」",
            "第 3 步：关掉右侧的「自动管理」开关（关键）",
            "第 4 步：在弹出的选项里勾选「允许自启动」、「允许关联启动」、" +
                    "「允许后台活动」三个开关",
            "第 5 步：设置 → 电池 → 电池优化 → 左上角「▼」选「所有应用」→ " +
                    "找到「倒班助手」→ 设为「不允许」",
            "第 6 步：多任务界面下拉「倒班助手」卡片加锁，防止被一键清理"
        ),
        notes = listOf(
            "「自动管理」是总开关，不关掉的话下面的三个开关设了也不生效",
            "HarmonyOS 5 及以上版本的路径略有不同，搜索「应用启动管理」最稳妥"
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
        ),
        details = listOf(
            "第 1 步：设置 → 应用和服务 → 应用启动管理",
            "第 2 步：找到「倒班助手」，关掉「自动管理」",
            "第 3 步：勾选「允许自启动」、「允许关联启动」、「允许后台活动」",
            "第 4 步：设置 → 电池 → 电池优化 → 设为「不允许」",
            "第 5 步：多任务界面给「倒班助手」卡片加锁"
        ),
        notes = listOf(
            "MagicOS 与华为 EMUI 设置逻辑一致，只是入口名称不同"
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
        ),
        details = listOf(
            "第 1 步：打开「手机管家」→ 权限隐私 → 自启动管理",
            "第 2 步：找到「倒班助手」，把开关打开",
            "第 3 步：设置 → 电池 → 省电设置 → 应用耗电管理",
            "第 4 步：找到「倒班助手」，允许后台运行、允许自启动、允许关联启动",
            "第 5 步：设置 → 电池 → 后台运行管理 → 选「允许」",
            "第 6 步：设置 → 通知与通知中心 → 找到「倒班助手」→ 允许通知与声音"
        ),
        notes = listOf(
            "ColorOS 有三个地方要设，漏一个都可能被限制",
            "如果找不到「自启动管理」，在手机管家首页搜索框搜「自启动」"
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
        ),
        details = listOf(
            "第 1 步：设置 → 应用与权限 → 权限管理 → 自启动",
            "第 2 步：找到「倒班助手」，打开开关",
            "第 3 步：设置 → 电池 → 后台耗电管理",
            "第 4 步：找到「倒班助手」，选择「允许后台高耗电」",
            "第 5 步：设置 → 电池 → 关闭「后台限制」与省电模式",
            "第 6 步：设置 → 通知与通知中心 → 找到「倒班助手」→ 允许通知与声音"
        ),
        notes = listOf(
            "「允许后台高耗电」是 vivo 最关键的一项，不开会限制后台",
            "OriginOS / FuntOS 的路径基本一致"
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
        ),
        details = listOf(
            "第 1 步：设置 → 应用程序 → 特殊应用权限 → 不受限制的后台活动",
            "第 2 步：找到「倒班助手」，选「允许」",
            "第 3 步：设置 → 电池 → 后台使用限制",
            "第 4 步：找到「倒班助手」，设为「不受限制」",
            "第 5 步：设置 → 电池 → 删除应用未使用的后台数据 → 关闭",
            "第 6 步：设置 → 通知 → 找到「倒班助手」→ 允许通知与声音"
        ),
        notes = listOf(
            "One UI 的「不受限制的后台活动」是关键，缺这项会被 Doze 挂起",
            "三星的「删除应用未使用的后台数据」默认开启，会杀掉后台应用"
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
        components = listOf(),
        details = listOf(
            "第 1 步：设置 → 应用管理 → 找到「倒班助手」→ 权限管理 → 后台管理",
            "第 2 步：选择「允许后台运行」",
            "第 3 步：设置 → 电池 → 后台耗电管理 → 找到「倒班助手」→ 允许",
            "第 4 步：设置 → 通知 → 允许通知与声音"
        ),
        notes = listOf(
            "魅族系统版本差异较大，搜「后台管理」最快"
        )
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
        components = listOf(),
        details = listOf(
            "第 1 步：在系统设置里搜索「自启动」或「后台运行」",
            "第 2 步：找到「倒班助手」，允许自启动与后台活动",
            "第 3 步：在系统设置里搜索「电池优化」或「省电」，把本应用设为「无限制」",
            "第 4 步：在应用管理里解除本应用的省电限制",
            "第 5 步：在多任务界面给「倒班助手」卡片加锁",
            "第 6 步：在通知设置里允许通知与声音"
        ),
        notes = listOf(
            "不同品牌的叫法不一样，但都是这三件事：允许自启动、解除省电限制、允许通知声音"
        )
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

    /** 上次跳转的时间戳，用于防抖 */
    private var lastJumpAt = 0L

    /**
     * 尝试跳转到该品牌的自启动/后台管理设置页。
     *
     * 顺序：品牌专属组件 → 系统通用 Intent → 应用详情页。
     *
     * **防抖**：3 秒内的重复点击直接忽略。
     * 用户的实际反馈是"点一次跳好几次"——设置页在跳转过程中会重新
     * 组合（recompose），点击回调可能被再次触发。这里用时间戳挡住。
     *
     * @return 是否成功跳转
     */
    fun jumpToBackgroundSettings(context: Context, guide: Guide = currentGuide()): Boolean {
        // 防抖：3 秒内不重复跳转
        val now = System.currentTimeMillis()
        if (now - lastJumpAt < 3000) {
            Log.d("BackgroundGuide", "忽略重复跳转")
            return true
        }
        lastJumpAt = now

        // 1. 品牌专属设置页
        //
        // 注意：不能只看 startActivity 是否抛异常。有些机型上目标 Activity
        // 存在但会立刻 onActivityNotFound 式返回，导致用户看到"跳了但没反应"。
        // 因此这里用 resolveActivity 预先确认，再依次尝试。
        for (component in guide.components) {
            val intent = Intent().apply {
                setComponent(component)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                val ok = runCatching { context.startActivity(intent) }.isSuccess
                if (ok) return true
            }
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
