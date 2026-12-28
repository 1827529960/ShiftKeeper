# -*- coding: utf-8 -*-
"""一键安装：复制程序、放行防火墙、注册开机自启、建快捷方式、启停后台进程。

设计原则：
- 默认装到当前用户的 %LOCALAPPDATA%\\ShiftKeeperServer，不需要管理员；
- 放行 Windows 防火墙、注册「开机自启 + 最高权限」的计划任务需要管理员，
  安装时会弹一次 UAC 提权；用户拒绝提权也能装完，只是手机可能发现不了服务。
"""
from __future__ import annotations

import ctypes
import json
import os
import shutil
import subprocess
import sys
import time
import winreg

from .const import APP_ID, APP_NAME, APP_VERSION, HTTP_PORT, UDP_PORT
from .service import default_data_dir, default_install_dir, pid_alive, read_pid

CREATE_NO_WINDOW = 0x08000000
DETACHED_PROCESS = 0x00000008
CREATE_NEW_PROCESS_GROUP = 0x00000200

FW_PROG = "ShiftKeeperServer 程序放行"
FW_HTTP = "ShiftKeeperServer HTTP 45679"
FW_UDP = "ShiftKeeperServer UDP 45678"
FW_NAMES = (FW_PROG, FW_HTTP, FW_UDP)
TASK_NAME = "ShiftKeeperServer"
RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"
UNINSTALL_KEY = r"Software\Microsoft\Windows\CurrentVersion\Uninstall\ShiftKeeperServer"


# ------------------------------------------------------------------ 基础
def is_admin() -> bool:
    try:
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except Exception:
        return False


def current_exe() -> str:
    return os.path.abspath(sys.executable if getattr(sys, "frozen", False) else sys.argv[0])


def installed_exe() -> str:
    return os.path.join(default_install_dir(), "ShiftKeeperServer.exe")


def uninstall_exe() -> str:
    """安装目录里的独立卸载程序（双击即可卸载，和主程序是同一份 exe）。"""
    return os.path.join(default_install_dir(), "uninstall.exe")


def _dec(raw: bytes) -> str:
    for enc in ("oem", "mbcs", "utf-8"):
        try:
            return raw.decode(enc)
        except Exception:  # noqa: BLE001
            continue
    return raw.decode("utf-8", "ignore")


def _run(cmd: list[str], timeout: int = 40) -> tuple[int, str]:
    try:
        p = subprocess.run(cmd, capture_output=True, timeout=timeout,
                           creationflags=CREATE_NO_WINDOW)
        out = _dec(p.stdout or b"") + _dec(p.stderr or b"")
        return p.returncode, out.strip()
    except Exception as e:  # noqa: BLE001
        return -1, str(e)


def elevate_and_run(args: list[str]) -> bool:
    """以管理员身份重新启动自己（会弹 UAC）。返回是否成功发起。"""
    exe = current_exe()
    try:
        params = " ".join(args)
        rc = ctypes.windll.shell32.ShellExecuteW(None, "runas", exe, params, None, 1)
        return int(rc) > 32
    except Exception:
        return False


# ------------------------------------------------------------------ 防火墙
DENY_HINT = ("请求的操作需要提升", "需要提升", "requires elevation", "Access is denied",
             "拒绝访问", "管理员权限")


def _needs_admin(out: str) -> bool:
    return any(h in out for h in DENY_HINT)


def _rule_exists(name: str) -> bool:
    rc, out = _run(["netsh", "advfirewall", "firewall", "show", "rule", f"name={name}"])
    return rc == 0 and name in out


def _fw_service_running() -> bool:
    """Windows Defender 防火墙服务（MpsSvc）是否在跑；停了规则再多也没用。

    用 SCM API 查，不依赖 sc.exe（某些安全策略会拦命令行工具）。
    """
    try:
        from ctypes import wintypes
        adv = ctypes.windll.advapi32
        adv.OpenSCManagerW.restype = wintypes.HANDLE
        adv.OpenSCManagerW.argtypes = [wintypes.LPCWSTR, wintypes.LPCWSTR, wintypes.DWORD]
        adv.OpenServiceW.restype = wintypes.HANDLE
        adv.OpenServiceW.argtypes = [wintypes.HANDLE, wintypes.LPCWSTR, wintypes.DWORD]
        adv.CloseServiceHandle.argtypes = [wintypes.HANDLE]

        class SERVICE_STATUS(ctypes.Structure):
            _fields_ = [("dwServiceType", wintypes.DWORD),
                        ("dwCurrentState", wintypes.DWORD),
                        ("dwControlsAccepted", wintypes.DWORD),
                        ("dwWin32ExitCode", wintypes.DWORD),
                        ("dwServiceSpecificExitCode", wintypes.DWORD),
                        ("dwCheckPoint", wintypes.DWORD),
                        ("dwWaitHint", wintypes.DWORD)]

        hscm = adv.OpenSCManagerW(None, None, 0x0001)  # SC_MANAGER_CONNECT
        if not hscm:
            return True          # 查不到就当正常，别误报成"防火墙没开"
        try:
            hs = adv.OpenServiceW(hscm, "MpsSvc", 0x0004)  # SERVICE_QUERY_STATUS
            if not hs:
                return False
            try:
                st = SERVICE_STATUS()
                if not adv.QueryServiceStatus(hs, ctypes.byref(st)):
                    return True
                return st.dwCurrentState == 4     # SERVICE_RUNNING
            finally:
                adv.CloseServiceHandle(hs)
        finally:
            adv.CloseServiceHandle(hscm)
    except Exception:  # noqa: BLE001
        return True


def firewall_state() -> dict:
    prog = _rule_exists(FW_PROG)
    http = _rule_exists(FW_HTTP)
    udp = _rule_exists(FW_UDP)
    svc = _fw_service_running()
    return {
        "admin": is_admin(),
        "serviceRunning": svc,
        "programRule": prog,
        "httpRule": http,
        "udpRule": udp,
        # 程序级规则一条就够（端口改了也不用重配）；旧版端口级两条同时存在也算放行
        "ok": svc and (prog or (http and udp)),
    }


def _rule_program(name: str) -> str:
    """取规则里绑定的程序路径（用来判断是不是指向当前这个 exe）。"""
    rc, out = _run(["netsh", "advfirewall", "firewall", "show", "rule", f"name={name}"])
    if rc != 0:
        return ""
    for line in out.splitlines():
        if ".exe" in line.lower():
            return line.split(":", 1)[-1].strip().strip('"')
    return ""


def firewall_add(exe: str | None = None) -> tuple[bool, str]:
    """一条程序级规则放行本程序的所有入站端口，失败再退回端口级规则。

    程序级比端口级更稳：以后在控制台改端口、换数据目录都不用重新配防火墙，
    也不会把 45679/45678 开放给本机其他程序。已生效时直接返回，不重复写。
    """
    target = os.path.abspath(exe or installed_exe())

    cur = _rule_program(FW_PROG)
    if cur and os.path.normcase(cur) == os.path.normcase(target):
        return True, f"已放行本程序入站（{cur}）"
    if cur:                       # 规则指向别的位置（换过安装目录）→ 删掉重建
        _run(["netsh", "advfirewall", "firewall", "delete", "rule", f"name={FW_PROG}"])

    rc, out = _run(["netsh", "advfirewall", "firewall", "add", "rule",
                    f"name={FW_PROG}", "dir=in", "action=allow",
                    f"program={target}", "enable=yes", "profile=any"])
    if rc == 0 and _rule_exists(FW_PROG):
        # 程序级生效后清掉旧版端口级规则，避免同一件事放行两遍
        for name in (FW_HTTP, FW_UDP):
            _run(["netsh", "advfirewall", "firewall", "delete", "rule", f"name={name}"])
        return True, f"已放行本程序入站（{target}）"

    if _needs_admin(out):
        return False, "当前进程没有管理员权限，无法写入防火墙规则"

    # 程序级失败（个别策略环境不允许 program 规则）→ 端口级兜底
    ok1, m1 = _run(["netsh", "advfirewall", "firewall", "add", "rule",
                    f"name={FW_HTTP}", "dir=in", "action=allow",
                    "protocol=TCP", f"localport={HTTP_PORT}", "enable=yes", "profile=any"])
    ok2, m2 = _run(["netsh", "advfirewall", "firewall", "add", "rule",
                    f"name={FW_UDP}", "dir=in", "action=allow",
                    "protocol=UDP", f"localport={UDP_PORT}", "enable=yes", "profile=any"])
    if ok1 == 0 and ok2 == 0:
        return True, f"已放行端口 TCP {HTTP_PORT} / UDP {UDP_PORT}（程序级规则被策略拒绝）"
    return False, (m1 + " " + m2).strip() or "防火墙规则写入失败"


def firewall_ensure(exe: str | None = None) -> tuple[bool, str]:
    """幂等：已放行就直接返回，没放行就尝试补上（需管理员）。"""
    st = firewall_state()
    if st["ok"]:
        return True, "防火墙已放行"
    if not st["serviceRunning"]:
        return False, "Windows 防火墙服务（MpsSvc）未运行"
    if not st["admin"]:
        return False, "需要管理员权限（会以最高权限自动重试）"
    return firewall_add(exe)


def firewall_remove() -> None:
    """删除本程序的全部防火墙规则。

    除了 3 个固定名字，还要按「程序路径含 ShiftKeeperServer」清理历史规则：
    开发期反复打包会在 dist / build_tmp / 测试目录留下同名放行规则，
    只删固定名字的话，卸载后旧 exe 仍然被放行。
    """
    for name in FW_NAMES:
        _run(["netsh", "advfirewall", "firewall", "delete", "rule", f"name={name}"])
    _ps(
        "Get-NetFirewallApplicationFilter -ErrorAction SilentlyContinue | "
        "Where-Object { $_.Program -like '*ShiftKeeperServer*' } | "
        "ForEach-Object { $r = $_ | Get-NetFirewallRule -ErrorAction SilentlyContinue; "
        "if ($r) { Remove-NetFirewallRule -Name $r.Name -ErrorAction SilentlyContinue } }"
    )


def firewall_present() -> bool:
    return firewall_state()["ok"]


# ------------------------------------------------------------------ 自启
def autostart_add(exe: str) -> tuple[bool, str]:
    """优先注册计划任务（登录即启动、最高权限）；失败退回启动项。"""
    cmd = f'"{exe}" --daemon'
    rc, out = _run(["schtasks", "/Create", "/TN", TASK_NAME, "/TR", cmd,
                    "/SC", "ONLOGON", "/RL", "HIGHEST", "/F"])
    if rc == 0:
        _remove_run_key()
        return True, "计划任务（登录自启·最高权限）"
    rc2, out2 = _run(["schtasks", "/Create", "/TN", TASK_NAME, "/TR", cmd,
                      "/SC", "ONLOGON", "/F"])
    if rc2 == 0:
        _remove_run_key()
        return True, "计划任务（登录自启）"
    # 最后退回当前用户启动项
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0,
                            winreg.KEY_SET_VALUE) as k:
            winreg.SetValueEx(k, APP_ID, 0, winreg.REG_SZ, cmd)
        return True, "启动项（仅当前用户登录时启动）"
    except Exception as e:  # noqa: BLE001
        return False, f"自启注册失败：{e} / {out} {out2}"


def _remove_run_key() -> None:
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0,
                            winreg.KEY_SET_VALUE) as k:
            winreg.DeleteValue(k, APP_ID)
    except Exception:
        pass


def autostart_remove() -> None:
    _run(["schtasks", "/Delete", "/TN", TASK_NAME, "/F"])
    _remove_run_key()


def autostart_state() -> str:
    rc, out = _run(["schtasks", "/Query", "/TN", TASK_NAME])
    if rc == 0 and TASK_NAME in out:
        return "计划任务"
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0, winreg.KEY_READ) as k:
            winreg.QueryValueEx(k, APP_ID)
        return "启动项"
    except Exception:
        return "未设置"


# ------------------------------------------------------------------ 快捷方式
def _ps(script: str) -> None:
    _run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", script])


def make_shortcuts(exe: str) -> None:
    start_menu = os.path.join(os.environ.get("APPDATA", ""),
                              r"Microsoft\Windows\Start Menu\Programs")
    desktop = os.path.join(os.environ.get("USERPROFILE", ""), "Desktop")
    workdir = os.path.dirname(exe)
    targets = [(os.path.join(start_menu, APP_NAME + ".lnk"), "--open"),
               (os.path.join(desktop, APP_NAME + "控制台.lnk"), "--open")]
    for lnk, args in targets:
        if not os.path.isdir(os.path.dirname(lnk)):
            continue
        script = (
            f"$s=(New-Object -ComObject WScript.Shell).CreateShortcut('{lnk}');"
            f"$s.TargetPath='{exe}';$s.Arguments='{args}';"
            f"$s.WorkingDirectory='{workdir}';$s.IconLocation='{exe},0';$s.Save()"
        )
        _ps(script)


def remove_shortcuts() -> None:
    start_menu = os.path.join(os.environ.get("APPDATA", ""),
                              r"Microsoft\Windows\Start Menu\Programs")
    desktop = os.path.join(os.environ.get("USERPROFILE", ""), "Desktop")
    for p in (os.path.join(start_menu, APP_NAME + ".lnk"),
              os.path.join(desktop, APP_NAME + "控制台.lnk")):
        try:
            if os.path.exists(p):
                os.remove(p)
        except Exception:
            pass


# ------------------------------------------------------------------ 卸载信息
def write_uninstall_entry(exe: str) -> None:
    # 有独立 uninstall.exe 就指向它（用户在安装目录也能直接双击卸载）；
    # 没有时退回「主程序 --uninstall」，保证「应用和功能」里的卸载入口始终可用。
    uexe = uninstall_exe()
    cmd = f'"{uexe}"' if os.path.exists(uexe) else f'"{exe}" --uninstall'
    try:
        with winreg.CreateKey(winreg.HKEY_CURRENT_USER, UNINSTALL_KEY) as k:
            winreg.SetValueEx(k, "DisplayName", 0, winreg.REG_SZ, APP_NAME)
            winreg.SetValueEx(k, "DisplayVersion", 0, winreg.REG_SZ, APP_VERSION)
            winreg.SetValueEx(k, "Publisher", 0, winreg.REG_SZ, "ShiftKeeper")
            winreg.SetValueEx(k, "DisplayIcon", 0, winreg.REG_SZ, exe)
            winreg.SetValueEx(k, "InstallLocation", 0, winreg.REG_SZ, os.path.dirname(exe))
            winreg.SetValueEx(k, "UninstallString", 0, winreg.REG_SZ, cmd)
            winreg.SetValueEx(k, "NoModify", 0, winreg.REG_DWORD, 1)
            winreg.SetValueEx(k, "NoRepair", 0, winreg.REG_DWORD, 1)
            winreg.SetValueEx(k, "EstimatedSize", 0, winreg.REG_DWORD, 30 * 1024)
    except Exception:
        pass


def remove_uninstall_entry() -> None:
    try:
        winreg.DeleteKey(winreg.HKEY_CURRENT_USER, UNINSTALL_KEY)
    except Exception:
        pass


# ------------------------------------------------------------------ 进程
def start_background(wait: float = 8.0) -> tuple[bool, str]:
    pid_info = read_pid()
    if pid_info and pid_alive(pid_info.get("pid", 0)):
        return True, f"服务已在运行（PID {pid_info.get('pid')}）"
    exe = installed_exe() if os.path.exists(installed_exe()) else current_exe()
    if getattr(sys, "frozen", False):
        cmd = [exe, "--daemon"]
    else:
        cmd = [sys.executable, os.path.abspath(sys.argv[0]), "--daemon"]
    try:
        subprocess.Popen(cmd, creationflags=CREATE_NO_WINDOW | DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP,
                         close_fds=True, cwd=os.path.dirname(exe) or None)
    except Exception as e:  # noqa: BLE001
        return False, f"启动失败：{e}"
    t0 = time.time()
    while time.time() - t0 < wait:
        info = read_pid()
        if info and pid_alive(info.get("pid", 0)):
            return True, f"服务已启动（PID {info.get('pid')}）"
        time.sleep(0.35)
    return False, "启动后没等到运行状态，请查看 data\\server.log"


def _running_pids() -> list[int]:
    """按映像名列出仍在运行的进程 PID（不含自己）。"""
    rc, out = _run(["tasklist", "/FI", f"IMAGENAME eq {APP_ID}.exe",
                    "/FO", "CSV", "/NH"])
    pids: list[int] = []
    me = os.getpid()
    for line in out.splitlines():
        parts = [p.strip().strip('"') for p in line.split(",")]
        if not parts or not parts[0].lower().startswith(APP_ID.lower()):
            continue
        try:
            pid = int(parts[1])
        except (IndexError, ValueError):
            continue
        if pid and pid != me:
            pids.append(pid)
    return pids


def stop_background(wait: float = 6.0) -> tuple[bool, str]:
    """结束本程序的后台服务，返回「是否确认已无残留进程」。

    PID 文件可能是过期的（手动结束、换用户安装），所以还要按映像名兜底清理；
    但必须排除当前进程 —— 安装/卸载程序自身也叫 ShiftKeeperServer.exe。
    最后用 tasklist 复核：**只有确认没有同名进程才返回成功**，
    否则覆盖安装 exe 时会因文件占用而失败（WinError 32）。
    """
    info = read_pid()
    killed = []
    if info and pid_alive(info.get("pid", 0)):
        pid = int(info.get("pid"))
        _run(["taskkill", "/PID", str(pid), "/F"])
        killed.append(pid)

    _run(["taskkill", "/IM", f"{APP_ID}.exe", "/FI", f"PID ne {os.getpid()}", "/F"])

    # 等它真的退出
    deadline = time.time() + max(1.0, wait)
    while time.time() < deadline:
        if not _running_pids():
            break
        time.sleep(0.3)

    left = _running_pids()
    if left:                                  # 再补一刀（PowerShell 对权限更宽容）
        _ps("Get-Process -Id " + ",".join(str(p) for p in left) +
            " -ErrorAction SilentlyContinue | Stop-Process -Force")
        time.sleep(0.6)
        left = _running_pids()
    if left:
        return False, f"仍有进程未结束：{left}（可能需要管理员权限）"
    if killed:
        return True, "服务已停止"
    return True, "服务当前没有在运行"


def status() -> dict:
    info = read_pid() or {}
    running = bool(info and pid_alive(info.get("pid", 0)))
    data_dir = default_data_dir()
    db = os.path.join(data_dir, "shiftkeeper.db")
    return {
        "running": running,
        "pid": info.get("pid"),
        "httpPort": info.get("httpPort", HTTP_PORT),
        "udpPort": info.get("udpPort", UDP_PORT),
        "installDir": default_install_dir(),
        "dataDir": data_dir,
        "installed": os.path.exists(installed_exe()),
        "autostart": autostart_state(),
        "firewall": firewall_present(),
        "firewallDetail": firewall_state(),
        "dbSize": os.path.getsize(db) if os.path.exists(db) else 0,
    }


def open_console(port: int | None = None) -> None:
    import webbrowser
    info = read_pid() or {}
    p = port or info.get("httpPort") or HTTP_PORT
    webbrowser.open(f"http://127.0.0.1:{p}/admin")


# ------------------------------------------------------------------ 安装 / 卸载
def install(elevated: bool = False) -> dict:
    """完整安装。返回各步骤结果，供 main 打印。"""
    steps: list[dict] = []
    install_dir = default_install_dir()
    data_dir = default_data_dir()
    os.makedirs(install_dir, exist_ok=True)
    os.makedirs(data_dir, exist_ok=True)

    # 1) 复制程序
    #    目标 exe 可能正被旧服务占用（WinError 32），先停服务再复制，失败就重试几轮：
    #    覆盖安装时最常见的中断原因就是这个，不能因为一次占用就判定整个安装失败。
    target = installed_exe()
    src = current_exe()
    copied = False
    if getattr(sys, "frozen", False) and os.path.abspath(src) != os.path.abspath(target):
        last_err = ""
        for attempt in range(4):
            stop_background(wait=6)
            try:
                shutil.copy2(src, target)
                copied = True
                break
            except OSError as e:
                last_err = str(e)
                time.sleep(1.2)
        if copied:
            steps.append({"ok": True, "name": "复制程序", "detail": target})
        else:
            steps.append({"ok": False, "name": "复制程序",
                          "detail": f"{last_err}（旧服务仍在运行；"
                                    f"请先在通知区域右键托盘「退出」后点「重试」）"})
    exe = target if os.path.exists(target) else src
    steps.append({"ok": True, "name": "程序位置", "detail": exe})

    # 1.5) 独立的卸载程序 uninstall.exe：和主程序是同一份 exe，
    #      启动时按文件名识别为卸载模式（双击即可卸载，不用记 --uninstall）。
    if getattr(sys, "frozen", False):
        uexe = uninstall_exe()
        try:
            if os.path.normcase(os.path.abspath(exe)) != os.path.normcase(os.path.abspath(uexe)):
                shutil.copy2(exe, uexe)
            steps.append({"ok": True, "name": "卸载程序", "detail": uexe})
        except OSError as e:
            steps.append({"ok": False, "name": "卸载程序",
                          "detail": f"{e}（可稍后重新运行安装程序补齐）"})

    # 2) 防火墙：程序级规则，装的时候能写就写；写不了交给服务以最高权限自愈
    if elevated or is_admin():
        ok, detail = firewall_add(exe)
        st_now = firewall_state()
        steps.append({"ok": ok and st_now["ok"],
                      "name": "放行防火墙（自动）",
                      "detail": detail + ("；已核验规则生效" if st_now["ok"] else "")})
    else:
        steps.append({"ok": False, "name": "放行防火墙（自动）",
                      "detail": "本次安装没有管理员权限，规则未能写入；"
                                "服务以最高权限启动时会自动补上（也可点控制台「一键放行」）"})

    # 3) 开机自启
    ok, detail = autostart_add(exe)
    steps.append({"ok": ok, "name": "开机自启", "detail": detail})

    # 4) 快捷方式 + 卸载入口
    try:
        make_shortcuts(exe)
        steps.append({"ok": True, "name": "快捷方式", "detail": "开始菜单 + 桌面「控制台」"})
    except Exception as e:  # noqa: BLE001
        steps.append({"ok": False, "name": "快捷方式", "detail": str(e)})
    write_uninstall_entry(exe)
    steps.append({"ok": True, "name": "卸载入口",
                  "detail": f"「应用和功能」已登记；安装目录有 {os.path.basename(uninstall_exe())}"})

    # 5) 启动后台服务
    ok, detail = start_background()
    steps.append({"ok": ok, "name": "启动后台服务", "detail": detail})

    if copied:
        steps.append({"ok": True, "name": "安装副本", "detail": f"源文件可删除：{src}"})
    return {"steps": steps, "status": status(), "installDir": install_dir, "dataDir": data_dir}


def uninstall(purge: bool = True) -> dict:
    steps: list[dict] = []
    ok, detail = stop_background()
    steps.append({"ok": ok, "name": "停止服务", "detail": detail})
    autostart_remove()
    steps.append({"ok": True, "name": "移除自启", "detail": "已删除计划任务/启动项"})
    firewall_remove()
    steps.append({"ok": True, "name": "移除防火墙规则", "detail": "含历史版本遗留规则"})
    remove_shortcuts()
    steps.append({"ok": True, "name": "移除快捷方式", "detail": ""})
    remove_uninstall_entry()
    steps.append({"ok": True, "name": "移除卸载入口", "detail": ""})

    install_dir = default_install_dir()
    data_dir = default_data_dir()
    if purge:
        # 卸载即清空：程序、数据库、日志、PID 一并删除（用户明确要求）
        targets = install_dir
        if os.path.abspath(data_dir) != os.path.abspath(install_dir):
            targets = f'{install_dir}" & rmdir /s /q "{data_dir}'
        _purge_later(targets)
        steps.append({"ok": True, "name": "删除程序与数据",
                      "detail": "进程退出后自动清理（含数据库、日志、配置）"})
    else:
        steps.append({"ok": True, "name": "保留数据",
                      "detail": f"数据库仍在 {data_dir}，重新安装即可继续用"})
    return {"steps": steps}


def _purge_later(install_dir: str) -> None:
    """自己删不掉自己：交给 cmd 等 2 秒后删除目录。"""
    try:
        cmd = f'timeout /t 2 /nobreak >nul & rmdir /s /q "{install_dir}"'
        subprocess.Popen(["cmd", "/c", cmd], creationflags=CREATE_NO_WINDOW | DETACHED_PROCESS)
    except Exception:
        pass
