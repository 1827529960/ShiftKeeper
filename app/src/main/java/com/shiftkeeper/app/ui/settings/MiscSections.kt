package com.shiftkeeper.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AppLogger
import com.shiftkeeper.app.core.VersionSpec
import com.shiftkeeper.app.ui.components.SectionTitle
import com.shiftkeeper.app.ui.components.SettingSwitch
import com.shiftkeeper.app.ui.components.SettingsCard
import com.shiftkeeper.app.ui.components.SettingsDivider

/**
 * 更新与反馈分区。
 *
 * 说明文字已移到「操作说明」页，这里只保留可操作元素。
 */
@Composable
fun UpdateSection(
    joinBeta: Boolean,
    onJoinBetaChange: (Boolean) -> Unit,
    onCheckNow: () -> Unit,
    checking: Boolean,
    statusMessage: String,
    downloading: Boolean,
    downloadProgress: Int,
    onSendFeedback: () -> Unit,
    onCopyLog: () -> Unit,
    logger: AppLogger
) {
    SectionTitle("更新与反馈")
    SettingsCard {
        // 自动检查更新强制开启，不提供关闭入口；
        // 「检查更新」按钮就放在原开关的位置
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "自动检查更新",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    "每日检查一次，发现更新自动提醒",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(onClick = onCheckNow, enabled = !checking) {
                Text(if (checking) "检查中…" else "检查更新")
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Checkbox(
                checked = joinBeta,
                onCheckedChange = onJoinBetaChange
            )
            Spacer(Modifier.width(4.dp))
            Column {
                Text("加入内测", style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (joinBeta) {
                        "已开启，会收到全部测试版本"
                    } else {
                        "开启后每个版本都会收到更新"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (statusMessage.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (downloading) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { downloadProgress / 100f },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "已下载 $downloadProgress%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SettingsDivider()

        Row {
            Button(onClick = onSendFeedback) { Text("发邮件反馈") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onCopyLog) { Text("复制日志") }
        }
    }
}

/**
 * 数据与隐私分区。
 */
@Composable
fun PrivacySection(
    personalizedAds: Boolean,
    onPersonalizedChange: (Boolean) -> Unit,
    onClearAll: () -> Unit,
    onClearLog: () -> Unit
) {
    SectionTitle("数据与隐私")
    SettingsCard {
        SettingSwitch(
            title = "个性化推荐",
            subtitle = "关闭后不再使用设备标识符",
            checked = personalizedAds,
            onChange = onPersonalizedChange
        )

        Spacer(Modifier.height(10.dp))
        Row {
            OutlinedButton(onClick = onClearAll) { Text("清除所有本地数据") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onClearLog) { Text("清空日志") }
        }
    }
}

/**
 * 关于分区。
 */
@Composable
fun AboutSection(
    onOpenHelp: () -> Unit,
    onReset: () -> Unit
) {
    SectionTitle("关于")
    SettingsCard {
        Text(
            "倒班助手 v${VersionSpec.VERSION_NAME}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
        )
        Spacer(Modifier.height(10.dp))
        Row {
            Button(onClick = onOpenHelp) { Text("操作说明") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onReset) { Text("一键重置") }
        }
    }
}
