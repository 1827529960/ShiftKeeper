# -*- coding: utf-8 -*-
"""Debian / Ubuntu 服务端入口（python3 -m sk_server.main）。

  --run              前台运行（systemd 的 ExecStart 就是它：--run --data-dir /var/lib/shiftkeeper-server）
  --install          安装：程序复制到 /opt/shiftkeeper-server，写 systemd unit（shiftkeeper-server），
                     enable --now，ufw 放行（需要 root。.deb 的 postinst 已自动做同样的事）
  --uninstall        卸载（默认连数据一起删；--keep-data 保留）
  --start/--stop/--restart/--status/--open/--fix-firewall
  --selftest         本机自检（临时端口 + 临时目录，不碰正式数据）
  --template [路径]  导出内置排班表模板
  --reset-admin      控制台密码重置为 123456
  --version / --help
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import time

from .const import APP_NAME, APP_VERSION, HTTP_PORT, UDP_PORT
from .service import Server, default_data_dir, default_install_dir
from .util import lan_ip, setup_console


def _line(tag: str, ok: bool, name: str, detail: str = "") -> str:
    mark = "√" if ok else "×"
    tail = f"  {detail}" if detail else ""
    return f"  {mark} {name}{tail}"


def print_steps(steps: list[dict]) -> None:
    for s in steps:
        print(_line("", s.get("ok", False), s.get("name", ""), s.get("detail", "")))


def banner() -> None:
    print("=" * 62)
    print(f"  {APP_NAME}  v{APP_VERSION}")
    print("  局域网排班服务：手机端自动发现、排班下发、账号与权限")
    print("=" * 62)


def cmd_template(args) -> int:
    """导出服务端内置的排班表模板，并用自身解析器当场回读验证。"""
    from . import roster
    banner()
    out = args.template
    if out is True or not out:
        out = os.path.join(os.getcwd(), "排班表模板-含职位列.xlsx")
    out = os.path.abspath(out)
    if os.path.isdir(out):
        out = os.path.join(out, "排班表模板-含职位列.xlsx")
    data = roster.template_bytes()
    os.makedirs(os.path.dirname(out) or ".", exist_ok=True)
    with open(out, "wb") as f:
        f.write(data)
    print(f"模板已导出：{out}（{len(data) / 1024:.0f} KB，内置版）")
    v = roster.verify_template(data)
    print(f"自检回读：{v['dates']} 个日期（{v['dateFrom']} ~ {v['dateTo']}），"
          f"{len(v['persons'])} 个示例人员")
    for p in v["persons"]:
        print(f"  · {p['name']}  职位={p['position']}  上班 {p['days']} 天")
    for w in v["warnings"]:
        print(f"  提示：{w}")
    if v["ok"]:
        print("结果：这份模板能被服务端自己完整解析（可直接导入）。")
        return 0
    print("结果：回读发现问题：" + "；".join(v["issues"]))
    return 1


def cmd_run(args) -> int:
    srv = Server(args.data_dir, args.port, args.udp_port)
    banner()
    try:
        srv.serve_forever()
    except Exception as e:  # noqa: BLE001
        print(f"启动失败：{e}")
        return 1
    return 0


def cmd_selftest(args) -> int:
    """本机自检，不碰正式端口与正式数据。"""
    import tempfile
    import urllib.request
    from .discovery import probe

    setup_console()
    banner()
    print("自检开始（临时端口 45699，临时数据目录）\n")
    tmp = tempfile.mkdtemp(prefix="sk_selftest_")
    port = args.port if args.port and args.port not in (HTTP_PORT,) else 45699
    srv = Server(tmp, port, 45698)
    srv.start()
    time.sleep(0.8)
    base = f"http://127.0.0.1:{port}"
    fails = []

    def check(name, fn):
        try:
            fn()
            print(f"  √ {name}")
        except Exception as e:  # noqa: BLE001
            print(f"  × {name}：{e}")
            fails.append(name)

    def get(path):
        with urllib.request.urlopen(base + path, timeout=5) as r:
            return json.loads(r.read().decode("utf-8"))

    def post(path, body, headers=None):
        req = urllib.request.Request(base + path, method="POST",
                                     data=json.dumps(body).encode("utf-8"),
                                     headers={"Content-Type": "application/json",
                                              **(headers or {})})
        with urllib.request.urlopen(req, timeout=5) as r:
            return json.loads(r.read().decode("utf-8"))

    check("GET /ping", lambda: get("/ping"))
    check("GET /admin 页面", lambda: urllib.request.urlopen(base + "/admin", timeout=5).read())
    check("GET /config 未登录可拉默认配置", lambda: get("/config")["schedule"])
    check("UDP 发现应答", lambda: (_ for _ in ()).throw(RuntimeError("无应答"))
          if not (probe("127.0.0.1", 45698) or "").startswith("SK_ANNOUNCE") else None)
    reg = {}

    def register():
        r = post("/auth/register", {
            "deviceId": "selftest0000dev", "displayName": "自检账号",
            "positionId": "", "passwordHash": "0" * 64,
            "appVersion": "selftest", "timestamp": int(time.time() * 1000)})
        assert r["ok"] and r["account"]["token"], r
        reg["token"] = r["account"]["token"]
    check("POST /auth/register", register)

    def config_with_token():
        req = urllib.request.Request(base + "/config",
                                     headers={"X-Auth-Token": reg.get("token", "")})
        with urllib.request.urlopen(req, timeout=5) as r:
            data = json.loads(r.read().decode("utf-8"))
        assert data["version"] >= 1
    check("GET /config 带 token", config_with_token)

    def report():
        r = post("/report", {"deviceId": "selftest0000dev", "displayName": "自检账号",
                             "positionId": "", "positionName": "",
                             "appVersion": "selftest"}, {"X-Auth-Token": reg.get("token", "")})
        assert r["accepted"] is True
    check("POST /report", report)

    def admin_login():
        r = post("/admin/api/login", {"password": "123456"})
        assert r.get("token"), r
        reg["admin"] = r["token"]
    check("管理后台登录（默认密码）", admin_login)

    def admin_state():
        req = urllib.request.Request(base + "/admin/api/state",
                                     headers={"X-Admin-Token": reg.get("admin", "")})
        with urllib.request.urlopen(req, timeout=5) as r:
            d = json.loads(r.read().decode("utf-8"))
        assert "positions" in d and "members" in d
    check("GET /admin/api/state", admin_state)

    def template_roundtrip():
        from . import roster
        data = roster.template_bytes()
        v = roster.verify_template(data)
        assert v["ok"], v["issues"]
        assert v["dates"] >= 28 and v["persons"], v
        reg["template"] = f"{v['dates']} 日期 / {len(v['persons'])} 示例人员"
    check("内置模板可被自身解析", template_roundtrip)

    def template_download():
        req = urllib.request.Request(base + "/admin/api/template",
                                     headers={"X-Admin-Token": reg.get("admin", "")})
        with urllib.request.urlopen(req, timeout=8) as r:
            body = r.read()
        assert body[:2] == b"PK" and len(body) > 2000, f"下载内容异常 {len(body)} 字节"
        reg["tplsize"] = len(body)
    check("GET /admin/api/template 下载模板", template_download)

    def shift_push():
        r = post("/admin/api/shifts", {"preset": "three"}, {"X-Admin-Token": reg.get("admin", "")})
        assert r["ok"], r
        s = get("/config")["schedule"]
        ids = [x["id"] for x in s["shifts"]]
        assert ids == ["day", "mid", "night", "night2", "maint", "rest"], ids
        times = {x["id"]: (x["startMinute"], x["endMinute"]) for x in s["shifts"]}
        assert times["day"] == (480, 960) and times["mid"] == (960, 1440), times
        assert times["night2"] == (0, 480) and times["rest"] == (0, 0), times
        reg["push"] = f"版本 {r['version']} · 三班倒"
    check("班次时间可下发（三班倒生效）", shift_push)
    if reg.get("push"):
        print(f"    下发：{reg['push']}")
    if reg.get("template"):
        print(f"    模板：{reg['template']}，下载 {reg.get('tplsize', 0)} 字节")

    srv.stop()
    print("\n自检结束：" + ("全部通过" if not fails else f"失败 {len(fails)} 项 {fails}"))
    return 0 if not fails else 1


def cmd_reset_admin(args) -> int:
    """忘记控制台密码时：重置为 123456（不影响手机端账号与排班数据）。"""
    from .const import DEFAULT_ADMIN_PASSWORD
    from .store import Store
    data_dir = args.data_dir or default_data_dir()
    db = os.path.join(data_dir, "shiftkeeper.db")
    if not os.path.exists(db):
        print(f"没找到数据库：{db}")
        return 1
    st = Store(db)
    st.set_admin_password(DEFAULT_ADMIN_PASSWORD)
    st.log("管理员密码已被命令行重置为默认值")
    st.close()
    print(f"管理员密码已重置为 {DEFAULT_ADMIN_PASSWORD}，请登录后立即修改。")
    return 0


def _ensure_streams() -> None:
    """无控制台（--windowed 打包）时 sys.stdout/stderr 可能是 None，print 会抛异常。

    这时把输出接到数据目录的 install.log：安装/卸载失败时用户能看到原因，
    否则 windowed 下所有安装过程输出都是黑洞。
    """
    if sys.stdout is not None and sys.stderr is not None:
        return
    try:
        data_dir = default_data_dir()
        os.makedirs(data_dir, exist_ok=True)
        log = open(os.path.join(data_dir, "install.log"), "a", encoding="utf-8", buffering=1)
    except Exception:
        return
    if sys.stdout is None:
        sys.stdout = log
    if sys.stderr is None:
        sys.stderr = log



def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(prog="ShiftKeeperServer", add_help=True,
                                description=f"{APP_NAME} v{APP_VERSION}")
    g = p.add_mutually_exclusive_group()
    g.add_argument("--install", action="store_true", help="安装并启动（默认动作）")
    g.add_argument("--uninstall", action="store_true", help="卸载")
    g.add_argument("--start", action="store_true", help="启动后台服务")
    g.add_argument("--stop", action="store_true", help="停止后台服务")
    g.add_argument("--restart", action="store_true", help="重启后台服务")
    g.add_argument("--status", action="store_true", help="查看运行状态")
    g.add_argument("--open", action="store_true", help="打开管理后台")
    g.add_argument("--run", action="store_true", help="前台运行（调试）")
    g.add_argument("--daemon", action="store_true", help="后台运行（内部使用）")
    g.add_argument("--selftest", action="store_true", help="本机自检")
    g.add_argument("--reset-admin", action="store_true", help="把控制台密码重置为 123456")
    g.add_argument("--fix-firewall", action="store_true", help="一键放行防火墙（自动提权）")
    g.add_argument("--template", nargs="?", const=True, default=None, metavar="路径",
                   help="导出内置排班表模板（可指定保存路径）")
    p.add_argument("--elevated", action="store_true", help=argparse.SUPPRESS)
    p.add_argument("--no-browser", action="store_true", help="安装后不自动打开浏览器")
    p.add_argument("--purge", action="store_true", help="兼容旧参数：卸载默认已删除数据")
    p.add_argument("--keep-data", action="store_true", help="卸载时保留排班数据（默认全部删除）")
    p.add_argument("--port", type=int, default=HTTP_PORT, help=f"HTTP 端口（默认 {HTTP_PORT}）")
    p.add_argument("--udp-port", type=int, default=UDP_PORT, help=f"UDP 端口（默认 {UDP_PORT}）")
    p.add_argument("--data-dir", default=None, help="数据目录（默认 /var/lib/shiftkeeper-server）")
    p.add_argument("--version", action="store_true", help="显示版本")
    return p


def main(argv: list[str] | None = None) -> int:
    _ensure_streams()
    setup_console()
    args = build_parser().parse_args(argv)
    if args.version:
        print(f"{APP_NAME} v{APP_VERSION}")
        return 0
    if args.template is not None:
        return cmd_template(args)
    if args.run:
        return cmd_run(args)
    if args.selftest:
        return cmd_selftest(args)
    if args.reset_admin:
        return cmd_reset_admin(args)
    from . import linux_backend
    return linux_backend.handle(args)


if __name__ == "__main__":
    sys.exit(main())
