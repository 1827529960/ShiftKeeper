package com.shiftkeeper.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.BackgroundGuide
import com.shiftkeeper.app.ui.components.SectionTitle
import com.shiftkeeper.app.ui.components.SettingsCard

/**
 * 常驻后台分区（设置页里的入口）。
 *
 * 详细说明放在三级页，这里只留：
 * - 右侧「去设置」按钮（跳系统设置）
 * - 「详细说明」入口（进三级页）
 */
@Composable
fun BackgroundGuideSection(
    /** 进入三级说明页 */
    onOpenDetail: () -> Unit
) {
    val context = LocalContext.current
    val guide = BackgroundGuide.currentGuide()

    SectionTitle("常驻后台")
    SettingsCard {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "允许后台运行",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "系统清理后台进程后提醒会不响",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = {
                BackgroundGuide.jumpToBackgroundSettings(context, guide)
            }) { Text("去设置") }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(onClick = onOpenDetail) { Text("详细说明") }
        }
    }
}
