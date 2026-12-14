# 倒班助手 · 服务端对接文档

> 版本：1.0　　对应客户端：倒班助手 0.0.1.7 及以后
> 用途：本文档供**服务端开发者**实现与手机端配套的排班配置服务。

---

## 一、总体架构

手机端与服务端在**同一个局域网**内通信，不需要公网、不需要账号系统。

```
   手机端（Android App）                    服务端（局域网内一台机器）
   ┌──────────────────────┐                ┌──────────────────────────┐
   │ 1. UDP 广播探测       │  ──────────▶  │ UDP 监听 45678           │
   │    SK_DISCOVER:<site> │                │  收到后单播应答          │
   │                       │  ◀──────────  │  SK_ANNOUNCE:<host>:...  │
   │ 2. HTTP GET /config   │  ──────────▶  │ 返回排班配置 JSON        │
   │ 3. HTTP POST /report  │  ──────────▶  │ 接收称呼与职位           │
   └──────────────────────┘                └──────────────────────────┘
```

**手机端行为**：
- App 启动后 8 秒开始第一次探测，之后每 **5 分钟**探测一次
- 发现服务端后，每 **10 分钟**上报一次用户信息
- 每次拉取配置都比对 `version`，**只有服务端版本号变大时才更新本地排班表**
- 全程在后台静默进行，用户界面**不显示**任何同步相关内容

**换场站的做法**：用户在「设置 → 清除所有本地数据」清空，手机端会重新采集称呼，
并接入新场站的服务端。

---

## 二、发现协议（UDP）

### 2.1 手机端 → 服务端：广播探测

手机端向广播地址 `255.255.255.255` 以及本机各网卡的定向广播地址发送：

| 项 | 值 |
|---|---|
| 目标端口 | `45678` (UDP) |
| 载荷 | UTF-8 字符串，格式 `SK_DISCOVER:<siteId>` |
| 示例 | `SK_DISCOVER:default` |

- `siteId`：站点标识，默认 `default`。多场站部署时服务端可用它区分应答哪个场站。
  客户端当前写死在 `SyncClient.siteId`，服务端如需多场站请自行扩展。

### 2.2 服务端 → 手机端：单播应答

服务端收到探测后，**向数据包的来源地址**发送单播应答（不要广播，避免多机互相干扰）：

| 项 | 值 |
|---|---|
| 目标端口 | 客户端的临时端口（即数据包的来源端口） |
| 载荷 | UTF-8 字符串，格式 `SK_ANNOUNCE:<host>:<httpPort>:<siteId>:<version>` |

示例：

```
SK_ANNOUNCE:192.168.1.50:45679:default:12
```

| 字段 | 说明 |
|---|---|
| `host` | 服务端 IP，**必须是手机能访问到的地址**（不能填 0.0.0.0） |
| `httpPort` | HTTP 接口端口，默认 `45679` |
| `siteId` | 站点标识，原样回传 |
| `version` | 当前配置版本号，手机端仅作展示，服务端以 `/config` 返回的为准 |

### 2.3 服务端实现要点

- 用 UDP 监听 `45678`，**允许广播**（socket 需要 `SO_BROADCAST`）
- 应答用**单播**回发到请求来源的 `IP:port`
- 不要在应答里附加额外内容，严格按上述格式，方便客户端解析
- 客户端只等待 3 秒，请**及时应答**

---

## 三、HTTP 接口

服务地址：`http://<host>:<httpPort>`

请求与响应均为 `application/json; charset=utf-8`。

### 3.1 `GET /config` —— 拉取配置

手机端在发现服务端后调用此接口获取完整配置。

**响应体**：

```json
{
  "version": 12,
  "timestamp": 1767225600000,
  "schedule": {
    "cycleId": "c_2026_01",
    "cycleName": "两班两倒",
    "cycleLength": 4,
    "anchorDate": "2026-01-05",
    "pattern": ["day", "day", "rest", "rest"],
    "shifts": [
      { "id": "day",  "name": "白班", "kind": "DAY",        "startMinute": 480, "endMinute": 1200, "colorIndex": 0 },
      { "id": "night","name": "夜班", "kind": "NIGHT",      "startMinute": 1200,"endMinute": 480,  "colorIndex": 1 },
      { "id": "rest", "name": "休息", "kind": "REST",       "startMinute": 0,   "endMinute": 0,    "colorIndex": 2 },
      { "id": "maint","name": "检修", "kind": "MAINTENANCE","startMinute": 480, "endMinute": 1020, "colorIndex": 3 }
    ]
  },
  "positions": [
    { "id": "p_leader",   "name": "值长",         "order": 1, "enabled": true },
    { "id": "p_operator", "name": "运行值班员",   "order": 2, "enabled": true },
    { "id": "p_roamer",   "name": "巡检员",       "order": 3, "enabled": false }
  ]
}
```

#### 字段说明

**顶层**

| 字段 | 类型 | 说明 |
|---|---|---|
| `version` | number | **配置版本号**。手机端只在发现它**大于**本地记录的版本时才更新。排班表或职位有变化时务必递增 |
| `timestamp` | number | 服务端生成时间戳（毫秒），仅作记录 |
| `schedule` | object \| null | 排班配置；为 null 表示不下发排班（手机端保持本地不变） |
| `positions` | array | 职位列表，由值班长维护，见 §3.3 |

**`schedule`**

| 字段 | 类型 | 说明 |
|---|---|---|
| `cycleId` | string | 周期唯一标识，随配置变化时也应变化 |
| `cycleName` | string | 周期名称，显示在手机端周期列表 |
| `cycleLength` | number | 周期天数（天），1–366 |
| `anchorDate` | string | **周期第 0 天**对应的公历日期，格式 `yyyy-MM-dd`。手机端据此推算所有日期的班次 |
| `pattern` | string[] | 周期内每天的班次 id 数组，**长度必须等于 `cycleLength`** |
| `shifts` | object[] | 班次定义表，`pattern` 里引用的 id 都要在这里有对应项 |

**`schedule.shifts[]`**

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | string | 班次 id，`pattern` 里引用的值 |
| `name` | string | 显示名，如「白班」 |
| `kind` | string | `DAY` / `NIGHT` / `REST` / `MAINTENANCE`，**必须大写** |
| `startMinute` | number | 开始时间，自当天 0 点起的分钟数。8:00 → `480` |
| `endMinute` | number | 结束时间，自当天 0 点起的分钟数。20:00 → `1200` |
| `colorIndex` | number | 配色索引 `0`–`3`：0 白班蓝、1 夜班紫、2 休息灰、3 检修青 |

> **跨天班次**：`startMinute > endMinute` 表示跨到次日。例如夜班 20:00–8:00
> 写 `startMinute: 1200, endMinute: 480`，手机端会自动按次日处理。

**`positions[]`**

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | string | 职位 id，手机端上报时回传这个值 |
| `name` | string | 职位名称，显示给用户选择 |
| `order` | number | 排序号，越小越靠前 |
| `enabled` | boolean | 是否可选。`false` 表示该职位已停用（保留历史记录但不再展示） |

### 3.2 `POST /report` —— 上报用户信息

手机端在发现服务端后定时调用，把用户的称呼与职位上报。

**请求体**：

```json
{
  "deviceId": "a1b2c3d4e5f6a7b8",
  "displayName": "张师傅",
  "positionId": "p_operator",
  "positionName": "运行值班员",
  "appVersion": "0.0.1.7",
  "timestamp": 1767225600000
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| `deviceId` | string | 手机端首次启动时生成并持久化的 16 位随机串，服务端据此标识设备 |
| `displayName` | string | 用户填写的称呼 |
| `positionId` | string | 用户选择的职位 id，可为空串 |
| `positionName` | string | 用户选择的职位名称，可为空串 |
| `appVersion` | string | 客户端版本号 |
| `timestamp` | number | 上报时刻（毫秒） |

**响应体**：

```json
{
  "accepted": true,
  "configVersion": 12,
  "positions": [
    { "id": "p_leader",   "name": "值长",       "order": 1, "enabled": true },
    { "id": "p_operator", "name": "运行值班员", "order": 2, "enabled": true }
  ],
  "message": ""
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| `accepted` | boolean | 是否接受本次上报。`false` 时手机端会保留本地数据不动 |
| `configVersion` | number | 服务端当前配置版本。手机端据此判断是否需要再拉一次 `/config` |
| `positions` | array | **可选**，服务端可在此下发最新职位列表。手机端收到且与本地不同时会立即更新本地职位表 |
| `message` | string | 提示信息，仅记录在日志里 |

> **职位列表的两个下发通道**：既可以在 `/config` 里下发，也可以在 `/report`
> 的响应里下发。**值班长修改职位后，推荐在 `/report` 响应里下发**——这样用户
> 每次上报都会拿到最新职位，改完职位后最多 10 分钟内所有人手机上的列表都会更新。

### 3.3 职位管理（值班长侧）

职位由**值班长在服务端维护**，服务端负责：
1. 提供管理界面（增删改职位，设置名称、排序、启用状态）
2. 通过 `/config` 或 `/report` 响应把职位列表下发给手机端

手机端**不提供职位编辑功能**，只负责展示与选择。

---

## 三点五、认证接口（0.0.1.9 起）

> 完整的权限体系设计见 `PERMISSIONS.md`。客户端**不含任何密码**，
> 初始密码由服务端持有。

### 3.5.1 `POST /auth/register` —— 首次注册

手机端首次设置密码时调用。密码在客户端算成 SHA-256 后上报，**服务端只存摘要**。

**请求体**：

```json
{
  "deviceId": "a1b2c3d4e5f6a7b8",
  "displayName": "张师傅",
  "positionId": "p_operator",
  "passwordHash": "8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92",
  "appVersion": "0.0.1.9",
  "timestamp": 1767225600000
}
```

**响应体**：

```json
{
  "ok": true,
  "message": "",
  "account": {
    "token": "3f7a1c9e2b8d4f6a0c5e9b3d1f7a2c8e",
    "userId": "u_1024",
    "role": "operator",
    "permissions": ["schedule:read", "schedule:sync", "reminder:personal", "profile:self", "app:update", "app:feedback"],
    "mustChangePassword": false
  },
  "positions": [
    { "id": "admin",    "name": "管理员",     "order": 1, "enabled": true },
    { "id": "leader",   "name": "值班长",     "order": 2, "enabled": true },
    { "id": "operator", "name": "运行值班员", "order": 3, "enabled": true }
  ]
}
```

**服务端处理逻辑**：

1. 查 `deviceId` 是否已注册
2. 已注册 → 比对 `passwordHash`；一致则签发 token，不一致返回 `ok: false`
3. 未注册 → 创建账号
   - 若该 `passwordHash` 等于管理员初始密码的摘要 → 授予 `admin` 角色
   - 否则 → 授予 `positionId` 对应的职位角色
4. 返回 token、角色、权限清单、职位列表

### 3.5.2 `POST /auth/login` —— 用密码登录

请求体同注册。用于换设备、退出后重新登录。

### 3.5.3 `POST /auth/password` —— 修改密码

**请求体**：

```json
{
  "deviceId": "a1b2c3d4e5f6a7b8",
  "oldHash": "8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92",
  "newHash": "5e884898da28047151d0e56f8dc6292773603d0d6aabbdd62a11ef721d1542d8"
}
```

**响应体**：同注册（会换发新 token）。

服务端校验 `oldHash` 是否匹配，匹配则更新为 `newHash` 并换发 token。

### 3.5.4 token 传递方式

已登录的请求带 `X-Auth-Token` 头：

```
GET  /config    Header: X-Auth-Token: <token>
POST /report    Header: X-Auth-Token: <token>
```

**服务端务必校验**：

| 情况 | 返回 |
|---|---|
| token 缺失或无效 | `401 {"message":"登录失效"}` |
| token 过期 | `401 {"message":"登录已过期，请重新登录"}` |
| 权限不足 | `403 {"message":"没有权限"}` |

客户端收到 401 会清除本地登录态并弹出密码输入框。

### 3.5.5 职位只有管理员内置

**客户端只内置「管理员」一个职位**（`DEFAULT_POSITIONS`），其余职位
（值班长、运行值班员、巡检员等）**全部由管理员在服务端创建和维护**。

服务端必须提供职位管理能力：

| 操作 | 说明 |
|---|---|
| 新建职位 | 填名称、排序、勾选权限项 |
| 修改职位 | 改名称、排序、启用状态、权限项 |
| 删除职位 | 下线该职位（成员改为其他职位） |
| 分配权限 | 给职位勾选权限项（见 PERMISSIONS.md 的 24 项） |
| 调整成员 | 把某人从 A 职位调到 B 职位 |

职位列表通过 `/config` 或 `/report` 响应下发给客户端。

**管理员是超级权限**，默认拥有全部 24 项权限，包括：

- `profile:reset_pwd` —— **给指定用户重置密码**（管理员专属）
- `position:create` / `position:update` / `position:delete` / `position:assign`
- `member:move` —— 调整成员职位归属
- `system:service` —— 管理服务端本身

### 3.5.6 服务端只需保存两项

服务端**每个用户只保存两项**：

| 字段 | 说明 |
|---|---|
| `displayName` | 称呼 |
| `passwordHash` | 密码的 SHA-256 摘要（64 位十六进制） |

其余都是可选的辅助信息：`deviceId`（用于识别设备）、
`positionId`（职位归属）、`lastSeenAt`（最后活跃时间）。

**名称与密码摘要同时保存到用户自己的手机上**（见 §3.5.7），
所以服务端不是唯一副本 —— 但服务端这份用于跨设备同步与管理员重置。

### 3.5.7 客户端本地保存

客户端在手机本地保存：

| 内容 | 位置 | 说明 |
|---|---|---|
| 称呼 | 配置文件 | 明文，用于显示 |
| 密码摘要 | `SharedPreferences(sk_auth)` | SHA-256，明文不落盘 |
| 会话令牌 | `SharedPreferences(sk_auth)` | 服务端签发 |

卸载应用即全部清除。

### 3.5.8 管理员重置他人密码

管理员在服务端重置用户密码后，把新密码的摘要写回该用户账号即可。
用户下次在手机上登录时，输入新密码即可通过校验。

**重置流程**（服务端实现）：

1. 管理员选定用户 → 生成临时密码（建议随机 8 位）
2. 存储 `sha256(临时密码)` 到该用户账号，标记 `mustChangePassword = true`
3. 把临时密码告知用户（线下或站内消息）
4. 用户在手机输入临时密码 → `/auth/login` 校验通过 → 拿到 token
5. 客户端收到 `mustChangePassword: true` 时应提示用户尽快改密

> **客户端不提供「忘记密码」自助找回**。用户忘记密码只能联系管理员重置，
> 重置后拿新密码在解锁框输入即可。
>
> 客户端退出登录时**保留本地密码摘要**，只清除 token。
> 这样用户重新进入时输入新密码即可解锁；
> 若密码已被重置，旧摘要不匹配，客户端会提示「请联网后再试」。

### 3.5.9 管理员初始密码

- **服务端预置**管理员账号，密码 `123456`，只存 SHA-256 摘要
- **客户端 APK 内不含任何密码**
- 初始密码通过线下方式告知，第一个用它登录的人获得管理员角色
- 管理员首次登录后服务端应返回 `mustChangePassword: true`，客户端会强制提示改密

### 3.5.10 离线降级

服务端不可达时，客户端会**降级为本地登录**：

- 本地保存密码摘要，用于离线自动登录
- 离线期间可正常使用本地功能
- 联网后自动补注册/同步

因此服务端返回 401 时请不要返回 5xx，否则客户端会当成「网络故障」而降级。

---

## 四、版本号与更新判定

手机端的更新逻辑：

```
拉到 /config → 若 remote.version > 本地 remoteVersion → 应用新配置
             → 否则认为已是最新，不动本地
```

**服务端必须遵守**：
- 每次排班表或职位列表有实质变化，**`version` 必须递增**
- `version` 只增不减，回退会导致手机端不再更新
- 建议用一个自增整数或时间戳（秒级）作为 version

---

## 五、客户端的容错行为

| 情况 | 手机端行为 |
|---|---|
| 局域网里没有服务端 | 静默跳过，不打扰用户，不报错 |
| 服务端关机 / 网络不通 | 静默失败，等下一个探测周期 |
| `/config` 返回非法 JSON | 静默失败，保留本地配置 |
| `version` 没变 | 不更新，避免无谓的写入与闹钟重排 |
| 服务端下发的 `pattern` 长度与 `cycleLength` 不符 | **以 `pattern` 实际长度为准**排班，不会崩溃 |

---

## 六、参考服务端实现（Python）

```python
#!/usr/bin/env python3
"""倒班助手服务端参考实现（单文件，零依赖）。"""
import json, socket, threading
from http.server import BaseHTTPRequestHandler, HTTPServer

UDP_PORT = 45678
HTTP_PORT = 45679

# ---------- 配置存储 ----------
CONFIG = {
    "version": 1,
    "timestamp": 0,
    "schedule": {
        "cycleId": "c_2026_01",
        "cycleName": "两班两倒",
        "cycleLength": 4,
        "anchorDate": "2026-01-05",
        "pattern": ["day", "day", "rest", "rest"],
        "shifts": [
            {"id": "day",   "name": "白班", "kind": "DAY",         "startMinute": 480,  "endMinute": 1200, "colorIndex": 0},
            {"id": "night", "name": "夜班", "kind": "NIGHT",       "startMinute": 1200, "endMinute": 480,  "colorIndex": 1},
            {"id": "rest",  "name": "休息", "kind": "REST",        "startMinute": 0,    "endMinute": 0,    "colorIndex": 2},
        ],
    },
    "positions": [
        {"id": "p_leader",   "name": "值长",       "order": 1, "enabled": True},
        {"id": "p_operator", "name": "运行值班员", "order": 2, "enabled": True},
    ],
}
REPORTS = {}   # deviceId -> 上报内容


def bump_version():
    CONFIG["version"] += 1
    CONFIG["timestamp"] = int(__import__("time").time() * 1000)
    return CONFIG["version"]


# ---------- UDP 发现 ----------
def udp_loop():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    s.bind(("0.0.0.0", UDP_PORT))
    print(f"[UDP] 监听 {UDP_PORT}")
    while True:
        data, addr = s.recvfrom(1024)
        text = data.decode("utf-8", "ignore")
        if not text.startswith("SK_DISCOVER:"):
            continue
        site = text.split(":", 1)[1]
        host = socket.gethostbyname(socket.gethostname())
        reply = f"SK_ANNOUNCE:{host}:{HTTP_PORT}:{site}:{CONFIG['version']}"
        # 单播回发到请求来源
        s.sendto(reply.encode("utf-8"), addr)
        print(f"[UDP] {addr[0]} -> {reply}")


# ---------- HTTP 接口 ----------
class Handler(BaseHTTPRequestHandler):
    def _json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "/config":
            self._json(200, CONFIG)
        else:
            self._json(404, {"error": "not found"})

    def do_POST(self):
        if self.path == "/report":
            n = int(self.headers.get("Content-Length", 0))
            data = json.loads(self.rfile.read(n) or "{}")
            REPORTS[data.get("deviceId", "")] = data
            print("[POST] 上报:", data.get("displayName"), "/", data.get("positionName"))
            self._json(200, {
                "accepted": True,
                "configVersion": CONFIG["version"],
                "positions": CONFIG["positions"],
                "message": "",
            })
        else:
            self._json(404, {"error": "not found"})

    def log_message(self, *a):
        pass


if __name__ == "__main__":
    threading.Thread(target=udp_loop, daemon=True).start()
    print(f"[HTTP] 监听 {HTTP_PORT}")
    HTTPServer(("0.0.0.0", HTTP_PORT), Handler).serve_forever()
```

---

## 七、联调检查清单

- [ ] 手机与服务器**在同一网段**（同一 WiFi / 同一交换机）
- [ ] 服务器防火墙放行 **UDP 45678** 与 **TCP 45679**
- [ ] 服务端能收到手机端的广播（可用 `tcpdump -i any -n port 45678` 验证）
- [ ] 应答里的 `host` 是手机能访问到的 IP，不是 `0.0.0.0` 或 `127.0.0.1`
- [ ] `curl http://<host>:45679/config` 能拿到 JSON
- [ ] 手机端日志中出现 `Sync: 已应用服务端配置 version=N` 表示链路通了
- [ ] 手机端日志中出现 `Sync: 已上报身份信息` 表示上报通了

---

## 八、常见问题

**Q：手机端搜不到服务端？**
A：① 确认同网段；② 确认 UDP 45678 防火墙已放行；③ 确认服务端 socket 开了
`SO_BROADCAST`；④ 部分企业 WiFi 开启了「AP 隔离」，会阻止同网段设备互访，需关闭。

**Q：能改成 TCP 吗？**
A：可以，但当前客户端实现是 UDP 广播发现 + HTTP 通信，改协议需要同步改客户端。

**Q：多个服务端会冲突吗？**
A：手机端收到第一个应答就用它。同一网段请只部署一台服务端，或用 `siteId` 区分。

**Q：排班表能不能不下发，让用户自己配？**
A：可以。`schedule` 传 `null` 即可，手机端会保留本地配置不动。

**Q：配置错了想回滚？**
A：`version` 必须继续递增（不能复用旧值），否则手机端不会更新。
