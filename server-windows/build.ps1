# 一键打包：服务端程序 + 图形安装包 + 交付目录
#
#   powershell -ExecutionPolicy Bypass -File build.ps1
#   powershell -ExecutionPolicy Bypass -File build.ps1 -NoDeps      # 依赖已就绪时跳过 pip
#   powershell -ExecutionPolicy Bypass -File build.ps1 -Python "C:\...\python.exe"
#
# 产物（dist\）：
#   ShiftKeeperServer.exe                         服务端程序（单文件，双击即安装）
#   倒班助手服务端-<版本>-安装包.exe               图形化一键安装包（推荐发给别人）
#   倒班助手服务端-<版本>\                         交付目录（安装包 + 程序 + 说明 + 模板）
#
# 注意：安装包界面用 tkinter，打包机必须有带 tk 的 Python；脚本会自动挑一个。

param(
    [string]$Python = "",
    [switch]$NoDeps
)
# 注意：用 Continue —— PyInstaller 把进度写到 stderr，用 Stop 会被当成致命错误中断打包；
# 各步骤失败一律看 $LASTEXITCODE 和产物是否存在，脚本自己会 Fail 退出。
$ErrorActionPreference = "Continue"
Set-Location $PSScriptRoot

function Fail($msg) { Write-Host "`n× $msg" -ForegroundColor Red; exit 1 }

# ---------------------------------------------------------------- 0) 选解释器
Write-Host "== 0/6 选择 Python 解释器 ==" -ForegroundColor Cyan
$candidates = @()
if ($Python) { $candidates += $Python }
if ($env:PYTHON) { $candidates += $env:PYTHON }
$candidates += "python"
$candidates += (Get-ChildItem "$env:LOCALAPPDATA\Programs\Python\Python3*\python.exe" -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
$candidates += (Get-ChildItem "C:\Python3*\python.exe" -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })

$py = $null
foreach ($c in $candidates) {
    if (-not $c) { continue }
    try { & $c -c "import tkinter" 2>$null } catch { continue }
    if ($LASTEXITCODE -eq 0) { $py = $c; break }
}
if (-not $py) { Fail "找不到带 tkinter 的 Python。请装官方 Python（勾选 tcl/tk），或用 -Python 指定。" }
$ver = (& $py -V) -join ""
Write-Host "   使用：$py（$ver）" -ForegroundColor Gray

# ---------------------------------------------------------------- 1) 依赖
if (-not $NoDeps) {
    Write-Host "== 1/6 安装依赖 ==" -ForegroundColor Cyan
    & $py -m pip install --disable-pip-version-check -i https://pypi.org/simple -r requirements.txt
    if ($LASTEXITCODE -ne 0) { Fail "依赖安装失败" }
} else {
    Write-Host "== 1/6 跳过依赖（-NoDeps）" -ForegroundColor DarkGray
}

$vt = (& $py -c "import sys; sys.path.insert(0,'.'); from sk_server.const import APP_VERSION, APP_VERSION_CODE; print(APP_VERSION + ' ' + str(APP_VERSION_CODE))" 2>&1)
if ($LASTEXITCODE -ne 0) { Fail "读取版本号失败：$vt" }
$verName, $verCode = ($vt -split '\s+')
Write-Host "   目标版本：$verName（版本码 $verCode）" -ForegroundColor Gray
# 版本规则提醒（详见 docs/VERSIONING.md）：
# 第 4 段非 0 = 测试版，两端可以各是各的；D == 0 = 正式版，必须和客户端完全同号。
$parts = $verName -split '\.'
while ($parts.Count -lt 4) { $parts += '0' }
if ($parts[3] -ne '0') {
    Write-Host "   测试版：两端可以不同号；正式版（第 4 段为 0）必须与客户端同号" -ForegroundColor DarkYellow
} else {
    Write-Host "   正式版：请确认客户端 versionName 也是 $verName（python3 tools/check_versions.py）" -ForegroundColor Yellow
}

# ---------------------------------------------------------------- 2) 资源
# Gitee 令牌：与客户端共用 local.properties 里的 gitee.token，
# 写到 sk_server/_secret.py 随 exe 打包（不进公开源码库）；服务端「检查更新/自更新」要用
$repoRoot = Split-Path $PSScriptRoot -Parent
$lpPath = Join-Path $repoRoot "local.properties"
if (-not (Test-Path $lpPath)) {
    $lpPath = Join-Path $repoRoot "_src\v20\ShiftKeeper\local.properties"
}
if (Test-Path $lpPath) {
    $m = Select-String -Path $lpPath -Pattern '^gitee\.token=(.+)$' | Select-Object -First 1
    if ($m) {
        $tok = $m.Matches[0].Groups[1].Value.Trim()
        if ($tok) {
            Set-Content -Path (Join-Path $PSScriptRoot "sk_server\_secret.py") -Encoding UTF8 -Value ("# -*- coding: utf-8 -*-`n# 构建期生成，不进公开仓库`nGITEE_TOKEN = `"" + $tok + "`"`n")
            Write-Host "   已注入 Gitee 令牌（更新检查/自更新用）" -ForegroundColor DarkGray
        }
    }
}
Write-Host "== 2/6 准备资源（模板 + 图标 + 版本信息）==" -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path build_tmp | Out-Null
& $py -c "import sys; sys.path.insert(0,'.'); from sk_server import roster; p=roster.write_template('sk_server/assets/排班表模板.xlsx', days=31, year=2026); v=roster.verify_template(open(p,'rb').read()); assert v['ok'], v['issues']; print('   模板自检通过：', v['dates'], '个日期 /', len(v['persons']), '个示例人员')"
if ($LASTEXITCODE -ne 0) { Fail "模板生成或自检失败" }

& $py make_icon.py
if ($LASTEXITCODE -ne 0) { Fail "图标生成失败" }

& $py make_version_info.py "build_tmp\version_service.txt" $verName "倒班助手服务端（局域网排班服务）" "ShiftKeeperServer.exe"
if ($LASTEXITCODE -ne 0) { Fail "服务端版本资源生成失败" }
& $py make_version_info.py "build_tmp\version_setup.txt" $verName "倒班助手服务端 安装程序" "倒班助手服务端-$verName-安装包.exe"
if ($LASTEXITCODE -ne 0) { Fail "安装包版本资源生成失败" }

# ---------------------------------------------------------------- 3) 自检
Write-Host "== 3/6 跑自检 ==" -ForegroundColor Cyan
& $py app.py --selftest
if ($LASTEXITCODE -ne 0) { Fail "自检失败，已中止打包" }

# ---------------------------------------------------------------- 4) 服务端 exe
Write-Host "== 4/6 打包服务端 exe ==" -ForegroundColor Cyan
& $py -m PyInstaller --noconfirm --clean --onefile --windowed `
    --name ShiftKeeperServer `
    --icon "sk_server/assets/icon.ico" `
    --version-file "build_tmp/version_service.txt" `
    --hidden-import openpyxl `
    --hidden-import xlrd `
    --hidden-import openpyxl.cell._writer `
    --hidden-import pystray `
    --hidden-import pystray._win32 `
    --hidden-import PIL.Image `
    --add-data "sk_server/assets;sk_server/assets" `
    --add-data "sk_server/web;sk_server/web" `
    --distpath dist --workpath build_tmp/work app.py
if ($LASTEXITCODE -ne 0) { Fail "服务端 exe 打包失败" }
$svcExe = Join-Path $PSScriptRoot "dist\ShiftKeeperServer.exe"
if (-not (Test-Path $svcExe)) { Fail "没有产出 ShiftKeeperServer.exe" }
Write-Host ("   服务端：{0}（{1} MB）" -f $svcExe, [math]::Round((Get-Item $svcExe).Length / 1MB, 1)) -ForegroundColor Gray

# ---------------------------------------------------------------- 5) 安装包 exe
Write-Host "== 5/6 打包图形安装包 ==" -ForegroundColor Cyan
& $py -m PyInstaller --noconfirm --clean --onefile --windowed --uac-admin `
    --name ShiftKeeperServer-Setup `
    --icon "sk_server/assets/icon.ico" `
    --version-file "build_tmp/version_setup.txt" `
    --add-data "dist/ShiftKeeperServer.exe;payload" `
    --add-data "sk_server/assets/icon.ico;sk_server/assets" `
    --distpath build_tmp/setup --workpath build_tmp/work_setup setup_app.py
if ($LASTEXITCODE -ne 0) { Fail "安装包打包失败" }

$setupSrc = Join-Path $PSScriptRoot "build_tmp\setup\ShiftKeeperServer-Setup.exe"
if (-not (Test-Path $setupSrc)) { Fail "没有产出安装包 exe" }
$setupExe = Join-Path $PSScriptRoot "dist\倒班助手服务端-$verName-安装包.exe"
Copy-Item $setupSrc $setupExe -Force
Write-Host ("   安装包：{0}（{1} MB）" -f $setupExe, [math]::Round((Get-Item $setupExe).Length / 1MB, 1)) -ForegroundColor Gray

# ---------------------------------------------------------------- 6) 交付目录
Write-Host "== 6/6 组装交付目录 ==" -ForegroundColor Cyan
$outDir = Join-Path $PSScriptRoot "dist\倒班助手服务端-$verName"
if (Test-Path $outDir) { Remove-Item $outDir -Recurse -Force }
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
Copy-Item $setupExe $outDir -Force
Copy-Item $svcExe $outDir -Force
Copy-Item "sk_server\assets\排班表模板.xlsx" (Join-Path $outDir "排班表模板.xlsx") -Force
if (Test-Path "使用说明-服务端.md") { Copy-Item "使用说明-服务端.md" $outDir -Force }
if (Test-Path "README.md") { Copy-Item "README.md" $outDir -Force }

Write-Host "`n√ 打包完成：$outDir" -ForegroundColor Green
Get-ChildItem $outDir | Sort-Object Name | ForEach-Object {
    Write-Host ("   {0,-42} {1,7:N1} MB" -f $_.Name, ($_.Length / 1MB)) -ForegroundColor Gray
}
Write-Host "   双击「倒班助手服务端-$verName-安装包.exe」即可一键安装（会弹一次 UAC）。" -ForegroundColor Gray
