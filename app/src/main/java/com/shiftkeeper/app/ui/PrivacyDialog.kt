package com.shiftkeeper.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 隐私政策与用户协议同意对话框（首次启动弹出）。
 *
 * 文案与本应用的实际行为保持一致：不接任何第三方 SDK，数据只在本机与班组局域网服务端之间流转。
 */
@Composable
fun PrivacyDialog(
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { /* 不允许点外面关掉，必须明确选一个 */ },
        title = { Text("隐私政策与用户协议") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "欢迎使用倒班助手。开始前先说明一下数据是怎么处理的：",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "一、数据存在哪\n" +
                        "排班、提醒设置与运行日志都保存在这台手机上。你填的称呼、工号和职位，" +
                        "只用于和你班组的服务端对应起来（同步排班、生成发给你的提醒）。\n\n" +
                        "二、联网只发生在这几件事\n" +
                        "  1. 局域网同步：手机连上你班组的服务端（UDP 发现 + HTTP），数据只走局域网\n" +
                        "  2. 检查更新：读取 Gitee 仓库上的版本号，不携带任何个人信息\n" +
                        "  3. 提交反馈：由你亲手用邮件客户端发出，App 不会自动上传\n\n" +
                        "三、不接第三方 SDK\n" +
                        "没有广告、统计和第三方推送 SDK，不收集设备标识，也不向任何第三方上传数据。" +
                        "班次提醒全部在这台手机上本地排定、本地响铃。\n\n" +
                        "四、需要的权限\n" +
                        "通知 / 闹钟：到点发提醒（含息屏响铃）\n" +
                        "开机自启：重启手机后恢复提醒闹钟\n" +
                        "网络：局域网同步与检查更新\n\n" +
                        "五、随时可以撤回\n" +
                        "「设置 → 数据与隐私 → 清除所有本地数据」可以删掉这台手机上的全部数据；" +
                        "卸载应用也会一并清除。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = onAccept) { Text("同意并继续") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDecline) { Text("仅使用基础功能") }
        }
    )
}
