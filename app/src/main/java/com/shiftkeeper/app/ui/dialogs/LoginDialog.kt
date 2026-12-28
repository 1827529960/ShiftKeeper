package com.shiftkeeper.app.ui.dialogs

import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 重新登录对话框（退出登录后用）。
 *
 * 只输入个人密码：密码摘要与本地保存的比对，连上服务端时再向服务端校验换回 token。
 */
@Composable
fun LoginDialog(
    /** 称呼，用于提示是哪个账号 */
    displayName: String,
    onDismiss: () -> Unit,
    /** 返回空串表示登录成功，否则返回错误提示 */
    onLogin: suspend (password: String) -> String
) {
    var pwd by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("登录") },
        text = {
            Column {
                Text(
                    "输入「${displayName.ifBlank { "本机用户" }}」的个人密码重新登录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = pwd,
                    onValueChange = {
                        pwd = it
                        if (error.isNotBlank()) error = ""
                    },
                    label = { Text("个人密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    isError = error.isNotBlank(),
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
            Button(
                enabled = !busy,
                onClick = {
                    when {
                        pwd.length < 4 -> error = "密码至少 4 位"
                        else -> {
                            busy = true
                            error = ""
                            scope.launch {
                                val msg = onLogin(pwd)
                                busy = false
                                if (msg.isBlank()) onDismiss() else error = msg
                            }
                        }
                    }
                }
            ) { Text(if (busy) "登录中…" else "登录") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        }
    )
}
