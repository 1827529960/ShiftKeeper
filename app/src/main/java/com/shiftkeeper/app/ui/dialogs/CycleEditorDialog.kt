package com.shiftkeeper.app.ui.dialogs

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.ui.ShiftPalette
import com.shiftkeeper.app.core.AppLogger
import com.shiftkeeper.app.core.ConfigStore
import com.shiftkeeper.app.core.Cycle
import com.shiftkeeper.app.core.ScheduleEngine

/**
 * 自定义排班周期编辑器。
 *
 * 用全屏页面而非弹窗，避免内容拥挤。
 * 天数由用户手动输入，不再提供快捷选项。
 * 可重命名后保存为自定义模板。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CycleEditorDialog(
    config: AppConfig,
    /** 传入已有周期即为「修改」，传 null 为「新建」 */
    initial: Cycle? = null,
    store: ConfigStore,
    logger: AppLogger? = null,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    // 新建时用全新模板；修改时沿用原有内容
    val base = initial ?: Cycle(
        id = "", name = "", pattern = listOf("day", "night", "rest"), anchorDate = "2024-01-01"
    )

    var pattern by remember { mutableStateOf(base.pattern) }
    var anchorDate by remember { mutableStateOf(base.anchorDate) }
    var selectedShiftId by remember { mutableStateOf("day") }
    var applyToAll by remember { mutableStateOf(false) }
    var nameText by remember(base.id) { mutableStateOf(base.name) }
    var lengthText by remember { mutableStateOf(base.cycleLength.toString()) }

    val names = config.shiftTypes.associate { it.id to it.name }
    val lengthValue = lengthText.toIntOrNull()
    val lengthValid = lengthValue != null && lengthValue in 1..366

    // 与已保存内容有差异时，返回键先确认
    val dirty = remember(nameText, lengthText, anchorDate, pattern) {
        nameText.isNotBlank() ||
                lengthText != base.cycleLength.toString() ||
                anchorDate != base.anchorDate ||
                pattern != base.pattern
    }
    var showDiscardDialog by remember { mutableStateOf(false) }

    if (showDiscardDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("放弃修改？") },
            text = { Text("当前改动尚未保存，返回后将丢失。") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    showDiscardDialog = false
                    onDismiss()
                }) { Text("放弃") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showDiscardDialog = false }) {
                    Text("继续编辑")
                }
            }
        )
    }

    BackHandler {
        if (dirty) showDiscardDialog = true else onDismiss()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (initial == null) "新建排班周期" else "修改排班周期") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = {
                        if (dirty) showDiscardDialog = true else onDismiss()
                    }) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {

            // 周期名称（可重命名）
            OutlinedTextField(
                value = nameText,
                onValueChange = { nameText = it },
                label = { Text("周期名称") },
                placeholder = { Text("如：上6休2") },
                supportingText = { Text("保存后显示在周期列表中，可随时删除") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // 周期天数（手动指定）
            OutlinedTextField(
                value = lengthText,
                onValueChange = { input ->
                    lengthText = input.filter { it.isDigit() }.take(3)
                    val v = lengthText.toIntOrNull()
                    if (v != null && v in 1..366) {
                        // 天数变化时同步补齐/裁剪 pattern
                        val cur = pattern
                        pattern = when {
                            cur.size < v -> cur + List(v - cur.size) { "rest" }
                            cur.size > v -> cur.subList(0, v).toList()
                            else -> cur
                        }
                    }
                },
                label = { Text("周期天数") },
                placeholder = { Text("7") },
                supportingText = { Text("1 - 366 天") },
                singleLine = true,
                isError = !lengthValid,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                ),
                modifier = Modifier.fillMaxWidth()
            )

            // 周期第一天
            OutlinedTextField(
                value = anchorDate,
                onValueChange = { anchorDate = it },
                label = { Text("周期第一天（格式 2026-01-01）") },
                supportingText = { Text("该日期对应周期第 1 天，应用据此推算所有班次") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // 班次选择
            Column {
                Text("选择班次", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(config.shiftTypes) { st ->
                        FilterChip(
                            selected = selectedShiftId == st.id,
                            onClick = { selectedShiftId = st.id },
                            label = { Text(st.name) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor =
                                    ShiftPalette.of(st.colorIndex).copy(alpha = 0.22f),
                                selectedLabelColor = ShiftPalette.of(st.colorIndex)
                            )
                        )
                    }
                }
            }

            // 排布方式
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(
                    checked = applyToAll,
                    onCheckedChange = { applyToAll = it }
                )
                Spacer(Modifier.width(4.dp))
                Column {
                    Text("应用到全部格子", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (applyToAll) "所有天都设为当前选中的班次"
                        else "逐个点击格子单独设置",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 排布格子
            val display = pattern

            Column {
                Text(
                    "排布（共 ${display.size} 天）",
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(display.size) { i ->
                        val sid = display.getOrNull(i)
                        val st = config.shiftTypes.firstOrNull { it.id == sid }
                        val color = st?.let { ShiftPalette.of(it.colorIndex) } ?: Color.Gray
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        color.copy(alpha = if (st?.isRest == true) 0.25f else 1f)
                                    )
                                    .clickable {
                                        pattern = if (applyToAll) {
                                            List(display.size) { selectedShiftId }
                                        } else {
                                            pattern.toMutableList().also { p ->
                                                if (i < p.size) p[i] = selectedShiftId
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${i + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (st?.isRest == true) color else Color.White
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                st?.name ?: "-",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 当前排布摘要
            if (display.isNotEmpty()) {
                Text(
                    "当前：" + ScheduleEngine.describePattern(display, names),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    val len = lengthValue ?: return@Button
                    val newCycle = Cycle(
                        // 修改时保留原 id，新建时生成新 id
                        id = base.id.ifBlank { "cycle_${System.currentTimeMillis()}" },
                        name = nameText.trim().ifBlank { "未命名周期" },
                        pattern = pattern,
                        anchorDate = anchorDate.ifBlank { "2024-01-01" },
                        cycleLength = len
                    )
                    store.update { cfg ->
                        val exists = cfg.cycles.any { it.id == newCycle.id }
                        val cycles = if (exists) {
                            // 修改：替换原位置，保持列表顺序不变
                            cfg.cycles.map { if (it.id == newCycle.id) newCycle else it }
                        } else {
                            cfg.cycles + newCycle
                        }
                        cfg.copy(cycles = cycles, cycleId = newCycle.id)
                    }
                    logger?.log(
                        "Cycle",
                        if (initial == null) "新建周期 ${newCycle.name}"
                        else "修改周期 ${newCycle.name}"
                    )
                    onSaved()
                },
                enabled = lengthValid && display.isNotEmpty() && nameText.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (initial == null) "新建并启用" else "保存修改") }

            Spacer(Modifier.height(24.dp))
        }
    }
}
