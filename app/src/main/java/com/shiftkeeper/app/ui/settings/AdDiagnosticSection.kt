package com.shiftkeeper.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AdManager
import com.shiftkeeper.app.core.BuiltInConfig
import com.shiftkeeper.app.ui.components.SectionTitle
import com.shiftkeeper.app.ui.components.SettingsCard

/**
 * 广告诊断面板。
 *
 * 用户在手机上看不到 logcat，所以这里把广告的关键状态直接显示出来：
 * SDK 是否初始化、隐私是否同意、各广告位上次请求结果、错误码。
 */
@Composable
fun AdDiagnosticSection() {
    // 每次进入页面刷新一次，让用户能看到最新一轮结果
    var tick by remember { mutableStateOf(0) }

    SectionTitle("广告诊断")
    SettingsCard {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { tick++ },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "查看广告加载状态",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "点此刷新",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = { tick++ }) { Text("刷新") }
        }

        Spacer(Modifier.height(8.dp))
        DiagRow("SDK 初始化", if (AdManager.Diag.sdkReady) "已就绪" else "未就绪",
            AdManager.Diag.sdkReady)
        DiagRow("隐私协议", if (AdManager.Diag.privacyAccepted) "已同意" else "未同意",
            AdManager.Diag.privacyAccepted)
        DiagRow("最近结果", AdManager.Diag.lastResult, AdManager.Diag.lastErrorCode == 0)

        if (AdManager.Diag.details.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            AdManager.Diag.details.forEach { (k, v) ->
                DiagRow(k, v, v.startsWith("成功"))
            }
        }

        Spacer(Modifier.height(10.dp))
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
            ),
            shape = RoundedCornerShape(10.dp)
        ) {
            Column(Modifier.padding(10.dp)) {
                Text(
                    "当前广告位",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "开屏 ${BuiltInConfig.AD_SLOT_SPLASH}\n" +
                            "信息流 ${BuiltInConfig.AD_SLOT_FEED}\n" +
                            "插屏 ${BuiltInConfig.AD_SLOT_INTERSTITIAL}\n" +
                            "Banner ${BuiltInConfig.AD_SLOT_BANNER}\n" +
                            "激励 ${BuiltInConfig.AD_SLOT_REWARD}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            "没有广告时的常见原因：\n" +
                    "· 1006 —— 没拿到设备标识（zid）。国产系统需允许本应用" +
                    "读取广告标识：设置 → 隐私与安全 → 广告服务 → 广告标识管理，" +
                    "把「倒班助手」打开\n" +
                    "· 1007 —— 友盟后台未开通媒体请求权限，联系友盟运营\n" +
                    "· 1009 —— 该广告位暂无广告库存，等一段时间再试\n" +
                    "· 1005/1003 —— 展示次数达到上限\n" +
                    "· splash bidding load timeout —— 开屏竞价超时，" +
                    "此时其它广告位通常仍能正常出\n\n" +
                    "问题解决后，把这里的「最近结果」发给我们即可定位。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 诊断面板里的一行 */
@Composable
private fun DiagRow(label: String, value: String, ok: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.labelSmall,
            color = if (ok) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.error
        )
    }
}
