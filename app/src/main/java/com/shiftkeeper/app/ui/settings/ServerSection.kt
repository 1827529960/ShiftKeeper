package com.shiftkeeper.app.ui.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.core.SyncClient
import com.shiftkeeper.app.ui.components.HintText
import com.shiftkeeper.app.ui.components.SectionTitle
import com.shiftkeeper.app.ui.components.SettingsCard
import kotlinx.coroutines.launch

/**
 * 服务端连接分区：手动填写服务端地址与端口。
 *
 * 默认走局域网 UDP 自动发现；只有自动发现不了（路由器隔离广播、跨网段等）
 * 才需要在这里手动指定。地址与端口分成两个输入栏，端口默认 45679。
 */
@Composable
fun ServerSection(
    config: AppConfig,
    /** 保存并立即尝试连接；返回给用户看的结果文案 */
    onSave: suspend (host: String, port: Int) -> String
) {
    // 从已保存的 knownServer（host:port）拆出两个输入栏的初值
    val savedHost = config.knownServer.substringBefore(":")
    val savedPort = config.knownServer.substringAfter(":", "")
        .ifBlank { SyncClient.DEFAULT_HTTP_PORT.toString() }
    var host by remember(config.knownServer) { mutableStateOf(savedHost) }
    var port by remember(config.knownServer) { mutableStateOf(savedPort) }
    var hostError by remember { mutableStateOf("") }
    var portError by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    SectionTitle("服务端连接")
    SettingsCard {
        HintText(
            if (config.knownServerAuto && config.knownServer.isNotBlank()) {
                "已与服务端握手成功，下面的地址与端口已自动配置；也可以手动改成别的服务端，保存后固定为手动配置。"
            } else {
                "手机与电脑在同一局域网时会自动发现服务端，握手成功后地址与端口会自动填好，一般不用手填。自动发现不了时（如路由器隔离广播）在这里手动填写服务端地址与端口。"
            }
        )

        OutlinedTextField(
            value = host,
            onValueChange = {
                host = it
                if (hostError.isNotBlank()) hostError = ""
            },
            label = { Text("服务端地址") },
            placeholder = { Text("如 192.168.2.9") },
            singleLine = true,
            isError = hostError.isNotBlank(),
            supportingText = {
                Text(hostError.ifBlank { "握手成功后自动填入；留空则自动发现" })
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = port,
            onValueChange = {
                port = it.filter { c -> c.isDigit() }.take(5)
                if (portError.isNotBlank()) portError = ""
            },
            label = { Text("端口号") },
            placeholder = { Text(SyncClient.DEFAULT_HTTP_PORT.toString()) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = portError.isNotBlank(),
            supportingText = {
                Text(portError.ifBlank { "默认 ${SyncClient.DEFAULT_HTTP_PORT}" })
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                enabled = !busy,
                onClick = {
                    // 容忍从浏览器/文档里复制来的写法：http:// 前缀、结尾斜杠、
                    // 甚至把端口一起写在地址里（192.168.2.9:45679）
                    var h = host.trim()
                        .removePrefix("http://")
                        .removePrefix("https://")
                        .trimEnd('/')
                    var pText = port.trim()
                    if (h.contains(":")) {
                        val parts = h.split(":")
                        h = parts[0].trim()
                        if (parts.size > 1 && parts[1].isNotBlank()) pText = parts[1].trim()
                    }
                    host = h
                    port = pText

                    hostError = ""
                    portError = ""
                    if (h.isNotBlank() && !h.matches(Regex("^[A-Za-z0-9][A-Za-z0-9.\\-]*$"))) {
                        hostError = "地址格式不对，请填 IP（如 192.168.2.9）或主机名"
                        return@Button
                    }
                    var p = SyncClient.DEFAULT_HTTP_PORT
                    if (h.isNotBlank()) {
                        val parsed = pText.toIntOrNull()
                        if (parsed == null || parsed !in 1..65535) {
                            portError = "端口号需在 1 - 65535 之间"
                            return@Button
                        }
                        p = parsed
                    }
                    busy = true
                    status = ""
                    scope.launch {
                        status = try {
                            onSave(h, p)
                        } catch (e: Exception) {
                            "保存失败：${e.message ?: "未知错误"}"
                        }
                        busy = false
                    }
                }
            ) {
                Text(if (busy) "连接中…" else "保存并连接")
            }
        }

        if (status.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                status,
                style = MaterialTheme.typography.labelMedium,
                color = if (status.startsWith("连接成功")) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.error
            )
        }
    }
}
