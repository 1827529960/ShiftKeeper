# -*- coding: utf-8 -*-
"""管理后台静态资源加载（真实文件位于 sk_server/web/，可独立校验/编辑）。

不再把 HTML/CSS/JS 内联在 Python 字符串里：
  - 源码 mode：读同目录 web/ 下文件
  - 打包 mode（PyInstaller onefile）：读 sys._MEIPASS/sk_server/web/
"""
import os
import sys


def _web_dir() -> str:
    base = getattr(sys, "_MEIPASS", None)
    if base:
        cand = os.path.join(base, "sk_server", "web")
        if os.path.isdir(cand):
            return cand
    return os.path.join(os.path.dirname(os.path.abspath(__file__)), "web")


def _read(name: str) -> str:
    with open(os.path.join(_web_dir(), name), "r", encoding="utf-8") as f:
        return f.read()


def index_html() -> str:
    return _read("index.html")


def style_css() -> str:
    return _read("app.css")


def app_js() -> str:
    return _read("app.js")
