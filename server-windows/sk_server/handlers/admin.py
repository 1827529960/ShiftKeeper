# -*- coding: utf-8 -*-
"""AdminRoutes：管理后台接口（state/职位/成员/账号/设置/日志/导入/推送等）。"""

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



class AdminRoutes:
    def _handle_admin_get(self, action: str, query: dict):
        if action == "meta":
            # 登录页先拿站点信息（不需要鉴权）
            self._json(200, {
                "app": "倒班助手服务端",
                "site": self.app.store.site_id,
                # 程序版本（A.B.C.D）与排班配置版本（YYYYMMDDXX）分开给，
                # 登录页显示程序版本，别把 2026121502 这类配置版本当成程序版本
                "serverVersion": APP_VERSION,
                "serverVersionCode": APP_VERSION_CODE,
                "version": self.app.store.version,
                "ip": lan_ip(),
                "httpPort": self.app.http_port,
                "udpPort": UDP_PORT,
                "mustChangeAdminPwd": self.app.store.get("must_change_admin_pwd") == "1",
            })
            return
        if not self._admin_ok(query):
            self._json(401, {"error": "未登录或登录已过期"})
            return

        store = self.app.store
        if action == "calendar":
            # 自然月日历：农历、传统节日、法定假日、调休（概览日历用）
            from .. import calendar_util
            try:
                year = int((query.get("year") or [time.localtime().tm_year])[0])
                month = int((query.get("month") or [time.localtime().tm_mon])[0])
            except (TypeError, ValueError):
                self._json(400, {"error": "年份/月份格式不对"})
                return
            if not (1900 <= year <= 2100 and 1 <= month <= 12):
                self._json(400, {"error": "年份需 1900-2100，月份 1-12"})
                return
            self._json(200, calendar_util.month_calendar(year, month))
            return
        if action == "state":
            self._json(200, self._admin_state())
            return
        if action == "logs":
            limit = 200
            try:
                limit = int((query.get("limit") or ["200"])[0])
            except Exception:
                pass
            self._json(200, {"logs": store.logs(limit)})
            return
        if action == "client_settings":
            self._json(200, {"settings": self.app.client_settings_payload(),
                             "defaults": DEFAULT_CLIENT_SETTINGS})
            return
        if action == "update_check":
            # 查 Gitee 上有没有更高版本的「服务端」包（tag 前缀 server-v）
            from .. import updater
            token = (query.get("giteeToken") or [""])[0]
            try:
                found = updater.latest(token)
                self._json(200, {"ok": True, "current": APP_VERSION,
                                 "currentCode": APP_VERSION_CODE,
                                 "latest": found})
            except Exception as e:  # noqa: BLE001
                self._json(200, {"ok": False, "current": APP_VERSION,
                                 "currentCode": APP_VERSION_CODE,
                                 "error": f"检查失败：{e}"})
            return
        if action == "check_update":
            # 检查服务端更新：和客户端「检查更新」一样，只认 Gitee 的 server-v* 版本
            try:
                from .. import updater as updater_mod
                best = updater_mod.latest("")
            except Exception as e:                       # noqa: BLE001
                self._json(200, {"ok": False, "hasUpdate": False,
                                 "current": APP_VERSION,
                                 "message": f"检查更新失败：{e}"})
                return
            self._json(200, {
                "ok": True,
                "current": APP_VERSION,
                "hasUpdate": bool(best),
                "latest": (best or {}).get("version", ""),
                "assetUrl": (best or {}).get("assetUrl", ""),
                "size": (best or {}).get("size", 0),
            })
            return
        if action == "template":
            # 按当前倒班制度现场生成模板（两班/三班/四班的示例班次与备注不同）
            preset = store.shift_preset()
            # 已注册的工号账号一并导出到模板（admin 是本机账号，不在 store.accounts() 里）
            accounts = [
                {"name": a.get("name") or "",
                 "employee_no": a.get("employee_no") or "",
                 "position": a.get("position_name") or ""}
                for a in store.accounts()
            ]
            accounts.sort(key=lambda a: (a["employee_no"] or a["name"] or ""))
            data = roster_mod.template_bytes(preset_id=preset, accounts=accounts)
            label = {"two": "两班倒", "three": "三班倒", "four": "四班倒"}.get(preset, "两班倒")
            store.log(f"导出模板（{len(data)} 字节，按制度 {label}，含已注册工号账号 {len(accounts)} 个）")
            self._file(data, f"排班表模板-{label}.xlsx")
            return
        if action == "export":
            dates = list(store.get("roster_dates") and json.loads(store.get("roster_dates") or "[]") or [])
            members = store.members()
            persons = []
            for m in members:
                persons.append({"name": m["name"], "position": m["position"],
                                "codes": m["codes"], "stats": m["stats"]})
            if not dates:
                self._json(400, {"error": "还没有导入排班表"})
                return
            path = os.path.join(self.app.data_dir, "导出排班表.xlsx")
            roster_mod.export_roster_xlsx(path, dates, persons, preset_id=store.shift_preset())
            self._file(open(path, "rb").read(), "排班表-导出.xlsx")
            return
        self._json(404, {"error": "not found"})

    def _admin_state(self) -> dict:
        store = self.app.store
        members = []
        for m in store.members():
            cycle = m.get("cycle") or {}
            members.append({
                "name": m["name"], "position": m["position"],
                "cycleLength": cycle.get("cycleLength"),
                "cycleName": cycle.get("cycleName", ""),
                "anchorDate": cycle.get("anchorDate", ""),
                # 迷你日历按原始 pattern 推算每天班次
                "pattern": cycle.get("pattern") or [],
                "patternText": _pattern_text(cycle.get("pattern") or []),
                "stats": m["stats"],
            })
        accounts = []
        presence = self.app.online_snapshot()
        # 管理员账号固定为 admin：服务端本机账号，不算手机注册用户
        accounts.append({
            "deviceId": "", "name": "admin", "employeeNo": "admin",
            "positionId": "", "positionName": "管理员",
            "lastSeen": "本机", "appVersion": "",
            "mustChange": str(store.get("must_change_admin_pwd") or "") == "1",
            "isAdmin": True, "managed": True,
            "online": True, "waiting": False, "seenSecondsAgo": 0,
        })
        for a in store.accounts():
            p = presence.get(a["device_id"]) or {}
            accounts.append({
                "deviceId": a["device_id"], "name": a["name"],
                "employeeNo": a.get("employee_no") or "",
                "positionId": a["position_id"], "positionName": a["position_name"],
                "lastSeen": fmt_ms(a["last_seen"]), "appVersion": a["app_version"],
                "mustChange": bool(a["must_change"]),
                "isAdmin": a["name"] in store.admins(),
                # 在线 = 3 分钟内有请求；waiting = 正挂着长轮询（实时推送通道已连上）
                "online": bool(p.get("online")),
                "waiting": bool(p.get("waiting")),
                "seenSecondsAgo": p.get("secondsAgo"),
            })
        online_count = sum(1 for a in accounts if a["online"])
        positions = []
        for p in store.positions():
            positions.append({"id": p["id"], "name": p["name"], "sort": p["sort"],
                              "enabled": p["enabled"], "perms": p["perms"]})
        default_cycle = store.default_cycle()
        return {
            "app": {
                "site": store.site_id, "version": store.version,
                # 程序版本（A.B.C.D，与客户端一致）与配置版本（YYYYMMDDXX）分开给
                "serverVersion": APP_VERSION, "serverVersionCode": APP_VERSION_CODE,
                "ip": lan_ip(), "httpPort": self.app.http_port, "udpPort": UDP_PORT,
                "uptimeSeconds": int(time.time()) - self.app.started_at,
                "requests": self.app.requests,
                "admins": store.admins(),
                "mustChangeAdminPwd": store.get("must_change_admin_pwd") == "1",
            },
            "roster": store.roster_summary(),
            "firewall": fw_info(),
            "shifts": store.shift_defs(),
            "shiftPreset": store.shift_preset(),
            "shiftPresets": [{"id": p["id"], "name": p["name"], "summary": p["summary"],
                              "pattern": p["pattern"], "cycleLength": p["cycleLength"],
                              "times": {k: list(v) for k, v in p["times"].items()}}
                             for p in SHIFT_PRESETS],
            "sync": store.sync_stats(),
            "defaultCycle": {
                "cycleName": default_cycle.get("cycleName", ""),
                "cycleLength": default_cycle.get("cycleLength"),
                "anchorDate": default_cycle.get("anchorDate", ""),
                # 原始 pattern（班次 id 数组）给日历按天排班用；patternText 仅供文字展示
                "pattern": default_cycle.get("pattern") or [],
                "patternText": _pattern_text(default_cycle.get("pattern") or []),
            },
            # 当前登录者（个人登录时给出「我」的周期，概览只展示个人周期）
            **self._me_state(store),
            "members": members,
            "accounts": accounts,
            "positions": positions,
            "reports": store.reports()[:50],
            # 服务端当前接管中的客户端设置（控制台表单初值）
            "clientSettings": self.app.client_settings_payload(),
            "clientSettingsDefaults": DEFAULT_CLIENT_SETTINGS,
            "permissions": {
                "all": ALL_PERMISSIONS,
                "labels": PERMISSION_LABELS,
                "groups": [{"name": n, "items": items} for n, items in PERMISSION_GROUPS],
            },
            "logs": store.logs(80),
        }

    def _handle_admin_post(self, action: str):
        store = self.app.store
        data = self._read_json()

        if action == "login":
            account = (data.get("account") or "").strip()
            pwd = (data.get("password") or "").strip()
            if not pwd:
                self._json(400, {"error": "请输入密码"})
                return
            if account:
                # 个人登录：工号或称呼 + 个人密码（与客户端同一套账号）
                hash_v = sha256_hex(pwd)
                acc = None
                for a in store.accounts():
                    if ((a.get("employee_no") or "").strip() == account
                            or (a.get("name") or "").strip() == account):
                        if a["password_hash"] == hash_v:
                            acc = a
                            break
                if not acc:
                    store.log("个人登录失败：工号/称呼或密码不正确", "WARN")
                    self._json(401, {"error": "工号 / 称呼或密码不正确"})
                    return
                role, perms = self.app.permissions_for(acc.get("name") or "",
                                                       acc.get("position_id") or "")
                is_admin = (acc.get("name") or "") in store.admins()
                who = acc.get("name") or acc.get("employee_no") or ""
                token = store.create_session(kind="admin" if is_admin else "user",
                                             who=who, perms=perms)
                store.log(f"个人登录：{who}（工号 {acc.get('employee_no') or '-'}）")
                self._json(200, {
                    "token": token, "role": "admin" if is_admin else "user",
                    "who": who, "perms": perms, "mustChange": False,
                })
                return
            if sha256_hex(pwd) != store.admin_hash:
                store.log("管理后台登录失败：密码错误", "WARN")
                self._json(401, {"error": "密码不正确"})
                return
            token = store.create_session(kind="admin", who="admin", perms=["*"])
            store.log("管理后台登录成功")
            self._json(200, {"token": token, "role": "admin", "who": "admin",
                             "perms": ["*"],
                             "mustChange": store.get("must_change_admin_pwd") == "1"})
            return

        if not self._admin_ok():
            self._json(401, {"error": "未登录或登录已过期"})
            return

        if action == "logout":
            store.drop_session((self.headers.get("X-Admin-Token") or "").strip())
            self._json(200, {"ok": True})
            return

        if action == "import":
            self._admin_import(data)
            return

        if action == "push_one":
            self._admin_push_one(data)
            return

        if action == "update_download":
            # 下载服务端安装包到数据目录，双击安装即可覆盖升级
            from .. import updater
            url = (data.get("url") or "").strip()
            token = (data.get("giteeToken") or "").strip()
            if not url:
                self._json(400, {"error": "缺少下载地址"})
                return
            try:
                dest = os.path.join(self.app.data_dir, "update")
                path = updater.download(url, dest, token)
                store.log(f"下载服务端更新包：{os.path.basename(path)}")
                if os.name != "nt":
                    hint = f'已下载到 {path}；执行 sudo dpkg -i "{path}" 安装即可覆盖升级（数据会保留）'
                else:
                    hint = "双击该安装包即可覆盖升级（数据会保留）"
                self._json(200, {"ok": True, "path": path, "hint": hint})
            except Exception as e:  # noqa: BLE001
                self._json(500, {"error": f"下载失败：{e}"})
            return

        if action == "client_settings":
            self._admin_client_settings(data)
            return

        if action == "publish":
            v = self.app.bump()
            store.log(f"一键推送：版本号 -> {v}（手机下次拉取即生效）")
            self._json(200, {"ok": True, "version": v, "sync": store.sync_stats()})
            return

        if action == "positions":
            self._admin_positions(data)
            return

        if action == "members":
            self._admin_members(data)
            return

        if action == "accounts":
            self._admin_accounts(data)
            return

        if action == "settings":
            self._admin_settings(data)
            return

        if action == "shifts":
            self._admin_shifts(data)
            return

        if action == "firewall":
            from .. import installer
            st = installer.firewall_state()
            if st["ok"]:
                _fw_cache["at"] = 0.0
                self._json(200, {"ok": True, "state": st, "message": "防火墙已放行，无需处理"})
                return
            if st["admin"]:
                ok, detail = installer.firewall_add()
            elif os.environ.get("SK_NO_ELEVATE") == "1":
                ok, detail = False, "当前环境禁止提权（SK_NO_ELEVATE=1），无法写入防火墙规则"
            else:
                ok, detail = False, ""
                threading.Thread(target=installer.elevate_and_run,
                                 args=(["--fix-firewall", "--elevated"],),
                                 daemon=True).start()
                detail = "已在桌面弹出 UAC 提权窗口，请点「是」；数秒后刷新即可看到结果"
            _fw_cache["at"] = 0.0
            store.log(f"控制台请求放行防火墙：{detail}", "INFO" if ok else "WARN")
            self._json(200, {"ok": ok, "state": installer.firewall_state(), "message": detail})
            return

        if action == "logs":
            if (data.get("action") or "") == "clear":
                store.clear_logs()
                self._json(200, {"ok": True})
                return
            self._json(400, {"error": "未知操作"})
            return

        self._json(404, {"error": "not found"})

    def _admin_shifts(self, data: dict):
        """保存班次时间 / 倒班方式，并立刻让版本 +1（手机下次拉取即生效）。"""
        store = self.app.store
        preset_id = (data.get("preset") or "").strip()
        times = data.get("times") or {}
        names = data.get("names") or {}

        defs = {d["id"]: dict(d) for d in store.shift_defs()}
        if preset_id and preset_id != "custom":
            if not preset_by_id(preset_id):
                self._json(400, {"error": f"未知倒班方式：{preset_id}"})
                return
            defs = apply_preset(preset_id, defs)

        for sid, rng in (times or {}).items():
            if sid not in defs:
                continue
            try:
                start, end = int(rng[0]), int(rng[1])
            except Exception:
                self._json(400, {"error": f"{sid} 的时间格式不对"})
                return
            if not (0 <= start <= 1440 and 0 <= end <= 1440):
                self._json(400, {"error": f"{defs[sid]['name']} 的时间要在 00:00 ~ 24:00 之间"})
                return
            if defs[sid]["kind"] == "REST":      # 休息固定，不参与倒班
                defs[sid]["startMinute"], defs[sid]["endMinute"] = 0, 0
            else:
                defs[sid]["startMinute"], defs[sid]["endMinute"] = start, end

        for sid, nm in (names or {}).items():
            if sid in defs and str(nm).strip():
                defs[sid]["name"] = str(nm).strip()[:8]

        ordered = [defs[sid] for sid in SHIFT_ORDER if sid in defs]
        store.set_shift_defs(ordered)
        store.set_shift_preset(preset_id or (store.shift_preset() if not times else "custom"))
        version = self.app.bump()
        label = (preset_by_id(preset_id) or {}).get("name") or "自定义时间"
        store.log(f"更新班次与倒班方式（{label}）→ 版本 {version}")
        self._json(200, {"ok": True, "version": version, "preset": store.shift_preset(),
                         "shifts": store.shift_defs(), "sync": store.sync_stats()})

    def _admin_push_one(self, data: dict):
        """定向推送：只让指定人员更新，不打扰别人。

        - 在线（3 分钟内有请求，通常正挂着 /wait）→ 立即唤醒并返回新配置
        - 离线 → pushId 留在服务端，本人上线第一次 /wait 就命中
        """
        store = self.app.store
        name = (data.get("name") or "").strip()
        if not name:
            self._json(400, {"error": "缺少要推送的人"})
            return
        # 推送对象 = 排班表里的成员，或已注册的手机账号（两者可能只有一个）
        acc = next((a for a in store.accounts() if (a.get("name") or "") == name), None)
        key = self._schedule_name(acc) if acc else name
        has_member = bool(store.member(key)) or bool(store.member(name))
        has_account = acc is not None
        if not has_member and not has_account:
            self._json(404, {"error": f"没有叫「{name}」的成员或账号"})
            return

        seq = self.app.push_to_member(key)

        presence = self.app.online_snapshot()
        device_ids = [a["device_id"] for a in store.accounts() if a.get("name") == name]
        online = any((presence.get(d) or {}).get("online") for d in device_ids)
        waiting = any((presence.get(d) or {}).get("waiting") for d in device_ids)
        state = ("在线，已立即推送" if waiting else
                 "在线，下一条长轮询即返回" if online else
                 "当前离线，上线后自动推送")
        store.log(f"定向推送：「{name}」push #{seq}（{state}）")
        self._json(200, {"ok": True, "pushId": seq, "online": online,
                         "waiting": waiting, "message": state})

    def _admin_client_settings(self, data: dict):
        """保存服务端接管的客户端设置。

        - 不传 name → 写全局默认
        - 传 name → 只覆盖这位成员（排班与提醒可以一个人一套）
        保存后版本 +1，正在长轮询的手机立即收到（下发即到）。
        """
        store = self.app.store
        raw = data.get("settings") or {}
        if not isinstance(raw, dict):
            self._json(400, {"error": "settings 必须是对象"})
            return

        cleaned = {}
        for key, value in raw.items():
            if key not in DEFAULT_CLIENT_SETTINGS:
                continue
            default = DEFAULT_CLIENT_SETTINGS[key]
            if isinstance(default, bool):
                cleaned[key] = bool(value)
            elif isinstance(default, int):
                try:
                    cleaned[key] = max(0, min(1440, int(value)))
                except (TypeError, ValueError):
                    continue

        name = (data.get("name") or "").strip()
        store.set(f"client_settings:{name}" if name else "client_settings",
                  json.dumps(cleaned, ensure_ascii=False))
        v = self.app.bump()
        who = f"成员「{name}」" if name else "全局"
        store.log(f"更新客户端设置（{who}）：{cleaned} → 版本 {v}")
        self._json(200, {"ok": True, "version": v,
                         "settings": self.app.client_settings_payload(name)})

    def _admin_import(self, data: dict):
        store = self.app.store
        filename = (data.get("filename") or "").strip() or "roster.xlsx"
        b64 = data.get("data") or ""
        try:
            year = int(data.get("year") or time.localtime().tm_year)
        except Exception:
            year = time.localtime().tm_year
        dry = bool(data.get("dryRun"))
        publish = bool(data.get("publish", True))

        if not b64 and not dry:
            self._json(400, {"error": "没有收到文件内容"})
            return
        try:
            raw = base64.b64decode(b64) if b64 else b""
        except Exception:
            self._json(400, {"error": "文件内容解码失败"})
            return

        grid = roster_mod.read_grid(raw, filename)
        parsed = roster_mod.parse_roster(grid, year)
        persons = roster_mod.persons_with_cycles(parsed)
        dates = parsed["dates"]
        if not persons:
            self._json(400, {"error": "没有解析到人员排班",
                             "warnings": parsed["warnings"]})
            return

        preview = []
        for p in persons[:60]:
            c = p.get("cycle") or {}
            preview.append({
                "name": p["name"], "position": p["position"],
                "days": len([1 for x in p["codes"] if x != "rest"]),
                "cycleLength": c.get("cycleLength"), "strict": c.get("strict", False),
                "anchorDate": c.get("anchorDate", ""),
                "patternText": _pattern_text(c.get("pattern") or []),
                "stats": p["stats"],
            })

        if dry:
            self._json(200, {"ok": True, "dryRun": True, "preview": preview,
                             "warnings": parsed["warnings"],
                             "dateFrom": dates[0] if dates else "",
                             "dateTo": dates[-1] if dates else "",
                             "personCount": len(persons)})
            return

        # 落库
        position_names = sorted({p["position"] for p in persons if p.get("position")})
        for name in position_names:
            store.ensure_position(name)

        store.clear_members()
        for p in persons:
            store.upsert_member(p["name"], p.get("position", ""), p.get("cycle"),
                                p.get("stats") or {}, p.get("codes") or [])
            pairs = p.get("pairs") or []
            if pairs:
                store.replace_days(p["name"], pairs)

        default_cycle = roster_mod.build_default_cycle(persons, dates)
        if default_cycle:
            store.set_default_cycle(default_cycle)
        store.set("roster_dates", json.dumps(dates, ensure_ascii=False))
        store.set("roster_filename", filename)
        store.set("roster_imported_at", time.strftime("%Y-%m-%d %H:%M:%S"))
        store.set("roster_warnings", json.dumps(parsed["warnings"], ensure_ascii=False))

        version = self.app.bump() if publish else store.version
        store.log(f"导入排班表：{filename}，{len(persons)} 人，"
                  f"{dates[0] if dates else ''}~{dates[-1] if dates else ''}，"
                  f"版本号 {version}")

        self._json(200, {
            "ok": True, "version": version, "personCount": len(persons),
            "positionCount": len(position_names),
            "dateFrom": dates[0] if dates else "",
            "dateTo": dates[-1] if dates else "",
            "warnings": parsed["warnings"], "preview": preview,
            "defaultCycle": {"cycleLength": default_cycle.get("cycleLength"),
                             "patternText": _pattern_text(default_cycle.get("pattern") or [])},
        })

    def _admin_positions(self, data: dict):
        store = self.app.store
        act = data.get("action") or ""
        if act == "create":
            name = (data.get("name") or "").strip()
            if not name:
                self._json(400, {"error": "职位名称不能为空"})
                return
            if store.find_position_by_name(name):
                self._json(400, {"error": "已存在同名职位"})
                return
            perms = [p for p in (data.get("perms") or []) if p in ALL_PERMISSIONS]
            pos = store.create_position(name, perms or None,
                                        sort=data.get("sort"))
            self._push_accounts()          # 只推送，不改变配置版本号
            store.log(f"新建职位：{pos['name']}（已点名推送）")
            self._json(200, {"ok": True, "position": pos})
            return
        if act in ("update", "delete"):
            pid = (data.get("id") or "").strip()
            cur = store.position_by_id(pid)
            if not cur:
                self._json(404, {"error": "职位不存在"})
                return
            if act == "delete":
                store.delete_position(pid)
                # 该职位下的人改回空职位
                for m in store.members():
                    if m["position"] == cur["name"]:
                        store.set_member_position(m["name"], "")
                for a in store.accounts():
                    if a["position_id"] == pid:
                        store.update_account(a["device_id"], position_id="", position_name="")
                self._push_accounts()      # 只推送，不改变配置版本号
                store.log(f"删除职位：{cur['name']}（已点名推送）")
                self._json(200, {"ok": True})
                return
            fields = {}
            if "name" in data:
                fields["name"] = (data.get("name") or "").strip() or cur["name"]
            if "sort" in data:
                fields["sort"] = int(data.get("sort") or cur["sort"])
            if "enabled" in data:
                fields["enabled"] = bool(data.get("enabled"))
            if "perms" in data:
                fields["perms"] = [p for p in (data.get("perms") or []) if p in ALL_PERMISSIONS]
            old_name = cur["name"]
            pos = store.update_position(pid, **fields)
            # 职位改名同步到成员与账号
            if fields.get("name") and fields["name"] != old_name:
                for m in store.members():
                    if m["position"] == old_name:
                        store.set_member_position(m["name"], fields["name"])
                for a in store.accounts():
                    if a["position_id"] == pid:
                        store.update_account(a["device_id"], position_name=fields["name"])
            self._push_accounts()          # 只推送，不改变配置版本号
            store.log(f"修改职位：{pos['name']}（已点名推送）")
            self._json(200, {"ok": True, "position": pos})
            return
        self._json(400, {"error": "未知操作"})

    def _admin_members(self, data: dict):
        store = self.app.store
        act = data.get("action") or ""
        name = (data.get("name") or "").strip()
        if act == "setPosition":
            m = store.member(name)
            if not m:
                self._json(404, {"error": "成员不存在"})
                return
            store.set_member_position(name, (data.get("position") or "").strip())
            self._push_accounts()          # 成员职位变化也只推送，不改变配置版本号
            store.log(f"调整成员职位：{name} -> {data.get('position') or '(空)'}（已点名推送）")
            self._json(200, {"ok": True})
            return
        if act == "delete":
            store.delete_member(name)
            self.app.bump()
            store.log(f"删除成员：{name}")
            self._json(200, {"ok": True})
            return
        self._json(400, {"error": "未知操作"})

    def _admin_accounts(self, data: dict):
        store = self.app.store
        act = data.get("action") or ""
        device_id = (data.get("deviceId") or "").strip()
        acc = store.account(device_id)
        if not acc:
            self._json(404, {"error": "账号不存在"})
            return
        if act == "resetPassword":
            new_hash = (data.get("newHash") or "").strip()
            if not new_hash:
                plain = (data.get("newPassword") or "").strip()
                if not plain:
                    self._json(400, {"error": "请提供新密码"})
                    return
                new_hash = sha256_hex(plain)
            store.update_account(device_id, password_hash=new_hash, must_change=1)
            store.log(f"重置密码：{acc['name'] or acc['device_id'][:8]}")
            self._json(200, {"ok": True})
            return
        if act == "delete":
            store.delete_account(device_id)
            store.log(f"删除账号：{acc['name'] or device_id[:8]}")
            self._json(200, {"ok": True})
            return
        if act == "setPosition":
            pid = (data.get("positionId") or "").strip()
            pos = store.position_by_id(pid)
            store.update_account(device_id, position_id=pid,
                                 position_name=pos["name"] if pos else "")
            self._json(200, {"ok": True})
            return
        self._json(400, {"error": "未知操作"})

    def _admin_settings(self, data: dict):
        store = self.app.store
        changed = False
        if "siteId" in data:
            site = (data.get("siteId") or "").strip() or "default"
            store.set("site_id", site)
            changed = True
        if "admins" in data:
            names = data.get("admins")
            if isinstance(names, str):
                names = [x for x in re_split(names)]
            store.set_admins(names or [])
            changed = True
        if data.get("adminPassword"):
            pwd = str(data["adminPassword"])
            if len(pwd) < 6:
                self._json(400, {"error": "管理员密码至少 6 位"})
                return
            store.set_admin_password(pwd)
            store.log("管理员密码已修改")
            changed = True
        if changed:
            self.app.bump()
            store.log("服务端设置已更新")
        self._json(200, {"ok": True, "version": store.version})
