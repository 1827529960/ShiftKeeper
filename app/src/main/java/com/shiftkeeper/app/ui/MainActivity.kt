package com.shiftkeeper.app.ui

import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.shiftkeeper.app.core.AdManager
import com.shiftkeeper.app.core.AlarmScheduler
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.core.BuiltInConfig
import com.shiftkeeper.app.core.ScheduleEngine
import com.shiftkeeper.app.core.ShiftAssignment
import com.shiftkeeper.app.ShiftKeeperApp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {

    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)

        // Android 13+ 需要通知权限才能发班次提醒
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val app = ShiftKeeperApp.instance
        AlarmScheduler.rescheduleAll(this, app.store.config.value)

        setContent {
            ShiftKeeperTheme {
                AppRoot(app)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(app: ShiftKeeperApp) {
    var showSettings by remember { mutableStateOf(false) }
    var showSplashAd by remember { mutableStateOf(false) }
    var splashAdDone by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    val config by app.store.config.collectAsState()
    val context = LocalContext.current
    // LocalContext 可能被 ContextWrapper 包裹，需逐层取出真实 Activity
    val activity = remember(context) {
        var ctx: android.content.Context? = context
        var found: Activity? = null
        while (ctx != null) {
            if (ctx is Activity) {
                found = ctx
                break
            }
            ctx = (ctx as? ContextWrapper)?.baseContext
        }
        found
    }

    // 首次启动需用户明确同意隐私政策（友盟 SDK 合规要求）
    var privacyDecided by remember { mutableStateOf(config.privacyAccepted) }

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

    // 首次安装或版本更新后，需要采集称呼与职位
    // 触发条件：资料未确认，或已确认过但应用版本号变了
    val lastProfileVersion = remember { mutableStateOf("") }
    var showProfile by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf(false) }

    LaunchedEffect(config.profileConfirmed, config.profile.lastSeenVersion) {
        val needProfile = !config.profileConfirmed ||
            (config.profile.lastSeenVersion.isNotBlank() &&
                config.profile.lastSeenVersion != com.shiftkeeper.app.core.VersionSpec.VERSION_NAME)
        if (needProfile) {
            showProfile = true
        }
    }

    // 后台同步：定期探测服务端，发现排班表变化就自动更新
    LaunchedEffect(Unit) {
        com.shiftkeeper.app.core.SyncCoordinator.start(context, app)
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
                        profile = profile.copy(
                            lastSeenVersion = com.shiftkeeper.app.core.VersionSpec.VERSION_NAME
                        ),
                        profileConfirmed = true
                    )
                }
                showProfile = false
                editingProfile = false
                // 资料有变，立刻回传服务端，不用等下一个周期
                com.shiftkeeper.app.core.SyncCoordinator.reportNow(context, app)
            }
        )
        return
    }

    // 开屏广告：广告位写死、默认开启，用户同意隐私协议后展示
    LaunchedEffect(config.privacyAccepted) {
        val shouldShow = config.privacyAccepted && activity != null
        if (shouldShow) {
            showSplashAd = true
        } else {
            splashAdDone = true
        }
    }

    if (showSplashAd && activity != null && !splashAdDone) {
        Box(Modifier.fillMaxSize()) {
            SplashAdHost(
                activity = activity,
                slotId = BuiltInConfig.AD_SLOT_SPLASH,
                onFinished = { splashAdDone = true }
            )
        }
        return
    }

    Scaffold(
        topBar = {
            // 设置页有独立标题栏，主界面才显示顶栏
            if (!showSettings) {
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
        }
    ) { padding ->
        if (showSettings) {
            // 设置页返回：回到首页而不是退出 App
            BackHandler { showSettings = false }
            SettingsScreen(
                config = config,
                store = app.store,
                logger = app.logger,
                onBack = { showSettings = false },
                onEditProfile = {
                    // 回到首页层级打开资料编辑框
                    showSettings = false
                    editingProfile = true
                    showProfile = true
                }
            )
        } else {
            HomeScreen(
                config = config,
                modifier = Modifier.padding(padding)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(config: AppConfig, modifier: Modifier = Modifier) {
    val today = remember { LocalDate.now() }
    val now = remember { LocalDateTime.now() }

    val todayShift = remember(config, today) { ScheduleEngine.assignmentAt(config, today) }
    val nextShift = remember(config, now) { ScheduleEngine.nextWorkShift(config, now) }
    val onDuty = remember(config, now) { ScheduleEngine.isOnDutyNow(config, now) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            CycleBanner(config)
        }

        // 还没有周期时，引导用户先去创建一个
        if (config.cycles.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = androidx.compose.material3.CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "还没有排班周期",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "到「设置 → 排班周期 → 新建周期」，设定周期天数与每天的班次，" +
                                    "命名保存后这里就会显示你的排班日历。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            TodayCard(todayShift, onDuty, now)
        }

        item {
            NextShiftCard(nextShift)
        }

        // 信息流广告位：广告位写死，默认开启
        item {
            FeedAdCard(
                slotId = BuiltInConfig.AD_SLOT_FEED,
                enabled = config.privacyAccepted
            )
        }

        item {
            ShiftLegend(Modifier.padding(top = 4.dp))
        }

        // 排班日历（左右滑动切换月份）
        item {
            CalendarView(
                config = config,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun CycleBanner(config: AppConfig) {
    val cycle = config.currentCycle ?: return
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            cycle.name,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            "周期第1天 ${cycle.anchorDate}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TodayCard(shift: ShiftAssignment?, onDuty: Boolean, now: LocalDateTime) {
    val color = shift?.let { ShiftPalette.of(it.colorIndex) } ?: MaterialTheme.colorScheme.surfaceVariant
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    now.format(DateTimeFormatter.ofPattern("M月d日 EEEE")),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                if (onDuty) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            "值班中",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    shift?.shiftName ?: "未排班",
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = color
                )
                if (shift != null && !shift.isRest) {
                    Spacer(Modifier.width(14.dp))
                    Text(
                        "%02d:%02d - %02d:%02d".format(
                            shift.startMinute / 60, shift.startMinute % 60,
                            shift.endMinute / 60, shift.endMinute % 60
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NextShiftCard(shift: ShiftAssignment?) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "下一班",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.height(4.dp))
            if (shift == null) {
                Text(
                    "周期内未找到排班，请检查周期设置",
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            } else {
                val start = ScheduleEngine.startDateTimeOf(shift)
                val delta = java.time.Duration.between(LocalDateTime.now(), start)
                val text = when {
                    delta.isNegative -> "正在进行"
                    delta.toDays() > 0 -> "${delta.toDays()} 天 ${delta.toHours() % 24} 小时后"
                    else -> "${delta.toHours()} 小时 ${delta.toMinutes() % 60} 分后"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        shift.shiftName,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Text(
                    start.format(DateTimeFormatter.ofPattern("M月d日 HH:mm")),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                )
            }
        }
    }
}
