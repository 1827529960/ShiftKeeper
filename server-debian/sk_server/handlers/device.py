# -*- coding: utf-8 -*-
"""DeviceRoutes：设备侧接口（握手/配置/长轮询/认证/个人周期/上报）。"""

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



class DeviceRoutes:
    def _handle_handshake(self):
        """握手：手机 UDP 发现服务端后确认一次。

        - 成功即表示「这台手机 ↔ 这台电脑」通路可用，客户端随后把地址写进本地
        - 顺带把服务端版本回给客户端首页显示
        - 带 deviceId 时记一次活跃（在线状态更准）
        """
        try:
            data = self._read_json()
        except Exception:
            data = {}
        device_id = (data.get("deviceId") or "").strip()
        if device_id:
            acc = self.app.store.account(device_id)
            if acc:
                self.app.touch_presence(acc)
                try:
                    self.app.store.touch_account(device_id, data.get("appVersion") or "")
                except Exception:
                    pass
        self._json(200, {
            "ok": True,
            "site": self.app.store.site_id,
            "version": self.app.store.version,
            "serverVersion": APP_VERSION,
            "serverVersionCode": APP_VERSION_CODE,
            "timestamp": now_ms(),
        })
        # 握手只发生在 App 启动或重连，记日志便于核对「手机是否连上」
        try:
            self.app.store.log(f"握手：dev={device_id[:8] or '(无deviceId)'} "
                               f"v{data.get('appVersion') or '?'} "
                               f"站点={self.app.store.site_id} "
                               f"排班版本={self.app.store.version}")
        except Exception:
            pass

    def _schedule_name(self, acc) -> str:
        """手机账号在排班表里的登记名：先按称呼，找不到再按工号。

        导入排班表不要求人已注册（可以先排好班，人员之后再装 App 注册）：
        表里 A 列填姓名就按称呼对上，填工号就按工号对上。
        """
        if not acc:
            return ""
        name = (acc.get("name") or "").strip()
        store = self.app.store
        if name and store.member(name):
            return name
        no = (acc.get("employee_no") or "").strip()
        if no and store.member(no):
            return no
        return name

    def _push_accounts(self) -> int:
        """点名推送所有已注册账号（不改变排班配置版本号）。

        权限/职位变更走这条通道：手机 /wait 的 pushId 变 → 拉 /config → myPermissions 更新，
        客户端内部权限随之改变，但排班「配置版本」不动（版本号只属于排班/班次/周期）。
        """
        n = 0
        for a in self.app.store.accounts():
            try:
                self.app.push_to_member(self._schedule_name(a) or (a.get("name") or ""))
                n += 1
            except Exception:
                pass
        return n

    def _acc_perms(self, acc) -> list[str] | None:
        """已登录账号的实时权限（服务端改职位权限后，随配置一起下发）。"""
        if not acc:
            return None
        try:
            _role, perms = self.app.permissions_for(acc.get("name") or "",
                                                   acc.get("position_id") or "")
            return perms
        except Exception:
            return None

    def _handle_config(self):
        acc, err = self._client_account()
        if err:
            self._json(401, {"message": err})
            return
        name = self._schedule_name(acc)
        payload = self.app.config_payload(name, my_perms=self._acc_perms(acc))
        if acc:                                  # 记录这台手机已经拿到哪个版本
            self.app.touch_presence(acc)
            try:
                self.app.store.seen_config(acc["device_id"], int(payload["version"]))
            except Exception:
                pass
        self._json(200, payload)
        # 拉配置比较频繁（每轮同步一次）：只在版本变化或每 20 次记一条，避免刷屏
        try:
            ver = payload.get("version")
            if (getattr(self.app, "_cfg_log_version", None) != ver
                    or self.app.requests % 20 == 0):
                self.app.store.log(f"拉取配置：{name or '匿名'} v{ver} "
                                   f"dev={((acc or {}).get('device_id') or '')[:8]}")
                self.app._cfg_log_version = ver
        except Exception:
            pass

    def _handle_wait(self, query: dict):
        """长轮询：等到配置版本变化或超时。

        手机端带 `since=本地已应用的版本`：
        - 服务端版本更新 → 立即返回完整配置（下发即到，不用等轮询间隔）
        - 版本没变 → 最多挂 25 秒后返回 `changed=false`
        - 手机离线再上线时 `since` 落后，第一次请求立即命中（离线补偿）
        """
        acc, err = self._client_account()
        if err:
            self._json(401, {"message": err})
            return
        name = self._schedule_name(acc)
        try:
            since = int((query.get("since") or ["0"])[0])
        except (TypeError, ValueError):
            since = 0
        try:
            push_since = int((query.get("push") or ["0"])[0])
        except (TypeError, ValueError):
            push_since = 0
        try:
            timeout = float((query.get("timeout") or ["25"])[0])
        except (TypeError, ValueError):
            timeout = 25.0
        timeout = max(1.0, min(timeout, 30.0))

        deadline = time.time() + timeout
        # 挂上长轮询就视为在线：手机在线时一定有一条 /wait 挂着
        self.app.touch_presence(acc, waiting=True)
        while True:
            current = self.app.store.version
            cur_push = self.app.member_push_seq(name)
            # 全局版本变化或「点名推送给本人」都会立即放行
            if current > since or cur_push > push_since:
                payload = self.app.config_payload(name, my_perms=self._acc_perms(acc))
                payload["changed"] = True
                self.app.touch_presence(acc)
                if acc:
                    try:
                        self.app.store.seen_config(acc["device_id"], int(payload["version"]))
                    except Exception:
                        pass
                self._json(200, payload)
                # 推送下发记一条：这是「改完几秒内到手机」的可核对凭据
                try:
                    why = "点名推送" if cur_push > push_since else "配置更新"
                    self.app.store.log(f"推送下发（{why}）：{name or '匿名'} "
                                       f"v{payload.get('version')} dev="
                                       f"{(acc or {}).get('device_id', '')[:8]}")
                except Exception:
                    pass
                return
            remaining = deadline - time.time()
            if remaining <= 0:
                self.app.touch_presence(acc)
                self._json(200, {"version": current, "pushId": cur_push,
                                 "changed": False, "timestamp": now_ms()})
                return
            with self.app.version_cond:
                self.app.version_cond.wait(min(remaining, 1.0))

    def _handle_client_post(self, path: str):
        data = self._read_json()
        store = self.app.store
        device_id = (data.get("deviceId") or "").strip()
        if not device_id:
            self._json(400, {"ok": False, "message": "缺少 deviceId"})
            return

        if path in ("/auth/register", "/auth/login"):
            self._auth_common(device_id, data, register=(path == "/auth/register"))
            return

        if path == "/auth/password":
            acc = store.account(device_id)
            if not acc:
                self._json(404, {"ok": False, "message": "该设备尚未注册"})
                return
            if acc["password_hash"] != (data.get("oldHash") or ""):
                self._json(401, {"ok": False, "message": "原密码不正确"})
                return
            new_hash = (data.get("newHash") or "").strip()
            if not new_hash:
                self._json(400, {"ok": False, "message": "新密码不能为空"})
                return
            store.update_account(device_id, password_hash=new_hash, must_change=0)
            acc = store.account(device_id) or acc
            self._json(200, self._auth_response(acc, message="密码已更新"))
            return

        if path == "/report":
            name = (data.get("displayName") or "").strip()
            employee_no = (data.get("employeeNo") or "").strip()
            position_id = (data.get("positionId") or "").strip()
            position_name = (data.get("positionName") or "").strip()
            if position_id and not position_name:
                pos = store.position_by_id(position_id)
                position_name = pos["name"] if pos else ""
            if not position_id and position_name:
                pos = store.find_position_by_name(position_name)
                position_id = pos["id"] if pos else ""
            store.save_report(device_id, data)
            acc = store.account(device_id)
            if acc:
                store.update_account(device_id, name=name or acc["name"],
                                     employee_no=employee_no or (acc.get("employee_no") or ""),
                                     position_id=position_id or acc["position_id"],
                                     position_name=position_name or acc["position_name"],
                                     app_version=data.get("appVersion") or acc["app_version"])
                store.touch_account(device_id, data.get("appVersion") or "")
                # 上报即在线续期：控制台「谁在线」以最近请求时间为准
                self.app.touch_presence(store.account(device_id))
            store.log(f"上报：{name or '(无名)'}"
                      f"{'（工号 ' + employee_no + '）' if employee_no else ''} / "
                      f"{position_name or '(未选职位)'} "
                      f"v{data.get('appVersion', '?')} dev={device_id[:8]}")
            self._json(200, {
                "accepted": True,
                "configVersion": store.version,
                "positions": self.app.positions_payload(),
                "message": "",
            })
            return

        self._json(404, {"error": "not found"})

    def _auth_common(self, device_id: str, data: dict, register: bool):
        store = self.app.store
        pwd_hash = (data.get("passwordHash") or "").strip()
        name = (data.get("displayName") or "").strip()
        position_id = (data.get("positionId") or "").strip()
        position_name = (data.get("positionName") or "").strip()

        acc = store.account(device_id)
        if register and acc:
            # 客户端重注册：按登录处理，避免设备号冲突
            register = False

        if not register:
            if not acc:
                self._json(404, {"ok": False, "message": "该设备尚未注册，请先注册"})
                return
            if pwd_hash and acc["password_hash"] != pwd_hash:
                self._json(401, {"ok": False, "message": "密码错误"})
                return
            if name and name != acc["name"]:
                store.update_account(device_id, name=name)
            store.touch_account(device_id, data.get("appVersion") or "")
            acc = store.account(device_id) or acc
            store.log(f"登录：{acc['name'] or '(无名)'} dev={device_id[:8]}")
            self._json(200, self._auth_response(acc, message=""))
            return

        # 新注册
        if not pwd_hash:
            self._json(400, {"ok": False, "message": "缺少密码摘要"})
            return
        if position_id and not position_name:
            pos = store.position_by_id(position_id)
            position_name = pos["name"] if pos else ""
        if not position_id and position_name:
            pos = store.find_position_by_name(position_name)
            position_id = pos["id"] if pos else ""
        # 排班表里登记过这个人，但手机没选职位 -> 自动带上表里的职位
        if not position_id and name:
            m = store.member(name)
            if m and m.get("position"):
                pos = store.find_position_by_name(m["position"])
                if pos:
                    position_id, position_name = pos["id"], pos["name"]

        role, _perms = self.app.permissions_for(name, position_id)
        must_change = 1 if pwd_hash == store.admin_hash else 0
        employee_no = (data.get("employeeNo") or "").strip()
        store.upsert_account(device_id, name, pwd_hash, position_id, position_name,
                             must_change=bool(must_change),
                             app_version=data.get("appVersion") or "",
                             employee_no=employee_no)
        acc = store.account(device_id)
        store.log(f"注册：{name or '(无名)'} / {position_name or '(未选职位)'} "
                  f"{'工号 ' + employee_no + ' ' if employee_no else ''}"
                  f"dev={device_id[:8]} 角色={role}")
        self._json(200, self._auth_response(acc, message="注册成功"))

    def _auth_response(self, acc: dict, message: str = "") -> dict:
        role, perms = self.app.permissions_for(acc.get("name", ""), acc.get("position_id", ""))
        return {
            "ok": True,
            "message": message,
            "account": {
                "token": self.app.token_for(acc["device_id"], acc["password_hash"]),
                "userId": acc["device_id"][:16],
                "role": role,
                "permissions": perms,
                "mustChangePassword": bool(acc.get("must_change")),
            },
            "positions": self.app.positions_payload(),
        }

    def _me_state(self, store) -> dict:
        """当前登录者信息 + 个人排班周期（个人登录才给 meCycle）。"""
        me = self._session_of_request() or {"kind": "admin", "who": "admin", "perms": ["*"]}
        who = (me.get("who") or "").strip()
        out = {"me": {"kind": me.get("kind") or "admin", "who": who or "admin",
                      "perms": me.get("perms") or []}}
        if me.get("kind") == "user" and who:
            # 登录者用称呼，排班表里可能登记的是工号（先排班后注册）→ 先称呼后工号
            mm = store.member(who)
            if not mm:
                acc = next((a for a in store.accounts()
                            if (a.get("name") or "") == who), None)
                no = ((acc or {}).get("employee_no") or "").strip()
                if no:
                    mm = store.member(no)
            if mm:
                mc = mm.get("cycle") or {}
                out["meCycle"] = {
                    "cycleName": mc.get("cycleName", ""),
                    "cycleLength": mc.get("cycleLength"),
                    "anchorDate": mc.get("anchorDate", ""),
                    "pattern": mc.get("pattern") or [],
                    "patternText": _pattern_text(mc.get("pattern") or []),
                }
        return out
