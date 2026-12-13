package com.shiftkeeper.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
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
import com.shiftkeeper.app.core.ShiftType
import com.shiftkeeper.app.ui.components.SettingsCard

/**
 * 班次时间编辑页（三级页）。
 *
 * 从设置页的「各班次时间」点某个班次进入，改完保存返回。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiftTimeEditorScreen(
    shift: ShiftType,
    onBack: () -> Unit,
    onSave: (ShiftType) -> Unit
) {
    val fixed = shift.kind == ShiftKind.REST
    var startText by remember(shift.id) { mutableStateOf(minuteToText(shift.startMinute)) }
    var endText by remember(shift.id) { mutableStateOf(minuteToText(shift.endMinute)) }

    val startValid = remember(startText) { parseMinute(startText) != null }
    val endValid = remember(endText) { parseMinute(endText) != null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${shift.name} · 时间设置") },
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
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SettingsCard {
                if (fixed) {
                    Text(
                        "「休息」不参与倒班计算，时间固定不可修改。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "设置「${shift.name}」的上下班时间。",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "结束时间早于开始时间表示跨天，比如夜班 20:00-08:00。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        OutlinedTextField(
                            value = startText,
                            onValueChange = { startText = it.filter { c -> c.isDigit() || c == ':' } },
                            label = { Text("开始时间") },
                            placeholder = { Text("08:00") },
                            singleLine = true,
                            isError = !startValid,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(10.dp))
                        OutlinedTextField(
                            value = endText,
                            onValueChange = { endText = it.filter { c -> c.isDigit() || c == ':' } },
                            label = { Text("结束时间") },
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

                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(
                            onClick = {
                                val s = parseMinute(startText) ?: return@Button
                                val e = parseMinute(endText) ?: return@Button
                                onSave(shift.copy(startMinute = s, endMinute = e))
                                onBack()
                            },
                            enabled = startValid && endValid
                        ) { Text("保存") }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}
