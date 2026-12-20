# -*- coding: utf-8 -*-
"""服务端更新检查与下载（从 Gitee 发布仓库）。

发布方式（方案 A）：一个版本一个 release，附件放齐三件套：
- tag：`vA.B.C.D`（如 `v0.1.0.0`）—— 客户端 APK、Windows 服务端 exe、Debian 服务端 deb 都在里面
- 也兼容老格式 tag：`server-vA.B.C.D`、`server-vA.B.C.D-Debian`

检查更新时**按附件后缀认平台**：
- Windows 版：找带 `.exe` 附件的 release（`倒班助手服务端-<版本>-安装包.exe`）
- Debian 版 ：找带 `.deb` 附件的 release（`倒班助手服务端-<版本>-Debian.deb`）
- 没带自己平台附件的 release 直接跳过（比如只有 APK 的）
"""
from __future__ import annotations

import json
import os
import re
import sys
import urllib.request

from .const import APP_VERSION, APP_VERSION_CODE, version_code

OWNER = "Alabatens"
REPO = "ShiftKeeper"
TAG_PREFIXES = ("server-v", "server-V", "v", "V")   # 兼容统一 tag（v*）与老服务端 tag（server-v*）

# Gitee 令牌：构建期从 local.properties 注入到 sk_server/_secret.py（不进公开源码），
# 也可用环境变量 GITEE_TOKEN 覆盖。没有令牌时匿名请求 Gitee 会被 403。
try:
    from ._secret import GITEE_TOKEN as _BUILTIN_TOKEN  # type: ignore
except Exception:                                        # noqa: BLE001
    _BUILTIN_TOKEN = ""
TOKEN = (_BUILTIN_TOKEN or os.environ.get("GITEE_TOKEN") or "").strip()
API = "https://gitee.com/api/v5/repos/{owner}/{repo}/releases?per_page=50"
TIMEOUT = 12
_VER_RE = re.compile(r"^\d+\.\d+\.\d+\.\d+$")
_OLD_DEBIAN_SUFFIX = "-debian"


def default_platform() -> str:
    """Windows 版：只认带 .exe 附件的 release。"""
    return "windows"


def parse_release_version(tag: str) -> str | None:
    """从 release tag 里取版本号 A.B.C.D。

    `v0.1.0.0` / `server-v0.1.0.0` / `server-v0.1.0.0-Debian` -> `0.1.0.0`；
    客户端以外的杂 tag 或格式不对 -> None。
    """
    tag = (tag or "").strip()
    rest = None
    for p in TAG_PREFIXES:
        if tag.startswith(p):
            rest = tag[len(p):]
            break
    if rest is None:
        return None
    if rest.lower().endswith(_OLD_DEBIAN_SUFFIX):     # 兼容老的 `-Debian` 专用 tag
        rest = rest[:-len(_OLD_DEBIAN_SUFFIX)]
    rest = rest.strip()
    return rest if _VER_RE.match(rest) else None


def platform_asset_ext(platform: str) -> tuple[str, ...]:
    """该平台的安装包扩展名（按附件认平台）。"""
    return (".deb",) if (platform or "").lower() == "debian" else (".exe",)


def _get(url: str, token: str = "") -> list:
    req = urllib.request.Request(url)
    req.add_header("Accept", "application/json")
    req.add_header("User-Agent", "ShiftKeeperServer")
    if token:
        req.add_header("Authorization", f"token {token}")
    with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
        return json.loads(r.read().decode("utf-8"))


def latest(token: str = "", platform: str | None = None, fetch=None) -> dict | None:
    """返回比当前新的最新服务端版本；没有更新返回 None。

    platform: "windows"（找 .exe 附件）/ "debian"（找 .deb 附件）；不传按当前系统。
    fetch: 测试注入用（默认请求 Gitee）。
    """
    token = (token or "").strip() or TOKEN
    want = (platform or default_platform()).lower()
    exts = platform_asset_ext(want)
    url = API.format(owner=OWNER, repo=REPO)
    if token:
        url += "&access_token=" + token
    releases = (fetch or _get)(url, token)
    best = None
    for r in releases:
        tag = r.get("tag_name") or ""
        name = parse_release_version(tag)
        if not name:
            continue
        try:
            code = version_code(name)
        except Exception:                      # noqa: BLE001
            continue
        if code <= APP_VERSION_CODE:
            continue
        if best and best["versionCode"] >= code:
            continue
        # 按附件后缀认平台：该 release 没有本平台安装包就跳过（比如只有 APK 的）
        assets = [a for a in (r.get("assets") or [])
                  if (a.get("name") or "").lower().endswith(exts)]
        if not assets:
            continue
        asset = assets[0]
        best = {
            "current": APP_VERSION,
            "platform": want,
            "version": name,
            "versionCode": code,
            "tag": tag,
            "name": r.get("name") or tag,
            "body": (r.get("body") or "")[:2000],
            "assetName": asset.get("name") or "",
            "assetUrl": asset.get("browser_download_url") or "",
            "size": asset.get("size") or 0,
        }
    return best


def download(url: str, dest_dir: str, token: str = "") -> str:
    """下载安装包到 dest_dir，返回本地路径。"""
    os.makedirs(dest_dir, exist_ok=True)
    fallback = "ShiftKeeperServer-Setup.deb" if default_platform() == "debian" else "ShiftKeeperServer-Setup.exe"
    name = os.path.basename(url.split("?", 1)[0]) or fallback
    path = os.path.join(dest_dir, name)
    req = urllib.request.Request(url)
    req.add_header("User-Agent", "ShiftKeeperServer")
    if token:
        req.add_header("Authorization", f"token {token}")
    with urllib.request.urlopen(req, timeout=120) as r, open(path, "wb") as f:
        while True:
            chunk = r.read(256 * 1024)
            if not chunk:
                break
            f.write(chunk)
    return path
