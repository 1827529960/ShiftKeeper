package com.shiftkeeper.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AdManager
import com.shiftkeeper.app.core.ApkInstaller
import com.shiftkeeper.app.core.AlarmScheduler
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.core.AppLogger
import com.shiftkeeper.app.core.ConfigStore
import com.shiftkeeper.app.core.Cycle
import com.shiftkeeper.app.core.GiteeClient
import com.shiftkeeper.app.core.MailFeedback
import com.shiftkeeper.app.core.ReminderStatus
import com.shiftkeeper.app.core.ShiftPresets
import com.shiftkeeper.app.core.ShiftType
import com.shiftkeeper.app.core.VersionSpec
import com.shiftkeeper.app.ui.HelpScreen
import com.shiftkeeper.app.ui.dialogs.CustomAlarmDialog
import com.shiftkeeper.app.ui.components.SectionTitle
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 设置页。
 *
 * 结构：我的信息 → 排班周期 → 班次 → 提醒 → 更新与反馈 → 数据与隐私 → 关于
 *
 * 每个分区是独立文件，改哪个分区只动对应的文件。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    config: AppConfig,
    store: ConfigStore,
    logger: AppLogger,
    onBack: () -> Unit,
    onEditProfile: () -> Unit = {},
    onEditCycle: (Cycle?) -> Unit = {},
    /** 是否已设置密码 */
    hasPassword: Boolean = false,
    /** 当前职位名 */
    positionName: String = "",
    onChangePassword: () -> Unit = {},
    onLogout: () -> Unit = {},
    onOpenBackgroundGuide: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var showHelp by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showCustomAlarmDialog by remember { mutableStateOf(false) }
    var showBackgroundTip by remember { mutableStateOf(false) }
    var pendingRelease by remember { mutableStateOf<GiteeClient.ReleaseInfo?>(null) }
    var checking by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }
    var downloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0) }

    /** 统一入口：改配置后立即重排闹钟并刷新常驻通知 */
    fun applyConfig(block: (AppConfig) -> AppConfig) {
        store.update(block)
        val updated = store.config.value
        AlarmScheduler.rescheduleAll(context, updated)
        ReminderStatus.refreshForeground(context, updated)
    }

    // 操作说明是子页面
    if (showHelp) {
        BackHandler { showHelp = false }
        HelpScreen(onBack = { showHelp = false })
        return
    }

    Scaffold(
        topBar = {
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
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // ===== 我的信息（置顶）=====
            ProfileSection(
                config = config,
                hasPassword = hasPassword,
                positionName = positionName,
                onEdit = onEditProfile,
                onChangePassword = onChangePassword,
                onLogout = onLogout
            )

            // ===== 排班周期 =====
            ScheduleSection(
                config = config,
                onSelect = { id -> applyConfig { it.copy(cycleId = id) } },
                onDelete = { id ->
                    applyConfig { cfg ->
                        val rest = cfg.cycles.filterNot { it.id == id }
                        cfg.copy(
                            cycles = rest,
                            cycleId = if (cfg.cycleId == id) rest.firstOrNull()?.id ?: "" else cfg.cycleId
                        )
                    }
                },
                onAnchorChange = { cycleId, date ->
                    applyConfig { cfg ->
                        cfg.copy(
                            cycles = cfg.cycles.map {
                                if (it.id == cycleId) it.copy(anchorDate = date) else it
                            }
                        )
                    }
                },
                onCreate = { onEditCycle(null) },
                onEdit = { cycle -> onEditCycle(cycle) }
            )

            // ===== 班次 =====
            ShiftSection(
                config = config,
                onApplyPreset = { preset ->
                    applyConfig { cfg ->
                        cfg.copy(shiftTypes = ShiftPresets.apply(cfg.shiftTypes, preset))
                    }
                    logger.log("Shift", "应用倒班预设：${preset.name}")
                },
                onUpdateShift = { updated: ShiftType ->
                    applyConfig { cfg ->
                        cfg.copy(
                            shiftTypes = cfg.shiftTypes.map {
                                if (it.id == updated.id) updated else it
                            }
                        )
                    }
                }
            )

            // ===== 提醒（班次提醒 + 我的闹钟）=====
            ReminderSection(
                config = config,
                onAlarmConfigChange = { updated -> applyConfig { updated } },
                onDeleteCustomAlarm = { id ->
                    applyConfig { cfg ->
                        cfg.copy(customAlarms = cfg.customAlarms.filterNot { it.id == id })
                    }
                },
                onAddCustomAlarm = { showCustomAlarmDialog = true },
                onToggleForegroundNotification = { on ->
                    applyConfig { it.copy(showForegroundNotification = on) }
                },
                onOpenBackgroundGuide = { showBackgroundTip = true }
            )

            // ===== 常驻后台 =====
            BackgroundGuideSection()

            // ===== 更新与反馈 =====
            UpdateSection(
                onCheckNow = {
                    checking = true
                    statusMessage = "检查中…"
                    scope.launch {
                        val r = GiteeClient.checkUpdate(
                            com.shiftkeeper.app.core.BuiltInConfig.GITEE_OWNER,
                            com.shiftkeeper.app.core.BuiltInConfig.GITEE_REPO,
                            "",
                            VersionSpec.VERSION_NAME
                        )
                        checking = false
                        statusMessage = when {
                            r.error != null -> "检查失败：${r.error}"
                            r.hasUpdate -> "发现新版本 ${r.latest?.tagName}"
                            else -> "当前已是最新版本"
                        }
                        logger.log("Update", "手动检查结果：$statusMessage")
                        if (r.hasUpdate && r.latest != null) {
                            pendingRelease = r.latest
                            showUpdateDialog = true
                        }
                    }
                },
                checking = checking,
                statusMessage = statusMessage,
                downloading = downloading,
                downloadProgress = downloadProgress,
                onSendFeedback = {
                    val subject = "倒班助手反馈 v${VersionSpec.VERSION_NAME}"
                    val body = logger.diagnostics(VersionSpec.VERSION_NAME)
                    if (MailFeedback.send(context, subject, body)) {
                        statusMessage = "已打开邮件，补充描述后发送即可"
                    } else {
                        statusMessage = "没找到邮件应用，可改用「复制日志」"
                    }
                },
                onCopyLog = {
                    runCatching {
                        val cm = context.getSystemService(
                            android.content.ClipboardManager::class.java
                        )
                        cm.setPrimaryClip(
                            android.content.ClipData.newPlainText(
                                "日志",
                                logger.diagnostics(VersionSpec.VERSION_NAME)
                            )
                        )
                        statusMessage = "日志已复制"
                    }
                },
                logger = logger
            )

            // ===== 数据与隐私 =====
            PrivacySection(
                personalizedAds = config.personalizedAds,
                onPersonalizedChange = { v ->
                    store.update { it.copy(personalizedAds = v) }
                    AdManager.setPersonalized(v)
                },
                onClearAll = { showClearDialog = true },
                onClearLog = { logger.clear() }
            )

            // ===== 关于 =====
            AboutSection(
                onOpenHelp = { showHelp = true },
                onReset = { showResetDialog = true }
            )

            Spacer(Modifier.height(24.dp))
        }
    }

    // ===== 对话框 =====
    if (showUpdateDialog && pendingRelease != null) {
        UpdateDialog(
            release = pendingRelease!!,
            downloading = downloading,
            downloadProgress = downloadProgress,
            onDismiss = { showUpdateDialog = false },
            onDownload = {
                downloading = true
                downloadProgress = 0
                scope.launch {
                    val path = ApkInstaller.downloadApk(
                        context = context,
                        url = pendingRelease!!.apkUrl,
                        versionName = pendingRelease!!.tagName
                    ) { pct -> downloadProgress = pct }
                    downloading = false
                    if (path == null) {
                        statusMessage = "下载失败，请检查网络后重试"
                        logger.log("Update", "下载失败")
                    } else {
                        statusMessage = "下载完成，正在打开安装界面…"
                        logger.log("Update", "下载完成 $path")
                        if (!ApkInstaller.canInstallPackages(context)) {
                            ApkInstaller.openInstallPermissionSettings(context)
                        } else {
                            ApkInstaller.installFrom(context, path)
                        }
                    }
                }
            }
        )
    }

    if (showBackgroundTip) {
        val guide = com.shiftkeeper.app.core.BackgroundGuide.currentGuide()
        AlertDialog(
            onDismissRequest = { showBackgroundTip = false },
            title = { Text("建议先开启常驻后台") },
            text = {
                Column {
                    Text(
                        "系统清理后台进程后，提醒会延迟甚至不响。" +
                                "请按下面路径把「倒班助手」设为允许后台运行。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(10.dp))
                    guide.paths.forEach { path ->
                        Text(
                            "· $path",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showBackgroundTip = false
                    if (!com.shiftkeeper.app.core.BackgroundGuide.jumpToBackgroundSettings(context)) {
                        com.shiftkeeper.app.core.BackgroundGuide.jumpToAppDetails(context)
                    }
                }) { Text("去设置") }
            },
            dismissButton = {
                TextButton(onClick = { showBackgroundTip = false }) { Text("知道了") }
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

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清除所有本地数据") },
            text = { Text("将删除排班设置、提醒配置、称呼职位与日志，且无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    store.clearAll()
                    showClearDialog = false
                    statusMessage = "已清除所有本地数据"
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
            title = { Text("一键重置") },
            text = { Text("重置排班模板、提醒设置与当前选中的周期，保留隐私同意状态。") },
            confirmButton = {
                TextButton(onClick = {
                    store.resetToDefaults()
                    showResetDialog = false
                    statusMessage = "已重置"
                }) { Text("确认重置") }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("取消") }
            }
        )
    }
}
