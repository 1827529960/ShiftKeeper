# -*- coding: utf-8 -*-
"""Debian / Ubuntu 服务端命令（Linux 下的 --install / --start / --status 等）。

Debian 版与 Windows 版共用同一份 sk_server 代码：
- 接口、控制台、协议完全一致
- 差别只在「怎么装、怎么起」：
  * 后台服务交给 systemd（unit：shiftkeeper-server.service）
  * 程序在 /opt/shiftkeeper-server，数据在 /var/lib/shiftkeeper-server
  * 防火墙用 ufw 放行 45678/udp、45679/tcp（仅当系统装了 ufw 且处于启用状态）

通用命令（--run / --selftest / --template / --reset-admin / --version）仍在 main.py，
Windows / Debian 共用；这里只处理平台相关的那几条。
"""
from __future__ import annotations

import os
import shutil
import subprocess

from .const import APP_NAME, APP_VERSION, HTTP_PORT, UDP_PORT

DEBIAN_TAG_SUFFIX = "-Debian"

SYSTEMD_UNIT = "shiftkeeper-server.service"
UNIT_PATH = "/etc/systemd/system/" + SYSTEMD_UNIT
INSTALL_DIR = "/opt/shiftkeeper-server"
DATA_DIR = "/var/lib/shiftkeeper-server"


def unit_text() -> str:
    """systemd unit 内容（--install 写入 /etc/systemd/system，.deb 的 data 里也是这份）。"""
    return (
        "[Unit]\n"
        f"Description={APP_NAME} v{APP_VERSION}{DEBIAN_TAG_SUFFIX} (LAN shift schedule server)\n"
        "After=network-online.target\n"
        "Wants=network-online.target\n\n"
        "[Service]\n"
        "Type=simple\n"
        f"WorkingDirectory={INSTALL_DIR}\n"
        f"ExecStart=/usr/bin/python3 -m sk_server.main --run --data-dir {DATA_DIR}\n"
        "Environment=PYTHONUNBUFFERED=1\n"
        "Restart=always\n"
        "RestartSec=3\n\n"
        "[Install]\n"
        "WantedBy=multi-user.target\n"
    )


def _run(cmd: list[str], timeout: int = 60) -> tuple[int, str]:
    try:
        p = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
        out = (p.stdout or "") + (p.stderr or "")
        return p.returncode, out.strip()
    except FileNotFoundError:
        return 127, f"找不到命令：{cmd[0]}"
    except Exception as e:  # noqa: BLE001
        return 1, str(e)


def _is_root() -> bool:
    try:
        return os.geteuid() == 0
    except AttributeError:
        return False


def _have(prog: str) -> bool:
    return shutil.which(prog) is not None


def _systemctl(*args: str) -> tuple[int, str]:
    if not _have("systemctl"):
        return 127, "这台系统没有 systemctl（不是 systemd）"
    return _run(["systemctl", *args])


def _ufw_allow() -> str:
    """ufw 已安装且启用时放行端口；否则什么都不做。"""
    if not _have("ufw"):
        return "防火墙：未安装 ufw，无需处理"
    rc, out = _run(["ufw", "status"], timeout=20)
    if "Status: active" not in out:
        return "防火墙：ufw 未启用，无需处理"
    msgs = []
    for rule in ("45678/udp", "45679/tcp"):
        rc, out = _run(["ufw", "allow", rule], timeout=20)
        msgs.append(f"{rule} {'已放行' if rc == 0 else '放行失败：' + out}")
    return "防火墙（ufw）：" + "；".join(msgs)


def _lan_ip() -> str:
    try:
        from .util import lan_ip
        return lan_ip()
    except Exception:  # noqa: BLE001
        return "127.0.0.1"


def _summary() -> None:
    print(f"\n{APP_NAME} v{APP_VERSION}{DEBIAN_TAG_SUFFIX}")
    print(f"  程序目录：{INSTALL_DIR}")
    print(f"  数据目录：{DATA_DIR}")
    print(f"  控制台  ：http://{_lan_ip()}:{HTTP_PORT}/admin   默认密码 123456（登录后请修改）")
    print(f"  服务管理：systemctl status|restart|stop {SYSTEMD_UNIT}")
    print(f"  看日志  ：journalctl -u {SYSTEMD_UNIT} -f")


def _need_root(action: str) -> bool:
    if _is_root():
        return False
    print(f"需要 root 权限：请用  sudo shiftkeeper-server {action}")
    print("（或者用 deb 安装：sudo dpkg -i 倒班助手服务端-<版本>-Debian.deb）")
    return True


def install(args) -> int:
    """安装：程序拷到 /opt，写 systemd unit，enable --now，ufw 放行。"""
    if _need_root("--install"):
        return 1
    # 1) 程序文件（从源码目录 / 解压目录复制；.deb 安装时已经在 /opt 里了）
    dst_pkg = os.path.join(INSTALL_DIR, "sk_server")
    if not os.path.isdir(dst_pkg):
        src_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))   # server/
        src_pkg = os.path.join(src_root, "sk_server")
        os.makedirs(INSTALL_DIR, exist_ok=True)
        shutil.copytree(
            src_pkg, dst_pkg,
            ignore=shutil.ignore_patterns("__pycache__", "*.pyc", "_secret.py"),
        )
        print(f"已复制程序到 {INSTALL_DIR}")
    else:
        print(f"程序目录已存在：{INSTALL_DIR}")
    os.makedirs(DATA_DIR, exist_ok=True)

    # 2) systemd unit
    os.makedirs(os.path.dirname(UNIT_PATH), exist_ok=True)
    with open(UNIT_PATH, "w", encoding="utf-8") as f:
        f.write(unit_text())
    print(f"已写入 {UNIT_PATH}")
    rc, out = _systemctl("daemon-reload")
    rc2, out2 = _systemctl("enable", "--now", SYSTEMD_UNIT)
    if rc2 == 0:
        print(f"systemd：{SYSTEMD_UNIT} 已设为开机自启并启动")
    else:
        print(f"systemd 启动失败：{out2 or out}")

    # 3) ufw
    print(_ufw_allow())
    _summary()
    return 0 if rc2 == 0 else 1


def uninstall(args) -> int:
    if _need_root("--uninstall"):
        return 1
    _systemctl("stop", SYSTEMD_UNIT)
    _systemctl("disable", SYSTEMD_UNIT)
    try:
        if os.path.exists(UNIT_PATH):
            os.remove(UNIT_PATH)
    except OSError:
        pass
    _systemctl("daemon-reload")
    shutil.rmtree(INSTALL_DIR, ignore_errors=True)
    if getattr(args, "keep_data", False):
        print(f"已卸载（保留数据目录 {DATA_DIR}）")
    else:
        shutil.rmtree(DATA_DIR, ignore_errors=True)
        print("已卸载（程序、服务与数据均已删除）")
    return 0


def _svc(name: str) -> int:
    rc, out = _systemctl(name, SYSTEMD_UNIT)
    print(out or f"systemctl {name} 返回 {rc}")
    return 0 if rc == 0 else 1


def status(args) -> int:
    if not os.path.exists(UNIT_PATH):
        print(f"尚未安装（找不到 {UNIT_PATH}）。安装：sudo shiftkeeper-server --install")
        return 1
    rc, out = _systemctl("status", "--no-pager", SYSTEMD_UNIT)
    print(out)
    print(f"\n控制台：http://{_lan_ip()}:{HTTP_PORT}/admin")
    return 0 if rc in (0, 3) else 1


def open_console(args) -> int:
    """Linux 服务器一般没有桌面浏览器：直接把地址打出来。"""
    print(f"控制台地址：http://{_lan_ip()}:{args.port or HTTP_PORT}/admin   默认密码 123456")
    return 0


def fix_firewall(args) -> int:
    print(_ufw_allow())
    return 0


def daemon(args) -> int:
    print("Debian 版由 systemd 托管：sudo systemctl start shiftkeeper-server")
    print("前台调试请用：python3 -m sk_server.main --run")
    return 0


def handle(args) -> int:
    """Linux 上的平台相关命令分发（通用命令在 main.py 里已处理）。"""
    if getattr(args, "uninstall", False):
        return uninstall(args)
    if getattr(args, "start", False):
        return _svc("start")
    if getattr(args, "stop", False):
        return _svc("stop")
    if getattr(args, "restart", False):
        return _svc("restart")
    if getattr(args, "status", False):
        return status(args)
    if getattr(args, "open", False):
        return open_console(args)
    if getattr(args, "fix_firewall", False):
        return fix_firewall(args)
    if getattr(args, "daemon", False):
        return daemon(args)
    # 默认（含 --install）
    return install(args)
