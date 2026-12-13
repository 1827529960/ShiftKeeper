package com.shiftkeeper.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import com.shiftkeeper.app.core.ShiftKind
import com.shiftkeeper.app.core.ShiftPresets
import com.shiftkeeper.app.core.ShiftType
import com.shiftkeeper.app.ui.components.EmptyHint
import com.shiftkeeper.app.ui.components.SectionTitle
import com.shiftkeeper.app.ui.components.SettingsCard
import com.shiftkeeper.app.ui.components.SettingsDivider

/**
 * 班次管理分区。
 *
 * 提供三种倒班预设（两班倒/三班倒/四班倒）一键套用，
 * 以及每个班次时间的单独微调——检修与休息时间固定不可改。
 */
@Composable
fun ShiftSection(
    config: AppConfig,
    onApplyPreset: (ShiftPresets.Preset) -> Unit,
    onUpdateShift: (ShiftType) -> Unit
) {
    SectionTitle("班次")
    SettingsCard {
        Text(
            "选择倒班方式",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(4.dp))

        // 预设按钮
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ShiftPresets.ALL.forEach { preset ->
                val selected = ShiftPresets.matches(config.shiftTypes, preset)
                FilterChip(
                    selected = selected,
                    onClick = { onApplyPreset(preset) },
                    label = { Text(preset.name) },
                    leadingIcon = if (selected) {
                        {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.width(14.dp)
                            )
                        }
                    } else null
                )
            }
        }
        Spacer(Modifier.height(6.dp))

        // 各预设的时间说明
        ShiftPresets.ALL.forEach { preset ->
            val selected = ShiftPresets.matches(config.shiftTypes, preset)
            Text(
                "${preset.name}：${preset.summary}",
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 1.dp)
            )
        }

        SettingsDivider()

        Text(
            "各班次时间",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            "白班、中班、前夜、后夜的时间都能单独调整",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))

        if (config.shiftTypes.isEmpty()) {
            EmptyHint("没有班次定义")
        }

        config.shiftTypes.forEach { shift ->
            ShiftTimeRow(shift = shift, onUpdate = onUpdateShift)
        }
    }
}

/**
 * 单个班次的时间行。
 *
 * 检修与休息的时间固定，用只读样式展示。
 */
@Composable
private fun ShiftTimeRow(
    shift: ShiftType,
    onUpdate: (ShiftType) -> Unit
) {
    val fixed = shift.kind == ShiftKind.REST || shift.kind == ShiftKind.MAINTENANCE
    var editing by remember(shift.id) { mutableStateOf(false) }
    var startText by remember(shift.id) { mutableStateOf(minuteToText(shift.startMinute)) }
    var endText by remember(shift.id) { mutableStateOf(minuteToText(shift.endMinute)) }

    val startValid = remember(startText) { parseMinute(startText) != null }
    val endValid = remember(endText) { parseMinute(endText) != null }

    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = !fixed) { editing = !editing }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                shift.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                if (fixed) "时间固定" else "点击修改时间",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!editing) {
            Text(
                if (shift.kind == ShiftKind.REST) "—"
                else "${minuteToText(shift.startMinute)}-${minuteToText(shift.endMinute)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }

    if (editing && !fixed) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = startText,
                onValueChange = { startText = it.filter { c -> c.isDigit() || c == ':' } },
                label = { Text("开始") },
                singleLine = true,
                isError = !startValid,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = endText,
                onValueChange = { endText = it.filter { c -> c.isDigit() || c == ':' } },
                label = { Text("结束") },
                singleLine = true,
                isError = !endValid,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    val s = parseMinute(startText) ?: return@Button
                    val e = parseMinute(endText) ?: return@Button
                    onUpdate(shift.copy(startMinute = s, endMinute = e))
                    editing = false
                },
                enabled = startValid && endValid
            ) { Text("确定") }
        }
    }
}

/** 分钟数转 HH:mm */
fun minuteToText(minute: Int): String {
    val m = ((minute % 1440) + 1440) % 1440
    return String.format("%02d:%02d", m / 60, m % 60)
}

/**
 * 解析 HH:mm 形式的文本为分钟数。
 *
 * 也接受纯数字（如 "800" 视为 8:00），方便快速输入。
 */
fun parseMinute(text: String): Int? {
    val t = text.trim()
    if (t.isEmpty()) return null
    return try {
        if (t.contains(':')) {
            val parts = t.split(":")
            if (parts.size != 2) return null
            val h = parts[0].trim().toInt()
            val m = parts[1].trim().toInt()
            if (h !in 0..23 || m !in 0..59) return null
            h * 60 + m
        } else {
            val v = t.toInt()
            if (v !in 0..1439) return null
            v
        }
    } catch (e: Exception) {
        null
    }
}
