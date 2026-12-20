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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.ShiftKind
import com.shiftkeeper.app.core.ShiftPresets
import com.shiftkeeper.app.core.ShiftType
import com.shiftkeeper.app.ui.components.SettingsCard

/**
 * 班次时间设置页（三级页）。
 *
 * **六个班次全部放在这一个页面上**：白班、中班、前夜、后夜、检修、休息。
 * 点某个班次就在原地展开时间编辑，不必再跳页或弹菜单。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiftTimeEditorScreen(
    /** 全部班次 */
    shifts: List<ShiftType>,
    /** 当前倒班制度（决定显示哪些班次、叫什么名） */
    presetId: String = "two",
    onBack: () -> Unit,
    onSave: (ShiftType) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("班次时间") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        "点班次即可修改时间",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "结束时间早于开始时间表示跨天，比如前夜 20:00-08:00。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 只显示当前制度下的班次：两班倒没有中班/后夜，三班倒没有前夜；
            // 显示名也对齐制度（两班倒的 night 叫「夜班」，三班倒的 night2 也叫「夜班」）
            val preset = ShiftPresets.byId(presetId) ?: ShiftPresets.DEFAULT
            val byId = shifts.associateBy { it.id }
            ShiftPresets.visibleRows(preset).forEach { (id, label) ->
                byId[id]?.let { shift ->
                    ShiftTimeCard(shift = shift, label = label, onSave = onSave)
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

/**
 * 单个班次的编辑卡片。
 *
 * 展开时就地编辑开始/结束时间并保存。
 */
@Composable
private fun ShiftTimeCard(
    shift: ShiftType,
    /** 显示名（随倒班制度变化，如两班倒的「夜班」） */
    label: String,
    onSave: (ShiftType) -> Unit
) {
    val fixed = shift.kind == ShiftKind.REST
    var expanded by remember(shift.id) { mutableStateOf(false) }
    var startText by remember(shift.id) { mutableStateOf(minuteToText(shift.startMinute)) }
    var endText by remember(shift.id) { mutableStateOf(minuteToText(shift.endMinute)) }

    val startValid = remember(startText) { parseMinute(startText) != null }
    val endValid = remember(endText) { parseMinute(endText) != null }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !fixed) { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        label,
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
            }

            if (expanded && !fixed) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.Top) {
                    OutlinedTextField(
                        value = startText,
                        onValueChange = { startText = it.filter { c -> c.isDigit() || c == ':' } },
                        label = { Text("开始") },
                        placeholder = { Text("08:00") },
                        singleLine = true,
                        isError = !startValid,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    OutlinedTextField(
                        value = endText,
                        onValueChange = { endText = it.filter { c -> c.isDigit() || c == ':' } },
                        label = { Text("结束") },
                        placeholder = { Text("20:00") },
                        singleLine = true,
                        isError = !endValid,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (!startValid || !endValid) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "请按 08:30 这样的格式填写",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(
                        onClick = {
                            val s = parseMinute(startText) ?: return@Button
                            val e = parseMinute(endText) ?: return@Button
                            onSave(shift.copy(startMinute = s, endMinute = e))
                            expanded = false
                        },
                        enabled = startValid && endValid
                    ) { Text("保存") }
                }
            }
        }
    }
}
