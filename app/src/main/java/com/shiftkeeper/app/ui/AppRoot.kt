package com.shiftkeeper.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlin.coroutines.resume
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import com.shiftkeeper.app.ShiftKeeperApp
import com.shiftkeeper.app.core.AuthManager
import com.shiftkeeper.app.core.BuiltInConfig
import com.shiftkeeper.app.core.GiteeClient
import com.shiftkeeper.app.core.AlarmForegroundService
import com.shiftkeeper.app.core.AlarmScheduler
import com.shiftkeeper.app.core.ReminderStatus
import com.shiftkeeper.app.core.SyncClient
import com.shiftkeeper.app.core.SyncCoordinator
import com.shiftkeeper.app.core.UpdatePromptPolicy
import com.shiftkeeper.app.core.VersionSpec
import com.shiftkeeper.app.ui.dialogs.ChangePasswordDialog
import com.shiftkeeper.app.ui.dialogs.CycleEditorDialog
import com.shiftkeeper.app.ui.dialogs.LoginDialog
import com.shiftkeeper.app.ui.dialogs.ProfileDialog
import com.shiftkeeper.app.ui.home.HomeScreen
import com.shiftkeeper.app.ui.settings.BackgroundGuideScreen
import com.shiftkeeper.app.ui.settings.BrandDetailScreen
import com.shiftkeeper.app.ui.settings.SettingsScreen
import com.shiftkeeper.app.ui.settings.ShiftTimeEditorScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(app: ShiftKeeperApp) {
    val nav = remember { NavStack() }
    var privacyDecided by remember {
        mutableStateOf(app.store.config.value.privacyAccepted)
    }
    var showProfile by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf(false) }
    var showCycleEditor by remember { mutableStateOf(false) }
    var editingCycleId by remember { mutableStateOf<String?>(null) }
    var showChangePassword by remember { mutableStateOf(false) }
    var pendingRelease by remember { mutableStateOf<GiteeClient.ReleaseInfo?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }

    // 登录态（退出登录 / 重新登录 / 后台补注册都会让 authTick 变化，界面自动刷新）
    val authTick by AuthManager.state.collectAsState()
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showLoginDialog by remember { mutableStateOf(false) }
    val loggedIn = remember(authTick) { AuthManager.isLoggedIn() }
    val signedOut = remember(authTick) { AuthManager.signedOut }

    val config by app.store.config.collectAsState()
    val context = LocalContext.current


    // 仅选职位弹窗：检测到服务端有可选职位、而当前用户还没有职位时弹出
    var showPositionPicker by remember { mutableStateOf(false) }

    // 首次启动需用户明确同意隐私政策
    if (!privacyDecided) {
        PrivacyDialog(
            onAccept = {
                privacyDecided = true
                app.store.update { it.copy(privacyAccepted = true) }
            },
            onDecline = {
                privacyDecided = true
                app.store.update { it.copy(privacyAccepted = false) }
            }
        )
        return
    }

    // 首次安装（填写信息之前）：先走「闹钟权限与保活」引导（非系统闹钟，需一次开齐）
    var showFirstRunGuide by remember { mutableStateOf(false) }
    LaunchedEffect(config.profileConfirmed, config.firstRunGuideDone) {
        if (!config.profileConfirmed && !config.firstRunGuideDone) showFirstRunGuide = true
    }
    if (showFirstRunGuide) {
        FirstRunPermissionScreen(
            onDone = {
                app.store.update { it.copy(firstRunGuideDone = true) }
                showFirstRunGuide = false
                showProfile = true
            }
        )
        return
    }

    // 仅首次安装时采集称呼与密码。
    // 版本升级不清数据，直接沿用老版本的资料，不再重复询问。
    LaunchedEffect(config.profileConfirmed) {
        if (!config.profileConfirmed) showProfile = true
    }

    // 恢复登录态（token 与本地密码摘要）
    LaunchedEffect(Unit) {
        AuthManager.restore(context)
        SyncCoordinator.start(context, app)
    }

    // 服务端职位同步下来之后，如果当前用户还没有职位、且服务端确实提供了
    // 可选职位（管理员不算可选职位），就弹窗让用户挑一个。
    // 服务端还没建立时没有职位可选，保持「无职位」状态，不打扰用户。
    LaunchedEffect(config.enabledPositions, config.profile.positionId, config.profileConfirmed) {
        val hasChoices = config.enabledPositions.isNotEmpty()
        val noPosition = config.profile.positionId.isBlank()
        if (hasChoices && noPosition && config.profileConfirmed && !showProfile && !showPositionPicker) {
            showPositionPicker = true
        }
    }

    // 自动检查更新：强制常开。发现新版本时，当天首次打开才弹窗
    LaunchedEffect(Unit) {
        val r = GiteeClient.checkUpdate(
            BuiltInConfig.GITEE_OWNER,
            BuiltInConfig.GITEE_REPO,
            "",
            VersionSpec.VERSION_NAME,
            beta = config.joinBeta
        )
        if (r.hasUpdate && r.latest != null) {
            val today = java.time.LocalDate.now().toString()
            if (UpdatePromptPolicy.shouldPrompt(config.lastUpdatePromptDate)) {
                pendingRelease = r.latest
                UpdatePromptPolicy.markPrompted(context)
                app.store.update { it.copy(lastUpdatePromptDate = today) }
            }
        }
    }

    // 刷新常驻通知（通知栏显示下一次提醒）
    LaunchedEffect(config) {
        ReminderStatus.refreshForeground(context, config)
    }

    if (showPositionPicker) {
        ProfileDialog(
            initial = config.profile,
            positions = config.enabledPositions,
            required = false,
            showPassword = false,
            hasPassword = AuthManager.hasLocalLogin,
            positionsOnly = true,
            onDismiss = { showPositionPicker = false },
            onSave = { profile, _ ->
                app.store.update { cfg -> cfg.copy(profile = profile) }
                showPositionPicker = false
            }
        )
    }

    if (showProfile) {
        val isFirstTime = !config.profileConfirmed
        ProfileDialog(
            initial = config.profile,
            positions = config.enabledPositions,
            required = isFirstTime && !editingProfile,
            // 首次使用必须设密码；之后改资料时不再强制
            showPassword = isFirstTime,
            hasPassword = AuthManager.hasLocalLogin,
            onDismiss = { showProfile = false },
            onSave = { profile, password ->
                app.store.update { cfg ->
                    cfg.copy(
                        profile = profile.copy(lastSeenVersion = VersionSpec.VERSION_NAME),
                        profileConfirmed = true
                    )
                }
                showProfile = false
                editingProfile = false
                // 有密码则注册/登录服务端（sha256 后上报，不传明文）
                if (password != null) {
                    val endpoint = SyncCoordinator.currentEndpoint()
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                        val resp = AuthManager.register(
                            context, endpoint, profile.displayName,
                            profile.employeeNo, profile.positionId, password
                        )
                        app.logger.log("Auth", "注册结果：${resp.message}")
                        if (resp.positions.isNotEmpty()) {
                            app.store.update { it.copy(positions = resp.positions) }
                        }
                    }
                } else {
                    // 资料有变立刻回传服务端
                    SyncCoordinator.reportNow(context, app)
                }
            }
        )
        return
    }




    if (showChangePassword) {
        ChangePasswordDialog(
            showLogout = true,
            onCheckUpdate = {
                // 手动检查更新：不受「当天只弹一次」限制，发现新版直接弹更新框
                showChangePassword = false
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    val r = GiteeClient.checkUpdate(
                        BuiltInConfig.GITEE_OWNER,
                        BuiltInConfig.GITEE_REPO,
                        "",
                        VersionSpec.VERSION_NAME,
                        beta = config.joinBeta
                    )
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        val latest = r.latest
                        if (r.hasUpdate && latest != null) {
                            pendingRelease = latest
                        } else if (!r.error.isNullOrBlank()) {
                            // 限流/网络失败要如实说，不能误报成「已是最新版本」
                            android.widget.Toast.makeText(
                                context,
                                "检查更新失败：" + r.error,
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        } else {
                            android.widget.Toast.makeText(
                                context,
                                "当前已是最新版本",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            },
            onLogout = {
                showChangePassword = false
                showLogoutConfirm = true
            },
            onDismiss = { showChangePassword = false },
            onConfirm = { oldPwd, newPwd ->
                showChangePassword = false
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    val msg = AuthManager.changePassword(
                        context, SyncCoordinator.currentEndpoint(), oldPwd, newPwd
                    )
                    app.logger.log("Auth", "改密：$msg")
                }
            }
        )
        return
    }

    if (showCycleEditor) {
        val editing = editingCycleId?.let { id -> config.cycles.firstOrNull { it.id == id } }
        CycleEditorDialog(
            config = config,
            initial = editing,
            store = app.store,
            logger = app.logger,
            onDismiss = { showCycleEditor = false },
            onSaved = {
                showCycleEditor = false
                editingCycleId = null
                AlarmScheduler.rescheduleAll(context, app.store.config.value)
                ReminderStatus.refreshForeground(context, app.store.config.value)
            }
        )
        return
    }

    // 每日首次打开发现的更新，在这里弹窗
    if (pendingRelease != null && nav.current is Screen.Home) {
        com.shiftkeeper.app.ui.settings.UpdateDialog(
            release = pendingRelease!!,
            downloading = false,
            downloadProgress = 0,
            onDismiss = { pendingRelease = null },
            onDownload = {
                val release = pendingRelease!!
                pendingRelease = null
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    val path = com.shiftkeeper.app.core.ApkInstaller.downloadApk(
                        context = context,
                        url = release.apkUrl,
                        versionName = release.tagName
                    ) { }
                    if (path != null) {
                        if (!com.shiftkeeper.app.core.ApkInstaller.canInstallPackages(context)) {
                            com.shiftkeeper.app.core.ApkInstaller.openInstallPermissionSettings(context)
                        } else {
                            com.shiftkeeper.app.core.ApkInstaller.installFrom(context, path)
                        }
                    }
                }
            }
        )
    }

    // 退出登录确认：退出后需重新输入密码登录，排班数据与本地资料保留
    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("退出登录") },
            text = { Text("退出后需要重新输入个人密码登录；排班数据与本地资料会保留。") },
            confirmButton = {
                Button(onClick = {
                    showLogoutConfirm = false
                    AuthManager.logout(context)
                    app.logger.log("Auth", "用户退出登录（本地资料保留）")
                    android.widget.Toast.makeText(
                        context, "已退出登录", android.widget.Toast.LENGTH_SHORT
                    ).show()
                }) { Text("退出") }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) { Text("取消") }
            }
        )
    }

    // 退出登录后重新登录：输入个人密码，本地/服务端校验通过即恢复登录态
    if (showLoginDialog) {
        LoginDialog(
            displayName = config.profile.displayName,
            onDismiss = { showLoginDialog = false },
            onLogin = { pwd ->
                val resp = AuthManager.login(
                    context,
                    SyncCoordinator.currentEndpoint(context),
                    config.profile.displayName,
                    config.profile.positionId,
                    pwd
                )
                if (resp.ok) {
                    app.logger.log("Auth", "重新登录成功：${config.profile.displayName}")
                    android.widget.Toast.makeText(
                        context, "登录成功", android.widget.Toast.LENGTH_SHORT
                    ).show()
                    ""
                } else {
                    resp.message.ifBlank { "登录失败，请检查密码" }
                }
            }
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        // 这里不用早退（return）—— Compose 中早退会让不同分支的
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize()
        ) {
        // ===== 多级页面 =====
        when (val screen = nav.current) {
            is Screen.Admin -> {
                BackHandler { nav.pop() }
                com.shiftkeeper.app.ui.admin.AdminScreen(
                    context = context,
                    endpoint = com.shiftkeeper.app.core.SyncCoordinator.currentEndpoint(),
                    token = com.shiftkeeper.app.core.AuthManager.account.token,
                    onBack = { nav.pop() }
                )
            }
            is Screen.Settings -> {
                BackHandler { nav.pop() }
                SettingsScreen(
                    config = config,
                    store = app.store,
                    logger = app.logger,
                    onBack = { nav.pop() },
                    onEditProfile = {
                        editingProfile = true
                        showProfile = true
                    },
                    onOpenAdmin = if (com.shiftkeeper.app.core.Perms.isAdmin()) {
                        { nav.push(com.shiftkeeper.app.ui.Screen.Admin) }
                    } else null,
                    onEditCycle = { cycle ->
                        editingCycleId = cycle?.id
                        showCycleEditor = true
                    },
                    onEditShift = { shift -> nav.push(Screen.ShiftTimeEditor(shift.id)) },
                    onOpenBackgroundGuide = { nav.push(Screen.BackgroundGuide) },
                    onOpenHelp = { nav.push(Screen.Help) },
                    hasPassword = AuthManager.hasLocalLogin,
                    loggedIn = loggedIn,
                    signedOut = signedOut,
                    positionName = config.profile.positionName,
                    onChangePassword = { showChangePassword = true },
                    onLogout = { showLogoutConfirm = true },
                    onLogin = { showLoginDialog = true },
                    onSaveServer = { host, port ->
                        val known = if (host.isBlank()) "" else "$host:$port"
                        app.store.update { it.copy(knownServer = known, knownServerAuto = false) }
                        SyncClient.knownServer = known
                        SyncCoordinator.clearEndpointCache(context)
                        app.logger.log(
                            "Sync",
                            "服务端地址：" + (if (known.isBlank()) "自动发现（未手动配置）" else known)
                        )
                        // 保存后立即同步一次，把结果直接告诉用户
                        runCatching { SyncCoordinator.syncOnce(context, app) }
                        val ep = SyncCoordinator.currentEndpoint(context)
                        val st = SyncCoordinator.lastStatus
                        if (ep == null || st == "未发现服务端" || st == "拉取配置失败") {
                            "连接失败：${st.ifBlank { "未发现服务端" }}（请检查地址、端口与防火墙）"
                        } else {
                            "连接成功：${ep.host}:${ep.port} · $st"
                        }
                    }
                )
            }

            is Screen.Help -> {
                BackHandler { nav.pop() }
                HelpScreen(onBack = { nav.pop() })
            }

            is Screen.BackgroundGuide -> {
                BackHandler { nav.pop() }
                BackgroundGuideScreen(
                    onBack = { nav.pop() },
                    onOpenBrand = { brand -> nav.push(Screen.BrandDetail(brand)) }
                )
            }

            is Screen.BrandDetail -> {
                BackHandler { nav.pop() }
                BrandDetailScreen(
                    brandKey = screen.brandKey,
                    onBack = { nav.pop() }
                )
            }

            is Screen.ShiftTimeEditor -> {
                BackHandler { nav.pop() }
                if (config.shiftTypes.none { it.id == screen.shiftId }) {
                    LaunchedEffect(Unit) { nav.pop() }
                } else {
                    ShiftTimeEditorScreen(
                        shifts = config.shiftTypes,
                        presetId = com.shiftkeeper.app.core.ShiftPresets
                            .current(config.shiftTypes).id,
                        onBack = { nav.pop() },
                        onSave = { updated ->
                            app.store.update { cfg ->
                                cfg.copy(
                                    shiftTypes = cfg.shiftTypes.map {
                                        if (it.id == updated.id) updated else it
                                    },
                                    // 本地改班次时间：只存本机，不影响服务端
                                    shiftsLocal = true
                                )
                            }
                            AlarmScheduler.rescheduleAll(context, app.store.config.value)
                            ReminderStatus.refreshForeground(context, app.store.config.value)
                        }
                    )
                }
            }

            is Screen.Home -> {
                // 首页带自己的顶栏（标题 + 设置入口）
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("倒班助手", fontWeight = FontWeight.Medium) },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                titleContentColor = MaterialTheme.colorScheme.onPrimary,
                                actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            actions = {
                                IconButton(onClick = { nav.push(Screen.Settings) }) {
                                    Icon(Icons.Filled.Settings, contentDescription = "设置")
                                }
                            }
                        )
                    }
                ) { padding ->
                    HomeScreen(
                        config = config,
                        modifier = Modifier.padding(padding),
                        onRefresh = {
                            // 下拉刷新：立即握手 + 拉配置。
                            // 必须封顶等待时间：服务端不可达时 syncNow 不会回调，
                            // 否则刷新箭头会一直转个不停。
                            kotlinx.coroutines.withTimeoutOrNull(8_000) {
                                kotlinx.coroutines.suspendCancellableCoroutine<Unit> { cont ->
                                    SyncCoordinator.syncNow(context, app) {
                                        cont.resume(Unit)
                                    }
                                }
                            }
                            Unit
                        }
                    )
                }
            }
        }

        }
    }
}
