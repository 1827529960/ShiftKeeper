package com.shiftkeeper.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.core.CustomAlarm
import com.shiftkeeper.app.core.ReminderHealth
import com.shiftkeeper.app.ui.components.EmptyHint
import com.shiftkeeper.app.ui.components.SectionTitle
import com.shiftkeeper.app.ui.components.SettingSwitch
import com.shiftkeeper.app.ui.components.SettingsCard
import com.shiftkeeper.app.ui.components.SettingsDivider
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 提醒分区。
 *
 * 只有「按排班自动提醒」——上班前响铃提醒，下班不提醒。
 * 自定义闹钟已移除（与排班提醒重复）。
 */
@Composable
fun ReminderSection(
    config: AppConfig,
    onAlarmConfigChange: (AppConfig) -> Unit,
    onToggleForegroundNotification: (Boolean) -> Unit,
    onOpenBackgroundGuide: () -> Unit,
    /** 是否允许修改提醒参数（reminder:config 权限） */
    canEdit: Boolean = true
) {
    SectionTitle("提醒")

    // 提醒能不能真的响，还取决于两个系统开关：
    // 通知被关 → 通知被系统直接丢弃；没有精确闹钟 → 息屏时会严重漂移。
    // 这两种情况都不报错、不崩溃，用户只会觉得「到点什么都没发生」，所以在这里亮出来。
    val context = LocalContext.current
    val notificationsOk = ReminderHealth.notificationsOk(context)
    val exactAlarmOk = ReminderHealth.exactAlarmOk(context)
    if (!notificationsOk || !exactAlarmOk) {
        ReminderPermissionCard(
            notificationsOk = notificationsOk,
            exactAlarmOk = exactAlarmOk,
            onOpenNotificationSettings = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
            },
            onRequestExactAlarm = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                data = Uri.parse("package:${context.packageName}")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    }
                }
            }
        )
    }

    SettingsCard {
        // ===== 按排班自动提醒 =====
        Text(
            "按排班自动提醒",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        SettingSwitch(
            title = "启用",
            subtitle = "上班前自动通知",
            checked = config.alarm.enabled,
            enabled = canEdit
        ) { v ->
            onAlarmConfigChange(config.copy(alarm = config.alarm.copy(enabled = v)))
            // 打开提醒的同时提醒用户去设置常驻后台，否则可能不响
            if (v) onOpenBackgroundGuide()
        }

        // 通知栏常驻开关：始终可见。
        // 提醒未启用时不可操作，且显示为关闭状态。
        SettingSwitch(
            title = "通知栏常驻提醒",
            subtitle = if (config.alarm.enabled) {
                "在通知栏显示「下次提醒」，息屏也能准点响"
            } else {
                "启用提醒后才能操作"
            },
            checked = config.alarm.enabled && config.showForegroundNotification,
            enabled = config.alarm.enabled,
            onChange = onToggleForegroundNotification
        )

        if (config.alarm.enabled) {
            Spacer(Modifier.height(10.dp))

            // 提前分钟数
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
                            onAlarmConfigChange(
                                config.copy(alarm = config.alarm.copy(leadMinutes = v))
                            )
                        }
                    },
                    label = { Text("提前") },
                    suffix = { Text("分钟") },
                    singleLine = true,
                    isError = !minutesValid,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                    ),
                    modifier = Modifier.width(160.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "提前多久通知",
                    style = MaterialTheme.typography.labelSmall,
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

            Spacer(Modifier.height(6.dp))
            SettingSwitch(
                title = "只提醒上班班次",
                subtitle = "只提醒上班班次，休息不打扰",
                checked = config.alarm.onlyWorkShifts,
                enabled = canEdit
            ) { v ->
                onAlarmConfigChange(config.copy(alarm = config.alarm.copy(onlyWorkShifts = v)))
            }
        }
    }
}

/**
 * 提醒失效的警示条。
 *
 * 通知权限与「闹钟和提醒」缺失都属静默失效：不报错、不崩溃，到点什么都不发生。
 * 这里直接把原因和一键跳转摆出来，避免用户以为「软件坏了」。
 */
@Composable
private fun ReminderPermissionCard(
    notificationsOk: Boolean,
    exactAlarmOk: Boolean,
    onOpenNotificationSettings: () -> Unit,
    onRequestExactAlarm: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 2.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                "提醒可能不会响",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            if (!notificationsOk) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "通知权限被关闭：到点后通知会被系统直接丢弃。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onOpenNotificationSettings) {
                    Text("去开启通知")
                }
            }
            if (!exactAlarmOk) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "未允许「闹钟和提醒」：只能用不精确闹钟，息屏或省电时可能延迟数小时。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onRequestExactAlarm) {
                    Text("去允许精确提醒")
                }
            }
        }
    }
}
