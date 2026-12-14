package com.shiftkeeper.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import com.shiftkeeper.app.core.Cycle
import com.shiftkeeper.app.ui.components.EmptyHint
import com.shiftkeeper.app.ui.components.SectionTitle
import com.shiftkeeper.app.ui.components.SettingsCard
import com.shiftkeeper.app.ui.components.SettingsDivider
import java.time.LocalDate

/**
 * 排班周期分区。
 *
 * 包含：周期列表（可选中/删除）、周期第一天的设置、新建与修改入口。
 */
@Composable
fun ScheduleSection(
    config: AppConfig,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onAnchorChange: (String, String) -> Unit,
    onCreate: () -> Unit,
    onEdit: (Cycle) -> Unit,
    /**
     * 是否允许修改排班（schedule:write 权限）。
     *
     * 无权限时只读展示：不能新建、修改、删除周期，也不能改周期第一天。
     */
    canEdit: Boolean = true
) {
    SectionTitle("排班周期")
    SettingsCard {
        if (config.cycles.isEmpty()) {
            EmptyHint("还没有周期，点下方「新建周期」创建自己的排班规则")
        }

        config.cycles.forEach { cycle ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(cycle.id) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = config.cycleId == cycle.id,
                    onClick = { onSelect(cycle.id) }
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    cycle.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (config.cycleId == cycle.id)
                        FontWeight.Medium else FontWeight.Normal,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { onEdit(cycle) }, enabled = canEdit) { Text("修改") }
                TextButton(onClick = { onDelete(cycle.id) }, enabled = canEdit) { Text("删除") }
            }
        }

        SettingsDivider()

        // 周期第一天：跟随当前选中的周期
        config.currentCycle?.let { cycle ->
            AnchorEditor(
                anchorDate = cycle.anchorDate,
                canEdit = canEdit,
                onSave = { onAnchorChange(cycle.id, it) }
            )
        }

        SettingsDivider()

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(onClick = onCreate, enabled = canEdit) { Text("新建周期") }
        }
    }
}

/**
 * 周期第一天编辑器。
 */
@Composable
private fun AnchorEditor(
    anchorDate: String,
    canEdit: Boolean,
    onSave: (String) -> Unit
) {
    var text by remember(anchorDate) { mutableStateOf(anchorDate) }
    val valid = remember(text) {
        try {
            LocalDate.parse(text.trim())
            true
        } catch (e: Exception) {
            false
        }
    }

    Column {
        Text(
            "周期第一天",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("2026-01-01") },
                singleLine = true,
                isError = !valid,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Button(
                onClick = { onSave(text.trim()) },
                enabled = valid && canEdit
            ) { Text("保存") }
            Spacer(Modifier.width(6.dp))
            androidx.compose.material3.OutlinedButton(
                onClick = {
                    val today = LocalDate.now().toString()
                    text = today
                    onSave(today)
                },
                enabled = canEdit
            ) { Text("今天") }
        }
        if (!valid) {
            Text(
                "日期格式应为 2026-01-01",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
