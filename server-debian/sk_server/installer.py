# -*- coding: utf-8 -*-
"""Debian/Ubuntu 防火墙适配（ufw）。

Windows 版 installer.py 管 UAC/计划任务/netsh；Debian 版这里只保留防火墙这一小块：
启动自检、控制台防火墙状态与「一键放行」都走这几个函数。
没装 ufw 或没启用时，视为“无需放行”。
"""
from __future__ import annotations

import os
import shutil
import subprocess

from .const import HTTP_PORT, UDP_PORT

RULES = (f"{UDP_PORT}/udp", f"{HTTP_PORT}/tcp")


def _run(cmd: list[str], timeout: int = 20) -> tuple[int, str]:
    try:
        p = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
        return p.returncode, ((p.stdout or "") + (p.stderr or "")).strip()
    except FileNotFoundError:
        return 127, f"找不到命令：{cmd[0]}"
    except Exception as e:  # noqa: BLE001
        return 1, str(e)


def is_admin() -> bool:
    try:
        return os.geteuid() == 0
    except AttributeError:
        return False


def _ufw_status() -> str:
    if not shutil.which("ufw"):
        return ""
    rc, out = _run(["ufw", "status"])
    return out if rc == 0 else ""


def firewall_state() -> dict:
    admin = is_admin()
    st = _ufw_status()
    base = {"admin": admin, "serviceRunning": False, "programRule": False,
            "httpRule": False, "udpRule": False}
    if "Status: active" not in st:
        return {"ok": True, **base, "message": "未安装/未启用 ufw（无需放行）"}
    http_ok = f"{HTTP_PORT}/tcp" in st and "ALLOW" in st
    udp_ok = f"{UDP_PORT}/udp" in st and "ALLOW" in st
    ok = http_ok and udp_ok
    return {"ok": ok, **base, "serviceRunning": True, "programRule": ok,
            "httpRule": http_ok, "udpRule": udp_ok,
            "message": "ufw 已放行" if ok else f"ufw 已启用，但还没放行 {UDP_PORT}/udp、{HTTP_PORT}/tcp"}


def firewall_add() -> tuple[bool, str]:
    st = _ufw_status()
    if "Status: active" not in st:
        return True, "未启用 ufw，无需处理"
    ok, msgs = True, []
    for rule in RULES:
        rc, out = _run(["ufw", "allow", rule])
        ok = ok and rc == 0
        msgs.append(f"{rule} {'已放行' if rc == 0 else '失败：' + out}")
    return ok, "；".join(msgs)


def firewall_ensure() -> tuple[bool, str]:
    """启动自检：ufw 启用且没放行时补上。"""
    return firewall_add()


def firewall_remove() -> None:
    if "Status: active" not in _ufw_status():
        return
    for rule in RULES:
        _run(["ufw", "delete", "allow", rule])


def elevate_and_run(args: list[str]) -> bool:   # noqa: ARG001
    """Linux 没有 UAC；控制台非 root 点放行时返回 False，提示用 sudo。"""
    return False
