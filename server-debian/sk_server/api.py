# -*- coding: utf-8 -*-
"""服务端 HTTP 入口：只做路由分发（do_GET/do_POST），业务在各 Route mixin / App 门面。"""

from __future__ import annotations

import base64
import json
import os
import threading
import time
import traceback
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

from . import roster as roster_mod
from . import webui
from .const import (ALL_PERMISSIONS, APP_NAME, APP_VERSION, APP_VERSION_CODE,
                    DEFAULT_CLIENT_SETTINGS, DEFAULT_POSITION_PERMISSIONS, HTTP_PORT,
                    PERMISSION_GROUPS, PERMISSION_LABELS, SHIFT_DEFS,
                    SHIFT_ORDER, SHIFT_PRESETS, UDP_PORT, apply_preset,
                    preset_by_id)
from .store import Store
from .util import fmt_ms, lan_ip, now_ms, sha256_hex

from .api_app import App, fw_info, _roster_dates_first_last
from .handlers.admin import AdminRoutes
from .handlers.device import DeviceRoutes
from .handlers.http_base import HttpBase


class Handler(DeviceRoutes, AdminRoutes, HttpBase):
    """HTTP 处理器：GET/POST 路由分发（其余方法见 handlers/* 与 api_app.App）。"""
    def do_GET(self):  # noqa: N802
        self.app.requests += 1
        u = urlparse(self.path)
        path, query = u.path.rstrip("/") or "/", parse_qs(u.query)
        try:
            if path in ("/", "/admin", "/admin/index.html"):
                # 127.0.0.1 / localhost / 局域网 IP 一律直接出登录页：
                # 不同电脑上使用默认就是 127.0.0.1，不能强制跳到某个固定 IP。
                self._send(200, webui.index_html().encode("utf-8"), "text/html; charset=utf-8")
                return
            if path == "/admin/app.js":
                self._send(200, webui.app_js().encode("utf-8"), "application/javascript; charset=utf-8")
                return
            if path == "/admin/style.css":
                self._send(200, webui.style_css().encode("utf-8"), "text/css; charset=utf-8")
                return
            if path == "/favicon.ico":
                self._send(204, b"")
                return
            if path == "/ping":
                self._json(200, {"ok": True, "version": self.app.store.version,
                                 "site": self.app.store.site_id,
                                 "serverVersion": APP_VERSION,
                                 "serverVersionCode": APP_VERSION_CODE,
                                 "serverName": APP_NAME})
                return
            if path == "/config":
                self._handle_config()
                return
            if path == "/wait":
                self._handle_wait(query)
                return
            if path.startswith("/admin/api/"):
                self._handle_admin_get(path[len("/admin/api/"):], query)
                return
            self._json(404, {"error": "not found"})
        except Exception:
            self._fail()

    def do_POST(self):  # noqa: N802
        self.app.requests += 1
        u = urlparse(self.path)
        path = u.path.rstrip("/") or "/"
        try:
            if path == "/handshake":
                self._handle_handshake()
                return
            if path in ("/report", "/auth/register", "/auth/login", "/auth/password"):
                self._handle_client_post(path)
                return
            if path.startswith("/admin/api/"):
                self._handle_admin_post(path[len("/admin/api/"):])
                return
            self._json(404, {"error": "not found"})
        except Exception:
            self._fail()

    def _fail(self):
        detail = traceback.format_exc(limit=4)
        try:
            self.app.store.log("请求处理异常: " + detail.splitlines()[-1], "ERROR")
        except Exception:
            pass
        self._json(500, {"error": "服务端内部错误"})


def make_server(app: App, host: str = "0.0.0.0", port: int = HTTP_PORT) -> ThreadingHTTPServer:
    handler = type("BoundHandler", (Handler,), {"app": app})
    srv = ThreadingHTTPServer((host, port), handler)
    srv.daemon_threads = True
    return srv
