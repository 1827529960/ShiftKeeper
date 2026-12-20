# -*- coding: utf-8 -*-
"""通用工具：哈希、局域网 IP、控制台编码、时间格式化。"""
from __future__ import annotations

import hashlib
import os
import socket
import sys
import time


def sha256_hex(text: str) -> str:
    """与手机端一致的口令摘要（客户端算 SHA-256 后上报，服务端只比较摘要）。"""
    return hashlib.sha256((text or "").encode("utf-8")).hexdigest()


def now_ms() -> int:
    return int(time.time() * 1000)


def fmt_ms(ms: int | float | None) -> str:
    if not ms:
        return "-"
    try:
        return time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(int(ms) / 1000))
    except Exception:
        return "-"


def lan_ip() -> str:
    """取本机在局域网里最可能可达的 IPv4 地址。

    不产生真实流量：UDP connect 只让系统选出默认出口网卡。
    """
    s = None
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.settimeout(0.3)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        if ip and not ip.startswith("127."):
            return ip
    except Exception:
        pass
    finally:
        try:
            if s:
                s.close()
        except Exception:
            pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if not ip.startswith("127."):
                return ip
    except Exception:
        pass
    return "127.0.0.1"


def all_lan_ips() -> list[str]:
    """本机所有非回环 IPv4（多网卡时展示用）。"""
    ips: list[str] = []
    try:
        host = socket.gethostname()
        for info in socket.getaddrinfo(host, None, socket.AF_INET):
            ip = info[4][0]
            if not ip.startswith("127.") and ip not in ips:
                ips.append(ip)
    except Exception:
        pass
    main = lan_ip()
    if main not in ips:
        ips.insert(0, main)
    return ips


def setup_console() -> None:
    """Windows 控制台默认 GBK，统一改成 UTF-8，避免中文日志抛 UnicodeEncodeError。"""
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")  # type: ignore[attr-defined]
        except Exception:
            pass
    if os.name == "nt":
        try:
            import ctypes
            ctypes.windll.kernel32.SetConsoleOutputCP(65001)
            ctypes.windll.kernel32.SetConsoleCP(65001)
        except Exception:
            pass


def safe_filename(name: str, fallback: str = "roster") -> str:
    name = (name or "").strip() or fallback
    for ch in '\\/:*?"<>|\r\n\t':
        name = name.replace(ch, "_")
    return name[:120]
