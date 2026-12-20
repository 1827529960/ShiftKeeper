# -*- coding: utf-8 -*-
"""打包入口（PyInstaller 打这个文件）。

    python app.py --selftest     自检
    python app.py --run          前台运行
    python app.py                安装 + 启动 + 打开控制台
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from sk_server.main import main  # noqa: E402

if __name__ == "__main__":
    sys.exit(main())
