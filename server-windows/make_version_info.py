# -*- coding: utf-8 -*-
"""生成 PyInstaller 用的版本资源文件（exe 右键 → 属性 → 详细信息里看到的那些）。

    python make_version_info.py <输出文件> <版本名> <文件说明> <原始文件名>

版本名与客户端同一套规则（0.0.1.22 → 文件版本 0.0.1.22 / 版本码 10122）。
"""
from __future__ import annotations

import os
import sys


def version_tuple(name: str) -> tuple[int, int, int, int]:
    """版本名 -> 四段文件版本。

    服务端用 YYYYMMDDXX（如 2026121501）：Windows 文件版本字段每段上限 65535，
    所以拆成 2026.12.15.1；字符串版本仍显示 10 位。
    """
    s = (name or "").strip().lstrip("vV")
    if s.isdigit() and len(s) == 10:
        return (int(s[0:4]), int(s[4:6]), int(s[6:8]), int(s[8:10]))
    parts = [int(x) for x in s.split(".")]
    while len(parts) < 4:
        parts.append(0)
    return tuple(parts[:4])  # type: ignore[return-value]


def render(version: str, desc: str, original: str) -> str:
    v = version_tuple(version)
    # 版本码与 const.version_code 保持同一口径：10 位日期版号直接取数字
    plain = (version or "").strip()
    if plain.isdigit() and len(plain) == 10:
        code = int(plain)
    else:
        code = v[0] * 1000000 + v[1] * 10000 + v[2] * 100 + v[3]
    return f"""# UTF-8
VSVersionInfo(
  ffi=FixedFileInfo(
    filevers={v},
    prodvers={v},
    mask=0x3f,
    flags=0x0,
    OS=0x40004,
    fileType=0x1,
    subtype=0x0,
    date=(0, 0)
  ),
  kids=[
    StringFileInfo(
      [
        StringTable(
          '080404b0',
          [StringStruct('CompanyName', 'ShiftKeeper'),
           StringStruct('FileDescription', '{desc}'),
           StringStruct('FileVersion', '{version}'),
           StringStruct('InternalName', '{os.path.splitext(original)[0]}'),
           StringStruct('LegalCopyright', 'Copyright (C) 2026 ShiftKeeper'),
           StringStruct('OriginalFilename', '{original}'),
           StringStruct('ProductName', '倒班助手服务端'),
           StringStruct('ProductVersion', '{version}'),
           StringStruct('Comments', '版本码 {code} · 与客户端倒班助手 {version} 同版本规则')])
      ]),
    VarFileInfo([VarStruct('Translation', [2052, 1200])])
  ]
)
"""


def main() -> int:
    if len(sys.argv) < 5:
        print(__doc__)
        return 2
    out, version, desc, original = sys.argv[1:5]
    os.makedirs(os.path.dirname(out) or ".", exist_ok=True)
    with open(out, "w", encoding="utf-8") as f:
        f.write(render(version, desc, original))
    print(f"版本资源已生成：{out}（{version}）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
