# 倒班助手（ShiftKeeper）

> 倒班排班 + 到点提醒，手机与局域网服务端自动同步。当前正式版：**v0.1.2.0**

**倒班助手** 是一套面向倒班 / 轮班岗位的排班提醒工具：Android 客户端 + 局域网服务端（Windows 或 Debian/Ubuntu 24.04）。手机与电脑连同一个 Wi-Fi 即可自动发现并同步排班；管理员在服务端导入 Excel 排班表，手机到点按系统闹钟的方式响铃、震动提醒，息屏也不耽误。

> **关于隐私**：本软件不含任何广告、统计或第三方推送 SDK，不收集设备标识；数据只在手机与局域网服务端之间流转。

## 功能特性

### 排班与同步
- 两班倒 / 三班倒 / 四班倒随时切换，也支持自定义周期与周期第一天
- 排班表支持 Excel 导入 / 导出（`.xlsx` / `.xls` / `.csv`），导出模板时自动列出已注册的工号账号（A 列称呼、B 列职位、C 列工号）
- 服务端改完排班通过 HTTP 长轮询秒级下发到手机；职位、权限、配置统一同步
- 已注册但未排班的人员显示「未排班」，不会误用默认周期

### 服务端连接
- 同一局域网自动发现（UDP 45678）
- 与服务端握手成功后自动填写 IP 与端口；自动配置的地址失效时自动清空并恢复广播发现
- 也可在「设置 → 服务端连接」手动填写服务端地址与端口号（默认 45679），保存后立即连接

### 提醒与首页
- 按班次提前响铃（系统闹钟铃声循环 + 震动 + 高优先级通知），提前分钟数可调；默认只提醒上班类班次
- 首页显示今日班次 / 下一班 / 月历（农历、节假日），支持下拉刷新
- 首次启动按手机品牌（小米 / 华为 / 荣耀 / OPPO / vivo / 三星 / 魅族等）引导开启自启动、省电无限制、精确闹钟、锁屏通知

### 服务端
- 管理控制台 `http://<服务端IP>:45679/admin`：排班表导入导出、班次时间、职位与权限、工号账号、运行日志
- Windows 服务端托盘常驻，安装目录带独立 `uninstall.exe`，支持开机自启与防火墙放行
- Debian / Ubuntu 服务端以 systemd 服务运行，提供 `.deb` 安装包

## 快速开始

### 1. 安装服务端（Windows）
从 [Releases](https://gitee.com/Alabatens/ShiftKeeper/releases) 下载 `倒班助手服务端-<版本>-安装包.exe`，双击安装（会请求一次管理员权限）。安装后托盘常驻，控制台地址为 `http://<本机IP>:45679/admin`，默认密码 `123456`（首次进入请修改）。

自行打包（在 `server-windows/` 目录）：

```bat
build.ps1 -NoDeps
```

产物在 `dist\`：`ShiftKeeperServer.exe` 与 `倒班助手服务端-<版本>-安装包.exe`。

### 2. 安装服务端（Debian / Ubuntu 24.04）
```bash
sudo dpkg -i 倒班助手服务端-0.1.2.0-Debian.deb   # Releases 的 v0.1.2.0 里
sudo apt -f install                              # 缺依赖时（python3-openpyxl / python3-xlrd）
```

安装后自动启动 systemd 服务 `shiftkeeper-server`，数据目录为 `/var/lib/shiftkeeper-server`，控制台地址同上。

### 3. 安装客户端（Android）
从 [Releases](https://gitee.com/Alabatens/ShiftKeeper/releases) 下载 `倒班助手-<版本>.apk` 安装。首次打开按引导填写称呼、工号与职位并设置密码；连上服务端后即可自动同步排班。

### 4. 从源码构建客户端
需要 JDK 17 + Android SDK：

```bash
./build.sh assembleRelease        # 或者直接用 Android Studio 打开 app/
```

签名证书 / Gitee 令牌放在本机 `local.properties`（已被 `.gitignore` 忽略，不进仓库）；不配置也能编译（签名退回 debug、检查更新走匿名）。

## 项目结构

| 路径 | 里面有什么 |
|---|---|
| `app/` | Android 客户端（Kotlin + Compose）：`core/` 排班 / 闹钟 / 同步逻辑，`ui/` 界面与弹窗 |
| `server-windows/` | Windows 服务端（Python 3.11+，PyInstaller 打成 exe）；详见 `server-windows/README.md` |
| `server-debian/` | Debian / Ubuntu 服务端（同一份业务代码，systemd + `.deb`）；详见 `server-debian/README.md` |
| `docs/` | `protocol.md` 协议与 `/config` 字段、`ARCHITECTURE.md` 架构、`PERMISSIONS.md` 权限、`VERSIONING.md` 版本号 |
| `tools/check_versions.py` | 发版前校验三端版本一致 |

## 版本与更新

- 程序版号 `A.B.C.D`，`versionCode = A*10000000 + B*100000 + C*1000 + D`（如 `0.1.2.0 → 102000`）
- 正式版（`D=0`）三端同号；测试版（`D≠0`）可以不同号
- 每个版本对应一个 Release（tag `vA.B.C.D`），正式版包含 APK + Windows exe + Debian deb
- 三端检查更新各认各的附件：客户端找 `.apk`、Windows 服务端找 `.exe`、Debian 服务端找 `.deb`
- 细节见 [`docs/VERSIONING.md`](docs/VERSIONING.md)

## 文档

- [`docs/protocol.md`](docs/protocol.md) —— 客户端 ↔ 服务端协议
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) —— 架构与权限链路
- [`docs/PERMISSIONS.md`](docs/PERMISSIONS.md) —— 权限码清单
- [`docs/VERSIONING.md`](docs/VERSIONING.md) —— 版本号与发布规则

## 下载

Releases：<https://gitee.com/Alabatens/ShiftKeeper/releases>（`v0.1.2.0` 里三件套都在）

## 许可证

本项目采用 **禁止商业用途** 许可，详见 [LICENSE](LICENSE)：

- 允许个人学习、研究及非营利目的的使用、修改与分发（须保留版权与许可声明，修改需标注）
- **禁止任何商业用途**：出售、出租、收费分发、付费服务、集成商业产品、企业内部生产经营使用等
- 商业授权请联系作者获取书面许可
- 第三方组件仍适用其各自许可证
