package com.shiftkeeper.app.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.CustomAlarm
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 创建自定义闹钟的对话框。
 *
 * 用户指定日期、时间与备注，保存后由 AlarmScheduler 排定精确闹钟。
 */
@Composable
fun CustomAlarmDialog(
    onDismiss: () -> Unit,
    onCreate: (CustomAlarm) -> Unit
) {
    val now = remember { LocalDateTime.now() }
    var dateText by remember { mutableStateOf(now.toLocalDate().toString()) }
    var timeText by remember {
        // 默认取下一个整点，方便直接使用
        val t = now.plusHours(1).withMinute(0).withSecond(0)
        mutableStateOf(String.format("%02d:%02d", t.hour, t.minute))
    }
    var labelText by remember { mutableStateOf("") }

    val parsedDate = remember(dateText) {
        try { LocalDate.parse(dateText.trim()) } catch (e: Exception) { null }
    }
    val parsedTime = remember(timeText) {
        try {
            val parts = timeText.trim().split(":")
            if (parts.size != 2) null
            else LocalTime.of(parts[0].trim().toInt(), parts[1].trim().toInt())
        } catch (e: Exception) { null }
    }
    val trigger = if (parsedDate != null && parsedTime != null) {
        LocalDateTime.of(parsedDate, parsedTime)
    } else null
    val valid = trigger != null && trigger.isAfter(LocalDateTime.now())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建闹钟") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "到点会发送一条通知，响过 1 小时后自动删除。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = dateText,
                    onValueChange = { dateText = it.filter { c -> c.isDigit() || c == '-' } },
                    label = { Text("日期（2026-12-20）") },
                    singleLine = true,
                    isError = parsedDate == null,
                    supportingText = if (parsedDate == null) {
                        { Text("日期格式应为 2026-12-20") }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = timeText,
                    onValueChange = { timeText = it.filter { c -> c.isDigit() || c == ':' } },
                    label = { Text("时间（08:30）") },
                    singleLine = true,
                    isError = parsedTime == null,
                    supportingText = if (parsedTime == null) {
                        { Text("时间格式应为 08:30") }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = labelText,
                    onValueChange = { labelText = it },
                    label = { Text("备注（选填）") },
                    placeholder = { Text("如：开会、交班") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (trigger != null && !valid) {
                    Text(
                        "时间必须晚于当前时间",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val t = trigger ?: return@Button
                    onCreate(
                        CustomAlarm(
                            id = "ca_${System.currentTimeMillis()}",
                            triggerAt = t.toString(),
                            label = labelText.trim()
                        )
                    )
                },
                enabled = valid
            ) { Text("创建") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
