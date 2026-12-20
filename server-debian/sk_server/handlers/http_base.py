# -*- coding: utf-8 -*-
"""HttpBase：HTTP 响应/请求解析/会话与管理员鉴权等公用胶水（Mixin）。"""

from __future__ import annotations

import base64
import json
import os
import threading
import time
import traceback
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

from .. import roster as roster_mod
from .. import webui
from ..const import (ALL_PERMISSIONS, APP_NAME, APP_VERSION, APP_VERSION_CODE,
                    DEFAULT_CLIENT_SETTINGS, DEFAULT_POSITION_PERMISSIONS, HTTP_PORT,
                    PERMISSION_GROUPS, PERMISSION_LABELS, SHIFT_DEFS,
                    SHIFT_ORDER, SHIFT_PRESETS, UDP_PORT, apply_preset,
                    preset_by_id)
from ..store import Store
from ..util import fmt_ms, lan_ip, now_ms, sha256_hex
from ..api_app import MAX_BODY, KIND_LABEL, fw_info, _roster_dates_first_last, re_split, _pattern_text, _fw_cache

from http.server import BaseHTTPRequestHandler


class HttpBase(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):  # 静默，日志自己写
        pass

    def _send(self, code: int, body: bytes, ctype: str = "application/json; charset=utf-8",
              extra: dict | None = None) -> None:
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Headers", "Content-Type, X-Auth-Token, X-Admin-Token")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        try:
            self.wfile.write(body)
        except Exception:
            pass

    def _json(self, code: int, obj) -> None:
        self._send(code, json.dumps(obj, ensure_ascii=False).encode("utf-8"))

    def _file(self, data: bytes, filename: str,
              ctype: str = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet") -> None:
        from urllib.parse import quote
        self._send(200, data, ctype, {
            "Content-Disposition": f"attachment; filename=template.xlsx; filename*=UTF-8''{quote(filename)}"
        })

    def _read_json(self) -> dict:
        try:
            n = int(self.headers.get("Content-Length") or 0)
        except ValueError:
            n = 0
        if n <= 0:
            return {}
        if n > MAX_BODY:
            raise ValueError("请求体过大")
        raw = self.rfile.read(n)
        try:
            return json.loads(raw.decode("utf-8"))
        except Exception:
            return {}

    def _client_account(self) -> tuple[dict | None, str]:
        """返回 (账号, 错误)。没有 token 也算正常（未登录）。"""
        token = (self.headers.get("X-Auth-Token") or "").strip()
        if not token:
            return None, ""
        acc = self.app.account_by_token(token)
        if not acc:
            return None, "登录失效"
        return acc, ""

    def _admin_ok(self, query: dict | None = None) -> bool:
        token = (self.headers.get("X-Admin-Token") or "").strip()
        if not token and query:
            token = (query.get("token") or [""])[0]
        return self.app.store.check_session(token)

    def _session_of_request(self) -> dict | None:
        """当前请求的会话（管理员或已开放的个人登录）。"""
        token = (self.headers.get("X-Admin-Token") or "").strip()
        if not token:
            try:
                q = parse_qs(urlparse(self.path).query)
                token = (q.get("token") or [""])[0]
            except Exception:
                token = ""
        return self.app.store.session_info(token) if token else None

    def do_OPTIONS(self):  # noqa: N802
        self._send(204, b"")
