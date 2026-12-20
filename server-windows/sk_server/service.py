# -*- coding: utf-8 -*-
"""服务启动与生命周期：HTTP 线程 + UDP 线程 + SQLite。"""
from __future__ import annotations

import json
import os
import socket
import sys
import threading
import time

from .api import App, make_server
from .const import APP_NAME, APP_VERSION, HTTP_PORT, UDP_PORT
from .discovery import Discovery
from .store import Store
from .util import lan_ip, setup_console


def app_root() -> str:
    """安装目录：exe 所在目录（打包后）或源码目录的上一级。"""
    if getattr(sys, "frozen", False):
        return os.path.dirname(os.path.abspath(sys.executable))
    return os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def default_install_dir() -> str:
    base = os.environ.get("LOCALAPPDATA") or os.path.expanduser("~")
    return os.path.join(base, "ShiftKeeperServer")


def default_data_dir() -> str:
    base = os.environ.get("LOCALAPPDATA") or os.path.expanduser("~")
    return os.path.join(base, "ShiftKeeperServer", "data")


def port_free(port: int, host: str = "0.0.0.0") -> bool:
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    try:
        s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        s.bind((host, port))
        return True
    except OSError:
        return False
    finally:
        s.close()


class Server:
    def __init__(self, data_dir: str | None = None, http_port: int = HTTP_PORT,
                 udp_port: int = UDP_PORT):
        setup_console()
        self.data_dir = os.path.abspath(data_dir or default_data_dir())
        os.makedirs(self.data_dir, exist_ok=True)
        self.http_port = int(http_port)
        self.udp_port = int(udp_port)
        self.db_path = os.path.join(self.data_dir, "shiftkeeper.db")
        self.pid_path = os.path.join(self.data_dir, "server.pid")
        self.store = Store(self.db_path)
        self.app = App(self.store, self.data_dir, self.http_port)
        self.http: object | None = None
        self.http_thread: threading.Thread | None = None
        self.discovery: Discovery | None = None
        self._started_at = 0.0

    # -------------------------------------------------------------- 日志
    def log(self, msg: str, level: str = "INFO") -> None:
        line = f"[{time.strftime('%H:%M:%S')}] [{level}] {msg}"
        try:
            print(line, flush=True)
        except Exception:
            pass
        try:
            self.store.log(msg, level)
        except Exception:
            pass
        try:
            with open(os.path.join(self.data_dir, "server.log"), "a", encoding="utf-8") as f:
                f.write(f"{time.strftime('%Y-%m-%d %H:%M:%S')} [{level}] {msg}\n")
        except Exception:
            pass

    # -------------------------------------------------------------- 启动
    def start(self) -> None:
        if not port_free(self.http_port):
            raise RuntimeError(f"端口 {self.http_port} 已被占用（可能已经有一个服务在跑）")
        self.http = make_server(self.app, "0.0.0.0", self.http_port)
        self.http_thread = threading.Thread(target=self.http.serve_forever,  # type: ignore[union-attr]
                                            kwargs={"poll_interval": 0.5},
                                            name="http", daemon=True)
        self.http_thread.start()
        self.discovery = Discovery(self.store, self.http_port, self.udp_port, self.log)
        self.discovery.start()
        self._started_at = time.time()
        self._write_pid()
        self.log(f"{APP_NAME} v{APP_VERSION} 已启动")
        self.log(f"HTTP 接口 http://{lan_ip()}:{self.http_port}   控制台 /admin")
        self.log(f"UDP 发现 {self.udp_port}   数据目录 {self.data_dir}")
        self.log(f"当前配置版本 {self.store.version}，排班表 {self.store.get('roster_filename') or '未导入'}")
        self._ensure_firewall()

    def _ensure_firewall(self) -> None:
        """每次启动自检：规则没放行就补一条（计划任务以最高权限跑，所以开机即自愈）。

        """
        try:
            from . import installer
            ok, detail = installer.firewall_ensure()
        except Exception as e:  # noqa: BLE001
            self.log(f"防火墙自检跳过：{e}", "WARN")
            return
        if ok:
            self.log("防火墙：本程序入站已放行（手机可直接发现）")
        else:
            self.log(f"防火墙未放行：{detail}；手机可能发现不了服务，"
                     f"可在控制台点「一键放行」或右键以管理员身份运行 --fix-firewall", "WARN")

    def _write_pid(self) -> None:
        try:
            with open(self.pid_path, "w", encoding="utf-8") as f:
                json.dump({"pid": os.getpid(), "httpPort": self.http_port,
                           "udpPort": self.udp_port, "startedAt": int(time.time())}, f)
        except Exception:
            pass

    def serve_forever(self) -> None:
        self.start()
        try:
            while True:
                time.sleep(0.6)
        except KeyboardInterrupt:
            self.stop()

    def stop(self) -> None:
        self.log("正在停止服务…")
        try:
            if self.discovery:
                self.discovery.stop()
        except Exception:
            pass
        try:
            if self.http:
                self.http.shutdown()      # type: ignore[attr-defined]
                self.http.server_close()  # type: ignore[attr-defined]
        except Exception:
            pass
        if self._started_at:
            mins = int((time.time() - self._started_at) / 60)
            self.log(f"服务已停止，本次运行 {mins} 分钟")
        try:
            if os.path.exists(self.pid_path):
                os.remove(self.pid_path)
        except Exception:
            pass
        try:
            self.store.close()
        except Exception:
            pass


def read_pid(data_dir: str | None = None) -> dict | None:
    path = os.path.join(data_dir or default_data_dir(), "server.pid")
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return None


def pid_alive(pid: int) -> bool:
    if not pid:
        return False
    if os.name == "nt":
        try:
            import ctypes
            PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
            h = ctypes.windll.kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, int(pid))
            if not h:
                return False
            code = ctypes.c_ulong()
            ok = ctypes.windll.kernel32.GetExitCodeProcess(h, ctypes.byref(code))
            ctypes.windll.kernel32.CloseHandle(h)
            return bool(ok) and code.value == 259  # STILL_ACTIVE
        except Exception:
            return False
    try:
        os.kill(int(pid), 0)
        return True
    except Exception:
        return False
