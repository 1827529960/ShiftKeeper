package com.shiftkeeper.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import com.shiftkeeper.app.ShiftKeeperApp
import com.shiftkeeper.app.core.AdManager
import com.shiftkeeper.app.core.AlarmForegroundService
import com.shiftkeeper.app.core.AlarmScheduler
import com.shiftkeeper.app.core.ReminderStatus
import com.shiftkeeper.app.core.SyncCoordinator
import com.shiftkeeper.app.core.VersionSpec
import com.shiftkeeper.app.ui.dialogs.CycleEditorDialog
import com.shiftkeeper.app.ui.dialogs.ProfileDialog
import com.shiftkeeper.app.ui.home.HomeScreen
import com.shiftkeeper.app.ui.settings.SettingsScreen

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
    var showSettings by remember { mutableStateOf(false) }
    var privacyDecided by remember {
        mutableStateOf(app.store.config.value.privacyAccepted)
    }
    var showProfile by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf(false) }
    var showCycleEditor by remember { mutableStateOf(false) }
    var editingCycleId by remember { mutableStateOf<String?>(null) }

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

    // 后台同步：定期探测服务端
    LaunchedEffect(Unit) {
        SyncCoordinator.start(context, app)
    }

    // 刷新常驻通知（通知栏显示下一次提醒）
    LaunchedEffect(config) {
        ReminderStatus.refreshForeground(context, config)
    }

    if (showProfile) {
        ProfileDialog(
            initial = config.profile,
            positions = config.enabledPositions,
            required = !config.profileConfirmed && !editingProfile,
            onDismiss = { showProfile = false },
            onSave = { profile ->
                app.store.update { cfg ->
                    cfg.copy(
                        profile = profile.copy(lastSeenVersion = VersionSpec.VERSION_NAME),
                        profileConfirmed = true
                    )
                }
                showProfile = false
                editingProfile = false
                // 资料有变立刻回传服务端
                SyncCoordinator.reportNow(context, app)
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

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        if (showSettings) {
            SettingsScreen(
                config = config,
                store = app.store,
                logger = app.logger,
                onBack = { showSettings = false },
                onEditProfile = {
                    editingProfile = true
                    showProfile = true
                },
                onEditCycle = { cycle ->
                    editingCycleId = cycle?.id
                    showCycleEditor = true
                }
            )
        } else {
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
                            IconButton(onClick = { showSettings = true }) {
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
