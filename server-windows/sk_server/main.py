# -*- coding: utf-8 -*-
"""命令行入口。

    ShiftKeeperServer.exe                 一键安装 + 启动 + 打开控制台（双击即用）
    ShiftKeeperServer.exe --install       同上，但装完不自动打开浏览器
    ShiftKeeperServer.exe --uninstall     卸载（保留数据）；--purge 连数据一起删
    ShiftKeeperServer.exe --start/--stop/--restart/--status
    ShiftKeeperServer.exe --open          打开管理后台
    ShiftKeeperServer.exe --run           前台运行（调试用，关窗口即停）
    ShiftKeeperServer.exe --daemon        后台运行（自启计划任务调用）
    ShiftKeeperServer.exe --selftest      本机自检：起服务、跑一遍接口、退出
    ShiftKeeperServer.exe --template [路径]  导出内置排班表模板（并回读自检）
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import time

from . import installer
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


def cmd_install(args) -> int:
    banner()
    if not installer.is_admin() and not args.elevated and os.environ.get("SK_NO_ELEVATE") != "1":
        print("\n需要管理员权限来放行防火墙、注册开机自启（会弹一次 UAC 确认）。")
        if installer.elevate_and_run(["--install", "--elevated"] +
                                     (["--no-browser"] if args.no_browser else [])):
            print("已在管理员窗口中继续安装，请在弹出的窗口里查看结果。")
            return 0
        print("未获得管理员权限，继续以当前用户身份安装；"
              "防火墙规则会在下次服务以最高权限启动时自动补上。\n")
    result = installer.install(elevated=installer.is_admin())
    print("\n安装结果：")
    print_steps(result["steps"])
    st = result["status"]
    print("\n" + "-" * 62)
    print(f"  程序目录：{st['installDir']}")
    print(f"  数据目录：{st['dataDir']}")
    print(f"  后台服务：{'运行中' if st['running'] else '未运行'}"
          f"{'（PID ' + str(st['pid']) + '）' if st['pid'] else ''}")
    print(f"  开机自启：{st['autostart']}")
    fw = st.get("firewallDetail") or {}
    print(f"  防火墙  ：{'已放行' if st['firewall'] else '未放行（手机可能发现不了服务）'}"
          f"   程序规则={'有' if fw.get('programRule') else '无'}"
          f" / 端口规则={'有' if (fw.get('httpRule') and fw.get('udpRule')) else '无'}"
          f" / 防火墙服务={'运行' if fw.get('serviceRunning') else '未运行'}")
    print(f"  接入地址：http://{lan_ip()}:{st['httpPort']}   控制台 /admin")
    print("  管理密码：安装时设定的密码（忘记可执行 --reset-admin 重置）")
    print("-" * 62)
    if not args.no_browser:
        time.sleep(1.0)
        installer.open_console(st["httpPort"])
        print("  已打开浏览器控制台；以后可从桌面「控制台」快捷方式进入。")
    print()
    return 0


def cmd_uninstall(args) -> int:
    # 双击 uninstall.exe 时先弹窗确认一次（命令行带参数卸载不打扰）
    if getattr(args, "_bare", False) and os.name == "nt":
        try:
            import ctypes
            rc = ctypes.windll.user32.MessageBoxW(
                None,
                "确定要卸载「倒班助手服务端」吗？\n\n"
                "程序、数据、防火墙规则、开机自启与快捷方式都会被删除。",
                "卸载倒班助手服务端", 0x4 | 0x40)  # MB_YESNO | MB_ICONQUESTION
            if rc != 6:  # IDYES
                print("已取消卸载。")
                return 0
        except Exception:
            pass
    # 服务通常是以管理员权限装的：卸载也要管理员权限才能停服务、删防火墙规则
    if not installer.is_admin() and not args.elevated and os.environ.get("SK_NO_ELEVATE") != "1":
        extra = ["--keep-data"] if getattr(args, "keep_data", False) else []
        if installer.elevate_and_run(["--uninstall", "--elevated"] + extra):
            print("已在管理员窗口中继续卸载，请在弹出的窗口里查看结果。")
            return 0
        print("未获得管理员权限，继续以当前用户身份卸载；"
              "防火墙规则可能需要稍后手动删除。\n")
    banner()
    print("正在卸载…")
    # 默认连数据一起删（用户要求「卸载时删除所有相关文件」），
    # 想保留排班数据时显式加 --keep-data
    purge = not getattr(args, "keep_data", False)
    result = installer.uninstall(purge=purge)
    print_steps(result["steps"])
    print("\n卸载完成。" + ("程序、数据、防火墙规则、自启与快捷方式均已删除。"
                          if purge else "数据已保留。"))
    return 0


def cmd_start(args) -> int:
    ok, detail = installer.start_background()
    print(detail)
    return 0 if ok else 1


def cmd_stop(args) -> int:
    ok, detail = installer.stop_background()
    print(detail)
    return 0 if ok else 1


def cmd_restart(args) -> int:
    installer.stop_background()
    time.sleep(0.6)
    ok, detail = installer.start_background()
    print(detail)
    return 0 if ok else 1


def cmd_status(args) -> int:
    st = installer.status()
    banner()
    print(f"  运行状态：{'运行中' if st['running'] else '未运行'}"
          f"{'（PID ' + str(st['pid']) + '）' if st['pid'] else ''}")
    print(f"  程序目录：{st['installDir']}  {'已安装' if st['installed'] else '（未安装到该目录）'}")
    print(f"  数据目录：{st['dataDir']}  数据库 {st['dbSize'] / 1024:.0f} KB")
    print(f"  开机自启：{st['autostart']}")
    fw = st.get("firewallDetail") or {}
    print(f"  防火墙  ：{'已放行' if st['firewall'] else '未放行'}"
          f"   程序规则={'有' if fw.get('programRule') else '无'}"
          f" / 端口规则={'有' if (fw.get('httpRule') and fw.get('udpRule')) else '无'}"
          f" / 服务={'运行' if fw.get('serviceRunning') else '未运行'}"
          f" / 权限={'管理员' if fw.get('admin') else '普通用户'}")
    print(f"  接入地址：http://{lan_ip()}:{st['httpPort']}（HTTP） / {st['udpPort']}（UDP）")
    print(f"  控制台  ：http://127.0.0.1:{st['httpPort']}/admin")
    return 0


def cmd_fix_firewall(args) -> int:
    """一键放行防火墙：没权限就弹 UAC 提权自己再跑一遍。"""
    banner()
    if not installer.is_admin() and not args.elevated and os.environ.get("SK_NO_ELEVATE") != "1":
        print("放行防火墙需要管理员权限，正在申请提权（会弹 UAC，请点「是」）…")
        if installer.elevate_and_run(["--fix-firewall", "--elevated"]):
            print("已在管理员窗口中执行，请查看弹出的结果。")
            return 0
        print("未获得管理员权限，规则未修改。")
        return 1
    ok, detail = installer.firewall_add()
    st = installer.firewall_state()
    print(detail)
    print(f"  程序规则：{'有' if st['programRule'] else '无'}   "
          f"端口规则：{'有' if (st['httpRule'] and st['udpRule']) else '无'}   "
          f"防火墙服务：{'运行' if st['serviceRunning'] else '未运行'}")
    if st["ok"]:
        print("手机现在应该能在同一局域网内发现这台电脑了。")
        return 0
    print("规则仍未生效：请检查 Windows Defender 防火墙是否被组策略接管。")
    return 1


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


def cmd_daemon(args) -> int:
    """后台模式：不显示控制台，托盘图标驻留任务栏通知区域。

    没有 pystray/Pillow 时退回纯后台（服务照常跑），不会因此起不来。
    日志始终写 data/server.log；托盘「退出」会优雅停止服务。
    """
    srv = None
    try:
        srv = Server(args.data_dir, args.port, args.udp_port)
        srv.start()                      # 起 HTTP + UDP，不阻塞
        try:
            from . import tray
        except Exception:
            tray = None

        if tray is not None and tray.available():
            srv.log("托盘已就绪：右键图标可打开控制台、复制手机地址或退出")
            tray.run(srv)
        else:
            srv.log("未安装 pystray/Pillow，退回纯后台模式（服务照常运行）")
            while True:
                time.sleep(0.6)
    except KeyboardInterrupt:
        pass
    except Exception as e:  # noqa: BLE001
        try:
            path = os.path.join(args.data_dir or default_data_dir(), "server.log")
            with open(path, "a", encoding="utf-8") as f:
                f.write(f"{time.strftime('%Y-%m-%d %H:%M:%S')} [ERROR] 启动失败：{e}\n")
        except Exception:
            pass
        return 1
    finally:
        if srv is not None:
            try:
                srv.stop()
            except Exception:
                pass
    return 0


def cmd_open(args) -> int:
    installer.open_console(args.port)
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
    p.add_argument("--data-dir", default=None, help="数据目录（默认 %LOCALAPPDATA%\\ShiftKeeperServer\\data）")
    p.add_argument("--version", action="store_true", help="显示版本")
    return p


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


def main(argv: list[str] | None = None) -> int:
    _ensure_streams()
    setup_console()
    args = build_parser().parse_args(argv)

    # 双击安装目录里的 uninstall.exe：等价于 ShiftKeeperServer.exe --uninstall。
    # （uninstall.exe 是主程序的副本，靠文件名识别卸载模式）
    raw_args = list(sys.argv[1:] if argv is None else argv)
    launched_as = os.path.basename(
        sys.executable if getattr(sys, "frozen", False) else sys.argv[0]
    ).lower()
    bare = not raw_args
    args._bare = bare
    if launched_as == "uninstall.exe":
        args.uninstall = True

    if args.version:
        print(f"{APP_NAME} v{APP_VERSION}")
        return 0
    # 通用命令（Windows / Debian 同一份实现）
    if args.template is not None:
        return cmd_template(args)
    if args.run:
        return cmd_run(args)
    if args.selftest:
        return cmd_selftest(args)
    if args.reset_admin:
        return cmd_reset_admin(args)
    if args.uninstall:
        return cmd_uninstall(args)
    if args.start:
        return cmd_start(args)
    if args.stop:
        return cmd_stop(args)
    if args.restart:
        return cmd_restart(args)
    if args.status:
        return cmd_status(args)
    if args.open:
        return cmd_open(args)
    if args.run:
        return cmd_run(args)
    if args.daemon:
        return cmd_daemon(args)
    if args.fix_firewall:
        return cmd_fix_firewall(args)
    # 默认：双击 → 一键安装
    return cmd_install(args)


if __name__ == "__main__":
    sys.exit(main())
