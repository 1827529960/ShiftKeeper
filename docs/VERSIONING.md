# 版本号与发布规则

## 1. 程序版本（客户端 / 服务端，A.B.C.D）

- 客户端：`app/build.gradle.kts` 的 `versionName` / `versionCode`
- 服务端：`server-windows/sk_server/const.py` 与 `server-debian/sk_server/const.py` 的 `APP_VERSION` / `APP_VERSION_CODE`
- **版本码公式**：`versionCode = A*10000000 + B*100000 + C*1000 + D`
  - 例：`0.1.0.0 → 100000`、`0.1.0.1 → 100001`、`0.1.1.0 → 101000`、`0.1.1.1 → 101001`、`0.2.0.0 → 200000`
  - 客户端 `VersionSpec.toVersionCode()`、服务端 `const.version_code()` 同一公式；`tools/check_versions.py` 校验三处一致

## 2. 发布（一个版本一个 release，三件套）

- 仓库：`Alabatens/ShiftKeeper`（公开，源码脱敏、无第三方 SDK）
- **Gitee tag：`vA.B.C.D`**（例：`v0.1.0.0`）——客户端、Windows 服务端、Debian 服务端**共用一个 release**，附件三个：
  - `倒班助手-vA.B.C.D.apk`
  - `倒班助手服务端-A.B.C.D-安装包.exe`
  - `倒班助手服务端-A.B.C.D-Debian.deb`
- 服务端不再单独打 `server-v*` tag（更新检查仍兼容老 tag：`server-vA.B.C.D`、`server-vA.B.C.D-Debian`）

### 三端怎么认更新（按附件，不靠 tag 前缀）

| 端 | 怎么找 |
|---|---|
| 手机客户端 | 认带 `.apk` 附件的 release（`GiteeClient` 只看 `apkUrl` 是否为空） |
| Windows 服务端 | 认带 `.exe` 附件的 release（`updater.py`） |
| Debian 服务端 | 认带 `.deb` 附件的 release（`updater.py`） |

同一个 release 三附件齐全，所以三端都会认到它；只带 APK 的 release 服务端会自动跳过，互不误认。比较新旧用 `versionCode`（只认同版本更新更大的）。

## 3. 配置版本（YYYYMMDDXX）

- 只属于「班次与倒班」：每次保存 +1，次日从 01 重计，例：2026-12-15 第 1 次 → `2026121501`
- 与程序版号无关；服务端控制台「一键推送」改的是排班配置版本，`version_code` 不参与

## 4. 三种「号」各行其道

| 改动 | 变化 |
|---|---|
| 排班 / 班次 / 周期 / 导入排班表 | 配置版本 `YYYYMMDDXX`（`bump()`） |
| 职位 / 权限 / 成员职位 | 点名推送 `pushId`（本人 `/wait` 唤醒 → `myPermissions` 更新），配置版本与程序版号都不变 |
| 软件开发发版 | 程序版号 A.B.C.D（统一 release `vA.B.C.D` 三附件） |

## 5. 当前版本

- **0.1.2.0**（versionCode 102000）：客户端 + Windows 服务端 + Debian 服务端三端同号（正式版）
  - 修复：已注册但不在排班表里的人员不再误显示默认周期里的班次（如夜班），改为显示「未排班」；服务端下发 `schedule.unassigned=true`，客户端清空本地周期
  - 调整：客户端设置页「服务端连接」移到「关于」之后
  - 含 0.1.1.3：服务端导出排班表模板时一并导出已注册的工号账号（模板增加 C 列工号，账号列在示例行之后）
  - 含 0.1.1.2：Windows 服务端托盘修复（补回 pystray）；0.1.1.1：握手成功后自动配置 IP 与端口；0.1.1.0：设置页可手动配置服务端地址与端口
- **0.1.1.3**（versionCode 101003，测试版）：Windows 服务端 + Debian 服务端；导出排班表模板时把已注册的工号账号一并导出（模板增加 C 列工号，已注册账号列在示例行之后，班次留空待填）；含 0.1.1.2 Windows 托盘修复（补回 pystray）；客户端保持 0.1.1.1
- **0.1.1.2**（versionCode 101002，测试版）：仅 Windows 服务端（修 0.1.1.1 打包漏了 pystray 导致托盘图标不显示）；测试版可以不同号，客户端与 Debian 保持 0.1.1.1
- **0.1.1.1**（versionCode 101001）：客户端 + Windows 服务端 + Debian 服务端三端同号
  - 新增：客户端与服务端握手成功后自动配置 IP 与端口（自动写入设置页「服务端连接」两栏）；自动配置的地址失效时自动清空并恢复广播发现，手动填写的地址不会被覆盖
  - 含 0.1.1.0：设置页「服务端连接」可手动填写服务端地址与端口号（两栏，端口默认 45679），保存后立即连接
  - 含 0.1.0.1 修复：手机端补注册、客户端退出登录反馈与重新登录、服务端独立 `uninstall.exe`、控制台 F5 刷新不掉登录
- 上一版：**0.1.1.3**（测试版）、**0.1.1.1**（versionCode 101001，三端同号）、**0.1.1.0**（versionCode 101000）、**0.1.0.0**（versionCode 100000）
- 发布前检查：`python3 tools/check_versions.py`（`--strict` 更严）
