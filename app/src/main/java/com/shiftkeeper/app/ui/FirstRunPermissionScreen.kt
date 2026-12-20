package com.shiftkeeper.app.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.BackgroundGuide
import com.shiftkeeper.app.core.ReminderHealth
import kotlinx.coroutines.delay

/**
 * 首次启动（填写信息之前）的「闹钟权限与保活」引导页。
 *
 * 倒班助手不是系统级闹钟：要靠 通知 + 精确闹钟 + 锁屏全屏提醒 + 电池不优化
 * + 自启动/后台锁定/省电无限制，才能把人喊醒接班。
 * 国产系统默认多数是拒绝的 → 这里逐项给「去开启」一键跳转 + 说明，
 * 品牌自动识别（小米/华为/荣耀/OPPO 系/vivo 系/三星/魅族/其它）。
 * 从系统页返回后 0.8 秒轻量轮询，打勾状态自动刷新。
 */
@Composable
fun FirstRunPermissionScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val guide = remember { BackgroundGuide.currentGuide() }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(800)
            tick++
        }
    }
    val notifyOk = remember(tick) { ReminderHealth.notificationsOk(context) }
    val exactOk = remember(tick) { ReminderHealth.exactAlarmOk(context) }
    val fullOk = remember(tick) { fullScreenOk(context) }
    val battOk = remember(tick) { batteryOk(context) }

    val notifyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { tick++ }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "开始使用前的准备",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Text(
            "倒班助手不是系统自带闹钟。要把你按时喊醒接班，下面几项需要一次性打开；" +
                "国产系统默认多为「拒绝」，请逐项点「去开启」，从系统页返回后这里会自动打勾。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // 1) 通知
        PermCard(
            title = "通知权限",
            ok = notifyOk,
            okText = "已允许通知：班次提醒能发出、响铃、震动",
            noText = "未允许：到点连提醒通知都看不到"
        ) {
            if (!notifyOk) {
                Button(onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        BackgroundGuide.jumpToAppDetails(context)
                    }
                }) { Text("去开启") }
            }
        }

        // 2) 精确闹钟（Android 12+ 的「闹钟和提醒」）
        PermCard(
            title = "精确闹钟（闹钟和提醒）",
            ok = exactOk,
            okText = "已允许：到点准点响，息屏不延迟",
            noText = "未允许：只能排不精确闹钟，省电/息屏时可能延迟几小时"
        ) {
            if (!exactOk) {
                Button(onClick = { openExactAlarm(context) }) { Text("去开启") }
            }
        }

        // 3) 全屏通知（Android 14+：锁屏亮屏弹出提醒页）
        PermCard(
            title = "锁屏全屏提醒",
            ok = fullOk,
            okText = if (Build.VERSION.SDK_INT >= 34) "已允许：锁屏到点可全屏亮屏显示班次提醒" else "当前系统无需单独授权",
            noText = "未允许：锁屏时只会响铃/通知，不会全屏亮屏"
        ) {
            if (!fullOk) {
                Button(onClick = { openFullScreen(context) }) { Text("去开启") }
            }
        }

        // 4) 省电优化 → 无限制
        PermCard(
            title = "省电策略无限制（电池优化白名单）",
            ok = battOk,
            okText = "已加入白名单：息屏后不会被冻结",
            noText = "未加入：系统省电/夜间会冻结后台，闹钟可能不响"
        ) {
            if (!battOk) {
                Button(onClick = { openBattery(context) }) { Text("去开启") }
            }
        }

        // 5) 品牌保活：自启动 / 后台锁定 / 省电无限制 + 说明
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            )
        ) {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "保活设置（${guide.brand}，需手动开一次）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "自启动、后台锁定、省电策略无限制这三项系统没有统一开关，请按下面路径开：",
                    style = MaterialTheme.typography.bodySmall
                )
                guide.paths.forEach { p ->
                    Text("· $p", style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "· 后台锁定：打开「最近任务 / 多任务」界面，找到「倒班助手」卡片，长按或下拉 → 锁定 🔒" +
                        "（带锁图标），清理后台时才不会被一起杀掉",
                    style = MaterialTheme.typography.bodySmall
                )
                guide.notes.forEach { n ->
                    Text("· $n", style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(2.dp))
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { BackgroundGuide.jumpToBackgroundSettings(context, guide) }
                ) { Text("去自启动 / 省电设置（一键跳转）") }
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { BackgroundGuide.jumpToAppDetails(context) }
                ) { Text("打开「倒班助手」应用信息页") }
                Text(
                    "应用信息页里可核对：权限管理（自启动）· 省电策略 · 通知",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        Button(
            modifier = Modifier.fillMaxWidth(),
            onClick = onDone
        ) { Text("已完成，去填写信息") }
        TextButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = onDone
        ) { Text("先跳过（之后可在 设置 → 常驻后台 / 提醒 里开）") }
    }
}

/** 一行权限卡：✓/! + 标题 + 说明 + 去开启按钮 */
@Composable
private fun PermCard(
    title: String,
    ok: Boolean,
    okText: String,
    noText: String,
    action: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (ok) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        )
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (ok) "✓ " else "！",
                    fontWeight = FontWeight.Bold,
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            }
            Text(if (ok) okText else noText, style = MaterialTheme.typography.bodySmall)
            action()
        }
    }
}

/* --------------------------------------------------- 权限状态与系统页跳转 */

private fun fullScreenOk(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 34) return true
    return try {
        context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() ?: true
    } catch (_: Exception) {
        true
    }
}

private fun batteryOk(context: Context): Boolean {
    return try {
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    } catch (_: Exception) {
        true
    }
}

/** 跳到系统「闹钟和提醒」精确闹钟授权（Android 12+） */
private fun openExactAlarm(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return
    } catch (_: Exception) {
    }
    BackgroundGuide.jumpToAppDetails(context)
}

/** 跳到系统「全屏通知/锁屏显示」授权（Android 14+） */
private fun openFullScreen(context: Context) {
    if (Build.VERSION.SDK_INT >= 34) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        } catch (_: Exception) {
        }
    }
    BackgroundGuide.jumpToAppDetails(context)
}

/** 跳到电池优化授权（优先直接弹本应用白名单框，失败则跳电池优化列表） */
private fun openBattery(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return
    } catch (_: Exception) {
    }
    try {
        context.startActivity(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        BackgroundGuide.jumpToAppDetails(context)
    }
}
