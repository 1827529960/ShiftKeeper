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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.shiftkeeper.app.core.SyncCoordinator
import com.shiftkeeper.app.core.UpdatePromptPolicy
import com.shiftkeeper.app.core.VersionSpec
import com.shiftkeeper.app.ui.dialogs.ChangePasswordDialog
import com.shiftkeeper.app.ui.dialogs.CycleEditorDialog
import com.shiftkeeper.app.ui.dialogs.ProfileDialog
import com.shiftkeeper.app.ui.home.HomeScreen
import com.shiftkeeper.app.ui.settings.BackgroundGuideScreen
import com.shiftkeeper.app.ui.settings.BrandDetailScreen
import com.shiftkeeper.app.ui.settings.SettingsScreen
import com.shiftkeeper.app.ui.settings.ShiftTimeEditorScreen
import com.umeng.message.PushAgent

/**
 * 应用入口。
 *
 * 只负责权限申请与主题装配，界面逻辑都在各自的包里：
 * - 首页 → ui/home
 * - 设置页 → ui/settings
 * - 公共组件 → ui/components
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        // 如有隐私弹窗，请移到用户同意隐私政策后再调用
        PushAgent.getInstance(this).onAppStart()

        // Android 13+ 需要通知权限才能发班次提醒
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val app = ShiftKeeperApp.instance
        AlarmScheduler.ensureChannel(this)
        AlarmForegroundService.ensureChannel(this)
        AlarmScheduler.rescheduleAll(this, app.store.config.value)

        setContent {
            ShiftKeeperTheme {
                AppRoot(app)
            }
        }
    }

    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
}

/**
 * 应用根导航：负责顶层弹窗与页面切换。
 */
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

    val config by app.store.config.collectAsState()
    val context = LocalContext.current

    // 开屏广告：每次冷启动展示一次
    var showSplashAd by remember { mutableStateOf(true) }

    // 仅选职位弹窗：检测到服务端有可选职位、而当前用户还没有职位时弹出
    var showPositionPicker by remember { mutableStateOf(false) }

    // 首次启动需用户明确同意隐私政策（友盟 SDK 合规要求）
    if (!privacyDecided) {
        PrivacyDialog(
            onAccept = {
                privacyDecided = true
                app.store.update { it.copy(privacyAccepted = true) }
                // 用户已同意隐私政策，此时才做友盟 SDK 的正式初始化
                app.initUmengAfterConsent()
                showSplashAd = true
            },
            onDecline = {
                privacyDecided = true
                app.store.update { it.copy(privacyAccepted = false) }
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
                            profile.positionId, password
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
            onLogout = {
                showChangePassword = false
                AuthManager.clearAccount(context)
                app.store.update { it.copy(profileConfirmed = false) }
                app.logger.log("Auth", "用户退出登录")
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

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        // 开屏广告作为覆盖层显示。
        // 这里不用早退（return）—— Compose 中早退会让不同分支的
        // remember 槽位错位，导致首页的状态与广告分支串味。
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
                    positionName = config.profile.positionName,
                    onChangePassword = { showChangePassword = true },
                    onLogout = {
                        // 退出登录：清除本地账号与登录态，保留排班数据
                        AuthManager.clearAccount(context)
                        app.store.update { it.copy(profileConfirmed = false) }
                        app.logger.log("Auth", "用户退出登录")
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
                        onBack = { nav.pop() },
                        onSave = { updated ->
                            app.store.update { cfg ->
                                cfg.copy(
                                    shiftTypes = cfg.shiftTypes.map {
                                        if (it.id == updated.id) updated else it
                                    }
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
                        modifier = Modifier.padding(padding)
                    )
                }
            }
        }

        // 开屏广告覆盖层：加载失败或超时会自动移除
        if (showSplashAd && config.privacyAccepted) {
            val activity = context as? ComponentActivity
            if (activity != null) {
                com.shiftkeeper.app.ui.SplashAdHost(
                    activity = activity,
                    slotId = com.shiftkeeper.app.core.BuiltInConfig.AD_SLOT_SPLASH,
                    onFinished = { showSplashAd = false }
                )
            }
        }
        }
    }
}
