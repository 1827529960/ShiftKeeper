# -*- coding: utf-8 -*-
"""Debian 版回归测试（Windows / Linux 都能跑）：python tests_debian.py

覆盖：方案 A 的发布识别（一个 release 三附件，按 .deb 附件认 Debian 版）、tag 兼容、
同版本不算更新、Linux 目录、systemd unit、.deb 结构、版本码公式（A*1e7+B*1e5+C*1e3+D）。
"""
from __future__ import annotations

import os
import shutil
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import build_debian as bd  # noqa: E402
from sk_server import installer as inst  # noqa: E402
from sk_server import linux_backend as lb  # noqa: E402
from sk_server import service as sv  # noqa: E402
from sk_server import updater  # noqa: E402
from sk_server.const import APP_VERSION, APP_VERSION_CODE, version_code  # noqa: E402

FAILED = 0


def check(name: str, cond: bool, extra: str = "") -> None:
    global FAILED
    if not cond:
        FAILED += 1
    print(("PASS" if cond else "FAIL"), name, extra)


def A(name: str, url: str, size: int = 1) -> dict:
    return {"name": name, "browser_download_url": url, "size": size}


def main() -> int:
    # ---- A. 更新识别：方案 A（合并 release，按附件认平台）----
    merged = [
        {"tag_name": "v0.1.0.2", "name": "v0.1.0.2", "assets": [
            A("倒班助手-v0.1.0.2.apk", "https://x/apk", 3),
            A("倒班助手服务端-0.1.0.2-安装包.exe", "https://x/exe", 1),
            A("倒班助手服务端-0.1.0.2-Debian.deb", "https://x/deb", 2),
            A("v0.1.0.2.zip", "https://x/zip"),
            A("v0.1.0.2.tar.gz", "https://x/tgz"),
        ]},
        {"tag_name": "v0.1.0.3", "name": "v0.1.0.3", "assets": [A("倒班助手-v0.1.0.3.apk", "https://x/apk3", 3)]},
        {"tag_name": "server-v0.1.0.3", "name": "s", "assets": [A("倒班助手服务端-0.1.0.3-安装包.exe", "https://x/exe3")]},
    ]
    fake = lambda u, t="": merged  # noqa: E731
    d = updater.latest("", fetch=fake)          # 默认 platform = debian
    check("默认平台 = debian", updater.default_platform() == "debian")
    check("合并 release → Debian 取 .deb（忽略 apk/exe/zip）",
          bool(d) and d["version"] == "0.1.0.2" and d["platform"] == "debian"
          and d["assetName"].endswith("-Debian.deb") and d["assetUrl"] == "https://x/deb",
          str({k: d.get(k) for k in ("version", "assetName")}) if d else "None")
    w = updater.latest("", platform="windows", fetch=fake)
    check("同一 release 的 Windows 视角取 .exe（0.1.0.3 只有 exe 也要）",
          bool(w) and w["version"] == "0.1.0.3" and w["assetUrl"] == "https://x/exe3",
          str({k: w.get(k) for k in ("version", "assetName")}) if w else "None")
    # 老格式 -Debian tag 也认
    legacy = [{"tag_name": "server-v0.1.0.4-Debian", "name": "old", "assets": [
        A("倒班助手服务端-0.1.0.4-Debian.deb", "https://x/deb4")]}]
    d4 = updater.latest("", fetch=lambda u, t="": legacy)
    check("兼容老 tag server-v*-Debian", bool(d4) and d4["version"] == "0.1.0.4" and d4["assetUrl"] == "https://x/deb4")
    # 同版本不算更新
    same = [{"tag_name": f"v{APP_VERSION}", "name": "cur", "assets": [
        A("倒班助手-v0.1.0.0.apk", "u"), A("倒班助手服务端-0.1.0.0-安装包.exe", "u"),
        A("倒班助手服务端-0.1.0.0-Debian.deb", "u")]}]
    check("同版本不算更新", updater.latest("", fetch=lambda u, t="": same) is None)
    check("parse_release_version",
          updater.parse_release_version("v0.1.0.2") == "0.1.0.2"
          and updater.parse_release_version("server-v0.1.0.2") == "0.1.0.2"
          and updater.parse_release_version("server-v0.1.0.2-Debian") == "0.1.0.2"
          and updater.parse_release_version("server-v2026121501") is None
          and updater.parse_release_version("0.1.0.2") is None
          and updater.parse_release_version("v0.1.2") is None)
    check("平台附件后缀", updater.platform_asset_ext("debian") == (".deb",) and updater.platform_asset_ext("windows") == (".exe",))

    # ---- B. Debian 目录 / 桩 ----
    check("Linux 安装目录", sv.default_install_dir() == "/opt/shiftkeeper-server")
    check("Linux 数据目录", sv.default_data_dir() == "/var/lib/shiftkeeper-server")
    fs = inst.firewall_state()
    check("installer 桩（ufw）返回结构", isinstance(fs, dict) and "ok" in fs and "admin" in fs)
    check("ufw 一键放行（无 ufw 时视为无需处理）", inst.firewall_ensure()[0] is True)

    # ---- C. systemd unit ----
    u = lb.unit_text()
    check("unit ExecStart", "ExecStart=/usr/bin/python3 -m sk_server.main --run --data-dir /var/lib/shiftkeeper-server" in u)
    check("unit WorkingDirectory", "WorkingDirectory=/opt/shiftkeeper-server" in u)
    check("unit WantedBy", "WantedBy=multi-user.target" in u)
    check("unit 带 -Debian 标识", "-Debian" in u and APP_VERSION in u)

    # ---- D. .deb 结构 ----
    tmp = tempfile.mkdtemp(prefix="sk_deb_")
    try:
        p = bd.build(tmp)
        probs = bd.verify_deb(p)
        check("deb 生成 + 结构自检", not probs, str(probs[:3]) if probs else f"{p.stat().st_size}B")
        check("deb 文件名", p.name == f"倒班助手服务端-{APP_VERSION}-Debian.deb", p.name)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)

    # ---- E. 版本码公式（A*10000000 + B*100000 + C*1000 + D）----
    check("0.1.0.0 = 100000", version_code("0.1.0.0") == 100000)
    check(f"{APP_VERSION} = {APP_VERSION_CODE}（与 APP_VERSION_CODE 一致）",
          version_code(APP_VERSION) == APP_VERSION_CODE)
    check("0.1.0.1 = 100001", version_code("0.1.0.1") == 100001)
    check("0.1.1.0 = 101000", version_code("0.1.1.0") == 101000)
    check("0.2.0.0 = 200000", version_code("0.2.0.0") == 200000)
    check("1.0.0.0 = 10000000", version_code("1.0.0.0") == 10000000)
    check("0.0.1.30 = 1030（公式统一）", version_code("0.0.1.30") == 1030)
    check("递增", version_code("0.1.0.1") > version_code("0.1.0.0") < version_code("0.1.1.0"))

    print(f"\n{'ALL PASS' if FAILED == 0 else f'FAILED {FAILED}'}")
    return 0 if FAILED == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
