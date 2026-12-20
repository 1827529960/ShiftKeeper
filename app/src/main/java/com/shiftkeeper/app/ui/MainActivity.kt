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

/**
 * 应用入口。
 *
 * 只负责权限申请与主题装配，界面逻辑都在各自的包里：
 * - 首页 → ui/home
 * - 设置页 → ui/settings
 * - 公共组件 → ui/components
 */
class MainActivity : ComponentActivity() {

    override fun onResume() {
        super.onResume()
        // 打开 App 视为用户已看到提醒：停掉正在循环的铃声（全屏闹钟页则是单独按钮停）
        com.shiftkeeper.app.core.ShiftRingtone.stop()
    }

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
