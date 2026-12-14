package com.shiftkeeper.app.ui.admin

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.Perms
import com.shiftkeeper.app.core.Position
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 管理员页。
 *
 * 只有拥有对应权限的管理员能进（服务端也会再校验一次，客户端只是界面级显隐）。
 * 三块内容：
 * 1. 职位管理 —— 新建、修改、删除职位，并给职位分配权限
 * 2. 成员名单 —— 看各职位下有哪些人，调整成员的职位归属
 * 3. 重置密码 —— 给指定成员重置密码
 */
@Composable
fun AdminScreen(
    context: Context,
    endpoint: com.shiftkeeper.app.core.SyncClient.Endpoint?,
    token: String,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var positions by remember { mutableStateOf(listOf<Position>()) }
    var members by remember { mutableStateOf(listOf<AdminMember>()) }
    var message by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Position?>(null) }
    var creating by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf<AdminMember?>(null) }

    // 首次进入拉一次职位与成员
    remember(endpoint, token) {
        scope.launch {
            if (endpoint == null) {
                message = "还没有连上服务端"
                return@launch
            }
            val p = withContext(Dispatchers.IO) {
                AdminApi.fetchPositions(endpoint, token)
            }
            positions = p
            if (Perms.can(Perms.MEMBER_READ)) {
                val m = withContext(Dispatchers.IO) {
                    AdminApi.fetchMembers(endpoint, token)
                }
                members = m
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("返回") }
            Spacer(Modifier.height(8.dp))
            Text(
                "管理员",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium
            )
        }

        if (message.isNotBlank()) {
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        LazyColumn(Modifier.fillMaxWidth()) {
            item {
                SectionHead("职位管理")
            }
            if (positions.isEmpty()) {
                item {
                    Text(
                        "服务端还没有职位。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }
            items(positions) { pos ->
                AdminCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(pos.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "排序 ${pos.order} · " +
                                        if (pos.enabled) "启用" else "停用",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (Perms.can(Perms.POSITION_UPDATE)) {
                            TextButton(onClick = { editing = pos }) { Text("修改") }
                        }
                        if (Perms.can(Perms.POSITION_DELETE)) {
                            TextButton(onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        AdminApi.updatePosition(
                                            endpoint, token, "delete", pos.id, null, null
                                        )
                                    }
                                    positions = positions.filterNot { it.id == pos.id }
                                    message = "已删除职位「${pos.name}」"
                                }
                            }) { Text("删除") }
                        }
                    }
                }
            }
            if (Perms.can(Perms.POSITION_CREATE)) {
                item {
                    AdminCard {
                        Button(onClick = { creating = true }, Modifier.fillMaxWidth()) {
                            Text("新建职位")
                        }
                    }
                }
            }

            if (Perms.can(Perms.MEMBER_READ)) {
                item { SectionHead("成员名单") }
                if (members.isEmpty()) {
                    item {
                        Text(
                            "服务端还没有成员。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
                items(members) { m ->
                    AdminCard {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        m.displayName.ifBlank { "（未填称呼）" },
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        (m.positionName.ifBlank { "无职位" }) +
                                                if (m.isAdmin) " · 管理员" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (Perms.can(Perms.MEMBER_MOVE) && positions.isNotEmpty()) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            val newPos = positions.firstOrNull {
                                                it.id != m.positionId
                                            } ?: return@launch
                                            withContext(Dispatchers.IO) {
                                                AdminApi.moveMember(
                                                    endpoint, token, m.deviceId, newPos.id
                                                )
                                            }
                                            // 成员列表里的项是不可变的，替换整项
                                            members = members.map {
                                                if (it.deviceId == m.deviceId) {
                                                    it.copy(
                                                        positionId = newPos.id,
                                                        positionName = newPos.name
                                                    )
                                                } else it
                                            }
                                            message = "已把「${m.displayName}」调到「${newPos.name}」"
                                        }
                                    }) { Text("调职位") }
                                }
                                if (Perms.can(Perms.PROFILE_RESET_PWD)) {
                                    TextButton(onClick = { resetting = m }) { Text("重置密码") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 新建职位
    if (creating) {
        PositionEditorDialog(
            title = "新建职位",
            initial = null,
            onDismiss = { creating = false },
            onSave = { name, order, perms ->
                scope.launch {
                    val id = "p_${System.currentTimeMillis() % 100000}"
                    withContext(Dispatchers.IO) {
                        AdminApi.updatePosition(endpoint, token, "create", id, name, perms)
                    }
                    positions = positions + Position(
                        id = id, name = name, order = order, enabled = true
                    )
                    creating = false
                    message = "已新建职位「$name」"
                }
            }
        )
    }

    // 修改职位
    editing?.let { pos ->
        PositionEditorDialog(
            title = "修改职位",
            initial = pos,
            onDismiss = { editing = null },
            onSave = { name, order, perms ->
                scope.launch {
                    withContext(Dispatchers.IO) {
                        AdminApi.updatePosition(
                            endpoint, token, "update", pos.id, name, perms
                        )
                    }
                    positions = positions.map {
                        if (it.id == pos.id) it.copy(name = name, order = order) else it
                    }
                    editing = null
                    message = "已修改职位「$name」"
                }
            }
        )
    }

    // 重置密码
    resetting?.let { m ->
        ResetPasswordDialog(
            memberName = m.displayName.ifBlank { "该成员" },
            onDismiss = { resetting = null },
            onConfirm = { newPassword ->
                scope.launch {
                    val hash = com.shiftkeeper.app.core.PasswordHasher.sha256(newPassword)
                    withContext(Dispatchers.IO) {
                        AdminApi.resetPassword(endpoint, token, m.deviceId, hash)
                    }
                    resetting = null
                    message = "已重置「${m.displayName}」的密码"
                }
            }
        )
    }
}

/** 成员信息 */
data class AdminMember(
    val deviceId: String,
    val displayName: String,
    val positionId: String,
    val positionName: String,
    val isAdmin: Boolean
)

@Composable
private fun SectionHead(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)
    )
}

@Composable
private fun AdminCard(content: @Composable () -> Unit) {
    androidx.compose.material3.Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 1.dp
    ) {
        Column(Modifier.padding(12.dp)) { content() }
    }
}

/** 职位编辑对话框：名称 + 排序 + 勾权限 */
@Composable
private fun PositionEditorDialog(
    title: String,
    initial: Position?,
    onDismiss: () -> Unit,
    onSave: (String, Int, List<String>) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var order by remember { mutableStateOf(initial?.order?.toString() ?: "1") }
    var perms by remember { mutableStateOf(setOf<String>()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("职位名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = order,
                    onValueChange = { order = it.filter { c -> c.isDigit() } },
                    label = { Text("排序号（越小越靠前）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text("权限项", style = MaterialTheme.typography.bodyMedium)
                Perms.ALL.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = perms.contains(p),
                            onCheckedChange = { checked ->
                                perms = if (checked) perms + p else perms - p
                            }
                        )
                        Text(p, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        name.trim().ifBlank { "未命名职位" },
                        order.toIntOrNull() ?: 99,
                        perms.toList()
                    )
                },
                enabled = name.isNotBlank()
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 重置密码对话框 */
@Composable
private fun ResetPasswordDialog(
    memberName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var pwd by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重置「$memberName」的密码") },
        text = {
            Column {
                Text(
                    "为该成员设置一个新密码，成员下次登录时使用它。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = pwd,
                    onValueChange = { pwd = it; err = "" },
                    label = { Text("新密码（至少 4 位）") },
                    singleLine = true,
                    isError = err.isNotBlank(),
                    supportingText = if (err.isNotBlank()) {
                        { Text(err) }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                if (pwd.length < 4) {
                    err = "密码至少 4 位"
                } else {
                    onConfirm(pwd)
                }
            }) { Text("重置") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 管理端接口调用 */
object AdminApi {

    private const val TIMEOUT_MS = 8000

    fun fetchPositions(endpoint: com.shiftkeeper.app.core.SyncClient.Endpoint?, token: String): List<Position> {
        val body = get(endpoint, "/config", token)
        val arr = body.optJSONArray("positions") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Position(
                id = o.optString("id"),
                name = o.optString("name"),
                order = o.optInt("order", 0),
                enabled = o.optBoolean("enabled", true)
            )
        }
    }

    fun fetchMembers(endpoint: com.shiftkeeper.app.core.SyncClient.Endpoint?, token: String): List<AdminMember> {
        val body = get(endpoint, "/admin/members", token)
        val arr = body.optJSONArray("members") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            AdminMember(
                deviceId = o.optString("deviceId"),
                displayName = o.optString("displayName"),
                positionId = o.optString("positionId"),
                positionName = o.optString("positionName"),
                isAdmin = o.optBoolean("isAdmin", false)
            )
        }
    }

    fun updatePosition(
        endpoint: com.shiftkeeper.app.core.SyncClient.Endpoint?,
        token: String,
        action: String,
        id: String,
        name: String?,
        permissions: List<String>?
    ) {
        if (endpoint == null) return
        val json = JSONObject().apply {
            put("action", action)
            put("id", id)
            if (name != null) put("name", name)
            if (permissions != null) put("permissions", JSONArray(permissions))
        }
        post(endpoint, "/admin/positions", token, json)
    }

    fun moveMember(endpoint: com.shiftkeeper.app.core.SyncClient.Endpoint?, token: String, deviceId: String, positionId: String) {
        if (endpoint == null) return
        post(endpoint, "/admin/member-position", token, JSONObject().apply {
            put("deviceId", deviceId)
            put("positionId", positionId)
        })
    }

    fun resetPassword(endpoint: com.shiftkeeper.app.core.SyncClient.Endpoint?, token: String, deviceId: String, newHash: String) {
        if (endpoint == null) return
        post(endpoint, "/admin/reset-password", token, JSONObject().apply {
            put("deviceId", deviceId)
            put("newHash", newHash)
        })
    }

    private fun get(endpoint: com.shiftkeeper.app.core.SyncClient.Endpoint?, path: String, token: String): JSONObject {
        if (endpoint == null) return org.json.JSONObject()
        val conn = (java.net.URL("http://${endpoint.host}:${endpoint.port}$path").openConnection()
                as java.net.HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("X-Auth-Token", token)
        }
        return try {
            val text = (if (conn.responseCode in 200..299) conn.inputStream
            else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
            try { JSONObject(text) } catch (e: Exception) { JSONObject() }
        } finally {
            try { conn.disconnect() } catch (e: Exception) { }
        }
    }

    private fun post(
        endpoint: com.shiftkeeper.app.core.SyncClient.Endpoint?,
        path: String,
        token: String,
        body: JSONObject
    ) {
        if (endpoint == null) return
        val conn = (java.net.URL("http://${endpoint.host}:${endpoint.port}$path").openConnection()
                as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("X-Auth-Token", token)
        }
        try {
            conn.outputStream.use { os ->
                os.write(body.toString().toByteArray(Charsets.UTF_8))
            }
            conn.inputStream?.bufferedReader()?.use { r -> r.readText() }
        } finally {
            try { conn.disconnect() } catch (e: Exception) { }
        }
    }
}
