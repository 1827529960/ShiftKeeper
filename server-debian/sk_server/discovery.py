# -*- coding: utf-8 -*-
"""UDP 服务发现。

手机端每秒广播 `SK_DISCOVER:<siteId>` 到 255.255.255.255:45678，
本服务收到后单播回 `SK_ANNOUNCE:<本机IP>:<httpPort>:<siteId>:<version>`。
"""
from __future__ import annotations

import socket
import threading
import time

from .const import ANNOUNCE_PREFIX, DISCOVER_PREFIX, UDP_PORT
from .util import lan_ip


class Discovery(threading.Thread):
    daemon = True

    def __init__(self, store, http_port: int, port: int = UDP_PORT, logger=None):
        super().__init__(name="udp-discovery")
        self.store = store
        self.http_port = http_port
        self.port = port
        self.logger = logger or (lambda msg, level="INFO": None)
        self._sock: socket.socket | None = None
        self._stop = threading.Event()
        self.hits = 0
        self._ip_cache = ("", 0.0)

    def _host(self) -> str:
        ip, ts = self._ip_cache
        if ip and time.time() - ts < 30:
            return ip
        ip = lan_ip()
        self._ip_cache = (ip, time.time())
        return ip

    def run(self) -> None:
        try:
            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
            try:
                s.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 256 * 1024)
            except OSError:
                pass
            s.bind(("0.0.0.0", self.port))
            s.settimeout(1.0)
            self._sock = s
        except OSError as e:
            self.logger(f"UDP {self.port} 绑定失败：{e}", "ERROR")
            return

        self.logger(f"UDP 发现服务已启动，监听 {self.port}")
        while not self._stop.is_set():
            try:
                data, addr = s.recvfrom(2048)
            except socket.timeout:
                continue
            except OSError:
                break
            try:
                text = data.decode("utf-8", "ignore").strip()
            except Exception:
                continue
            if not text.startswith(DISCOVER_PREFIX):
                continue
            site = text[len(DISCOVER_PREFIX):].strip() or "default"
            reply = (f"{ANNOUNCE_PREFIX}:{self._host()}:{self.http_port}:"
                     f"{self.store.site_id}:{self.store.version}")
            try:
                s.sendto(reply.encode("utf-8"), addr)      # 单播回发，不广播
                self.hits += 1
                if self.hits <= 5 or self.hits % 50 == 0:
                    self.logger(f"发现请求 {addr[0]} -> {reply}")
            except OSError:
                continue
        try:
            s.close()
        except Exception:
            pass

    def stop(self) -> None:
        self._stop.set()
        try:
            if self._sock:
                self._sock.close()
        except Exception:
            pass


def probe(host: str = "127.0.0.1", port: int = UDP_PORT, timeout: float = 1.5,
          site: str = "default") -> str | None:
    """自检用：向指定地址发一次发现包，返回服务端应答。"""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.settimeout(timeout)
    try:
        s.sendto((DISCOVER_PREFIX + site).encode("utf-8"), (host, port))
        data, _ = s.recvfrom(2048)
        return data.decode("utf-8", "ignore")
    except Exception:
        return None
    finally:
        s.close()
