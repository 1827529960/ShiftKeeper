# -*- coding: utf-8 -*-
"""从客户端图标生成 Windows 用的 icon.ico（5 个尺寸，PNG 压缩存储）。

    python make_icon.py [输出路径]

客户端图标在 ..\\_src\\v20\\ShiftKeeper\\app\\src\\main\\res\\mipmap-*\\ic_launcher.png，
和手机端一致，装到桌面上一眼能认出来是同一个东西。
"""
from __future__ import annotations

import os
import struct
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
DEFAULT_OUT = os.path.join(HERE, "sk_server", "assets", "icon.ico")
# 客户端图标：优先用当前仓库根目录下的 app/src/main/res（0.1.0.0 起的目录结构），
# 找不到再退回旧工作区布局 _src/v20/ShiftKeeper/...
_REPO_RES = os.path.join(os.path.dirname(HERE), "app", "src", "main", "res")
_OLD_RES = os.path.join(os.path.dirname(HERE), "_src", "v20", "ShiftKeeper",
                        "app", "src", "main", "res")
SRC_ROOT = _REPO_RES if os.path.isdir(_REPO_RES) else _OLD_RES
SIZES = ["mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"]


def png_size(data: bytes) -> tuple[int, int]:
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("不是 PNG")
    w, h = struct.unpack(">II", data[16:24])
    return w, h


def find_sources() -> list[bytes]:
    blobs: list[bytes] = []
    for size in SIZES:
        for name in ("ic_launcher.png", "ic_launcher_round.png"):
            p = os.path.join(SRC_ROOT, f"mipmap-{size}", name)
            if os.path.exists(p):
                with open(p, "rb") as f:
                    blobs.append(f.read())
                break
    if not blobs:
        p = os.path.join(HERE, "sk_server", "assets", "icon.ico")
        raise SystemExit(f"找不到客户端图标源：{SRC_ROOT}（已有 ico 可直接用：{p}）")
    return blobs


def write_ico(blobs: list[bytes], out: str) -> tuple[int, int]:
    header = struct.pack("<HHH", 0, 1, len(blobs))
    offset = 6 + 16 * len(blobs)
    entries, data = b"", b""
    for b in blobs:
        w, h = png_size(b)
        if w > 256 or h > 256:
            raise ValueError(f"图标过大：{w}x{h}（ICO 上限 256）")
        entries += struct.pack("<BBBBHHII", w % 256, h % 256, 0, 0, 1, 32, len(b), offset)
        data += b
        offset += len(b)
    os.makedirs(os.path.dirname(out) or ".", exist_ok=True)
    with open(out, "wb") as f:
        f.write(header + entries + data)
    return len(blobs), os.path.getsize(out)


def main() -> int:
    out = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_OUT
    count, size = write_ico(find_sources(), out)
    print(f"icon.ico 已生成：{out}（{count} 个尺寸，{size} 字节）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
