package com.shiftkeeper.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.ui.components.SectionTitle
import com.shiftkeeper.app.ui.components.SettingsCard

/**
 * 我的信息分区。
 *
 * 展示称呼与职位，提供修改入口。
 * 用户也可以在这里直接切换职位（下拉列表来自服务端）。
 */
@Composable
fun ProfileSection(
    config: AppConfig,
    /** 是否已设置密码 */
    hasPassword: Boolean,
    /** 当前职位名（服务端下发时更准） */
    positionName: String,
    onEdit: () -> Unit,
    onChangePassword: () -> Unit,
    onLogout: () -> Unit,
    /** 进入管理员页（仅管理员可见） */
    onOpenAdmin: (() -> Unit)? = null,
    /** 是否已登录服务端（有 token） */
    loggedIn: Boolean = false,
    /** 是否主动退出过登录（显示「登录」入口） */
    signedOut: Boolean = false,
    onLogin: (() -> Unit)? = null
) {
    SectionTitle("我的信息")
    SettingsCard {
        // 管理员入口：只有服务端确认的管理员才看得到
        if (onOpenAdmin != null) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Text(
                    "管理员",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                androidx.compose.material3.TextButton(onClick = onOpenAdmin) {
                    Text("进入")
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // 名字、修改名称（铅笔）、修改密码 同一行
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    config.profile.displayName.ifBlank { "未填写称呼" },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    positionName.ifBlank { "未选择职位" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // 登录状态：退出登录后能一眼看到状态变化，不会像点了没反应
                Text(
                    when {
                        loggedIn -> "已登录服务端账号"
                        signedOut -> "已退出登录"
                        hasPassword -> "本地模式（未连接服务端）"
                        else -> "未设置密码"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (loggedIn) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // 修改名称（铅笔图标）
            IconButton(onClick = onEdit) {
                Icon(
                    Icons.Filled.Edit,
                    contentDescription = "修改名称",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            // 修改密码
            if (hasPassword) {
                TextButton(onClick = onChangePassword) { Text("修改密码") }
            }
            // 退出后显示「登录」，其余情况显示「退出登录」
            if (signedOut && hasPassword && onLogin != null) {
                TextButton(onClick = onLogin) { Text("登录") }
            } else if (hasPassword || loggedIn) {
                TextButton(onClick = onLogout) { Text("退出登录") }
            }
        }
    }
}
