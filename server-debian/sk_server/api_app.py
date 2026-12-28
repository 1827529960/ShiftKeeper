# -*- coding: utf-8 -*-
"""服务端应用门面（App）：推送序号/在线/权限/排班下发/配置与设备令牌 + 共享常量。"""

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

MAX_BODY = 24 * 1024 * 1024          # 24MB，够放 10 万行 Excel
KIND_LABEL = {"DAY": "白班", "NIGHT": "夜班", "REST": "休息", "MAINTENANCE": "检修"}

_fw_cache: dict = {"at": 0.0, "data": None}


def fw_info(max_age: float = 8.0) -> dict:
    """防火墙规则状态（netsh 查询较慢，缓存几秒，避免每次刷新都跑子进程）。"""
    now = time.time()
    if _fw_cache["data"] and (now - _fw_cache["at"]) < max_age:
        return _fw_cache["data"]
    try:
        from . import installer
        data = installer.firewall_state()
    except Exception as e:  # noqa: BLE001
        data = {"ok": False, "error": str(e), "admin": False, "serviceRunning": False,
                "programRule": False, "httpRule": False, "udpRule": False}
    _fw_cache.update(at=now, data=data)
    return data

def _roster_dates_first_last(store) -> tuple[str, str]:
    """排班表覆盖的首尾日期（无数据返回 ("","")）。"""
    try:
        ds = json.loads(store.get("roster_dates") or "[]") or []
        if isinstance(ds, list) and ds:
            return str(ds[0]), str(ds[-1])
    except Exception:
        pass
    return "", ""

class App:
    """进程内共享状态。"""

    def __init__(self, store: Store, data_dir: str, http_port: int = HTTP_PORT):
        self.store = store
        self.data_dir = data_dir
        self.http_port = http_port
        self.started_at = int(time.time())
        self.lock = threading.Lock()
        self.requests = 0
        # 版本变更通知：长轮询（/wait）的线程在这里等待，
        # 任何一次 bump 都立刻唤醒，做到「下发即到手机」。
        self.version_cond = threading.Condition()
        # 在线状态：device_id -> {name, at, waiting, appVersion}
        # 「在线」= 最近 ONLINE_WINDOW_SECONDS 内有请求，或正挂在 /wait 长轮询上
        self.presence: dict[str, dict] = {}
        self.presence_lock = threading.Lock()

    ONLINE_WINDOW_SECONDS = 180

    # ---------------------------------------------------------- 定向推送
    def member_push_seq(self, name: str) -> int:
        """指定人员的推送序号：每点一次「推送给 TA」+1。"""
        if not name:
            return 0
        try:
            return int(self.store.get(f"push_seq:{name}", "0") or 0)
        except (TypeError, ValueError):
            return 0

    def push_to_member(self, name: str) -> int:
        """只把这个人标记为「有新配置」。

        - 在线：正挂着 /wait 的请求被唤醒，发现 pushId 变大 → 立即拉取
        - 离线：序号留在服务端，本人下次上线第一次 /wait 就命中（自动补发）
        其他人的 pushId 不变，不会被这条推送打扰。
        """
        seq = self.member_push_seq(name) + 1
        self.store.set(f"push_seq:{name}", str(seq))
        self.notify_version()
        return seq

    # ---------------------------------------------------------- 在线状态
    def touch_presence(self, acc: dict | None, waiting: bool = False) -> None:
        """手机每来一次请求就续期，控制台据此判断谁在线。"""
        if not acc:
            return
        device_id = acc.get("device_id") or ""
        if not device_id:
            return
        with self.presence_lock:
            self.presence[device_id] = {
                "name": acc.get("name") or "",
                "position": acc.get("position_name") or "",
                "appVersion": acc.get("app_version") or "",
                "at": time.time(),
                "waiting": bool(waiting),
            }

    def online_snapshot(self) -> dict[str, dict]:
        """device_id -> {online, waiting, secondsAgo, lastSeen}"""
        now = time.time()
        result: dict[str, dict] = {}
        with self.presence_lock:
            items = list(self.presence.items())
        for device_id, info in items:
            ago = int(now - float(info.get("at") or 0))
            result[device_id] = {
                "online": ago <= self.ONLINE_WINDOW_SECONDS,
                "waiting": bool(info.get("waiting")) and ago <= self.ONLINE_WINDOW_SECONDS,
                "secondsAgo": ago,
                "lastSeen": int(float(info.get("at") or 0) * 1000),
            }
        return result

    # ---------------------------------------------------------- 版本与推送
    def bump(self) -> int:
        """配置版本 +1，并立即唤醒所有正在等待的手机。"""
        v = self.store.bump_version()
        self.notify_version()
        return v

    def notify_version(self) -> None:
        with self.version_cond:
            self.version_cond.notify_all()

    def client_settings_payload(self, name: str = "") -> dict:
        """客户端可被服务端接管的设置。

        两层：全局 client_settings，成员级 client_settings:<称呼> 覆盖。
        只下发客户端的「行为开关」，不碰本机隐私与账号类设置。
        """
        data = dict(DEFAULT_CLIENT_SETTINGS)
        for key in ("client_settings", f"client_settings:{name}" if name else ""):
            if not key:
                continue
            raw = self.store.get(key, "") or ""
            if not raw:
                continue
            try:
                loaded = json.loads(raw)
                if isinstance(loaded, dict):
                    data.update({k: v for k, v in loaded.items() if k in DEFAULT_CLIENT_SETTINGS})
            except Exception:
                continue
        return data

    # ---------------------------------------------------------- 权限判定
    def permissions_for(self, name: str, position_id: str) -> tuple[str, list[str]]:
        """返回 (角色, 权限清单)。

        姓名命中「管理员名单」→ 全部 24 项；否则按职位配置。
        """
        store = self.store
        if name and name.strip() in store.admins():
            return "admin", list(ALL_PERMISSIONS)
        pos = store.position_by_id(position_id) if position_id else None
        if pos is None and name:
            member = store.member(name)
            if member and member.get("position"):
                pos = store.find_position_by_name(member["position"])
        if pos is None:
            return position_id or "", list(DEFAULT_POSITION_PERMISSIONS)
        if not pos["enabled"]:
            return pos["id"], list(DEFAULT_POSITION_PERMISSIONS)
        return pos["id"], list(pos["perms"])

    def positions_payload(self) -> list[dict]:
        # 带 perms 一起下发：改职位权限后，手机不用重新登录就能更新自己的权限
        return [{"id": p["id"], "name": p["name"], "order": p["sort"],
                 "enabled": p["enabled"], "perms": p.get("perms") or []}
                for p in self.store.positions()]

    def schedule_payload(self, name: str = "") -> dict | None:
        """按称呼/工号取个人排班。

        已注册但不在排班表里（或表里没有班次）的人：unassigned=True，客户端显示「未排班」，
        不再拿默认周期顶上（否则会误显示成别人周期里的班次，比如夜班）。
        没带身份（未登录/匿名）的请求仍用默认周期，兼容旧流程。
        """
        store = self.store
        unassigned = False
        cycle = None
        if name:
            m = store.member(name)
            cycle = (m or {}).get("cycle") or None
            if not cycle or not (cycle.get("pattern") or []):
                unassigned = True
                cycle = store.default_cycle() or None
        else:
            cycle = store.default_cycle() or None
        if not cycle or not (cycle.get("pattern") or []):
            if not unassigned:
                return None
            cycle = {"cycleId": "c_unassigned", "cycleName": "未排班", "cycleLength": 1,
                     "anchorDate": "2026-01-05", "pattern": ["rest"]}
        pattern = list(cycle.get("pattern") or [])
        defs = store.shift_defs()
        valid = {d["id"] for d in defs}
        unknown = sorted({p for p in pattern if p not in valid})
        if unknown:                       # 兜底：把客户端不认识的 code 换成休息，避免显示空白
            pattern = ["rest" if p in unknown else p for p in pattern]
        if int(cycle.get("cycleLength") or len(pattern)) != len(pattern):
            cycle["cycleLength"] = len(pattern)
        return {
            "cycleId": cycle.get("cycleId") or "c_default",
            "cycleName": cycle.get("cycleName") or "排班表",
            "cycleLength": int(cycle.get("cycleLength") or len(pattern)),
            "anchorDate": cycle.get("anchorDate") or "2026-01-05",
            "pattern": pattern,
            "shifts": roster_mod.shift_defs_for(pattern, defs),
            "version": store.version,
            # 排班表覆盖范围（导入数据的首尾日期）：范围外不排班（网页/手机都按这个钳制）
            "dateFrom": _roster_dates_first_last(store)[0],
            "dateTo": _roster_dates_first_last(store)[1],
            # 已注册但不在排班表里：客户端据此清空本地周期、显示「未排班」
            "unassigned": unassigned,
        }

    def config_payload(self, name: str = "", my_perms: list[str] | None = None) -> dict:
        payload = {
            "version": self.store.version,
            "timestamp": now_ms(),
            # 指定人员推送序号：与 version 一起用于判断「这份配置是不是新的」
            "pushId": self.member_push_seq(name),
            # 服务端自身版本（YYYYMMDDXX），客户端首页直接显示
            "serverVersion": APP_VERSION,
            "serverVersionCode": APP_VERSION_CODE,
            "schedule": self.schedule_payload(name),
            "positions": self.positions_payload(),
            # 服务端可接管的客户端行为开关（提醒/常驻/个性化）
            "settings": self.client_settings_payload(name),
            # 预留扩展槽：以后新增能力（新指令/新配置块）放这里，
            # 客户端 ignoreUnknownKeys=true 会忽略不认识字段，不用改版本号也能渐进升级
            "ext": {},
        }
        if my_perms is not None:
            # 已登录手机：把「本人」的最新权限一起下发（服务端改权限 → 手机即时生效）
            payload["myPermissions"] = my_perms
        return payload

    # ---------------------------------------------------------- 账号令牌
    def token_for(self, device_id: str, password_hash: str) -> str:
        return sha256_hex(f"{device_id}:{password_hash}")[:32]

    def account_by_token(self, token: str) -> dict | None:
        if not token:
            return None
        for acc in self.store.accounts():
            if self.token_for(acc["device_id"], acc["password_hash"]) == token:
                return acc
        return None


def re_split(text: str) -> list[str]:
    import re
    return [x for x in re.split(r"[,，;；\s、]+", text or "") if x]


def _pattern_text(pattern: list[str]) -> str:
    """周期序列的可读短写（用客户端那 6 个班次名）。"""
    short = {"day": "白", "mid": "中", "night": "前夜", "night2": "后夜",
             "maint": "检", "rest": "休"}
    return " ".join(short.get(p, p) for p in pattern)
