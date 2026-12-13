package com.shiftkeeper.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.ApkInstaller
import com.shiftkeeper.app.core.GiteeClient
import com.shiftkeeper.app.core.VersionSpec

/**
 * 更新对话框。
 *
 * 独立成组件，主设置页只负责状态，下载安装的具体流程都在这里。
 */
@Composable
fun UpdateDialog(
    release: GiteeClient.ReleaseInfo,
    downloading: Boolean,
    downloadProgress: Int,
    onDismiss: () -> Unit,
    onDownload: () -> Unit
) {
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        title = { Text("发现新版本 ${release.tagName}") },
        text = {
            Column {
                if (release.body.isNotBlank()) {
                    Text(
                        release.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Text(
                    "当前版本：${VersionSpec.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (release.apkUrl.isBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "该版本未提供安装包，请前往 Gitee 页面手动下载。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (downloading) {
                    Spacer(Modifier.height(12.dp))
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
            }
        },
        confirmButton = {
            if (release.apkUrl.isNotBlank()) {
                Button(onClick = onDownload, enabled = !downloading) {
                    Text(if (downloading) "下载中…" else "下载并安装")
                }
            } else {
                Button(onClick = {
                    onDismiss()
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl))
                        )
                    }
                }) { Text("打开下载页") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !downloading) { Text("稍后") }
        }
    )
}
