package com.shiftkeeper.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 隐私政策与用户协议同意对话框。
 *
 * 友盟+ SDK 要求：用户同意隐私政策后才能正式初始化（提交授权结果），
 * 否则广告相关的数据采集不合规。
 */
@Composable
fun PrivacyDialog(
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { /* 不允许点击外部关闭，必须明确选择 */ },
        title = { Text("隐私政策与用户协议") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "欢迎使用倒班助手。请在使用前阅读并了解以下内容：",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "一、数据存储\n" +
                            "本应用无需登录，无账号体系。你的排班设置、提醒配置与日志" +
                            "全部保存在手机本机应用私有目录中，不会上传到任何服务器。" +
                            "卸载应用会一并清除这些数据。\n\n" +
                            "二、联网行为\n" +
                            "应用仅在以下三种情况联网：\n" +
                            "  1. 检查版本更新——读取内置 Gitee 仓库的 Release 信息\n" +
                            "  2. 提交反馈——向内置 Gitee 仓库提交 Issue\n" +
                            "  3. 加载广告——向广告平台请求广告素材\n\n" +
                            "三、广告\n" +
                            "应用接入友盟+广告 SDK。第三方广告 SDK 可能收集设备标识符、" +
                            "网络状态等必要信息用于广告投放与效果统计。" +
                            "你可以在「设置 → 数据与隐私」中关闭「个性化推荐」，" +
                            "关闭后广告不再使用设备标识符，只展示通用广告。\n\n" +
                            "四、权限说明\n" +
                            "通知权限：用于发送班次提醒\n" +
                            "闹钟权限：用于在息屏状态下准点提醒\n" +
                            "网络权限：用于检查更新、提交反馈与加载广告\n" +
                            "开机自启：用于重启后恢复提醒闹钟\n\n" +
                            "五、你的选择\n" +
                            "同意后，应用将初始化广告 SDK 并按需展示广告。\n" +
                            "你可以随时在「设置 → 一键重置」或「清除所有本地数据」中撤回。",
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
