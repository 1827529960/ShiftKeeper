# 架构与扩展预留

## 端口（两端约定，固定不变）

| 用途 | 协议 | 端口 |
|---|---|---|
| UDP 发现（手机广播 `SK_DISCOVER:<site>`，服务端单播回 `SK_ANNOUNCE:<ip>:<httpPort>:<site>:<version>`） | UDP | 45678 |
| HTTP 接口 + 控制台 | TCP | 45679 |
| 扩展预留 | — | 不新增端口；所有新能力走 `ext` / 新字段（见下） |

## 通信协议与「通道」分离（改权限不动版本号的基础）

`/config`、`/wait`（长轮询）返回同一份 `RemoteConfig`，关键字段各司其职：

| 字段 | 含义 | 哪些改动会变 |
|---|---|---|
| `version` | 排班配置版本（`YYYYMMDDXX`） | 排班/班次/倒班方式/周期/导入/手动一键推送 |
| `pushId` | 本人点名推送序号（每人独立） | 点名推送该账号（权限、职位、定向推送） |
| `myPermissions` | 本人**最新**权限（已登录才下发） | 职位/成员职位变化后随下一次拉取带上 |
| `positions[].perms` | 各职位定义权限（全量） | 职位编辑 |
| `schedule` | 本人排班（`pattern/anchor/shifts`） | 排班相关 |
| `settings` | 服务端托管的开关 | 客户端设置 |
| `ext` | **预留扩展槽**（`{}`，以后新指令/新配置块放这里） | — |

- 客户端 `Json { ignoreUnknownKeys = true }`：服务端先加字段、老客户端自动忽略（顺序升级不用改版本号）
- 客户端 `SyncCoordinator.applyRemote`：收到 `myPermissions` 非空 → `AuthManager.updatePermissions` 持久化，
  **不用重新登录**、不改 `version` 也能让界面权限跟着变

## 模块划分

### 客户端 `app/src/main/java/com/shiftkeeper/app/core`
| 模块 | 职责 |
|---|---|
| `SyncClient` | UDP 发现、握手、`/config`、`/wait`、`/report`、token 头 |
| `SyncCoordinator` | 同步状态机：发现→握手→拉配置→长轮询→应用（`applyRemote`） |
| `AuthManager` | 注册/登录/改密/退出（`clearAccount` 仅清 token，保留本地资料）；`updatePermissions` 接收服务端下发 |
| `Perms` | 权限清单与 `can()`；离线全开、联机按服务端清单 |
| `Profile` / `Models` | `UserProfile`、`RemoteConfig`、`Position(perms)`、`Cycle`、`ShiftType` 等 |
| `ShiftPresets` | 两班/三班/四班预设、按制度可见班次 `visibleRows()` |
| `LunarCalendar` / `HolidayData` | 农历换算与法定节假日（服务端 `calendar_util.py` 同源移植） |
| `ConfigStore` | 本地配置（`AppConfig` 含 `cyclesLocal` / `shiftsLocal` 本地优先标记） |
| `AlarmScheduler` / `ReminderStatus` | 闹钟重排与常驻提醒 |
| `GiteeClient` / `ApkInstaller` | 更新检测（客户端 `v*`） |
| `AlarmReceivers` | 闹钟/提醒广播接收器（BootReceiver / ShiftAlarmReceiver / StopRingReceiver 等） |
| `ui/AppRoot.kt` / `ui/FirstRunPermissionScreen.kt` | 根导航与弹窗编排；首次启动的权限与保活引导（按手机品牌） |

### 服务端 `server-windows/sk_server`（`server-debian/sk_server` 同构：同一份业务代码）
| 模块 | 职责 |
|---|---|
| `api.py` | HTTP 入口：只做路由分发（do_GET/do_POST）+ make_server；Handler = DeviceRoutes + AdminRoutes + HttpBase |
| `api_app.py` | 应用门面 `App`：推送序号、在线状态、权限、排班/配置组装；共享常量与小工具 |
| `handlers/` | `device.py` 设备侧接口；`admin.py` 管理侧接口；`http_base.py` 响应/鉴权/会话等 HTTP 胶水 |
| `store.py` | SQLite：账号/职位/成员/排班/设置/会话(sessions kind/who/perms)、迁移 |
| `roster.py` | 模板生成、排班表解析（姓名或工号均可）、周期推断、导出 |
| `calendar_util.py` | 农历/传统节日/法定节假日/调休 |
| `webui.py` / `web/` | 控制台前端：`web/index.html` + `app.css` + `app.js`（纯静态）；`webui.py` 只是加载器（兼容 `_MEIPASS`） |
| `updater.py` | 服务端自更新检查：按附件认平台（`.exe` / `.deb`），tag 认 `v*`（兼容 `server-v*`），内置 Gitee 令牌 |
| `discovery.py` | UDP 发现服务 |
| `service.py` / `tray.py` / `installer.py` / `main.py` | Windows 服务、托盘、安装与防火墙 |

## 改权限的完整链路（验证过）

1. 控制台职位与权限页改权限 → `POST /admin/api/positions`（update/create/delete）
2. 服务端 `_push_accounts()`：对每个已注册账号点名推送（`push_to_member`），**不 `bump()`**
3. 手机 `/wait` 的 `pushId` 变 → 立即返回 `changed=true`（实测 0.03s）+ `myPermissions`
4. 客户端 `applyRemote` → `AuthManager.updatePermissions` 持久化 → 界面按新权限显隐
5. `version`（排班配置版本）保持不变；只有排班类改动才涨版本
