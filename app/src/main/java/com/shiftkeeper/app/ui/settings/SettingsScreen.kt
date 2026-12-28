package com.shiftkeeper.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import com.shiftkeeper.app.core.SyncCoordinator
import com.shiftkeeper.app.core.VersionSpec
import com.shiftkeeper.app.ui.HelpScreen
import com.shiftkeeper.app.ui.dialogs.CustomAlarmDialog
import com.shiftkeeper.app.ui.components.SectionTitle
import com.shiftkeeper.app.ui.components.SettingsCard
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 设置页。
 *
 * 结构：我的信息 → 排班周期 → 班次 → 提醒 → 更新与反馈 → 数据与隐私 → 关于 → 服务端连接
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
    /** 进入班次时间编辑页（三级） */
    onEditShift: (com.shiftkeeper.app.core.ShiftType) -> Unit = {},
    /** 是否已设置密码 */
    hasPassword: Boolean = false,
    /** 是否已登录服务端（有 token） */
    loggedIn: Boolean = false,
    /** 是否主动退出过登录 */
    signedOut: Boolean = false,
    /** 当前职位名 */
    positionName: String = "",
    onChangePassword: () -> Unit = {},
    onLogout: () -> Unit = {},
    onLogin: (() -> Unit)? = null,
    /** 手动配置服务端地址与端口：保存并立即尝试连接，返回结果文案 */
    onSaveServer: suspend (host: String, port: Int) -> String = { _, _ -> "" },
    /** 进入管理员页（仅管理员可见，由上层按权限决定是否传） */
    onOpenAdmin: (() -> Unit)? = null,
    onOpenBackgroundGuide: () -> Unit = {},
    /** 进入操作说明页（三级） */
    onOpenHelp: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var showUpdateDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showBackgroundTip by remember { mutableStateOf(false) }
    var showBetaWarning by remember { mutableStateOf(false) }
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
                onLogout = onLogout,
                onOpenAdmin = onOpenAdmin,
                loggedIn = loggedIn,
                signedOut = signedOut,
                onLogin = onLogin
            )

            // ===== 排班周期 =====
            // 任何职位都可以改自己的周期：改完只存本机（cyclesLocal 标记），不上报服务端，
            // 服务端后续下发也不会覆盖本地周期
            ScheduleSection(
                config = config,
                onSelect = { id -> applyConfig { it.copy(cycleId = id, cyclesLocal = true) } },
                onDelete = { id ->
                    applyConfig { cfg ->
                        val rest = cfg.cycles.filterNot { it.id == id }
                        cfg.copy(
                            cycles = rest,
                            cycleId = if (cfg.cycleId == id) rest.firstOrNull()?.id ?: "" else cfg.cycleId,
                            cyclesLocal = true
                        )
                    }
                },
                onAnchorChange = { cycleId, date ->
                    applyConfig { cfg ->
                        cfg.copy(
                            cycles = cfg.cycles.map {
                                if (it.id == cycleId) it.copy(anchorDate = date) else it
                            },
                            cyclesLocal = true
                        )
                    }
                },
                onCreate = { onEditCycle(null) },
                onEdit = { cycle -> onEditCycle(cycle) },
                canEdit = true
            )

            // ===== 班次 =====
            // 修改班次时间同样属于排班修改
            ShiftSection(
                config = config,
                onApplyPreset = { preset ->
                    applyConfig { cfg ->
                        cfg.copy(
                            shiftTypes = ShiftPresets.apply(cfg.shiftTypes, preset),
                            shiftsLocal = true
                        )
                    }
                    logger.log("Shift", "应用倒班预设：${preset.name}（仅本机）")
                },
                onOpenShiftTime = {
                    // 进入三级页：六个班次都在一页里
                    val first = config.shiftTypes.firstOrNull()
                    if (first != null) onEditShift(first)
                },
                // 任何职位都能改自己的倒班方式/班次时间（本地保存，不影响服务端）
                canEdit = true
            )

            // ===== 提醒（班次提醒 + 我的闹钟）=====
            ReminderSection(
                config = config,
                onAlarmConfigChange = { updated -> applyConfig { updated } },
                onToggleForegroundNotification = { on ->
                    applyConfig { it.copy(showForegroundNotification = on) }
                },
                onOpenBackgroundGuide = { showBackgroundTip = true },
                canEdit = com.shiftkeeper.app.core.Perms.can(
                    com.shiftkeeper.app.core.Perms.REMINDER_CONFIG
                )
            )

            // ===== 常驻后台 =====
            BackgroundGuideSection(onOpenDetail = onOpenBackgroundGuide)

            // ===== 更新与反馈 =====
            UpdateSection(
                joinBeta = config.joinBeta,
                onJoinBetaChange = { checked ->
                    if (checked) {
                        // 勾选时先弹告警，确认后才生效
                        showBetaWarning = true
                    } else {
                        applyConfig { it.copy(joinBeta = false) }
                    }
                },
                onCheckNow = {
                    checking = true
                    statusMessage = "检查中…"
                    scope.launch {
                        val r = GiteeClient.checkUpdate(
                            com.shiftkeeper.app.core.BuiltInConfig.GITEE_OWNER,
                            com.shiftkeeper.app.core.BuiltInConfig.GITEE_REPO,
                            "",
                            VersionSpec.VERSION_NAME,
                            beta = config.joinBeta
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
                    // 有崩溃记录时明确提示，便于用户把堆栈发出来
                    val crashSummary = com.shiftkeeper.app.core.CrashHandler.summary(context)
                    if (crashSummary.isNotBlank()) {
                        statusMessage = "已记录崩溃，堆栈就在复制内容的最前面"
                    }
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
                onClearAll = { showClearDialog = true },
                onClearLog = { logger.clear() }
            )

            // ===== 关于 =====
            AboutSection(
                onOpenHelp = onOpenHelp,
                onReset = { showResetDialog = true }
            )

            // ===== 服务端连接（手动填地址与端口）=====
            ServerSection(
                config = config,
                onSave = onSaveServer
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

    if (showBetaWarning) {
        AlertDialog(
            onDismissRequest = { showBetaWarning = false },
            title = { Text("加入内测") },
            text = {
                Column {
                    Text(
                        "内测版是开发中的版本，可能存在未修复的问题。" +
                                "开启后你会收到每一个测试版本，" +
                                "包括还不稳定的中间版本（A.B.C.D 中 D 不为 0 的那些）。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "建议：先把当前版本用顺手了再加入内测，" +
                                "遇到问题欢迎在反馈里告诉我们。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showBetaWarning = false
                    applyConfig { it.copy(joinBeta = true) }
                    logger.log("Update", "已加入内测")
                }) { Text("确认加入") }
            },
            dismissButton = {
                TextButton(onClick = { showBetaWarning = false }) { Text("再想想") }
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
