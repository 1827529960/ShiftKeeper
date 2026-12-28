# 协议契约（客户端 ↔ 服务端）

> 两端**显式契约**：服务端 `sk_server/api_app.py`（`config_payload / schedule_payload`）与客户端
> `core/Profile.kt`（`RemoteConfig / RemoteSchedule`，`ignoreUnknownKeys = true`）按此对齐。
> 服务端新增字段需在此登记；客户端新字段需带默认值（兼容旧服务端）。

## 1. 设备侧 HTTP（局域网，默认 `http://<ip>:45679`）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/ping` | 存活 + 版本 `{ok, version, site, serverVersion, serverVersionCode, serverName}` |
| GET | `/admin` `/admin/app.js` `/admin/style.css` | 控制台静态资源（文件在 `sk_server/web/`） |
| POST | `/handshake` | `{deviceId, appVersion}` 发现后握手 |
| POST | `/auth/register` | `{deviceId, displayName, employeeNo, positionId, passwordHash, appVersion}` → `{ok, account{token,…}}` |
| POST | `/auth/login` | 工号/称呼 + `passwordHash` 登录 |
| POST | `/auth/password` | 改本机登录密码摘要 |
| GET | `/config` | 头 `X-Auth-Token`；返回完整配置（见 §2） |
| GET | `/wait?since=&pushId=` | 长轮询（≤25s）：配置版本或本人点名推送序号（pushId）变化即返回 `{changed,…}` → 客户端重拉 `/config` |
| POST | `/report` | 客户端上报本机状态 `{deviceId, date, appVersion}` → `{accepted, configVersion, positions}` |

## 2. `/config` 响应（`RemoteConfig`）

| 字段 | 类型 | 说明 |
|---|---|---|
| `version` | long | 配置版本 `YYYYMMDDXX`（排班/权限/设置变更 `bump()` 递增） |
| `timestamp` | long | 毫秒时间戳 |
| `pushId` | long | **本人点名推送序号**（改职位/权限/推送给 TA 时 +1；与 version 独立） |
| `serverVersion` / `serverVersionCode` | string / int | 服务端程序版号（A.B.C.D / versionCode），首页直接显示 |
| `myPermissions` | string[] | 当前账号职位权限码（无职位时缺省） |
| `schedule` | object? | 见 §2.1（个人周期；已注册但不在排班表里时 `unassigned=true`；未带身份的请求用默认周期） |
| `positions` | object[] | 职位表 `{id,name,perms[],sort,enabled}`（客户端按 `enabled` 过滤） |
| `settings` | object | 服务端接管客户端的行为开关（提醒/常驻/个性化，`client_settings_payload`） |
| `ext` | object | 预留扩展槽（新增能力放这里；`{}` 表示暂无） |

### 2.1 `schedule`（`RemoteSchedule`）

| 字段 | 类型 | 说明 |
|---|---|---|
| `cycleId` / `cycleName` | string | 个人周期 id/名（如“排班表（4天）”） |
| `cycleLength` | int | 周期天数（= pattern.size） |
| `anchorDate` | string | 周期第 0 天 `YYYY-MM-DD`（`index = floorMod(days(anchor,date), cycleLength)`） |
| `pattern` | string[] | 每天班次 id（day/mid/night/night2/maint/rest；未知 id 服务端兜底为 rest） |
| `shifts` | object[] | 班次定义 `{id,name,kind,startMinute,endMinute,colorIndex}`（固定 6 个，顺序与客户端一致） |
| `version` | long | = 配置 version |
| `dateFrom` / `dateTo` | string | **排班表覆盖范围**（导入数据首尾日期；空=不限）。范围外：客户端 `ScheduleEngine.assignmentAt → null`（首页/下一班/日历/提醒/统计都不排班）；服务端控制台日历同步钳制 |
| `unassigned` | bool | `true` = 已注册但不在排班表里（或表里没有班次），客户端清空本地周期并显示「未排班」；旧客户端忽略该字段，仍按周期字段显示 |

## 3. 管理后台 `/admin/api/*`（头 `X-Admin-Token`；登录换 token）

**GET**：`login`(POST) · `meta` · `calendar?year=&month=` · `state` · `logs` · `client_settings` ·
`update_check` · `check_update` · `template`(xlsx) · `export`(当前排班 xlsx)

**POST（`action` 分发）**：`login` · `logout` · `import`(base64 xlsx，`dryRun` 可预检) · `push_one{name}` ·
`update_download` · `client_settings` · `publish`(配置版本+1) · `positions{action:create/update/delete}` ·
`members{action:setPosition/…}` · `accounts{action:resetPassword/delete}` · `settings{admins,adminPassword,…}` ·
`shifts{preset,times}` · `firewall{action}` · `logs{action:clear}`

**约束**：
- 改**排班/班次/时间/设置** → `bump()`（配置 version +1）
- 改**职位/权限/成员职位**、推送给 TA → **只 +pushId**（点名推送，不 bump 配置版本，不动程序版号）
- 程序版号（A.B.C.D）只随发版递增，服务端不得强制改客户端程序版号（见 `docs/VERSIONING.md`）

## 4. 兼容规则

- 客户端 JSON 解析 `ignoreUnknownKeys = true`：服务端加字段不破坏旧客户端
- 客户端新字段一律带默认值：兼容旧服务端
