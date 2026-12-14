#!/usr/bin/env python3
"""倒班助手服务端参考实现（单文件，零依赖）。

用法：
    python3 server.py

手机端在同一局域网内即可自动发现本服务并同步配置。
"""
import json
import socket
import threading
import time
from http.server import BaseHTTPRequestHandler, HTTPServer

UDP_PORT = 45678
HTTP_PORT = 45679

# ---------- 配置存储（实际使用时从数据库读取） ----------
CONFIG = {
    "version": 1,
    "timestamp": 0,
    "schedule": {
        "cycleId": "c_demo_01",
        "cycleName": "两班两倒",
        "cycleLength": 4,
        "anchorDate": "2026-01-05",
        "pattern": ["day", "day", "rest", "rest"],
        "shifts": [
            {"id": "day",   "name": "白班", "kind": "DAY",         "startMinute": 480,  "endMinute": 1200, "colorIndex": 0},
            {"id": "night", "name": "夜班", "kind": "NIGHT",       "startMinute": 1200, "endMinute": 480,  "colorIndex": 1},
            {"id": "rest",  "name": "休息", "kind": "REST",        "startMinute": 0,    "endMinute": 0,    "colorIndex": 2},
            {"id": "maint", "name": "检修", "kind": "MAINTENANCE", "startMinute": 480,  "endMinute": 1020, "colorIndex": 3},
        ],
    },
    "positions": [
        {"id": "p_leader",   "name": "值长",       "order": 1, "enabled": True},
        {"id": "p_operator", "name": "运行值班员", "order": 2, "enabled": True},
        {"id": "p_roamer",   "name": "巡检员",     "order": 3, "enabled": False},
    ],
}

REPORTS = {}

# ---------- 管理员与权限 ----------

# 管理员姓名名单：在服务端配置，登录/注册时按姓名比对。
# 名单里的姓名对应的账号，登录后直接获得全部权限（超级权限）。
# 注意：这是示例部署，实际使用时改成自己的姓名。
ADMINS = ["管理员"]

# 全部权限项（与 docs/PERMISSIONS.md 一致，共 24 项）
ALL_PERMISSIONS = [
    # 排班数据
    "schedule:read", "schedule:sync", "schedule:write", "schedule:publish", "schedule:export",
    # 职位与成员
    "position:read", "position:create", "position:update", "position:delete",
    "position:assign", "member:read", "member:move",
    # 提醒与闹钟
    "reminder:personal", "reminder:config", "reminder:others",
    # 个人信息
    "profile:self", "profile:read_all", "profile:reset_pwd",
    # 系统与运维
    "system:log", "system:clear_log", "system:clear_data", "system:service",
    # 版本与反馈
    "app:update", "app:feedback",
]

# 职位 -> 权限。管理员由 ADMINS 名单直接授予全部权限。
POSITION_PERMISSIONS = {
    "admin": ALL_PERMISSIONS,
}


def permissions_for(position_id, display_name):
    """算出这个账号应有的权限。

    - 姓名命中 ADMINS 名单 -> 全部 24 项（超级权限）
    - 否则按职位配置给
    """
    if display_name and display_name.strip() in [a.strip() for a in ADMINS]:
        return list(ALL_PERMISSIONS)
    return list(POSITION_PERMISSIONS.get(position_id, ["schedule:read", "reminder:personal",
                                                     "profile:self", "app:update", "app:feedback"]))


def is_admin(display_name):
    """姓名是否在管理员名单里"""
    return bool(display_name) and display_name.strip() in [a.strip() for a in ADMINS]


# 已注册账号：deviceId -> {"passwordHash":..., "displayName":..., "positionId":...}
ACCOUNTS = {}


def hash_password(password):
    """SHA-256 摘要，与客户端一致"""
    import hashlib
    return hashlib.sha256(password.encode("utf-8")).hexdigest()


def bump_version():
    """修改排班或职位后调用，让手机端拉取新配置。"""
    CONFIG["version"] += 1
    CONFIG["timestamp"] = int(time.time() * 1000)
    return CONFIG["version"]


# ---------- UDP 服务发现 ----------
def udp_loop():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    s.bind(("0.0.0.0", UDP_PORT))
    print(f"[UDP] 监听 {UDP_PORT}", flush=True)
    while True:
        try:
            data, addr = s.recvfrom(1024)
        except Exception:
            continue
        text = data.decode("utf-8", "ignore")
        if not text.startswith("SK_DISCOVER:"):
            continue
        site = text.split(":", 1)[1]
        host = socket.gethostbyname(socket.gethostname())
        reply = f"SK_ANNOUNCE:{host}:{HTTP_PORT}:{site}:{CONFIG['version']}"
        s.sendto(reply.encode("utf-8"), addr)   # 单播回发到请求来源
        print(f"[UDP] {addr[0]} -> {reply}", flush=True)


# ---------- HTTP 接口 ----------
class Handler(BaseHTTPRequestHandler):
    def _json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _read_json(self):
        """读取并解析请求体 JSON"""
        n = int(self.headers.get("Content-Length", 0))
        try:
            return json.loads(self.rfile.read(n) or "{}")
        except Exception:
            return {}

    def _account_for(self, device_id, display_name, position_id):
        """构造返回给客户端的账号信息（含权限）"""
        perms = permissions_for(position_id, display_name)
        return {
            "token": hash_password(device_id + ":" + display_name)[:32],
            "userId": device_id[:16],
            "role": position_id if position_id else "admin" if is_admin(display_name) else "",
            "permissions": perms,
            "mustChangePassword": False,
        }

    def _auth(self):
        """校验请求令牌，返回 (设备id, 账号, 权限列表)；失败返回 (None, None, [])。"""
        token = self.headers.get("X-Auth-Token", "")
        if not token:
            return None, None, []
        for device_id, acc in ACCOUNTS.items():
            if self._account_for(device_id, acc["displayName"], acc["positionId"])["token"] == token:
                perms = permissions_for(acc["positionId"], acc["displayName"])
                return device_id, acc, perms
        return None, None, []

    def _require(self, permission):
        """要求某项权限，否则返回 401/403 并返回 True（表示已处理完）"""
        device_id, acc, perms = self._auth()
        if not device_id:
            self._json(401, {"error": "登录失效"})
            return True
        if permission not in perms:
            self._json(403, {"error": "没有权限"})
            return True
        return False

    def do_GET(self):
        if self.path == "/config":
            self._json(200, CONFIG)
        elif self.path == "/admin/members":
            # 管理员：查看各职位下的成员名单
            if self._require("member:read"):
                return
            members = []
            for device_id, acc in ACCOUNTS.items():
                members.append({
                    "deviceId": device_id,
                    "displayName": acc["displayName"],
                    "positionId": acc["positionId"],
                    "positionName": next(
                        (p["name"] for p in CONFIG["positions"]
                         if p["id"] == acc["positionId"]), ""),
                    "isAdmin": is_admin(acc["displayName"]),
                })
            self._json(200, {"members": members, "positions": CONFIG["positions"]})
        elif self.path == "/admin/reports":
            # 管理端：查看所有手机上报的用户信息
            self._json(200, {"reports": list(REPORTS.values())})
        else:
            self._json(404, {"error": "not found"})

    def do_POST(self):
        if self.path == "/admin/config":
            # 管理端：值班长修改排班表或职位后调用，自动递增版本号
            n = int(self.headers.get("Content-Length", 0))
            try:
                data = json.loads(self.rfile.read(n) or "{}")
            except Exception:
                data = {}
            if "schedule" in data:
                CONFIG["schedule"] = data["schedule"]
            if "positions" in data:
                CONFIG["positions"] = data["positions"]
            bump_version()
            print(f"[ADMIN] 配置已更新, version={CONFIG['version']}", flush=True)
            self._json(200, {"ok": True, "version": CONFIG["version"]})
        elif self.path == "/auth/register":
            # 注册：登记设备、称呼、职位与密码摘要
            data = self._read_json()
            device_id = data.get("deviceId", "")
            if not device_id:
                self._json(400, {"ok": False, "message": "缺少 deviceId"})
                return
            if device_id in ACCOUNTS:
                self._json(409, {"ok": False, "message": "该设备已注册，请直接登录"})
                return
            display_name = data.get("displayName", "").strip()
            position_id = data.get("positionId", "")
            ACCOUNTS[device_id] = {
                "passwordHash": data.get("passwordHash", ""),
                "displayName": display_name,
                "positionId": position_id,
            }
            account = self._account_for(device_id, display_name, position_id)
            print(f"[AUTH] 注册: {display_name} / 管理员={is_admin(display_name)}", flush=True)
            self._json(200, {
                "ok": True, "message": "", "account": account,
                "positions": CONFIG["positions"],
            })
        elif self.path == "/auth/login":
            # 登录：校验密码摘要，返回该账号的权限
            data = self._read_json()
            device_id = data.get("deviceId", "")
            acc = ACCOUNTS.get(device_id)
            if not acc:
                self._json(404, {"ok": False, "message": "该设备尚未注册，请先注册"})
                return
            if acc["passwordHash"] != data.get("passwordHash", ""):
                self._json(401, {"ok": False, "message": "密码错误"})
                return
            account = self._account_for(device_id, acc["displayName"], acc["positionId"])
            print(f"[AUTH] 登录: {acc['displayName']} / 管理员={is_admin(acc['displayName'])}", flush=True)
            self._json(200, {
                "ok": True, "message": "", "account": account,
                "positions": CONFIG["positions"],
            })
        elif self.path == "/auth/password":
            # 修改密码
            data = self._read_json()
            device_id = data.get("deviceId", "")
            acc = ACCOUNTS.get(device_id)
            if not acc:
                self._json(404, {"ok": False, "message": "该设备尚未注册"})
                return
            if acc["passwordHash"] != data.get("oldHash", ""):
                self._json(401, {"ok": False, "message": "原密码不正确"})
                return
            acc["passwordHash"] = data.get("newHash", "")
            self._json(200, {"ok": True, "message": ""})
        elif self.path == "/admin/positions":
            # 管理员：新建/修改/删除职位
            if self._require("position:update"):
                return
            data = self._read_json()
            action = data.get("action", "")
            positions = list(CONFIG["positions"])
            if action == "create":
                positions.append({
                    "id": data.get("id", f"p_{len(positions) + 1}"),
                    "name": data.get("name", "新职位"),
                    "order": data.get("order", len(positions) + 1),
                    "enabled": data.get("enabled", True),
                })
                POSITION_PERMISSIONS[data.get("id", "")] = data.get("permissions", [])
            elif action == "update":
                pid = data.get("id", "")
                positions = [dict(p, **{
                    k: v for k, v in data.items()
                    if k in ("name", "order", "enabled")
                }) if p["id"] == pid else p for p in positions]
                if "permissions" in data:
                    POSITION_PERMISSIONS[pid] = data["permissions"]
            elif action == "delete":
                pid = data.get("id", "")
                positions = [p for p in positions if p["id"] != pid]
                POSITION_PERMISSIONS.pop(pid, None)
            CONFIG["positions"] = positions
            bump_version()
            print(f"[ADMIN] 职位已更新 ({action}), version={CONFIG['version']}", flush=True)
            self._json(200, {"ok": True, "version": CONFIG["version"], "positions": positions})
        elif self.path == "/admin/member-position":
            # 管理员：调整成员的职位归属
            if self._require("member:move"):
                return
            data = self._read_json()
            device_id = data.get("deviceId", "")
            acc = ACCOUNTS.get(device_id)
            if not acc:
                self._json(404, {"ok": False, "message": "找不到该成员"})
                return
            acc["positionId"] = data.get("positionId", "")
            self._json(200, {"ok": True})
        elif self.path == "/admin/reset-password":
            # 管理员：重置指定用户的密码
            if self._require("profile:reset_pwd"):
                return
            data = self._read_json()
            device_id = data.get("deviceId", "")
            acc = ACCOUNTS.get(device_id)
            if not acc:
                self._json(404, {"ok": False, "message": "找不到该成员"})
                return
            acc["passwordHash"] = data.get("newHash", "")
            print(f"[ADMIN] 已重置 {acc['displayName']} 的密码", flush=True)
            self._json(200, {"ok": True})
        elif self.path == "/report":
            n = int(self.headers.get("Content-Length", 0))
            try:
                data = json.loads(self.rfile.read(n) or "{}")
            except Exception:
                data = {}
            REPORTS[data.get("deviceId", "")] = data
            print(f"[POST] 上报: {data.get('displayName')} / {data.get('positionName')}", flush=True)
            self._json(200, {
                "accepted": True,
                "configVersion": CONFIG["version"],
                "positions": CONFIG["positions"],
                "message": "",
            })
        else:
            self._json(404, {"error": "not found"})

    def log_message(self, *a):
        pass


if __name__ == "__main__":
    threading.Thread(target=udp_loop, daemon=True).start()
    print(f"[HTTP] 监听 {HTTP_PORT}", flush=True)
    HTTPServer(("0.0.0.0", HTTP_PORT), Handler).serve_forever()
