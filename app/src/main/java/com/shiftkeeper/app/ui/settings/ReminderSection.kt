package com.shiftkeeper.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.core.CustomAlarm
import com.shiftkeeper.app.ui.components.EmptyHint
import com.shiftkeeper.app.ui.components.SectionTitle
import com.shiftkeeper.app.ui.components.SettingSwitch
import com.shiftkeeper.app.ui.components.SettingsCard
import com.shiftkeeper.app.ui.components.SettingsDivider
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 提醒分区：班次提醒 + 我的闹钟 合二为一。
 *
 * 上半部分是「按排班自动提醒」，下半部分是「自己加的闹钟」，
 * 两者在同一个卡片里，用一条分隔线区分。
 */
@Composable
fun ReminderSection(
    config: AppConfig,
    onAlarmConfigChange: (AppConfig) -> Unit,
    onDeleteCustomAlarm: (String) -> Unit,
    onAddCustomAlarm: () -> Unit,
    onToggleForegroundNotification: (Boolean) -> Unit,
    onOpenBackgroundGuide: () -> Unit
) {
    SectionTitle("提醒")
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
            checked = config.alarm.enabled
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
                subtitle = "休息与检修不打扰",
                checked = config.alarm.onlyWorkShifts
            ) { v ->
                onAlarmConfigChange(config.copy(alarm = config.alarm.copy(onlyWorkShifts = v)))
            }
        }

        SettingsDivider()

        // ===== 自己加的闹钟 =====
        Text(
            "我的闹钟",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )

        val alarms = config.pendingCustomAlarms
        if (alarms.isEmpty()) {
            EmptyHint("还没有闹钟，点下方新建")
        } else {
            alarms.forEach { alarm ->
                CustomAlarmRow(alarm = alarm, onDelete = { onDeleteCustomAlarm(alarm.id) })
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            OutlinedButton(onClick = onAddCustomAlarm) { Text("新建闹钟") }
        }
    }
}

/**
 * 单条自定义闹钟。
 */
@Composable
private fun CustomAlarmRow(
    alarm: CustomAlarm,
    onDelete: () -> Unit
) {
    val dt = remember(alarm.triggerAt) {
        try {
            LocalDateTime.parse(alarm.triggerAt)
        } catch (e: Exception) {
            null
        }
    }
    val fmt = remember { DateTimeFormatter.ofPattern("M月d日 HH:mm") }

    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                dt?.format(fmt) ?: alarm.triggerAt,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            if (alarm.label.isNotBlank()) {
                Text(
                    alarm.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        TextButton(onClick = onDelete) { Text("删除") }
    }
}
