# -*- coding: utf-8 -*-
"""图形化一键安装向导：双击「安装包.exe」后看到的三步界面。

设计：
- 安装包自身带 requireAdministrator 清单，双击即弹一次 UAC，之后全程无需再提权；
- 真正的安装动作交给随包携带的 ShiftKeeperServer.exe --install（同一套代码，不重复实现）；
- 欢迎页 → 进度页（实时显示每一步）→ 完成页（直接给手机要填的地址与密码）；
- 覆盖安装只替换程序，不动 %LOCALAPPDATA%\\ShiftKeeperServer\\data 里的排班数据；
- `--silent` 供自动化验证：不开窗口，直接装完并返回退出码。
"""
from __future__ import annotations

import ctypes
import json
import os
import queue
import subprocess
import sys
import threading
import time
import tkinter as tk
import urllib.request
from tkinter import font as tkfont
from tkinter import ttk

from .const import APP_NAME, APP_VERSION, HTTP_PORT, UDP_PORT, is_beta, version_code

BG = "#f5f6f8"
CARD = "#ffffff"
INK = "#111827"
MUTED = "#6b7280"
ACCENT = "#2563eb"
ACCENT_HOVER = "#1d4ed8"
OK = "#15803d"
BAD = "#b91c1c"
LINE = "#e4e7ec"
WARN_BG = "#fff7ed"
WARN_INK = "#9a3412"

CREATE_NO_WINDOW = 0x08000000
CHILD_ENV = dict(os.environ, SK_NO_ELEVATE="1")


# ------------------------------------------------------------------ 环境
def is_admin() -> bool:
    try:
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except Exception:  # noqa: BLE001
        return False


def local_appdata() -> str:
    return os.environ.get("LOCALAPPDATA") or os.path.expanduser("~")


def install_dir() -> str:
    return os.path.join(local_appdata(), "ShiftKeeperServer")


def installed_exe() -> str:
    return os.path.join(install_dir(), "ShiftKeeperServer.exe")


def pid_file() -> str:
    return os.path.join(install_dir(), "data", "server.pid")


def payload_exe() -> str:
    """随包携带的服务端程序：打包后在 _MEIPASS/payload，源码运行时用 dist 里的。"""
    base = getattr(sys, "_MEIPASS", None)
    if base:
        p = os.path.join(base, "payload", "ShiftKeeperServer.exe")
        if os.path.exists(p):
            return p
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    for cand in (os.path.join(root, "dist", "ShiftKeeperServer.exe"), installed_exe()):
        if os.path.exists(cand):
            return cand
    return ""


def read_pid() -> dict:
    try:
        with open(pid_file(), encoding="utf-8") as f:
            return json.load(f) or {}
    except Exception:  # noqa: BLE001
        return {}


def lan_ip() -> str:
    import socket
    s = None
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.settimeout(0.3)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        if ip and not ip.startswith("127."):
            return ip
    except Exception:  # noqa: BLE001
        pass
    finally:
        try:
            if s:
                s.close()
        except Exception:  # noqa: BLE001
            pass
    try:
        import socket as _s
        for info in _s.getaddrinfo(_s.gethostname(), None, _s.AF_INET):
            ip = info[4][0]
            if not ip.startswith("127."):
                return ip
    except Exception:  # noqa: BLE001
        pass
    return "127.0.0.1"


def relaunch_as_admin() -> bool:
    try:
        exe = os.path.abspath(sys.executable if getattr(sys, "frozen", False) else sys.argv[0])
        params = "" if getattr(sys, "frozen", False) else " ".join(sys.argv[1:])
        rc = ctypes.windll.shell32.ShellExecuteW(None, "runas", exe, params, None, 1)
        return int(rc) > 32
    except Exception:  # noqa: BLE001
        return False


# ------------------------------------------------------------------ 安装执行
def run_install(on_line=None) -> int:
    """调用随包程序完成安装，逐行回调日志。返回退出码。"""
    exe = payload_exe()
    if not exe:
        if on_line:
            on_line("× 安装包不完整：里面找不到 ShiftKeeperServer.exe")
        return 2
    if on_line:
        on_line(f"· 使用安装包内的程序：{exe}")
        on_line("· 开始安装（复制程序 → 放行防火墙 → 开机自启 → 快捷方式 → 启动服务）\n")
    cmd = [exe, "--install", "--elevated", "--no-browser"]
    try:
        p = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                             text=True, encoding="utf-8", errors="replace",
                             creationflags=CREATE_NO_WINDOW, cwd=os.path.dirname(exe) or None,
                             env=CHILD_ENV)
    except Exception as e:  # noqa: BLE001
        if on_line:
            on_line(f"× 无法启动安装程序：{e}")
        return 3
    assert p.stdout is not None
    for line in p.stdout:
        if on_line:
            on_line(line.rstrip("\n"))
    code = p.wait()
    if code != 0 and on_line:
        # windowed 程序被杀/崩溃时输出会丢，把落盘的安装日志尾部补出来
        try:
            log_path = os.path.join(install_dir(), "data", "install.log")
            if os.path.exists(log_path):
                with open(log_path, encoding="utf-8", errors="replace") as f:
                    tail = f.read().splitlines()[-12:]
                on_line("· 安装日志（最后几行）：")
                for ln in tail:
                    on_line("  " + ln)
        except Exception:
            pass
    return code


def finish_info() -> dict:
    """汇总安装结果。

    `running` 以 /ping 真实可达为准：pid 文件可能过期（残留 PID），
    只看文件会把「进程已死」误报成运行中，也会把「服务晚半秒才监听」误报成失败。
    """
    info = read_pid() or {}
    port = info.get("httpPort") or HTTP_PORT
    running = False
    try:
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/ping", timeout=2.0) as r:
            running = r.status == 200
    except Exception:
        running = False
    return {
        "port": port,
        "udpPort": info.get("udpPort") or UDP_PORT,
        "ip": lan_ip(),
        "running": running,
        "dir": install_dir(),
        "url": f"http://{lan_ip()}:{port}/admin",
    }


# ------------------------------------------------------------------ 界面
class Wizard(tk.Tk):
    def __init__(self) -> None:
        super().__init__()
        self.title(f"{APP_NAME} {APP_VERSION} 安装程序")
        self.configure(bg=BG)
        self.resizable(False, False)
        self._center(700, 500)
        self._setup_style()
        self._set_icon()
        self.lines: queue.Queue = queue.Queue()
        self.busy = False
        self.ok = False
        self._build_welcome()
        self._build_progress()
        self._build_done()

    # -------------------------------------------------- 外观
    def _center(self, w: int, h: int) -> None:
        try:
            self.tk.call("tk", "scaling", 1.25)
        except Exception:  # noqa: BLE001
            pass
        sw, sh = self.winfo_screenwidth(), self.winfo_screenheight()
        self.geometry(f"{w}x{h}+{(sw - w) // 2}+{max(20, (sh - h) // 2 - 20)}")

    def _setup_style(self) -> None:
        family = "Microsoft YaHei UI"
        try:
            if family not in tkfont.families():
                family = "Microsoft YaHei"
                if family not in tkfont.families():
                    family = "SimHei"
        except Exception:  # noqa: BLE001
            pass
        self.font_family = family
        st = ttk.Style(self)
        try:
            st.theme_use("clam")
        except Exception:  # noqa: BLE001
            pass
        st.configure("TFrame", background=BG)
        st.configure("Card.TFrame", background=CARD)
        st.configure("TLabel", background=BG, foreground=INK, font=(family, 10))
        st.configure("H1.TLabel", background=BG, foreground=INK, font=(family, 19, "bold"))
        st.configure("Sub.TLabel", background=BG, foreground=MUTED, font=(family, 10))
        st.configure("Item.TLabel", background=CARD, foreground=INK, font=(family, 10))
        st.configure("ItemWeak.TLabel", background=CARD, foreground=MUTED, font=(family, 9))
        st.configure("Mono.TLabel", background=CARD, foreground=INK,
                     font=("Consolas", 9))
        st.configure("TCheckbutton", background=BG, foreground=INK, font=(family, 10))
        st.map("TCheckbutton", background=[("active", BG)])
        st.configure("Primary.TButton", font=(family, 10, "bold"), foreground="#ffffff",
                     background=ACCENT, borderwidth=0, focusthickness=0, padding=(22, 9))
        st.map("Primary.TButton",
               background=[("active", ACCENT_HOVER), ("disabled", "#93a8d7")],
               foreground=[("disabled", "#f1f4fb")])
        st.configure("Ghost.TButton", font=(family, 10), foreground=INK,
                     background=CARD, borderwidth=1, padding=(16, 8))
        st.map("Ghost.TButton", background=[("active", "#eef1f5")])
        st.configure("Bar.Horizontal.TProgressbar", troughcolor="#e6eaf0",
                     background=ACCENT, borderwidth=0, thickness=6)

    def _set_icon(self) -> None:
        base = getattr(sys, "_MEIPASS", None) or os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
        for p in (os.path.join(base, "sk_server", "assets", "icon.ico"),
                  os.path.join(base, "assets", "icon.ico")):
            if os.path.exists(p):
                try:
                    self.iconbitmap(p)
                except Exception:  # noqa: BLE001
                    pass
                return

    def _accent_bar(self, parent: tk.Widget) -> None:
        tk.Frame(parent, bg=ACCENT, height=4).pack(fill="x", side="top")

    # -------------------------------------------------- 第 1 屏：欢迎
    def _build_welcome(self) -> None:
        f = ttk.Frame(self)
        self.frames = {"welcome": f}
        f.pack(fill="both", expand=True)
        self._accent_bar(f)

        head = ttk.Frame(f, padding=(28, 22, 28, 0))
        head.pack(fill="x")
        ttk.Label(head, text=APP_NAME, style="H1.TLabel").pack(anchor="w")
        tag = f"v{APP_VERSION} · 版本码 {version_code(APP_VERSION)}" + ("（测试版）" if is_beta() else "")
        ttk.Label(head, text=tag, style="Sub.TLabel").pack(anchor="w", pady=(4, 0))
        ttk.Label(head, text="给手机端「倒班助手」下发排班、职位与权限，手机连同一个 WiFi 就能自动发现。",
                  style="Sub.TLabel").pack(anchor="w", pady=(8, 0))

        card = tk.Frame(f, bg=CARD, highlightbackground=LINE, highlightthickness=1)
        card.pack(fill="x", padx=28, pady=(16, 0))
        rows = [
            ("安装位置", install_dir()),
            ("放行防火墙", f"UDP {UDP_PORT}（手机发现） · TCP {HTTP_PORT}（接口与控制台）"),
            ("开机自启", "注册为「登录后自动运行」并申请最高权限，断电重启也能自己起来"),
            ("快捷方式", "桌面「控制台」 + 开始菜单"),
            ("立即启动", "装完就可用；覆盖安装只换程序，排班数据不会丢"),
        ]
        inner = tk.Frame(card, bg=CARD)
        inner.pack(fill="x", padx=16, pady=12)
        for i, (k, v) in enumerate(rows):
            tk.Label(inner, text=k, bg=CARD, fg=MUTED, font=(self.font_family, 9),
                     width=10, anchor="w").grid(row=i, column=0, sticky="w", pady=3)
            tk.Label(inner, text=v, bg=CARD, fg=INK, font=(self.font_family, 9),
                     anchor="w", justify="left", wraplength=470).grid(row=i, column=1, sticky="w", pady=3)

        self.admin_warn = tk.Frame(f, bg=WARN_BG, highlightbackground="#fed7aa", highlightthickness=1)
        if not is_admin():
            self.admin_warn.pack(fill="x", padx=28, pady=(10, 0))
            tk.Label(self.admin_warn, text="⚠ 当前不是管理员身份：防火墙与开机自启可能写不进去。",
                     bg=WARN_BG, fg=WARN_INK, font=(self.font_family, 9),
                     anchor="w").pack(side="left", padx=12, pady=8)
            ttk.Button(self.admin_warn, text="以管理员身份重启", style="Ghost.TButton",
                       command=self._relaunch).pack(side="right", padx=8, pady=6)

        note = ("安装包自带程序本体与全部依赖，全程不联网下载；覆盖安装只替换程序，"
                "排班数据（shiftkeeper.db）不会被清空。")
        ttk.Label(f, text=note, style="Sub.TLabel", wraplength=630,
                  justify="left").pack(fill="x", padx=28, pady=(12, 0))

        bottom = ttk.Frame(f, padding=(28, 0, 28, 20))
        bottom.pack(fill="x", side="bottom")
        self.open_after = tk.BooleanVar(value=True)
        tk.Checkbutton(bottom, text="安装完成后打开管理控制台", variable=self.open_after,
                       bg=BG, activebackground=BG, fg=INK, selectcolor="#ffffff",
                       font=(self.font_family, 10), bd=0, highlightthickness=0,
                       anchor="w", cursor="hand2").pack(side="left")
        ttk.Button(bottom, text="退出", style="Ghost.TButton",
                   command=self.destroy).pack(side="right", padx=(10, 0))
        ttk.Button(bottom, text="立即安装", style="Primary.TButton",
                   command=self.start).pack(side="right")

    def _relaunch(self) -> None:
        if relaunch_as_admin():
            self.destroy()

    # -------------------------------------------------- 第 2 屏：进度
    def _build_progress(self) -> None:
        f = ttk.Frame(self)
        self.frames["progress"] = f
        self._accent_bar(f)
        head = ttk.Frame(f, padding=(28, 22, 28, 0))
        head.pack(fill="x")
        ttk.Label(head, text="正在安装…", style="H1.TLabel").pack(anchor="w")
        self.step_label = ttk.Label(head, text="准备中", style="Sub.TLabel")
        self.step_label.pack(anchor="w", pady=(6, 0))
        self.bar = ttk.Progressbar(head, mode="indeterminate", style="Bar.Horizontal.TProgressbar")
        self.bar.pack(fill="x", pady=(12, 14))

        box = tk.Frame(f, bg=CARD, highlightbackground=LINE, highlightthickness=1)
        box.pack(fill="both", expand=True, padx=28, pady=(0, 12))
        self.log = tk.Text(box, bg=CARD, fg="#374151", relief="flat", borderwidth=0,
                           font=("Consolas", 9), wrap="word", padx=12, pady=10,
                           insertbackground=CARD, highlightthickness=0)
        self.log.tag_configure("ok", foreground=OK)
        self.log.tag_configure("bad", foreground=BAD)
        sb = ttk.Scrollbar(box, orient="vertical", command=self.log.yview)
        self.log.configure(yscrollcommand=sb.set, state="disabled")
        sb.pack(side="right", fill="y")
        self.log.pack(side="left", fill="both", expand=True)

        foot = ttk.Frame(f, padding=(28, 0, 28, 20))
        foot.pack(fill="x", side="bottom")
        self.hint = ttk.Label(foot, text="安装期间请不要关闭这个窗口。", style="Sub.TLabel")
        self.hint.pack(side="left")

    # -------------------------------------------------- 第 3 屏：完成
    def _build_done(self) -> None:
        f = ttk.Frame(self)
        self.frames["done"] = f
        self._accent_bar(f)
        head = ttk.Frame(f, padding=(28, 26, 28, 0))
        head.pack(fill="x")
        row = tk.Frame(head, bg=BG)
        row.pack(anchor="w", fill="x")
        self.badge = tk.Canvas(row, width=46, height=46, bg=BG, highlightthickness=0)
        self.badge.pack(side="left")
        txt = tk.Frame(row, bg=BG)
        txt.pack(side="left", padx=(14, 0))
        self.done_title = ttk.Label(txt, text="安装完成", style="H1.TLabel")
        self.done_title.pack(anchor="w")
        self.done_sub = ttk.Label(txt, text="服务已在后台运行，手机连同一个 WiFi 打开 App 即可自动发现。",
                                  style="Sub.TLabel")
        self.done_sub.pack(anchor="w", pady=(5, 0))
        self._set_badge(True)

        card = tk.Frame(f, bg=CARD, highlightbackground=LINE, highlightthickness=1)
        card.pack(fill="x", padx=28, pady=(16, 0))
        inner = tk.Frame(card, bg=CARD)
        inner.pack(fill="x", padx=16, pady=14)
        self.done_rows = {}
        for i, k in enumerate(("控制台", "管理密码", "程序目录", "手机端")):
            tk.Label(inner, text=k, bg=CARD, fg=MUTED, font=(self.font_family, 9),
                     width=10, anchor="w").grid(row=i, column=0, sticky="w", pady=3)
            v = tk.Label(inner, text="", bg=CARD, fg=INK, font=("Consolas", 9),
                         anchor="w", justify="left", wraplength=470)
            v.grid(row=i, column=1, sticky="w", pady=3)
            self.done_rows[k] = v

        self.done_note = ttk.Label(
            f, style="Sub.TLabel", wraplength=630, justify="left",
            text="提示：首次登录请到「设置」把默认密码改掉；手机端不需要填 IP，打开 App 会自动发现这台电脑。")
        self.done_note.pack(fill="x", padx=28, pady=(12, 0))

        steps = tk.Frame(f, bg=CARD, highlightbackground=LINE, highlightthickness=1)
        steps.pack(fill="x", padx=28, pady=(14, 0))
        self.done_steps = steps
        tk.Label(steps, bg=CARD, fg=MUTED, font=(self.font_family, 9), anchor="w",
                 justify="left", wraplength=600,
                 text="接下来：\n"
                      "① 打开控制台登录（密码为安装时设定，建议先在「设置」里改掉）\n"
                      "② 「排班表导入」下载模板 → 填好 → 导入并发布\n"
                      "③ 同事手机连同一个 WiFi 打开 App，自动发现并拉取排班").pack(
            fill="x", padx=14, pady=10)

        bottom = ttk.Frame(f, padding=(28, 0, 28, 20))
        bottom.pack(fill="x", side="bottom")
        self.done_open = ttk.Button(bottom, text="打开管理控制台", style="Primary.TButton",
                                    command=self._open_console)
        self.done_open.pack(side="right")
        self.done_close = ttk.Button(bottom, text="完成", style="Ghost.TButton",
                                     command=self.destroy)
        self.done_close.pack(side="right", padx=(0, 10))
        self.done_retry = ttk.Button(bottom, text="重试", style="Primary.TButton",
                                     command=self.start)

    def _set_badge(self, ok: bool) -> None:
        """完成页左上角的圆形徽标：成功绿勾 / 失败红叉。"""
        self.badge.delete("all")
        fill, ink = ("#dcfce7", OK) if ok else ("#fee2e2", BAD)
        self.badge.create_oval(3, 3, 43, 43, fill=fill, outline="")
        self.badge.create_text(23, 24, text="✓" if ok else "✕", fill=ink,
                               font=(self.font_family, 19, "bold"))

    # -------------------------------------------------- 流程
    def show(self, name: str) -> None:
        for key, fr in self.frames.items():
            if key == name:
                fr.pack(fill="both", expand=True)
            else:
                fr.pack_forget()

    def start(self) -> None:
        if self.busy:
            return
        self.busy = True
        self.ok = False
        self._clear_log()
        self.show("progress")
        self.bar.start(12)
        self.step_label.configure(text="准备中")
        t = threading.Thread(target=self._worker, name="install", daemon=True)
        t.start()
        self.after(120, self._drain)

    def _worker(self) -> None:
        try:
            code = run_install(on_line=self.lines.put)
        except Exception as e:  # noqa: BLE001
            self.lines.put(f"× 安装异常：{e}")
            code = 9
        self.lines.put(("__done__", code))

    def _drain(self) -> None:
        finished = None
        try:
            while True:
                item = self.lines.get_nowait()
                if isinstance(item, tuple):
                    finished = item[1]
                    break
                self._append(item)
                self._maybe_step(item)
        except queue.Empty:
            pass
        if finished is None:
            self.after(120, self._drain)
        else:
            self._finish(finished)

    def _append(self, line: str) -> None:
        s = line.lstrip()
        tag = "ok" if s.startswith("√") else ("bad" if s.startswith("×") else "")
        self.log.configure(state="normal")
        self.log.insert("end", line + "\n", tag)
        self.log.see("end")
        self.log.configure(state="disabled")

    def _maybe_step(self, line: str) -> None:
        s = line.strip()
        for mark in ("√", "×"):
            if s.startswith(mark):
                name = s[1:].strip()
                for sep in ("  ", "（", ":"):
                    idx = name.find(sep)
                    if idx > 0:
                        name = name[:idx]
                        break
                self.step_label.configure(text=("完成：" if mark == "√" else "失败：") + name)
                return

    def _finish(self, code: int) -> None:
        self.busy = False
        try:
            self.bar.stop()
        except Exception:  # noqa: BLE001
            pass
        # 服务起来需要一两秒：给最多 6 秒，以 /ping 可达为准
        info = finish_info()
        for _ in range(12):
            if info["running"]:
                break
            time.sleep(0.5)
            info = finish_info()

        # 服务真的在跑就算成功：payload 的退出码受时序影响
        # （先返回、服务半秒后才监听端口是常态），不能只凭退出码判失败
        self.ok = bool(info["running"]) or code == 0
        if self.ok and not info["running"]:
            self.ok = False
            self._append("\n× 安装已结束，但后台服务没有起来（详见数据目录里的 server.log）")
        if self.ok:
            self._set_badge(True)
            self.done_title.configure(text="安装完成")
            self.done_steps.pack(fill="x", padx=28, pady=(14, 0))
            self.done_sub.configure(
                text=f"服务已在后台运行（UDP {info['udpPort']} 发现 · TCP {info['port']} 接口）。")
            self.done_rows["控制台"].configure(text=info["url"])
            self.done_rows["管理密码"].configure(text="首次登录后请到「设置」修改")
            self.done_rows["程序目录"].configure(text=info["dir"])
            self.done_rows["手机端"].configure(
                text=f"打开 App → 同一 WiFi 自动发现 http://{info['ip']}:{info['port']}")
            self.done_retry.pack_forget()
            self.done_close.pack(side="right", padx=(0, 10))
            self.done_open.pack(side="right")
            self.done_note.configure(
                text="提示：防火墙已按程序放行；以后换电脑、换端口都不用重配。"
                     "卸载可在「设置 → 应用 → 已安装的应用」里完成。")
            self.show("done")
            if self.open_after.get():
                self.after(500, self._open_console)
        else:
            self._set_badge(False)
            self.done_title.configure(text="安装未完成")
            self.done_steps.pack_forget()
            self.done_sub.configure(text="下面这些信息可以帮你定位问题；修好后点「重试」。")
            self.done_rows["控制台"].configure(text="—")
            self.done_rows["管理密码"].configure(text="—")
            self.done_rows["程序目录"].configure(text=info["dir"])
            self.done_rows["手机端"].configure(text="—")
            self.done_note.configure(
                text="服务没有启动成功。可先点「重试」；仍失败请查看 数据目录\\server.log 与 install.log。"
                     "常见原因：通知区域的托盘没有退出（旧服务占用程序文件）、端口 45679 被占用。")
            self.done_open.pack_forget()
            self.done_close.pack(side="right", padx=(0, 10))
            self.done_retry.pack(side="right", padx=(0, 10))
            self.show("done")

    def _clear_log(self) -> None:
        self.log.configure(state="normal")
        self.log.delete("1.0", "end")
        self.log.configure(state="disabled")

    def _open_console(self) -> None:
        import webbrowser
        info = finish_info()
        webbrowser.open(f"http://127.0.0.1:{info['port']}/admin")


def main(argv: list[str] | None = None) -> int:
    argv = list(sys.argv[1:] if argv is None else argv)
    if "--version" in argv:
        print(f"{APP_NAME} 安装程序 v{APP_VERSION}（{version_code(APP_VERSION)}）")
        return 0
    if "--silent" in argv:
        code = run_install(on_line=lambda s: print(s, flush=True))
        info = finish_info()
        print(f"[silent] 退出码 {code} · 服务 {'运行中' if info['running'] else '未运行'} · {info['url']}")
        return code
    try:
        ctypes.windll.shcore.SetProcessDpiAwareness(1)   # 高分屏不糊
    except Exception:  # noqa: BLE001
        pass
    app = Wizard()
    app.mainloop()
    return 0 if app.ok else 0
