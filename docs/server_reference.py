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

    def do_GET(self):
        if self.path == "/config":
            self._json(200, CONFIG)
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
