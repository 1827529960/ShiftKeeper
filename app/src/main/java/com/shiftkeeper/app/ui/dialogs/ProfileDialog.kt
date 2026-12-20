package com.shiftkeeper.app.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.Position
import com.shiftkeeper.app.core.UserProfile

/**
 * 用户信息采集对话框。
 *
 * 首次安装或版本更新时弹出，**分两页**：
 * 1. 第一页：您怎么称呼 → 您的工号 → 选择当前职位
 * 2. 第二页：设置个人密码（只有首次注册才需要）
 *
 * 工号会随注册与上报带给服务端：账号栏显示工号，排班表也按工号匹配人。
 * 之后可随时修改称呼、工号与职位。
 */
@Composable
fun ProfileDialog(
    /** 已有资料，用于回填 */
    initial: UserProfile,
    /** 可选职位（服务端下发） */
    positions: List<Position>,
    /** 是否为首次强制填写（首次时不可跳过） */
    required: Boolean,
    /** 是否显示密码设置（首次填写时需要设密码） */
    showPassword: Boolean = false,
    /** 已有本地密码（改密码时回填提示用） */
    hasPassword: Boolean = false,
    /**
     * 仅选职位模式。
     *
     * 用于「检测到服务端且有可选职位，但当前用户还没有职位」时弹窗，
     * 只让用户挑职位，不重复问称呼、工号与密码。
     */
    positionsOnly: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (UserProfile, String?) -> Unit
) {
    var nameText by remember { mutableStateOf(initial.displayName) }
    var employeeText by remember { mutableStateOf(initial.employeeNo) }
    var positionId by remember { mutableStateOf(initial.positionId) }
    var nameError by remember { mutableStateOf(false) }

    // 密码
    var pwdText by remember { mutableStateOf("") }
    var pwd2Text by remember { mutableStateOf("") }
    var pwdError by remember { mutableStateOf("") }

    // 0 = 称呼/工号/职位，1 = 设置密码（只有首次注册才分两页）
    var step by remember { mutableStateOf(0) }
    val twoSteps = showPassword && !positionsOnly

    AlertDialog(
        onDismissRequest = { if (!required) onDismiss() },
        title = {
            Text(
                when {
                    positionsOnly -> "请选择您的职位"
                    twoSteps && step == 1 -> "设置个人密码"
                    required -> "初次见面，请填写信息"
                    else -> "修改我的信息"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!twoSteps || step == 0) {
                    if (!positionsOnly) {
                        OutlinedTextField(
                            value = nameText,
                            onValueChange = {
                                nameText = it
                                if (it.isNotBlank()) nameError = false
                            },
                            label = { Text("您怎么称呼") },
                            placeholder = { Text("如：张师傅") },
                            singleLine = true,
                            isError = nameError,
                            supportingText = if (nameError) {
                                { Text("请填写称呼") }
                            } else null,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = employeeText,
                            onValueChange = { employeeText = it },
                            label = { Text("您的工号") },
                            placeholder = { Text("如：A1234（账号与排班匹配用）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Text(
                        "选择您当前职位",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )

                    if (positions.isEmpty()) {
                        Text(
                            if (positionsOnly) {
                                "当前没有可选职位，请联系管理员在服务端添加。"
                            } else {
                                "服务端还没有设置职位，先按无职位使用即可，之后可随时修改。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        // 职位较多时用下拉式列表，横向排布避免过长
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            positions.forEach { pos ->
                                val selected = positionId == pos.id
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .selectable(
                                            selected = selected,
                                            onClick = { positionId = pos.id }
                                        )
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = if (selected)
                                            MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        pos.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected)
                                            FontWeight.Medium else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }

                // ===== 第二页：设置个人密码 =====
                if (twoSteps && step == 1) {
                    Text(
                        "用于防止他人使用你的手机查看排班信息。" +
                                "密码只在本机保存一份摘要，服务端也只收到摘要，不存明文。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))

                    OutlinedTextField(
                        value = pwdText,
                        onValueChange = { pwdText = it },
                        label = { Text("密码") },
                        placeholder = { Text("至少 4 位") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = pwdError.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pwd2Text,
                        onValueChange = { pwd2Text = it },
                        label = { Text("再输一次") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = pwdError.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (pwdError.isNotBlank()) {
                        Text(
                            pwdError,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                // 第一页：校验称呼与职位
                if ((!twoSteps || step == 0) && !positionsOnly && nameText.isBlank()) {
                    nameError = true
                    return@Button
                }
                if (positionsOnly && positionId.isBlank()) {
                    return@Button
                }
                // 首次注册：先翻到第二页设密码
                if (twoSteps && step == 0) {
                    step = 1
                    return@Button
                }
                // 密码校验
                var password: String? = null
                if (showPassword && !positionsOnly) {
                    when {
                        pwdText.length < 4 -> {
                            pwdError = "密码至少 4 位"
                            return@Button
                        }
                        pwdText != pwd2Text -> {
                            pwdError = "两次输入不一致"
                            return@Button
                        }
                        else -> {
                            pwdError = ""
                            password = pwdText
                        }
                    }
                }
                val chosen = positions.firstOrNull { it.id == positionId }
                onSave(
                    initial.copy(
                        displayName = if (positionsOnly) initial.displayName else nameText.trim(),
                        employeeNo = employeeText.trim(),
                        positionId = positionId,
                        positionName = chosen?.name ?: initial.positionName
                    ),
                    password
                )
            }) { Text(if (twoSteps && step == 0) "下一步" else "保存") }
        },
        dismissButton = {
            if (twoSteps && step == 1) {
                TextButton(onClick = { step = 0 }) { Text("上一步") }
            } else if (!required) {
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}
