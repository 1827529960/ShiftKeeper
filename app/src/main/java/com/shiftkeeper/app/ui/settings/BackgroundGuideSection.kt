package com.shiftkeeper.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.BackgroundGuide
import com.shiftkeeper.app.ui.components.SectionTitle
import com.shiftkeeper.app.ui.components.SettingsCard
import com.shiftkeeper.app.ui.components.SettingsDivider

/**
 * 常驻后台说明分区。
 *
 * 国内厂商 ROM 会清理后台进程，导致提醒不响。
 * 这里按当前手机品牌给出设置路径，并支持一键跳转。
 */
@Composable
fun BackgroundGuideSection() {
    val context = LocalContext.current
    val guide = remember { BackgroundGuide.currentGuide() }

    SectionTitle("常驻后台")
    SettingsCard {
        Text(
            "手机息屏或长时间不打开应用时，系统可能清理后台进程，导致提醒延迟甚至不响。" +
                    "开启下面这些设置后，闹钟才能准点响。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(10.dp))

        // 当前设备品牌
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "当前手机",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Text(
                guide.brand,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(Modifier.height(6.dp))
        guide.paths.forEach { path ->
            Text(
                "· $path",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 2.dp)
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = {
                if (!BackgroundGuide.jumpToBackgroundSettings(context)) {
                    BackgroundGuide.jumpToAppDetails(context)
                }
            }) { Text("去设置") }

            OutlinedButton(onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(guide.helpUrl))
                    )
                }
            }) { Text("官方说明") }
        }

        SettingsDivider()

        // 其他品牌的路径，方便用户对照
        Text(
            "其他品牌怎么设",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(4.dp))
        BackgroundGuide.ALL.forEach { g ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(g.helpUrl))
                            )
                        }
                    }
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    g.brand,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    g.paths.firstOrNull() ?: "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
