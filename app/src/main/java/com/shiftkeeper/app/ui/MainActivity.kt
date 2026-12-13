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
import com.shiftkeeper.app.core.AdManager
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
import com.shiftkeeper.app.ui.dialogs.UnlockDialog
import com.shiftkeeper.app.ui.home.HomeScreen
import com.shiftkeeper.app.ui.settings.BackgroundGuideScreen
import com.shiftkeeper.app.ui.settings.BrandDetailScreen
import com.shiftkeeper.app.ui.settings.SettingsScreen
import com.shiftkeeper.app.ui.settings.ShiftTimeEditorScreen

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
    var showUnlock by remember { mutableStateOf(false) }
    var unlockError by remember { mutableStateOf("") }
    var showForgotHelp by remember { mutableStateOf(false) }

    val config by app.store.config.collectAsState()
    val context = LocalContext.current

    // 首次启动需用户明确同意隐私政策（友盟 SDK 合规要求）
    if (!privacyDecided) {
        PrivacyDialog(
            onAccept = {
                privacyDecided = true
                app.store.update { it.copy(privacyAccepted = true) }
                AdManager.setPrivacyAccepted(context, true)
                AdManager.onPrivacyAccepted(
                    context = context,
                    appKey = com.shiftkeeper.app.BuildConfig.UMENG_APP_KEY,
                    channel = com.shiftkeeper.app.BuildConfig.UMENG_CHANNEL
                )
            },
            onDecline = {
                privacyDecided = true
                app.store.update { it.copy(privacyAccepted = false) }
            }
        )
        return
    }

    // 首次安装或版本更新后采集称呼与职位
    LaunchedEffect(config.profileConfirmed, config.profile.lastSeenVersion) {
        val needProfile = !config.profileConfirmed ||
            (config.profile.lastSeenVersion.isNotBlank() &&
                config.profile.lastSeenVersion != VersionSpec.VERSION_NAME)
        if (needProfile) showProfile = true
    }

    // 恢复登录态（token 与本地密码摘要）
    LaunchedEffect(Unit) {
        AuthManager.restore(context)
        SyncCoordinator.start(context, app)
        // 之前退出过登录：进 App 时要求解锁
        if (!AuthManager.isLoggedIn() && AuthManager.hasLocalLogin) {
            showUnlock = true
        }
    }

    // 自动检查更新：强制常开。发现新版本时，当天首次打开才弹窗
    LaunchedEffect(Unit) {
        val r = GiteeClient.checkUpdate(
            BuiltInConfig.GITEE_OWNER,
            BuiltInConfig.GITEE_REPO,
            "",
            VersionSpec.VERSION_NAME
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

    if (showForgotHelp) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showForgotHelp = false; showUnlock = true },
            title = { Text("忘记密码") },
            text = {
                Text(
                    "本应用不保存明文密码，忘记后无法自行找回。\n\n" +
                        "请联系管理员（值班长）在服务端重置你的密码，" +
                        "重置后会生成一个临时密码。拿到后点「解锁」输入即可登录，" +
                        "登录后请尽快在「我的信息 → 修改密码」里改成自己的密码。\n\n" +
                        "如果你是管理员且无法登录，可在服务端管理页面直接重置密码。",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showForgotHelp = false; showUnlock = true }
                ) { Text("知道了") }
            }
        )
    }

    if (showUnlock) {
        UnlockDialog(
            displayName = config.profile.displayName,
            errorMessage = unlockError,
            onDismiss = { showUnlock = false; unlockError = "" },
            onUnlock = { pwd ->
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    val resp = AuthManager.login(
                        context, SyncCoordinator.currentEndpoint(),
                        config.profile.displayName, config.profile.positionId, pwd
                    )
                    if (resp.ok) {
                        unlockError = ""
                        showUnlock = false
                        app.logger.log("Auth", "解锁成功")
                    } else {
                        unlockError = resp.message.ifBlank { "密码错误" }
                    }
                }
            },
            onForgotPassword = {
                // 隐藏解锁框，改显示找回说明
                showUnlock = false
                showForgotHelp = true
            }
        )
        return
    }


    if (showChangePassword) {
        ChangePasswordDialog(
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
        // ===== 多级页面 =====
        when (val screen = nav.current) {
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
                        // 退出登录：清掉 token 与本地摘要，但保留称呼与职位
                        AuthManager.logout(context)
                        app.logger.log("Auth", "用户退出登录")
                        showUnlock = true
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
                val shift = config.shiftTypes.firstOrNull { it.id == screen.shiftId }
                if (shift == null) {
                    LaunchedEffect(Unit) { nav.pop() }
                } else {
                    ShiftTimeEditorScreen(
                        shift = shift,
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
    }
}
