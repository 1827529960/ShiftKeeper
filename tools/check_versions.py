# -*- coding: utf-8 -*-
"""发布前校验版本号一致（客户端 + 两端服务端）。

规则见 docs/VERSIONING.md：正式版三处必须同号；测试版（D != 0）可以不同。

用法（仓库根目录）：
    python3 tools/check_versions.py
    python3 tools/check_versions.py --strict
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CLIENT_GRADLE = ROOT / "app" / "build.gradle.kts"
SERVER_CONSTS = [
    ("Windows", ROOT / "server-windows" / "sk_server" / "const.py"),
    ("Debian", ROOT / "server-debian" / "sk_server" / "const.py"),
]


def client_version() -> str:
    text = CLIENT_GRADLE.read_text(encoding="utf-8")
    m = re.search(r'versionName\s*=\s*"([^"]+)"', text)
    if not m:
        raise SystemExit(f"× 没在 {CLIENT_GRADLE} 里找到 versionName")
    return m.group(1).strip()


def server_version(path: Path) -> str:
    text = path.read_text(encoding="utf-8")
    m = re.search(r'APP_VERSION\s*=\s*"([^"]+)"', text)
    if not m:
        raise SystemExit(f"× 没在 {path} 里找到 APP_VERSION")
    return m.group(1).strip()


def is_beta(name: str) -> bool:
    parts = [int(x) for x in name.split(".") if x.isdigit()]
    while len(parts) < 4:
        parts.append(0)
    return parts[3] != 0


def main(argv: list[str]) -> int:
    strict = "--strict" in argv
    cv = client_version()
    svs = [(tag, server_version(p)) for tag, p in SERVER_CONSTS]
    beta_flags = [is_beta(cv)] + [is_beta(v) for _, v in svs]

    print(f"客户端 {cv}（{'测试版' if is_beta(cv) else '正式版'}）")
    for tag, v in svs:
        print(f"服务端[{tag}] {v}（{'测试版' if is_beta(v) else '正式版'}）")

    if len(set(beta_flags)) > 1:
        print("× 有测试版有正式版混在一起：正式版必须与其它正式版同号")
        return 2
    values = {cv, *[v for _, v in svs]}
    if len(values) == 1:
        print("√ 三处版本一致")
        return 0
    if not beta_flags[0]:
        print("× 正式版三处版本必须完全一致")
        return 1
    if strict:
        print("× --strict 要求同号，但三处不一致")
        return 1
    print("√ 测试版允许不同号（正式发布前须改成同号）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
