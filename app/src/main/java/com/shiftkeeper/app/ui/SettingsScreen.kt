package com.shiftkeeper.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AdManager
import com.shiftkeeper.app.core.AlarmScheduler
import com.shiftkeeper.app.core.ApkInstaller
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.core.AppLogger
import com.shiftkeeper.app.core.BuiltInConfig
import com.shiftkeeper.app.core.ConfigStore
import com.shiftkeeper.app.core.Cycle
import com.shiftkeeper.app.core.GiteeClient
import com.shiftkeeper.app.core.ScheduleEngine
import com.shiftkeeper.app.core.VersionSpec
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    config: AppConfig,
    store: ConfigStore,
    logger: AppLogger,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showCycleEditor by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showCustomAlarmDialog by remember { mutableStateOf(false) }
    var submittingFeedback by remember { mutableStateOf(false) }
    var pendingRelease by remember { mutableStateOf<GiteeClient.ReleaseInfo?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0) }
    var statusMessage by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }

    // 统一入口：改配置后立即重排闹钟，避免要重启 App 才生效
    fun applyConfig(block: (com.shiftkeeper.app.core.AppConfig) -> com.shiftkeeper.app.core.AppConfig) {
        store.update(block)
        AlarmScheduler.rescheduleAll(context, store.config.value)
    }

    // 使用说明是设置页的子页面：拦截返回键，返回设置页而不是退出 App
    if (showHelp) {
        BackHandler { showHelp = false }
        HelpScreen(onBack = { showHelp = false })
        return
    }

    Scaffold(
        topBar = {
            // 使用说明页有独立标题栏，设置页顶栏只在设置页显示
            if (!showHelp) {
                TopAppBar(
                    title = { Text("设置") },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        titleContentColor = MaterialTheme.colorScheme.onPrimary,
                        navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    }
                )
            }
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

            SectionTitle("排班周期")
            Card {
                Column(Modifier.padding(vertical = 8.dp)) {
                    if (config.cycles.isEmpty()) {
                        Text(
                            "还没有周期。点下方按钮创建自己的排班周期，" +
                                    "设定天数与班次后命名保存即可。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    config.cycles.forEach { cycle ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    applyConfig { it.copy(cycleId = cycle.id) }
                                }
                                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = config.cycleId == cycle.id,
                                onClick = {
                                    applyConfig { it.copy(cycleId = cycle.id) }
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                cycle.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (config.cycleId == cycle.id)
                                    FontWeight.Medium else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                applyConfig { cfg ->
                                    val rest = cfg.cycles.filterNot { it.id == cycle.id }
                                    cfg.copy(
                                        cycles = rest,
                                        cycleId = if (cfg.cycleId == cycle.id)
                                            rest.firstOrNull()?.id ?: "" else cfg.cycleId
                                    )
                                }
                            }) { Text("删除") }
                        }
                    }
                    Divider(Modifier.padding(horizontal = 16.dp))
                    TextButton(
                        onClick = { showCycleEditor = true },
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) { Text("新建周期…") }
                }
            }

            // 周期第一天：只显示当前选中的周期
            config.currentCycle?.let { cycle ->
                SectionTitle("周期第一天")
                Card {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "「${cycle.name}」的第一天对应的日期。" +
                                    "应用据此推算所有班次，请设为实际班表的起始日。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        AnchorRow(
                            cycleId = cycle.id,
                            anchorDate = cycle.anchorDate,
                            onSave = { date ->
                                applyConfig { cfg ->
                                    cfg.copy(
                                        cycles = cfg.cycles.map {
                                            if (it.id == cycle.id) it.copy(anchorDate = date) else it
                                        }
                                    )
                                }
                            }
                        )
                    }
                }
            }

            SectionTitle("班次提醒")
            Card {
                Column(Modifier.padding(16.dp)) {
                    SettingSwitch(
                        title = "启用班次提醒",
                        subtitle = "在班次开始前发送通知",
                        checked = config.alarm.enabled
                    ) { v -> applyConfig { it.copy(alarm = it.alarm.copy(enabled = v)) } }

                    if (config.alarm.enabled) {
                        Spacer(Modifier.height(12.dp))
                        Text("提前提醒", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                        // 可自由指定分钟数，单位保留「分钟」
                        var minutesText by remember(config.alarm.leadMinutes) {
                            mutableStateOf(config.alarm.leadMinutes.toString())
                        }
                        val minutesValue = minutesText.toIntOrNull()
                        val minutesValid = minutesValue != null && minutesValue in 0..1440
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = minutesText,
                                onValueChange = { input ->
                                    val digits = input.filter { it.isDigit() }.take(4)
                                    minutesText = digits
                                    val v = digits.toIntOrNull()
                                    if (v != null && v in 0..1440) {
                                        applyConfig {
                                            it.copy(alarm = it.alarm.copy(leadMinutes = v))
                                        }
                                    }
                                },
                                label = { Text("提前分钟数") },
                                placeholder = { Text("60") },
                                singleLine = true,
                                isError = !minutesValid,
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                                ),
                                modifier = Modifier.width(140.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "分钟",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!minutesValid) {
                            Text(
                                "请输入 0 - 1440 之间的分钟数",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        SettingSwitch(
                            title = "仅工作班次提醒",
                            subtitle = "休息日不打扰",
                            checked = config.alarm.onlyWorkShifts
                        ) { v ->
                            applyConfig { it.copy(alarm = it.alarm.copy(onlyWorkShifts = v)) }
                        }
                    }
                }
            }

            // 自定义闹钟：手动创建，可删除，响过 1 小时自动清除
            SectionTitle("我的闹钟")
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "到点会发送一条通知，响过 1 小时后自动删除。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))

                    val alarms = config.pendingCustomAlarms
                    if (alarms.isEmpty()) {
                        Text(
                            "暂无闹钟",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        alarms.forEach { alarm ->
                            val dt = try {
                                java.time.LocalDateTime.parse(alarm.triggerAt)
                            } catch (e: Exception) {
                                null
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        dt?.let {
                                            String.format(
                                                "%d月%d日 %02d:%02d",
                                                it.monthValue, it.dayOfMonth, it.hour, it.minute
                                            )
                                        } ?: alarm.triggerAt,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (alarm.label.isNotBlank()) {
                                        Text(
                                            alarm.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                TextButton(onClick = {
                                    applyConfig { cfg ->
                                        cfg.copy(
                                            customAlarms = cfg.customAlarms.filterNot { it.id == alarm.id }
                                        )
                                    }
                                }) { Text("删除") }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { showCustomAlarmDialog = true }) { Text("新建闹钟") }
                }
            }

            SectionTitle("更新与反馈")
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "应用会每天静默检查一次新版本，有更新才提示。" +
                                "更新源：Gitee 仓库 ${BuiltInConfig.GITEE_OWNER}/${BuiltInConfig.GITEE_REPO}（已内置，不可修改）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = config.giteeToken,
                        onValueChange = { v -> store.update { it.copy(giteeToken = v.trim()) } },
                        label = { Text("Gitee 私人令牌（选填，仅提交反馈需要）") },
                        supportingText = { Text("Gitee → 设置 → 私人令牌，勾选 projects 权限") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))
                    SettingSwitch(
                        title = "每日自动检查更新",
                        subtitle = "有更新才通知，没更新不打扰",
                        checked = config.autoCheckUpdate
                    ) { v -> store.update { it.copy(autoCheckUpdate = v) } }

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            checking = true
                            statusMessage = "检查中…"
                            scope.launch {
                                val r = GiteeClient.checkUpdate(
                                    BuiltInConfig.GITEE_OWNER, BuiltInConfig.GITEE_REPO,
                                    config.giteeToken,
                                    VersionSpec.VERSION_NAME
                                )
                                checking = false
                                statusMessage = when {
                                    r.error != null -> "检查失败：${r.error}"
                                    r.hasUpdate -> "发现新版本 ${r.latest?.tagName}"
                                    else -> "当前已是最新版本"
                                }
                                logger.log("Update", "手动检查结果：$statusMessage")
                                // 发现更新 → 弹出更新对话框
                                if (r.hasUpdate && r.latest != null) {
                                    pendingRelease = r.latest
                                    showUpdateDialog = true
                                }
                            }
                        },
                        enabled = !checking
                    ) { Text(if (checking) "检查中…" else "立即检查更新") }

                    if (statusMessage.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // 下载进度
                    if (downloading) {
                        Spacer(Modifier.height(8.dp))
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { downloadProgress / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "已下载 $downloadProgress%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    Divider()
                    Spacer(Modifier.height(16.dp))

                    Text("提交反馈 / 问题", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "点击提交即可，应用会自动附带最近的运行日志，方便定位问题。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    submittingFeedback = true
                                    // 日志自动抓取并附带，无需用户输入
                                    val body = logger.diagnostics(VersionSpec.VERSION_NAME)
                                    GiteeClient.submitFeedback(
                                        BuiltInConfig.GITEE_OWNER, BuiltInConfig.GITEE_REPO,
                                        config.giteeToken,
                                        "问题反馈 ${LocalDate.now()}", body
                                    ).onSuccess {
                                        statusMessage = "已提交：$it"
                                        logger.log("Feedback", "反馈提交成功 $it")
                                    }.onFailure {
                                        statusMessage = "提交失败：${it.message}"
                                        logger.log("Feedback", "反馈提交失败 ${it.message}")
                                    }
                                    submittingFeedback = false
                                }
                            },
                            enabled = !submittingFeedback
                        ) { Text(if (submittingFeedback) "提交中…" else "提交问题反馈") }

                        OutlinedButton(onClick = {
                            val repoUrl =
                                "https://gitee.com/${BuiltInConfig.GITEE_OWNER}/${BuiltInConfig.GITEE_REPO}"
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(repoUrl))
                                )
                            }
                        }) { Text("打开仓库") }
                    }
                }
            }

            SectionTitle("数据与隐私")
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "本应用无需登录，全部数据仅保存在本机应用私有目录，不上传任何服务器。" +
                                "卸载应用会一并清除这些数据。已关闭系统云备份，设备迁移也不会带走数据。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    SettingSwitch(
                        title = "个性化推荐",
                        subtitle = "关闭后不再使用设备标识符",
                        checked = config.personalizedAds
                    ) { v ->
                        store.update { it.copy(personalizedAds = v) }
                        AdManager.setPersonalized(v)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showClearDialog = true }) { Text("清除所有本地数据") }
                        OutlinedButton(onClick = { logger.clear() }) { Text("清空日志") }
                    }
                }
            }

            SectionTitle("关于")
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "倒班助手 v${VersionSpec.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showHelp = true }) { Text("使用说明") }
                        OutlinedButton(onClick = { showResetDialog = true }) { Text("一键重置") }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showCycleEditor) {
        CycleEditorDialog(
            config = config,
            store = store,
            onDismiss = { showCycleEditor = false },
            onSaved = {
                showCycleEditor = false
                AlarmScheduler.rescheduleAll(context, store.config.value)
            }
        )
    }

    if (showCustomAlarmDialog) {
        CustomAlarmDialog(
            onDismiss = { showCustomAlarmDialog = false },
            onCreate = { alarm ->
                showCustomAlarmDialog = false
                applyConfig { cfg -> cfg.copy(customAlarms = cfg.customAlarms + alarm) }
                logger.log("Alarm", "创建自定义闹钟 ${alarm.triggerAt} ${alarm.label}")
            }
        )
    }

    if (showUpdateDialog && pendingRelease != null) {
        val release = pendingRelease!!
        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            title = { Text("发现新版本 ${release.tagName}") },
            text = {
                Column {
                    if (release.body.isNotBlank()) {
                        Text(
                            release.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    Text(
                        "当前版本：${VersionSpec.VERSION_NAME}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (release.apkUrl.isBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "该版本未提供安装包，请前往 Gitee 页面手动下载。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                if (release.apkUrl.isNotBlank()) {
                    Button(onClick = {
                        showUpdateDialog = false
                        downloading = true
                        downloadProgress = 0
                        statusMessage = "正在下载新版本…"
                        logger.log("Update", "开始下载 ${release.tagName}")
                        scope.launch {
                            val path = ApkInstaller.downloadApk(
                                context = context,
                                url = release.apkUrl,
                                versionName = release.tagName
                            ) { pct -> downloadProgress = pct }
                            downloading = false
                            if (path == null) {
                                statusMessage = "下载失败，请检查网络后重试"
                                logger.log("Update", "下载失败")
                            } else {
                                statusMessage = "下载完成，正在打开安装界面…"
                                logger.log("Update", "下载完成 $path")
                                // 没有安装权限时引导用户去设置里开启
                                if (!ApkInstaller.canInstallPackages(context)) {
                                    ApkInstaller.openInstallPermissionSettings(context)
                                } else {
                                    ApkInstaller.installFrom(context, path)
                                }
                            }
                        }
                    }) { Text("下载并安装") }
                } else {
                    Button(onClick = {
                        showUpdateDialog = false
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl))
                            )
                        }
                    }) { Text("打开下载页") }
                }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateDialog = false }) { Text("稍后") }
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清除所有本地数据？") },
            text = { Text("将删除全部排班设置、提醒配置、Gitee 仓库信息与日志。此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    store.clearAll()
                    showClearDialog = false
                    statusMessage = "已清除"
                }) { Text("确认清除") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("取消") }
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("重置为默认状态？") },
            text = {
                Text(
                    "将恢复以下默认设置：\n" +
                            "• 排班模板与选中项\n" +
                            "• 各模板的周期第一天\n" +
                            "• 班次提醒（开关与提前分钟数）\n\n" +
                            "Gitee 仓库信息与广告位 ID 会保留（属于你的账号凭据）。\n" +
                            "如需全部清除，请改用「清除所有本地数据」。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    store.resetToDefaults(keepCredentials = true)
                    AlarmScheduler.rescheduleAll(context, store.config.value)
                    showResetDialog = false
                    statusMessage = "已重置为默认状态"
                }) { Text("确认重置") }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp)
    )
}

/**
 * 「周期第一天」设置行。
 * 输入后点保存生效；也提供「设为今天」快捷按钮。
 */
@Composable
private fun AnchorRow(
    cycleId: String,
    anchorDate: String,
    onSave: (String) -> Unit
) {
    var text by remember(cycleId, anchorDate) { mutableStateOf(anchorDate) }
    val valid = remember(text) {
        try {
            LocalDate.parse(text.trim())
            true
        } catch (e: Exception) {
            false
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("周期第一天") },
                placeholder = { Text("2026-01-01") },
                singleLine = true,
                isError = !valid,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { onSave(text.trim()) },
                enabled = valid
            ) { Text("保存") }
            Spacer(Modifier.width(6.dp))
            OutlinedButton(onClick = {
                val today = LocalDate.now().toString()
                text = today
                onSave(today)
            }) { Text("今天") }
        }
        if (!valid) {
            Text(
                "日期格式应为 2026-01-01",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
