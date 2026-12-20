# -*- coding: utf-8 -*-
"""系统托盘。

服务端以 `--daemon` 方式常驻时使用：任务栏通知区域显示图标，
不弹任何控制台窗口。右键菜单：打开控制台 / 复制手机接入地址 / 重启 / 退出。

设计为「可选依赖」：没装 pystray+Pillow 时返回 False，
调用方退回纯后台模式（服务照常跑，只是没有图标），不会因此启动失败。
"""
from __future__ import annotations

import os
import sys
import threading
import webbrowser

from .const import APP_NAME, APP_VERSION
from .util import lan_ip


def _icon_image():
    """优先用打包进去的 icon.ico；找不到时画一个纯色圆点兜底。"""
    from PIL import Image

    base = os.path.join(os.path.dirname(os.path.abspath(__file__)), "assets", "icon.ico")
    if not os.path.exists(base) and getattr(sys, "_MEIPASS", None):
        base = os.path.join(sys._MEIPASS, "sk_server", "assets", "icon.ico")
    try:
        if os.path.exists(base):
            img = Image.open(base)
            return img.convert("RGBA").copy()
    except Exception:
        pass
    return Image.new("RGBA", (64, 64), (30, 136, 229, 255))


def available() -> bool:
    try:
        import pystray  # noqa: F401
        import PIL  # noqa: F401
        return True
    except Exception:
        return False


def run(server, on_quit=None) -> bool:
    """显示托盘并阻塞，直到用户选退出。

    @return True 正常退出；False 表示没有托盘支持（调用方自行处理）
    """
    if not available():
        return False

    import pystray
    from pystray import Menu, MenuItem

    http_port = server.http_port
    url = f"http://127.0.0.1:{http_port}/admin"

    def open_console(icon=None, item=None):
        try:
            webbrowser.open(url)
        except Exception:
            pass

    def copy_addr(icon=None, item=None):
        """把手机要连的地址复制到剪贴板（方便发给同事）。"""
        text = f"http://{lan_ip()}:{http_port}/config"
        try:
            import ctypes
            GMEM_MOVEABLE = 0x0002
            k32 = ctypes.windll.kernel32
            u32 = ctypes.windll.user32
            u32.OpenClipboard(None)
            u32.EmptyClipboard()
            data = text.encode("utf-8")
            h = k32.GlobalAlloc(GMEM_MOVEABLE, len(data) + 1)
            p = k32.GlobalLock(h)
            ctypes.memmove(p, data + b"\x00", len(data) + 1)
            k32.GlobalUnlock(h)
            u32.SetClipboardData(13, h)   # CF_UNICODETEXT
            u32.CloseClipboard()
        except Exception:
            pass

    def restart(icon=None, item=None):
        try:
            from . import installer
            installer.stop_background()
            installer.start_background()
        except Exception:
            pass

    def quit_app(icon=None, item=None):
        try:
            icon.stop()
        except Exception:
            pass
        if on_quit:
            on_quit()

    done = threading.Event()

    def quit_app(icon=None, item=None):
        try:
            icon.stop()
        except Exception:
            pass
        done.set()
        if on_quit:
            on_quit()

    menu = Menu(
        MenuItem(f"{APP_NAME} v{APP_VERSION}（运行中）", None, enabled=False),
        Menu.SEPARATOR,
        MenuItem("打开管理控制台", open_console, default=True),
        MenuItem("复制手机接入地址", copy_addr),
        Menu.SEPARATOR,
        MenuItem("重启服务", restart),
        MenuItem("退出", quit_app),
    )

    icon = pystray.Icon("ShiftKeeperServer", _icon_image(),
                        f"{APP_NAME}（{lan_ip()}:{http_port}）", menu)

    # 图标在子线程跑，主线程等退出信号 —— Server 的生命周期仍由调用方掌握
    threading.Thread(target=icon.run, name="tray", daemon=True).start()
    try:
        done.wait()
    except KeyboardInterrupt:
        pass
    try:
        icon.stop()
    except Exception:
        pass
    return True
