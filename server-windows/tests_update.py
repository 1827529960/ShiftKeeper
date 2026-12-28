# -*- coding: utf-8 -*-
"""Windows 端更新检查回归（Windows / Linux 都能跑）：python tests_update.py

方案 A：一个 release（vA.B.C.D）里同时挂 APK / exe / deb，Windows 版只认带 .exe 附件的。
"""
from __future__ import annotations

import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from sk_server import service as sv  # noqa: E402
from sk_server import updater  # noqa: E402
from sk_server.const import APP_VERSION, APP_VERSION_CODE, version_code  # noqa: E402

FAILED = 0


def check(name: str, cond: bool, extra: str = "") -> None:
    global FAILED
    if not cond:
        FAILED += 1
    print(("PASS" if cond else "FAIL"), name, extra)


def A(name, url, size=1):
    return {"name": name, "browser_download_url": url, "size": size}


def main() -> int:
    rels = [
        {"tag_name": "v0.1.0.2", "name": "v0.1.0.2", "assets": [
            A("倒班助手-v0.1.0.2.apk", "https://x/apk", 3),
            A("倒班助手服务端-0.1.0.2-安装包.exe", "https://x/exe", 1),
            A("倒班助手服务端-0.1.0.2-Debian.deb", "https://x/deb", 2),
        ]},
        {"tag_name": "server-v0.1.0.3-Debian", "name": "d", "assets": [
            A("倒班助手服务端-0.1.0.3-Debian.deb", "https://x/deb3")]},
        {"tag_name": "v0.1.0.4", "name": "apk only", "assets": [A("倒班助手-v0.1.0.4.apk", "https://x/apk4")]},
    ]
    fake = lambda u, t="": rels  # noqa: E731
    w = updater.latest("", fetch=fake)
    check("默认平台 = windows", updater.default_platform() == "windows")
    check("只认带 .exe 的 release（跳过 deb、纯 APK 的更高版本）",
          bool(w) and w["version"] == "0.1.0.2" and w["assetUrl"] == "https://x/exe"
          and w["assetName"].endswith("安装包.exe"),
          str({k: w.get(k) for k in ("version", "assetName")}) if w else "None")
    d = updater.latest("", platform="debian", fetch=fake)
    check("同数据 Debian 视角取 .deb（0.1.0.3）", bool(d) and d["version"] == "0.1.0.3" and d["assetUrl"] == "https://x/deb3")
    same = [{"tag_name": f"v{APP_VERSION}", "assets": [A("倒班助手服务端-0.1.0.0-安装包.exe", "u")]}]
    check("同版本不算更新", updater.latest("", fetch=lambda u, t="": same) is None)
    legacy = [{"tag_name": "server-v0.1.0.5", "assets": [A("倒班助手服务端-0.1.0.5-安装包.exe", "https://x/exe5")]}]
    w5 = updater.latest("", fetch=lambda u, t="": legacy)
    check("兼容老 tag server-v*", bool(w5) and w5["version"] == "0.1.0.5" and w5["assetUrl"] == "https://x/exe5")
    check("parse：v / server-v / -Debian / 杂 tag",
          updater.parse_release_version("v0.1.0.2") == "0.1.0.2"
          and updater.parse_release_version("server-v0.1.0.2") == "0.1.0.2"
          and updater.parse_release_version("server-v0.1.0.2-Debian") == "0.1.0.2"
          and updater.parse_release_version("server-v2026121501") is None)
    check("Windows 默认 data_dir 仍走 LOCALAPPDATA",
          "ShiftKeeperServer" in sv.default_data_dir(), sv.default_data_dir())
    check("版本码公式 0.1.0.0=100000 / 0.1.0.1=100001",
          version_code("0.1.0.0") == 100000 and version_code("0.1.0.1") == 100001
          and version_code(APP_VERSION) == APP_VERSION_CODE)
    print(f"\n{'ALL PASS' if FAILED == 0 else f'FAILED {FAILED}'}")
    return 0 if FAILED == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
