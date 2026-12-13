package com.shiftkeeper.app.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * 本地配置存储。
 *
 * 设计要点：
 * - 不需要登录，数据全部存在应用私有目录 (filesDir) 下；
 * - 卸载 App 时系统自动清理该目录，满足「卸载后清除相关数据」；
 * - 提供显式的 clearAll() 供用户在设置里手动清除。
 */
class ConfigStore(private val context: Context) {

    private val file get() = java.io.File(context.filesDir, FILE_NAME)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val _config = MutableStateFlow(AppConfig())
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    init {
        _config.value = migrate(load())
    }

    private fun load(): AppConfig = try {
        if (file.exists()) {
            json.decodeFromString(AppConfig.serializer(), file.readText())
        } else {
            AppConfig()
        }
    } catch (e: Exception) {
        // 配置损坏时回退到默认，不让 App 起不来
        AppConfig()
    }

    /**
     * 版本迁移：清理旧版本遗留的数据。
     *
     * 0.0.1.5 起不再内置周期模板，删除历史内置模板（id 以 c_shang 开头），
     * 只保留用户自己创建并命名的周期。
     * 同时把个性化推荐切到默认开启。
     */
    private fun migrate(config: AppConfig): AppConfig {
        val cleanedCycles = config.cycles.filterNot { it.id.startsWith("c_shang") }
        val cleanedId = if (config.cycleId.startsWith("c_shang")) {
            cleanedCycles.firstOrNull()?.id ?: ""
        } else {
            config.cycleId
        }

        // 补齐六个标准班次：老配置只有 白班/夜班/休息/检修，
        // 缺「中班」和「后夜」，按默认定义补上。
        // 时间保留用户改过的值，但名字统一成新的六班次命名。
        val existing = config.shiftTypes.associateBy { it.id }
        val mergedShifts = DEFAULT_SHIFT_TYPES.map { def ->
            val old = existing[def.id]
            when {
                old == null -> def
                // 「夜班」改名为「前夜」，其余保持原时间
                old.name == "夜班" && def.id == "night" -> old.copy(name = def.name)
                else -> old
            }
        }

        val result = config.copy(
            cycles = cleanedCycles,
            cycleId = cleanedId,
            shiftTypes = mergedShifts,
            personalizedAds = true
        )
        // 有实际变更就落盘，避免每次启动都重复处理
        if (result != config) {
            save(result)
        }
        return result
    }

    /** 保存到磁盘（原子写，避免写入中掉电损坏） */
    fun save(config: AppConfig) {
        _config.value = config
        try {
            val tmp = java.io.File(context.filesDir, "$FILE_NAME.tmp")
            tmp.writeText(json.encodeToString(AppConfig.serializer(), config))
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        } catch (e: Exception) {
            // 存储失败不影响使用
        }
    }

    fun update(block: (AppConfig) -> AppConfig) {
        save(block(_config.value))
    }

    /** 清除所有本地数据（含日志、配置），用于「卸载前手动清空」 */
    fun clearAll() {
        _config.value = AppConfig()
        try {
            file.delete()
            java.io.File(context.filesDir, "logs").deleteRecursively()
            java.io.File(context.filesDir, "feedback").deleteRecursively()
        } catch (e: Exception) {
        }
    }

    /**
     * 一键重置为默认状态。
     *
     * 与 [clearAll] 的区别：
     * - 保留 Gitee 令牌、广告位配置（属于用户凭据，Gitee 仓库地址已写死）
     * - 重置排班模板、各模板的周期第一天、提醒设置、当前选中的模板
     * - 隐私同意状态保留（涉及合规，不能随意清除）
     *
     * @param keepCredentials 是否保留 Gitee 令牌等凭据
     */
    fun resetToDefaults(keepCredentials: Boolean = true) {
        val old = _config.value
        val fresh = AppConfig()
        val merged = if (keepCredentials) {
            fresh.copy(
                giteeToken = old.giteeToken,
                privacyAccepted = old.privacyAccepted
            )
        } else {
            fresh
        }
        save(merged)
    }

    companion object {
        private const val FILE_NAME = "shiftkeeper_config.json"
    }
}
