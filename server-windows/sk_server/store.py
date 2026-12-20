# -*- coding: utf-8 -*-
"""SQLite 存储层。所有数据落在 data/shiftkeeper.db。

表：
  settings   键值（version / site_id / admin_hash / admins / ports ...）
  positions  职位 + 权限清单
  members    排班表里的人员（姓名、职位、班次序列、推断出的周期）
  accounts   手机登录账号（deviceId、密码摘要、职位、最后上报）
  reports    手机上报记录
  days       排班表明细（姓名 + 日期 + 班次代码），用于后台展示/导出
  logs       运行日志
  sessions   管理后台登录会话
"""
from __future__ import annotations

import json
import os
import sqlite3
import threading
import time
import uuid
from typing import Any, Iterable

from .util import sha256_hex  # noqa: F401  (对外暴露)

SCHEMA = """
CREATE TABLE IF NOT EXISTS settings (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS positions (
    id    TEXT PRIMARY KEY,
    name  TEXT NOT NULL,
    sort  INTEGER NOT NULL DEFAULT 0,
    enabled INTEGER NOT NULL DEFAULT 1,
    perms TEXT NOT NULL DEFAULT '[]'
);
CREATE TABLE IF NOT EXISTS members (
    name      TEXT PRIMARY KEY,
    position  TEXT NOT NULL DEFAULT '',
    cycle     TEXT NOT NULL DEFAULT '',
    stats     TEXT NOT NULL DEFAULT '{}',
    codes     TEXT NOT NULL DEFAULT '[]',
    updated_at INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS accounts (
    device_id   TEXT PRIMARY KEY,
    name        TEXT NOT NULL DEFAULT '',
    employee_no TEXT NOT NULL DEFAULT '',
    password_hash TEXT NOT NULL DEFAULT '',
    position_id TEXT NOT NULL DEFAULT '',
    position_name TEXT NOT NULL DEFAULT '',
    must_change INTEGER NOT NULL DEFAULT 0,
    app_version TEXT NOT NULL DEFAULT '',
    created_at  INTEGER NOT NULL DEFAULT 0,
    last_seen   INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS reports (
    device_id   TEXT PRIMARY KEY,
    payload     TEXT NOT NULL,
    updated_at  INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS days (
    name TEXT NOT NULL,
    date TEXT NOT NULL,
    code TEXT NOT NULL DEFAULT '',
    PRIMARY KEY (name, date)
);
CREATE TABLE IF NOT EXISTS logs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ts INTEGER NOT NULL,
    level TEXT NOT NULL DEFAULT 'INFO',
    msg TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS sessions (
    token TEXT PRIMARY KEY,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL,
    kind TEXT NOT NULL DEFAULT 'admin',      -- admin / user（个人登录）
    who TEXT NOT NULL DEFAULT '',            -- 登录者（个人登录=称呼或工号）
    perms TEXT NOT NULL DEFAULT '[]'         -- 权限列表（与客户端同一套）
);
"""


def now_ms() -> int:
    return int(time.time() * 1000)


class Store:
    def __init__(self, db_path: str):
        os.makedirs(os.path.dirname(os.path.abspath(db_path)), exist_ok=True)
        self.db_path = db_path
        self._lock = threading.RLock()
        self._conn = sqlite3.connect(db_path, check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        with self._lock:
            self._conn.executescript(SCHEMA)
            self._migrate()
            self._conn.commit()
        self._ensure_defaults()

    def _migrate(self) -> None:
        """老库补列（新增列只在缺失时加，重复执行安全）。"""
        cols = {r["name"] for r in self._conn.execute("PRAGMA table_info(accounts)")}
        if "last_config_version" not in cols:
            self._conn.execute(
                "ALTER TABLE accounts ADD COLUMN last_config_version INTEGER NOT NULL DEFAULT 0")
        if "employee_no" not in cols:
            # 工号：客户端注册时填写，账号栏与排班匹配都用它
            self._conn.execute(
                "ALTER TABLE accounts ADD COLUMN employee_no TEXT NOT NULL DEFAULT ''")
        scols = {r["name"] for r in self._conn.execute("PRAGMA table_info(sessions)")}
        if "kind" not in scols:
            self._conn.execute(
                "ALTER TABLE sessions ADD COLUMN kind TEXT NOT NULL DEFAULT 'admin'")
        if "who" not in scols:
            self._conn.execute(
                "ALTER TABLE sessions ADD COLUMN who TEXT NOT NULL DEFAULT ''")
        if "perms" not in scols:
            self._conn.execute(
                "ALTER TABLE sessions ADD COLUMN perms TEXT NOT NULL DEFAULT '[]'")

    # ------------------------------------------------------------ 基础
    def _ensure_defaults(self) -> None:
        from .const import (DEFAULT_ADMIN_PASSWORD, DEFAULT_SITE_ID, FALLBACK_CYCLE,
                            ALL_PERMISSIONS)
        if self.get("admin_hash") is None:
            self.set("admin_hash", sha256_hex(DEFAULT_ADMIN_PASSWORD))
        if self.get("site_id") is None:
            self.set("site_id", DEFAULT_SITE_ID)
        if self.get("version") is None:
            self.set("version", "1")
        if self.get("admins") is None:
            self.set("admins", json.dumps([], ensure_ascii=False))
        if self.get("default_cycle") is None:
            self.set("default_cycle", json.dumps(FALLBACK_CYCLE, ensure_ascii=False))
        if self.get("must_change_admin_pwd") is None:
            self.set("must_change_admin_pwd", "1")
        if self.count("positions") == 0:
            self.create_position("值长", [
                "schedule:read", "schedule:sync", "schedule:write", "position:read",
                "member:read", "reminder:personal", "reminder:config", "profile:self",
                "app:update", "app:feedback",
            ], sort=1)
            self.create_position("运行值班员", [
                "schedule:read", "schedule:sync", "reminder:personal",
                "reminder:config", "profile:self", "app:update", "app:feedback",
            ], sort=2)
            self.create_position("检修人员", [
                "schedule:read", "schedule:sync", "reminder:personal",
                "reminder:config", "profile:self", "app:update", "app:feedback",
            ], sort=3)

    def close(self) -> None:
        with self._lock:
            self._conn.close()

    def count(self, table: str) -> int:
        with self._lock:
            cur = self._conn.execute(f"SELECT COUNT(*) AS c FROM {table}")
            return int(cur.fetchone()["c"])

    # ------------------------------------------------------------ settings
    def get(self, key: str, default: Any = None) -> Any:
        with self._lock:
            cur = self._conn.execute("SELECT value FROM settings WHERE key=?", (key,))
            row = cur.fetchone()
        return row["value"] if row else default

    def set(self, key: str, value: Any) -> None:
        with self._lock:
            self._conn.execute(
                "INSERT INTO settings(key, value) VALUES(?,?) "
                "ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                (key, str(value)),
            )
            self._conn.commit()

    # 常用设置
    @property
    def version(self) -> int:
        try:
            return int(self.get("version", "1"))
        except (TypeError, ValueError):
            return 1

    def bump_version(self) -> int:
        """配置版本 +1，规则改为 YYYYMMDDXX（与界面/客户端一致）。

        YYYYMMDD = 当天日期，XX = 当天第几次更新（从 01 起，次日重新计）。
        例：2026-12-15 当天第 1 次改班次 → 2026121501，第 2 次 → 2026121502。
        客户端按数字比较新旧，日期型天然单调递增，跨日也不会回退。
        """
        with self._lock:
            today = time.strftime("%Y%m%d")
            cur = str(self.get("version", "0") or "0")
            seq = 1
            if len(cur) == 10 and cur.startswith(today):
                try:
                    seq = int(cur[8:]) + 1
                except ValueError:
                    seq = 1
            v = int(f"{today}{seq:02d}")
            self.set("version", str(v))
        return v

    @property
    def site_id(self) -> str:
        return self.get("site_id", "default") or "default"

    @property
    def admin_hash(self) -> str:
        return self.get("admin_hash", "")

    def set_admin_password(self, plain: str) -> None:
        self.set("admin_hash", sha256_hex(plain))
        self.set("must_change_admin_pwd", "0")

    def admins(self) -> list[str]:
        try:
            return json.loads(self.get("admins", "[]") or "[]")
        except Exception:
            return []

    def set_admins(self, names: Iterable[str]) -> None:
        self.set("admins", json.dumps([n.strip() for n in names if n and n.strip()],
                                      ensure_ascii=False))

    def default_cycle(self) -> dict:
        try:
            return json.loads(self.get("default_cycle") or "{}")
        except Exception:
            return {}

    def set_default_cycle(self, cycle: dict) -> None:
        self.set("default_cycle", json.dumps(cycle, ensure_ascii=False))

    # ------------------------------------------------------------ 班次 / 倒班方式
    def shift_defs(self) -> list[dict]:
        """6 个班次定义（id/名称/kind/起止分钟/颜色），与客户端字段一致。"""
        from .const import SHIFT_DEFS, SHIFT_ORDER
        base = [dict(SHIFT_DEFS[sid]) for sid in SHIFT_ORDER]
        raw = self.get("shift_defs")
        if not raw:
            return base
        try:
            saved = json.loads(raw)
        except Exception:
            return base
        if not isinstance(saved, list):
            return base
        by_id = {d.get("id"): d for d in saved if isinstance(d, dict) and d.get("id")}
        merged = []
        for d in base:
            s = by_id.get(d["id"])
            merged.append({**d, **{k: s[k] for k in
                                   ("name", "kind", "startMinute", "endMinute", "colorIndex")
                                   if k in s}} if s else d)
        return merged

    def set_shift_defs(self, defs: list[dict]) -> None:
        self.set("shift_defs", json.dumps(defs, ensure_ascii=False))

    def shift_preset(self) -> str:
        from .const import DEFAULT_PRESET
        return self.get("shift_preset") or DEFAULT_PRESET

    def set_shift_preset(self, preset_id: str) -> None:
        self.set("shift_preset", preset_id or "custom")

    # ------------------------------------------------------------ positions
    def positions(self, only_enabled: bool = False) -> list[dict]:
        sql = "SELECT * FROM positions"
        if only_enabled:
            sql += " WHERE enabled=1"
        sql += " ORDER BY sort, name"
        with self._lock:
            rows = self._conn.execute(sql).fetchall()
        out = []
        for r in rows:
            try:
                perms = json.loads(r["perms"])
            except Exception:
                perms = []
            out.append({
                "id": r["id"], "name": r["name"], "sort": r["sort"],
                "enabled": bool(r["enabled"]), "perms": perms,
            })
        return out

    def position_by_id(self, pid: str) -> dict | None:
        with self._lock:
            r = self._conn.execute("SELECT * FROM positions WHERE id=?", (pid,)).fetchone()
        if not r:
            return None
        try:
            perms = json.loads(r["perms"])
        except Exception:
            perms = []
        return {"id": r["id"], "name": r["name"], "sort": r["sort"],
                "enabled": bool(r["enabled"]), "perms": perms}

    def find_position_by_name(self, name: str) -> dict | None:
        name = (name or "").strip()
        if not name:
            return None
        for p in self.positions():
            if p["name"] == name:
                return p
        return None

    def create_position(self, name: str, perms: list[str] | None = None,
                        sort: int | None = None, enabled: bool = True) -> dict:
        from .const import DEFAULT_POSITION_PERMISSIONS
        pid = "p_" + uuid.uuid4().hex[:8]
        if sort is None:
            with self._lock:
                row = self._conn.execute("SELECT COALESCE(MAX(sort),0) AS m FROM positions").fetchone()
            sort = int(row["m"]) + 1
        perms = perms if perms is not None else list(DEFAULT_POSITION_PERMISSIONS)
        with self._lock:
            self._conn.execute(
                "INSERT INTO positions(id, name, sort, enabled, perms) VALUES(?,?,?,?,?)",
                (pid, name.strip(), int(sort), 1 if enabled else 0,
                 json.dumps(perms, ensure_ascii=False)),
            )
            self._conn.commit()
        return {"id": pid, "name": name.strip(), "sort": int(sort),
                "enabled": enabled, "perms": list(perms)}

    def update_position(self, pid: str, **fields) -> dict | None:
        cur = self.position_by_id(pid)
        if not cur:
            return None
        name = fields.get("name", cur["name"])
        sort = fields.get("sort", cur["sort"])
        enabled = fields.get("enabled", cur["enabled"])
        perms = fields.get("perms", cur["perms"])
        with self._lock:
            self._conn.execute(
                "UPDATE positions SET name=?, sort=?, enabled=?, perms=? WHERE id=?",
                (name, int(sort), 1 if enabled else 0,
                 json.dumps(perms, ensure_ascii=False), pid),
            )
            self._conn.commit()
        return self.position_by_id(pid)

    def delete_position(self, pid: str) -> bool:
        with self._lock:
            cur = self._conn.execute("DELETE FROM positions WHERE id=?", (pid,))
            self._conn.commit()
            return cur.rowcount > 0

    def ensure_position(self, name: str) -> dict:
        """按名称取职位，没有就建一个（导入排班表时用）。"""
        found = self.find_position_by_name(name)
        if found:
            return found
        return self.create_position(name)

    def position_map(self) -> dict:
        return {p["name"]: p for p in self.positions()}

    # ------------------------------------------------------------ members
    def members(self) -> list[dict]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM members ORDER BY name").fetchall()
        out = []
        for r in rows:
            out.append({
                "name": r["name"],
                "position": r["position"],
                "cycle": json.loads(r["cycle"]) if r["cycle"] else None,
                "stats": json.loads(r["stats"] or "{}"),
                "codes": json.loads(r["codes"] or "[]"),
                "updated_at": r["updated_at"],
            })
        return out

    def member(self, name: str) -> dict | None:
        for m in self.members():
            if m["name"] == (name or "").strip():
                return m
        return None

    def upsert_member(self, name: str, position: str, cycle: dict | None,
                      stats: dict, codes: list[str]) -> None:
        with self._lock:
            self._conn.execute(
                "INSERT INTO members(name, position, cycle, stats, codes, updated_at) "
                "VALUES(?,?,?,?,?,?) ON CONFLICT(name) DO UPDATE SET "
                "position=excluded.position, cycle=excluded.cycle, "
                "stats=excluded.stats, codes=excluded.codes, updated_at=excluded.updated_at",
                (name, position, json.dumps(cycle, ensure_ascii=False) if cycle else "",
                 json.dumps(stats, ensure_ascii=False),
                 json.dumps(codes, ensure_ascii=False), now_ms()),
            )
            self._conn.commit()

    def set_member_position(self, name: str, position: str) -> bool:
        with self._lock:
            cur = self._conn.execute("UPDATE members SET position=? WHERE name=?",
                                     (position, name))
            self._conn.commit()
            return cur.rowcount > 0

    def delete_member(self, name: str) -> None:
        with self._lock:
            self._conn.execute("DELETE FROM members WHERE name=?", (name,))
            self._conn.execute("DELETE FROM days WHERE name=?", (name,))
            self._conn.commit()

    def clear_members(self) -> None:
        with self._lock:
            self._conn.execute("DELETE FROM members")
            self._conn.execute("DELETE FROM days")
            self._conn.commit()

    # ------------------------------------------------------------ days
    def replace_days(self, name: str, pairs: list[tuple[str, str]]) -> None:
        with self._lock:
            self._conn.execute("DELETE FROM days WHERE name=?", (name,))
            self._conn.executemany(
                "INSERT OR REPLACE INTO days(name, date, code) VALUES(?,?,?)",
                [(name, d, c) for d, c in pairs],
            )
            self._conn.commit()

    def days_of(self, name: str) -> list[dict]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT date, code FROM days WHERE name=? ORDER BY date", (name,)
            ).fetchall()
        return [{"date": r["date"], "code": r["code"]} for r in rows]

    # ------------------------------------------------------------ accounts
    def account(self, device_id: str) -> dict | None:
        with self._lock:
            r = self._conn.execute("SELECT * FROM accounts WHERE device_id=?",
                                   (device_id,)).fetchone()
        return dict(r) if r else None

    def account_by_name(self, name: str) -> dict | None:
        with self._lock:
            r = self._conn.execute("SELECT * FROM accounts WHERE name=? ORDER BY created_at LIMIT 1",
                                   ((name or "").strip(),)).fetchone()
        return dict(r) if r else None

    def accounts(self) -> list[dict]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM accounts ORDER BY last_seen DESC, created_at DESC").fetchall()
        return [dict(r) for r in rows]

    def upsert_account(self, device_id: str, name: str, password_hash: str,
                       position_id: str, position_name: str,
                       must_change: bool = False, app_version: str = "",
                       employee_no: str = "") -> None:
        ts = now_ms()
        with self._lock:
            existing = self._conn.execute(
                "SELECT device_id FROM accounts WHERE device_id=?", (device_id,)).fetchone()
            if existing:
                self._conn.execute(
                    "UPDATE accounts SET name=?, password_hash=?, position_id=?, "
                    "position_name=?, must_change=?, app_version=?, last_seen=?, "
                    "employee_no=COALESCE(NULLIF(?,''), employee_no) "
                    "WHERE device_id=?",
                    (name, password_hash, position_id, position_name,
                     1 if must_change else 0, app_version, ts, employee_no, device_id),
                )
            else:
                self._conn.execute(
                    "INSERT INTO accounts(device_id, name, employee_no, password_hash, "
                    "position_id, position_name, must_change, app_version, created_at, last_seen) "
                    "VALUES(?,?,?,?,?,?,?,?,?,?)",
                    (device_id, name, employee_no, password_hash, position_id, position_name,
                     1 if must_change else 0, app_version, ts, ts),
                )
            self._conn.commit()

    def update_account(self, device_id: str, **fields) -> None:
        if not fields:
            return
        cols = ", ".join(f"{k}=?" for k in fields)
        with self._lock:
            self._conn.execute(f"UPDATE accounts SET {cols} WHERE device_id=?",
                               (*fields.values(), device_id))
            self._conn.commit()

    def delete_account(self, device_id: str) -> None:
        with self._lock:
            self._conn.execute("DELETE FROM accounts WHERE device_id=?", (device_id,))
            self._conn.commit()

    def touch_account(self, device_id: str, app_version: str = "") -> None:
        with self._lock:
            self._conn.execute(
                "UPDATE accounts SET last_seen=?, app_version=COALESCE(NULLIF(?,''), app_version) "
                "WHERE device_id=?", (now_ms(), app_version, device_id))
            self._conn.commit()

    def seen_config(self, device_id: str, version: int) -> None:
        """记录某台手机最后一次拉到的配置版本（用于后台显示「已更新 x/y 台」）。"""
        if not device_id:
            return
        with self._lock:
            self._conn.execute(
                "UPDATE accounts SET last_config_version=MAX(last_config_version, ?) "
                "WHERE device_id=?", (int(version), device_id))
            self._conn.commit()

    def sync_stats(self) -> dict:
        """推送覆盖率：多少台手机已经拿到当前版本。"""
        ver = self.version
        with self._lock:
            row = self._conn.execute(
                "SELECT COUNT(*) AS total, "
                "SUM(CASE WHEN last_config_version >= ? THEN 1 ELSE 0 END) AS updated "
                "FROM accounts", (ver,)).fetchone()
        total = int(row["total"] or 0)
        updated = int(row["updated"] or 0)
        return {"version": ver, "total": total, "updated": updated,
                "pending": max(0, total - updated)}

    # ------------------------------------------------------------ reports
    def save_report(self, device_id: str, payload: dict) -> None:
        with self._lock:
            self._conn.execute(
                "INSERT INTO reports(device_id, payload, updated_at) VALUES(?,?,?) "
                "ON CONFLICT(device_id) DO UPDATE SET payload=excluded.payload, "
                "updated_at=excluded.updated_at",
                (device_id, json.dumps(payload, ensure_ascii=False), now_ms()),
            )
            self._conn.commit()

    def reports(self) -> list[dict]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM reports ORDER BY updated_at DESC").fetchall()
        out = []
        for r in rows:
            try:
                payload = json.loads(r["payload"])
            except Exception:
                payload = {}
            out.append({"deviceId": r["device_id"], "updatedAt": r["updated_at"],
                        "payload": payload})
        return out

    # ------------------------------------------------------------ logs
    def log(self, msg: str, level: str = "INFO") -> None:
        with self._lock:
            self._conn.execute("INSERT INTO logs(ts, level, msg) VALUES(?,?,?)",
                               (now_ms(), level, msg))
            self._conn.commit()

    def logs(self, limit: int = 200) -> list[dict]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM logs ORDER BY id DESC LIMIT ?", (int(limit),)).fetchall()
        return [{"ts": r["ts"], "level": r["level"], "msg": r["msg"]} for r in rows]

    def clear_logs(self) -> None:
        with self._lock:
            self._conn.execute("DELETE FROM logs")
            self._conn.commit()

    # ------------------------------------------------------------ sessions
    def create_session(self, ttl_seconds: int = 12 * 3600,
                       kind: str = "admin", who: str = "",
                       perms: list[str] | None = None) -> str:
        token = uuid.uuid4().hex
        ts = int(time.time())
        with self._lock:
            self._conn.execute(
                "INSERT INTO sessions(token, created_at, expires_at, kind, who, perms) "
                "VALUES(?,?,?,?,?,?)",
                (token, ts, ts + ttl_seconds, kind or "admin", who or "",
                 json.dumps(perms or [], ensure_ascii=False)),
            )
            self._conn.commit()
        return token

    def session_info(self, token: str) -> dict | None:
        """会话详情：kind（admin/user）、who（登录者）、perms（权限列表）。"""
        if not token:
            return None
        with self._lock:
            r = self._conn.execute(
                "SELECT kind, who, perms, expires_at FROM sessions WHERE token=?",
                (token,)).fetchone()
        if not r or int(r["expires_at"]) <= int(time.time()):
            return None
        try:
            perms = json.loads(r["perms"] or "[]")
        except Exception:
            perms = []
        return {"kind": r["kind"] or "admin", "who": r["who"] or "", "perms": perms}

    def check_session(self, token: str) -> bool:
        return self.session_info(token) is not None

    def drop_session(self, token: str) -> None:
        with self._lock:
            self._conn.execute("DELETE FROM sessions WHERE token=?", (token,))
            self._conn.commit()

    # ------------------------------------------------------------ 导入结果汇总
    def roster_summary(self) -> dict:
        with self._lock:
            rows = self._conn.execute(
                "SELECT COUNT(DISTINCT name) AS p, MIN(date) AS d1, MAX(date) AS d2 FROM days"
            ).fetchone()
        return {
            "persons": int(rows["p"] or 0),
            "dateFrom": rows["d1"] or "",
            "dateTo": rows["d2"] or "",
            "importedAt": self.get("roster_imported_at", ""),
            "filename": self.get("roster_filename", ""),
            "warnings": json.loads(self.get("roster_warnings", "[]") or "[]"),
        }
