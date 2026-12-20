package com.shiftkeeper.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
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
    /** 进入班次时间编辑页（三级） */
    onOpenShiftTime: () -> Unit,
    /** 是否允许修改班次（schedule:write 权限） */
    canEdit: Boolean = true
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
                    enabled = canEdit,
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

        // 六个班次的时间统一在三级页里设置，这里只留入口
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { onOpenShiftTime() }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "班次时间",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    summaryOf(config.shiftTypes, ShiftPresets.current(config.shiftTypes)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 单个班次的时间行。
 *
 * 检修与休息的时间固定，用只读样式展示。
 */
/**
 * 单个班次的时间行。
 *
 * 点击进入时间编辑页（三级）。
 */
@Composable
private fun ShiftTimeRow(
    shift: ShiftType,
    onClick: () -> Unit
) {
    val fixed = shift.kind == ShiftKind.REST
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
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

        Text(
            if (fixed) "—" else "${minuteToText(shift.startMinute)}-${minuteToText(shift.endMinute)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Icon(
            Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * 生成班次时间摘要，如「白班 08:00-20:00 · 夜班 20:00-08:00 · …」
 *
 * 只列当前倒班制度下的班次（两班倒不显示中班/后夜），显示名也对齐制度。
 */
private fun summaryOf(shifts: List<ShiftType>, preset: ShiftPresets.Preset): String {
    if (shifts.isEmpty()) return "没有班次定义"
    val byId = shifts.associateBy { it.id }
    return ShiftPresets.visibleRows(preset).mapNotNull { (id, label) ->
        val s = byId[id] ?: return@mapNotNull null
        if (s.kind == ShiftKind.REST) "$label—"
        else "$label ${minuteToText(s.startMinute)}-${minuteToText(s.endMinute)}"
    }.joinToString(" · ")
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
