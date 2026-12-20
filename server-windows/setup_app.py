# -*- coding: utf-8 -*-
"""安装包入口（PyInstaller 打这个文件，产出「倒班助手服务端-x.x.x.x-安装包.exe」）。

    setup_app.py              开向导窗口，点「立即安装」
    setup_app.py --silent     静默安装（自动化验证用，返回退出码）
    setup_app.py --version    显示安装包版本

安装包内自带 ShiftKeeperServer.exe（payload 目录），真正的安装动作由它完成。
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from sk_server.setup_ui import main  # noqa: E402

if __name__ == "__main__":
    sys.exit(main())
