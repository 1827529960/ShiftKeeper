# Gitee 发布流程 & 检查更新规律

> 换设备后照着这份文档做即可，不必依赖任何人的记忆。

---

## 一、两个仓库，别搞混

| 仓库 | 地址 | 放什么 | 本地 remote 名 |
|---|---|---|---|
| **源码仓库** | `https://gitee.com/Alabatens/ShiftKeeper-Source.git` | 全部源码、文档、本地友盟 SDK 包 | `source` |
| **发布仓库** | `https://gitee.com/Alabatens/ShiftKeeper.git` | 只放 **Release + APK 附件**，不含源码 | 无（用 API 直接写） |

**关键**：App 检查更新读的是**发布仓库** `Alabatens/ShiftKeeper` 的 Release 列表，
跟源码仓库无关。源码在哪个仓库跟更新无关。

代码里的对应关系（`core/Models.kt` 的 `BuiltInConfig`）：

```kotlin
const val GITEE_OWNER = "Alabatens"
const val GITEE_REPO  = "ShiftKeeper"     // 发布仓库
```

**凭据**：账号 Alabatens，凭据在 Windows 凭据管理器里，`git credential fill` 可取。
SSH 密钥未添加到 Gitee，**用 HTTPS 不用 SSH**。

---

## 二、本地 remote

新设备克隆后，**只有 `source` 一个 remote**：

```bash
git remote -v
# source  https://gitee.com/Alabatens/ShiftKeeper-Source.git (fetch)
# source  https://gitee.com/Alabatens/ShiftKeeper-Source.git (push)
```

提交与推送源码：

```bash
git add -A
git commit -m "feat: 0.0.1.N 说明"
git push source master
```

> 发布仓库**不需要 clone**，用 API 直接建 Release。
> 如果确实要 clone 发布仓库：`git remote add origin https://gitee.com/Alabatens/ShiftKeeper.git`
> —— 注意本地默认分支名是 `master`（不是 Gitee 默认的 `main`）。

---

## 三、发布一个版本的完整步骤

### 步骤 1 · 改版本号

只改 `app/build.gradle.kts` 两处：

```kotlin
defaultConfig {
    // 0.0.1.N = 小版本 0.0.1 的第 N 个修复
    versionCode = A*1000000 + B*10000 + C*100 + D
    versionName = "A.B.C.D"
}
```

**版本号规则详见 `03-开发约定.md` 第一节**。要点：

- 正式版 `A.B.C.0` → **所有历史正式版永久保留**
- 测试版 `A.B.C.D`（D≠0）→ **只留最新的一个**，旧的 Release 与 tag 都要删
- 当前阶段 `0.0.1.N` 全是测试版

### 步骤 2 · 构建

```bash
export UMENG_PUSH_MESSAGE_SECRET=317196e4a16b8ef8f1b17f8c936703c1
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk

# 方式 A：Gradle Wrapper（推荐）
./gradlew assembleRelease assembleDebug

# 方式 B：build.sh（本机路径版，先同步到纯 ASCII 构建目录）
bash build.sh assembleRelease assembleDebug
```

产物：

```
app/build/outputs/apk/release/app-release.apk
app/build/outputs/apk/debug/app-debug.apk
```

### 步骤 3 · 提交源码

```bash
git add -A
git commit -m "feat: 0.0.1.N <改动说明>"
git push source master
```

### 步骤 4 · 建 Release 并上传 APK

用 Gitee API（需要私人令牌，**不要写进代码或脚本**）：

```bash
# 1) 取令牌（读本机 git 凭据，不落盘）
TOKEN=$(printf "protocol=https\nhost=gitee.com\n\n" | git credential fill \
         | grep "^password=" | sed 's/^password=//' | tr -d '\r')

# 2) 建 Release（tag 用 v0.0.1.N）
curl -s -X POST \
  "https://gitee.com/api/v5/repos/Alabatens/ShiftKeeper/releases?access_token=$TOKEN" \
  -H "Content-Type: application/x-www-form-urlencoded" \
  --data-urlencode "tag_name=v0.0.1.20" \
  --data-urlencode "target_commitish=master" \
  --data-urlencode "name=v0.0.1.20" \
  --data-urlencode "body=更新说明（多行）" \
  --data-urlencode "prerelease=false"

# 3) 上传 APK 附件（文件名用中文名更好，如 倒班助手-v0.0.1.20.apk）
curl -s -X POST \
  "https://gitee.com/api/v5/repos/Alabatens/ShiftKeeper/releases/<ReleaseID>/attach_files?access_token=$TOKEN" \
  -F "file=@app/build/outputs/apk/release/app-release.apk"
```

### 步骤 5 · 删除旧测试版的 Release 与 tag

**测试版只保留最新的一个**（正式版不要删）：

```bash
# 删 Release
curl -s -X DELETE \
  "https://gitee.com/api/v5/repos/Alabatens/ShiftKeeper/releases/<旧ReleaseID>?access_token=$TOKEN"

# 删 tag（在发布仓库上）
cd <发布仓库本地副本>
git tag -d v0.0.1.19
git push origin --delete v0.0.1.19
```

> ⚠️ 删了就没有回滚余地。**如果新版本有问题**，用新版本号重新发布修复版（N+1），
> 不要试图恢复旧 release。
>
> 另：Gitee 的 asset **没有 id 字段**，删单个附件的接口不可用（404）。
> 要去掉多余的 APK，只能删掉整个 Release 重建。

---

## 四、检查更新的规律

### 4.1 检查时机

| 入口 | 触发 | 说明 |
|---|---|---|
| **自动** | 每次打开 App | 强制常开，没有关闭入口 |
| **手动** | 设置 → 更新与反馈 → 「检查更新」 | 随时可点 |

自动检查在 `MainActivity` 的 `LaunchedEffect` 里发起（网络请求走 IO 线程，不阻塞界面）。

### 4.2 提示弹窗的时机

**只在当天第一次打开 App 时弹窗**，之后当天不再打扰。

- 判断依据：`SharedPreferences(sk_update)` 里的 `last_prompt_date`
- 策略实现在 `core/UpdatePromptPolicy.kt`
- 手动点「检查更新」不受这个限制（用户主动点的，立即弹）

### 4.3 数据来源与选版本逻辑

```
Gitee API: GET https://gitee.com/api/v5/repos/Alabatens/ShiftKeeper/releases?per_page=50
```

1. 拉取全部 release
2. **跳过草稿**（`draft == true`）
3. `VersionRule.pickLatest` 挑出「该用户可见的最新版本」：
   - 普通用户（`joinBeta == false`）：只看**正式版**（第 4 段 == 0）
   - 内测用户（`joinBeta == true`）：看**所有版本**
4. `VersionRule.compare(线上版本, 当前版本) > 0` → 有更新

> **为什么用列表接口而不是 `latest` 接口**：`latest` 只返回最新发布的那一个，
> 若最新是测试版，普通用户就拿不到正式版了。所以必须用 `?per_page=50` 拉全量再自己挑。

### 4.4 当前阶段（0.0.1.N）的实际效果

**在发布 `1.0.0.0` 之前，所有线上版本都是测试版**，因此：

| 用户状态 | 能看到的版本 | 结果 |
|---|---|---|
| **没开「加入内测」**（默认） | 一个都看不到 | **收不到任何更新提示** |
| **开了「加入内测」** | 全部测试版 | 正常收到更新 |

这是**设计如此**（见 `03-开发约定.md` 第一节），不是缺陷。
要让普通用户也收到更新，需要发布正式版 `1.0.0.0`。

### 4.5 下载与安装

- 从 release 的 `assets` 里找**第一个 `.apk` 结尾**的附件，取它的下载地址
  （Gitee 会自动给 tag 生成源码 `zip`/`tar.gz`，它们不以 `.apk` 结尾，不会被误选）
- 下载到 `getExternalFilesDir(DIRECTORY_DOWNLOADS)`
- 用 `ApkInstaller` 调系统安装器（需要用户手动确认安装）
- 装了新版本后 `versionCode` 更高，App 就不会再提示

**为什么自己下载不用系统 DownloadManager**：部分 ROM 与模拟器镜像没有
DownloadManager 服务（`service check download` 返回 not found），
用系统服务会静默卡在 status=190「等待下载」。

**安装走 FileProvider**（`${applicationId}.fileprovider` + `res/xml/file_paths.xml`），
需 `REQUEST_INSTALL_PACKAGES` 权限；无权限时先跳系统设置引导开启。

### 4.6 鉴权与限流

请求按优先级尝试三种凭据：

```
用户手动填的令牌  →  匿名  →  local.properties 里的 gitee.token
```

- Gitee 匿名 API 限流较严，触发后返回 403
- `local.properties` 里的 `gitee.token` 就是**兜底凭据**，构建期注入 `BuildConfig.GITEE_TOKEN`
- **没配令牌也能用**，只是更容易碰到限流导致更新检查失败

---

## 五、新设备初始化清单

```bash
# 1. 克隆源码
git clone https://gitee.com/Alabatens/ShiftKeeper-Source.git
cd ShiftKeeper

# 2. 配置本机私有文件（该文件不进版本库）
cat > local.properties << 'EOF'
sdk.dir=D:/tools/sdk
gitee.token=你的Gitee私人令牌
EOF

# 3. 配环境变量
export JAVA_HOME=D:/tools/jdk17/jdk-17.0.2
export ANDROID_HOME=D:/tools/sdk
export ANDROID_SDK_ROOT=D:/tools/sdk
export GRADLE_USER_HOME=D:/tools/gradle-home
export UMENG_PUSH_MESSAGE_SECRET=317196e4a16b8ef8f1b17f8c936703c1

# 4. 构建
./gradlew assembleDebug

# 5. 确认 remote 正确
git remote -v     # 应只有 source，指向 ShiftKeeper-Source
```

**构建依赖**（都已在仓库里，不需要额外下载）：

- Gradle Wrapper（`gradle/wrapper/`）✅
- 友盟离线 SDK（`libs/umeng-maven/`）✅ —— 已配置为优先于 mavenCentral

**还需要自己准备的**：JDK 17、Android SDK（compileSdk 35 / build-tools 35.0.0）。

---

## 六、常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| App 里收不到更新提示 | 当前是测试版号，普通用户看不到 | 开启「加入内测」，或等发布正式版 `1.0.0.0` |
| App 里收不到更新提示 | 线上版本号 ≤ 当前版本 | 检查版本号有没有递增 |
| 更新检查失败 | Gitee 匿名 API 限流 | 在 `local.properties` 配 `gitee.token` |
| 下载 APK 失败 | release 里没有 `.apk` 附件 | 检查步骤 4 有没有上传成功 |
| 下载到的是源码包 | APK 附件名不对 | 上传时文件名以 `.apk` 结尾 |
| 装不上 APK | 系统没给「安装未知来源应用」权限 | App 里会弹提示引导去设置 |
| `build.sh` 编出来的包没有 Secret | `local.properties` 没同步到构建目录 | build.sh 已自动搬运非 `sdk.*` 的键 |
| Gradle 报中文路径错误 | AGP 限制 | `gradle.properties` 里已有 `android.overridePathCheck=true` |
| 403 Rate Limit | 匿名 API 限流 | 同上，配 `gitee.token` |
