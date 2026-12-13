# 倒班助手（ShiftKeeper）

面向倒班 / 轮班岗位的 Android 排班助手。本地运行、无需登录、卸载即清数据。

## 功能

| 模块 | 说明 |
|---|---|
| 排班周期 | 内置「上2休2」「上4休3」「上20休10」「上14休7」模板，支持自定义周期（重命名 + 手动指定天数 + 逐格编排）；当前模板可单独设置周期第一天 |
| 日历 | 首页按自然月分组的排班日历，每格显示日号与班次颜色（白班蓝/夜班紫/检修青/休息灰），今天高亮 |
| 班次提醒 | 按班次开始时间提前指定分钟数（0-1440，输入框 + 分钟单位）发送通知栏提醒；开机自动恢复闹钟；改设置后立即重排 |
| 更新检查 | 每日静默检查内置 Gitee 仓库最新 Release，有更新才通知，无更新不打扰 |
| 日志反馈 | 一键提交反馈到内置 Gitee 仓库 Issue，自动附带设备信息与最近日志 |
| 广告 | 接入友盟+ 广告 SDK，五个广告位全部写死、默认开启、不可关闭；仅保留「个性化推荐」开关 |
| 数据隐私 | 无登录、无账号；全部数据存于应用私有目录；已关闭云备份与设备迁移；卸载即清除；一键重置恢复默认 |
| 使用说明 | 设置 → 关于 → 使用说明，含完整操作指引与排班算法说明 |

## 快速开始

```bash
# 构建 Debug APK（包名带 .debug 后缀，可与正式版共存）
bash build.sh assembleDebug

# 构建 Release APK（已配置正式签名）
bash build.sh assembleRelease
```

产物路径：`D:/tools/build/ShiftKeeper/app/build/outputs/apk/`

### 签名信息

| 项 | 值 |
|---|---|
| keystore | `D:/tools/keystore/shiftkeeper.jks` |
| alias | `shiftkeeper` |
| 密码 | `shiftkeeper2026`（store 与 key 相同） |
| 有效期 | 10000 天 |

> 这个 keystore 是本次自动生成的开发用证书。**正式上架前请自行重新生成并妥善保管**，
> 一旦更换签名，已安装的用户将无法覆盖升级。

## 重要：路径说明

Android Gradle Plugin 在 Windows 上**不支持含中文的工程路径**，会直接报：

```
Your project path contains non-ASCII characters.
```

因此工程实际构建在 `D:/tools/build/ShiftKeeper`（纯 ASCII），而本目录 `D:/软件/ShiftKeeper` 是同一份源码的可编辑副本。

`build.sh` 每次构建前会自动把本目录源码同步到构建目录，所以**日常直接改本目录的源码即可**，改完跑 `build.sh` 会自动同步并构建。

如需改路径，修改 `build.sh` 里的 `SRC` 与 `BUILD` 两个变量。

## 工具链

| 组件 | 位置 | 版本 |
|---|---|---|
| JDK | `D:/tools/jdk17/jdk-17.0.2` | OpenJDK 17.0.2 |
| Android SDK | `D:/tools/sdk` | platform 34 / build-tools 34.0.0 |
| Gradle | `D:/tools/gradle-8.11.1` | 8.11.1 |

`build.sh` 已自动设置 `JAVA_HOME` / `ANDROID_HOME` / `GRADLE_USER_HOME`，无需手动配置。

## Gitee 配置（应用内设置页填写）

- **用户名 / 组织**：Gitee 账号或组织名
- **仓库名称**：仓库 slug
- **私人令牌**（可选）：仅在需要**自动提交反馈 Issue** 时必填；只读 Release 不需要

令牌获取：Gitee → 头像 → 设置 → 私人令牌，勾选 `projects` 与 `issues` 权限。

应用内说明同步展示在「设置 → 更新与反馈（Gitee）」卡片中。

## 排班模型

核心是「序列 + 锚点日期」：

```
index = floorMod(daysBetween(anchorDate, targetDate), cycleLength)
shift = pattern[index % pattern.size]
```

`anchorDate`（周期第一天）由用户在设置里指定，引擎负责推算任意日期的班次，支持向前回溯。

内置模板的 pattern：

| 模板 | pattern |
|---|---|
| 上2休2 | 白班×2 → 休息×2 |
| 上4休3 | 白班×2 → 夜班×2 → 休息×3 |
| 上20休10 | 白班×20 → 休息×10 |
| 上14休7（3人两倒） | 白班→夜班→休息→白班→夜班→休息→白班 → 检修×7 → 休息×7 |
| 自定义 | 用户编排 |

> 上14休7 的排法对应需求描述：值班A 第一天白班、第二天夜班、第四天白班。

## 广告接入（友盟+ 智能变现）

AppKey：`6b1e20e476a4c90049befa0c`（写在 `app/build.gradle.kts` 的 `UMENG_APP_KEY`）

### 依赖

```gradle
implementation("com.umeng.umsdk:common:10.0.2")   // 基础配置与设备信息
implementation("com.umeng.umsdk:union:3.7.2")    // 广告聚合 SDK
implementation("com.umeng.umsdk:asms:1.8.7.2")    // ZIDManager（common 初始化需要）
```

> 注意：`union` 的 POM 不带传递依赖，必须显式引入 `common`。
> `asms` 版本线独立（1.8.x），配错版本会导致 `UMConfigure` 报「SDK 初始化失败，请检查是否集成 umeng-asms」。

### 初始化

`ShiftKeeperApp.onCreate()` 中调用 `AdManager.init()`（隐私合规预初始化）。
用户同意隐私协议后调用 `AdManager.onPrivacyAccepted()` 完成正式初始化并提交授权结果。

### 广告位（全部写死，不可修改、不可关闭）

广告位 ID 集中在 `core/Models.kt` 的 `BuiltInConfig` 对象中：

| 广告位 | 常量 | SDK 方法 | 当前状态 |
|---|---|---|---|
| 开屏 | `AD_SLOT_SPLASH` | `UMUnionSdk.loadSplashAd` | **启用** |
| 信息流 | `AD_SLOT_FEED` | `UMUnionSdk.loadFeedAd` | **启用** |
| 插屏 | `AD_SLOT_INTERSTITIAL` | `UMUnionSdk.getApi().loadInterstitialAd` | 已预留 |
| banner | `AD_SLOT_BANNER` | `UMUnionSdk.loadNativeBannerAd` | 已预留 |
| 激励视频 | `AD_SLOT_REWARD` | `UMUnionSdk.loadRewardAd` | 已预留 |

设置页**没有**广告位配置项，也没有广告总开关 —— 广告位写死、默认开启。
用户唯一可控制的是「个性化推荐」开关（`AppConfig.personalizedAds`，默认关闭）：
关闭后 `buildConfig()` 不传 `userId`，由友盟侧按非个性化方式填充。

### 「检测到有广告才启动」

所有广告位展示前都先判断素材是否就绪：

- 开屏：`display.isValid` 为真才 `show(container)`，否则立即 `onDismiss()` 放行
- 插屏 / 激励：`display.isReady` / `display.isValid` 为真才 `show(activity)`
- 原生广告（信息流 / banner）：就绪后才创建视图并 `bindView`，未就绪整块不占位

任何失败（网络异常、无填充、slotId 无效）都静默跳过，**不阻塞启动、不空弹窗、不崩溃**。
实测无效 slotId 时友盟返回 `{"code":1018,"msg":"找不到代码位ID"}`，App 自动放行进入主页。

### 已知限制

友盟 `asms` 的 `libumeng-spy.so` 只提供 `arm64-v8a` / `armeabi-v7a` / `x86`，
**不含 x86_64**。x86_64 模拟器上会打印 `dlopen failed: libumeng-spy.so not found`，
但已被 SDK 内部 try/catch 兜住，不影响功能。**真机（arm64）无此问题。**

## Gitee 仓库（写死）

更新检查与反馈提交的仓库地址写在 `core/Models.kt` 的 `BuiltInConfig`：

```kotlin
const val GITEE_OWNER = "Alabatens"
const val GITEE_REPO = "ShiftKeeper"
```

仓库地址：https://gitee.com/Alabatens/ShiftKeeper （公开）

公开仓库的原因：Gitee 的 Release 接口对**私有仓库**在不带令牌时返回 404，
应用就查不到更新。公开后更新检查无需任何凭据，装机即可用。

设置页不再提供仓库输入框，只保留「Gitee 私人令牌」——令牌属于用户凭据，
必须由本人填写，且仅在提交反馈（写 Issue）时需要。

### 发布新版本

```bash
# 1. 改版本号（app/build.gradle.kts 的 versionCode / versionName）
# 2. 构建
bash build.sh assembleRelease
# 3. 提交并推送
git add -A && git commit -m "..." && git push origin master
# 4. 在 Gitee 上创建 Release，标签与 versionName 一致（如 v0.0.1.2）
```

Release 创建后，应用内「立即检查更新」与每日静默检查即可发现新版本。

## 版本号规则

格式 `A.B.C.D`，纯数字：

- **A** — 大版本更新
- **B** — 小版本更新
- **C** — Bug 修复
- **D** — 测试版序号（仅测试版有，正式发布为 0）

`versionCode` 编码为 `A*1000000 + B*10000 + C*100 + D`，保证单调递增。

当前：`0.0.1.1`（versionCode 10101）
改版本号只需改 `app/build.gradle.kts` 的 `versionCode` / `versionName`。

## 包名

当前 `com.shiftkeeper.app`（debug 构建为 `com.shiftkeeper.app.debug`）。

广告 SDK 到位需要换包名时，改 `app/build.gradle.kts` 的 `applicationId` 一处即可，同时改 `namespace` 与 `AndroidManifest.xml` 的 `android:name` 前缀。

## 一键重置

「设置 → 关于 → 一键重置」可将以下项恢复默认：

- 排班模板与当前选中项
- 各模板的周期第一天
- 班次提醒（开关与提前分钟数）

**保留**：Gitee 仓库信息与令牌、广告位 ID、隐私同意状态（属于用户凭据）。
需要全部清除请用「设置 → 数据与隐私 → 清除所有本地数据」。

## 技术栈

Kotlin 2.0.21 · Jetpack Compose (BOM 2024.12.01) · kotlinx.serialization · WorkManager · AlarmManager

- minSdk 24（Android 7.0）· targetSdk 34
- 无后端、无账号体系、无第三方追踪
