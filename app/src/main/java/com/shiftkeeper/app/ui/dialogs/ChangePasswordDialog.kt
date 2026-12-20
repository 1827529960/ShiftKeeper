package com.shiftkeeper.app.ui.dialogs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/**
 * 修改密码对话框。
 */
@Composable
fun ChangePasswordDialog(
    /** 是否提供「退出登录」入口 */
    showLogout: Boolean = false,
    /** 点「检查更新」时回调；为 null 不显示该入口 */
    onCheckUpdate: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: (oldPassword: String, newPassword: String) -> Unit,
    onLogout: () -> Unit = {}
) {
    var oldText by remember { mutableStateOf("") }
    var newText by remember { mutableStateOf("") }
    var confirmText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改密码") },
        text = {
            Column {
                Text(
                    "密码只保存摘要，明文不会写入手机或上传。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = oldText,
                    onValueChange = { oldText = it },
                    label = { Text("当前密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newText,
                    onValueChange = { newText = it },
                    label = { Text("新密码") },
                    supportingText = { Text("至少 4 位") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = confirmText,
                    onValueChange = { confirmText = it },
                    label = { Text("再输一次") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        error,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                when {
                    oldText.isBlank() -> error = "请输入当前密码"
                    newText.length < 4 -> error = "新密码至少 4 位"
                    newText != confirmText -> error = "两次输入不一致"
                    else -> {
                        error = ""
                        onConfirm(oldText, newText)
                    }
                }
            }) { Text("确定") }
        },
        dismissButton = {
            // 「检查更新」放在「退出登录」上方：和客户端其它地方一样，随时能手动查
            Column {
                if (onCheckUpdate != null) {
                    TextButton(onClick = onCheckUpdate) { Text("检查更新") }
                }
                Row {
                    if (showLogout) {
                        TextButton(onClick = onLogout) { Text("退出登录") }
                    }
                    TextButton(onClick = onDismiss) { Text("取消") }
                }
            }
        }
    )
}
