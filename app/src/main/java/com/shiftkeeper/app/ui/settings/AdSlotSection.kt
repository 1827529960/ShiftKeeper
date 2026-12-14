package com.shiftkeeper.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AdSlots
import com.shiftkeeper.app.core.BuiltInConfig
import com.shiftkeeper.app.ui.components.SettingsCard

/**
 * 自定义广告位。
 *
 * 运营在友盟后台调整广告位（改类型、换 ID）后，
 * 用户可以自己在这里填新的 ID，不必等应用发版。
 * 留空表示沿用内置默认值。
 */
@Composable
fun AdSlotSection(
    slots: AdSlots,
    onSave: (AdSlots) -> Unit
) {
    var splash by remember(slots) { mutableStateOf(slots.splash) }
    var feed by remember(slots) { mutableStateOf(slots.feed) }
    var interstitial by remember(slots) { mutableStateOf(slots.interstitial) }
    var banner by remember(slots) { mutableStateOf(slots.banner) }

    SettingsCard {
        Text(
            "自定义广告位",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium
        )
        Text(
            "留空则用默认广告位。若友盟后台调整了广告位，" +
                    "在这里填新的 ID 就能立即生效。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(10.dp))
        AdSlotField("开屏", splash, BuiltInConfig.AD_SLOT_SPLASH) { splash = it }
        AdSlotField("信息流", feed, BuiltInConfig.AD_SLOT_FEED) { feed = it }
        AdSlotField("插屏", interstitial, BuiltInConfig.AD_SLOT_INTERSTITIAL) { interstitial = it }
        AdSlotField("Banner", banner, BuiltInConfig.AD_SLOT_BANNER) { banner = it }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                onSave(
                    AdSlots(
                        splash = splash.trim(),
                        feed = feed.trim(),
                        interstitial = interstitial.trim(),
                        banner = banner.trim(),
                        reward = slots.reward
                    )
                )
            }
        ) { Text("保存广告位") }
    }
}

/** 一个广告位输入框 */
@Composable
private fun AdSlotField(
    label: String,
    value: String,
    default: String,
    onChange: (String) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = { onChange(it.trim()) },
            label = { Text(label) },
            placeholder = { Text(default) },
            singleLine = true,
            supportingText = {
                Text(if (value.isBlank()) "默认 $default" else "自定义：$value")
            },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
    }
}
