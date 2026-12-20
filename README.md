# 倒班助手（ShiftKeeper）

> **关于广告**：Releases 里的 Android 安装包带了友盟广告和推送（挣点饭钱，多谢理解）。想要纯净版的大佬可以自己拉源码编译——公开源码已剔除所有第三方 SDK；Windows / Debian 服务端也都没有广告。

自己写的一个倒班排班提醒小工具：Android 客户端 + 局域网服务端（Windows 或 Debian/Ubuntu 24.04），手机连同一个 WiFi 自动发现、同步。

倒班最怕记错班、睡过头。管理员在服务端导排班表（Excel 模板或直接点预设），手机到点（可提前 N 分钟）按系统闹钟的方式响铃、震动，息屏也不耽误。

## 功能

- **排班**：两班倒 / 三班倒 / 四班倒随时切，也能建自定义周期；排班表支持 Excel 导入导出（带模板）
- **提醒**：按班次提前响铃（系统闹钟铃声循环 + 震动 + 高优先级通知），提前分钟数可调；默认只提醒上班类班次
- **同步**：UDP 发现 + HTTP 长轮询，服务端改完几秒到手机；职位、权限、配置统一下发
- **首页**：今日班次 / 下一班 / 月历（农历、节假日），下拉刷新
- **首次启动引导**：按手机品牌（小米/华为/荣耀/OPPO/vivo/三星/魅族…）带你把「自启动 / 省电无限制 / 精确闹钟 / 锁屏通知」开了，国产系统不弄这些响不了

## 项目结构

| 路径 | 里面有什么 |
|---|---|
| `app/` | Android 客户端（Kotlin + Compose）：`core/` 排班/闹钟/同步逻辑，`ui/` 界面与弹窗 |
| `server-windows/` | Windows 服务端（Python 3.11+，PyInstaller 打成 exe）；目录说明见 `server-windows/README.md` |
| `server-debian/` | Debian/Ubuntu 服务端（同一份业务代码，systemd + .deb）；目录说明见 `server-debian/README.md` |
| `docs/` | `protocol.md` 协议与 `/config` 字段、`ARCHITECTURE.md` 架构、`PERMISSIONS.md` 权限、`VERSIONING.md` 版本号 |
| `tools/check_versions.py` | 发版前校验三处（客户端 + 两个服务端）版本一致 |

## 怎么跑

**服务端 · Windows**（在 `server-windows/` 目录）

```bat
build.ps1 -NoDeps        :: 打包，产物在 dist\：ShiftKeeperServer.exe 与 ...-安装包.exe
```

安装包双击（过一次 UAC）装好托盘常驻；控制台 `http://<本机IP>:45679/admin`，默认密码 `123456`（进去先改）。

**服务端 · Debian / Ubuntu 24.04**（同一份代码）

```bash
sudo dpkg -i 倒班助手服务端-0.1.0.0-Debian.deb   # Releases 的 v0.1.0.0 里
sudo apt -f install                              # 缺依赖时（python3-openpyxl / python3-xlrd）
```

装完自动起 systemd 服务 `shiftkeeper-server`，控制台同上（数据在 `/var/lib/shiftkeeper-server`）。

**客户端**（JDK 17 + Android SDK）

```bash
./build.sh assembleRelease        # 或者直接用 Android Studio 打开 app/
```

签名证书 / Gitee 令牌放本机 `local.properties`（已被 `.gitignore` 忽略，不进仓库）；不配也能编（签名退回 debug、检查更新走匿名）。

## 版本与更新

- 程序版号 `A.B.C.D`，`versionCode = A*10000000 + B*100000 + C*1000 + D`（0.1.0.0 → 100000）
- 一个版本一个 release（tag `vA.B.C.D`），附件：APK + Windows exe + Debian deb
- 三端检查更新各认各的附件：客户端找 `.apk`、Windows 服务端找 `.exe`、Debian 服务端找 `.deb`
- 细节见 [`docs/VERSIONING.md`](docs/VERSIONING.md)

## 文档

- [`docs/protocol.md`](docs/protocol.md) —— 客户端 ↔ 服务端协议
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) —— 架构与权限链路
- [`docs/PERMISSIONS.md`](docs/PERMISSIONS.md) —— 权限码清单
- [`docs/VERSIONING.md`](docs/VERSIONING.md) —— 版本号与发布规则

## 下载

Releases：<https://gitee.com/Alabatens/ShiftKeeper/releases>（`v0.1.0.0` 里三件套都在）

## 许可证

[MIT](LICENSE)
