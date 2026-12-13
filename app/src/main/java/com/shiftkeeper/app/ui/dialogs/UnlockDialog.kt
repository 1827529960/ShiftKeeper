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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/**
 * 解锁对话框。
 *
 * 用于两种场景：
 * - 退出登录后重新进入：输入密码解锁
 * - 忘记密码：点「忘记密码」看处理办法
 */
@Composable
fun UnlockDialog(
    /** 当前称呼 */
    displayName: String,
    /** 错误提示 */
    errorMessage: String = "",
    onDismiss: () -> Unit,
    onUnlock: (password: String) -> Unit,
    onForgotPassword: () -> Unit
) {
    var pwd by remember { mutableStateOf("") }
    var showForgot by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!showForgot) onDismiss() },
        title = { Text(if (showForgot) "忘记密码" else "解锁") },
        text = {
            if (showForgot) {
                Column {
                    Text(
                        "本应用不保存明文密码，忘记后无法自行找回。" +
                                "请按下面的办法处理：",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "1. 联系管理员（值班长）在服务端重置你的密码，" +
                                "重置后会生成一个临时密码。\n\n" +
                                "2. 拿到临时密码后，点「返回」重新输入即可登录，" +
                                "登录后请尽快在「我的信息 → 修改密码」里改成自己的密码。\n\n" +
                                "3. 如果你是管理员且无法登录，" +
                                "可以在服务端的管理页面直接重置密码。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column {
                    Text(
                        if (displayName.isNotBlank()) "请输入密码解锁 $displayName"
                        else "请输入密码",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pwd,
                        onValueChange = { pwd = it },
                        label = { Text("密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = errorMessage.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (errorMessage.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            errorMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (showForgot) {
                Button(onClick = { showForgot = false }) { Text("返回") }
            } else {
                Button(onClick = { onUnlock(pwd) }) { Text("解锁") }
            }
        },
        dismissButton = {
            if (!showForgot) {
                TextButton(onClick = onForgotPassword) { Text("忘记密码") }
            }
        }
    )
}
