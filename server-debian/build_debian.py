# -*- coding: utf-8 -*-
"""打 Debian / Ubuntu 服务端安装包（.deb）。

不依赖 dpkg-deb：纯 Python 生成标准 ar 归档（debian-binary + control.tar.gz + data.tar.gz），
Windows / Linux 上都能直接跑。

产物：dist/倒班助手服务端-<版本>-Debian.deb
  包名 shiftkeeper-server，版本 = sk_server.const.APP_VERSION（如 0.1.0.0）
  安装位置：/opt/shiftkeeper-server；systemd unit：shiftkeeper-server.service；
           数据目录 /var/lib/shiftkeeper-server（postinst 创建）

用法：
  python build_debian.py            # 生成 dist/倒班助手服务端-0.1.0.0-Debian.deb 并自检
  python build_debian.py --out dist
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import io
import os
import pathlib
import sys
import tarfile
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from sk_server import linux_backend as lb  # noqa: E402
from sk_server.const import APP_NAME, APP_VERSION, HTTP_PORT, UDP_PORT  # noqa: E402

PKG = "shiftkeeper-server"
HERE = pathlib.Path(__file__).resolve().parent
EXCLUDE_DIRS = {"__pycache__"}
EXCLUDE_FILES = {"_secret.py"}


# ------------------------------------------------------------------ ar 写出/读取

def _ar_write(members: list[tuple[str, bytes]]) -> bytes:
    """标准 ar 归档（!<arch>\\n + 60 字节头/成员）。"""
    out = bytearray(b"!<arch>\n")
    now = int(time.time())
    for name, data in members:
        hdr = (f"{name:<16}{now:<12}{0:<6}{0:<6}"
               f"{0o100644:<8o}{len(data):<10}`\n").encode("ascii")
        assert len(hdr) == 60, len(hdr)
        out += hdr
        out += data
        if len(data) % 2:
            out += b"\n"
    return bytes(out)


def ar_read(raw: bytes) -> list[tuple[str, bytes]]:
    """读 ar（verify_deb / 测试用）。"""
    assert raw[:8] == b"!<arch>\n", "不是 ar 归档"
    pos = 8
    out: list[tuple[str, bytes]] = []
    while pos + 60 <= len(raw):
        hdr = raw[pos:pos + 60].decode("ascii", "replace")
        name = hdr[:16].strip().rstrip("/")
        size = int(hdr[48:58].strip())
        pos += 60
        out.append((name, raw[pos:pos + size]))
        pos += size
        if size % 2:
            pos += 1
    return out


# ------------------------------------------------------------------ tar 构造

def _tar_gz(entries: list[tuple[str, bytes | None, int]]) -> bytes:
    """entries: (arcname, data | None(目录), mode)。统一 root:root、mtime=now。"""
    now = int(time.time())
    buf = io.BytesIO()
    with tarfile.open(fileobj=buf, mode="w:gz", format=tarfile.GNU_FORMAT) as tf:
        for arc, data, mode in entries:
            ti = tarfile.TarInfo(arc)
            ti.mtime = now
            ti.uid = ti.gid = 0
            ti.uname = ti.gname = "root"
            ti.mode = mode
            if data is None:
                ti.type = tarfile.DIRTYPE
                tf.addfile(ti)
            else:
                ti.size = len(data)
                tf.addfile(ti, io.BytesIO(data))
    return buf.getvalue()


def _walk_pkg(src: pathlib.Path) -> list[tuple[str, bytes, int]]:
    """收集 sk_server 包文件 → (相对安装目录的路径, 内容, mode)。"""
    out: list[tuple[str, bytes, int]] = []
    for p in sorted(src.rglob("*")):
        if p.is_dir():
            if p.name in EXCLUDE_DIRS:
                continue
            continue
        if p.name in EXCLUDE_FILES or p.suffix == ".pyc":
            continue
        if any(part in EXCLUDE_DIRS for part in p.parts):
            continue
        rel = p.relative_to(src).as_posix()
        mode = 0o755 if p.suffix in (".sh",) else 0o644
        out.append((f"sk_server/{rel}", p.read_bytes(), mode))
    return out


# ------------------------------------------------------------------ control 部分

def control_text(installed_kb: int) -> str:
    return (
        f"Package: {PKG}\n"
        f"Version: {APP_VERSION}\n"
        "Architecture: all\n"
        "Maintainer: ShiftKeeper Contributors <feedback@example.com>\n"
        f"Installed-Size: {installed_kb}\n"
        "Depends: python3 (>= 3.10), python3-openpyxl, python3-xlrd\n"
        "Recommends: ufw\n"
        "Section: utils\n"
        "Priority: optional\n"
        f"Description: {APP_NAME} (Debian/Ubuntu build) - LAN shift schedule server\n"
        " 倒班助手服务端：局域网排班下发与提醒，配套 Android 客户端「倒班助手」。\n"
        f" 控制台 http://<本机IP>:{HTTP_PORT}/admin ，默认密码 123456（登录后请修改）。\n"
        f" 端口：UDP {UDP_PORT}（发现）、TCP {HTTP_PORT}（接口+控制台）。\n"
    )


POSTINST = """#!/bin/sh
# postinst：建数据目录、起 systemd 服务、放行 ufw（若已启用）
set -e
if [ "$1" = "configure" ]; then
    mkdir -p /var/lib/shiftkeeper-server
    if command -v systemctl >/dev/null 2>&1; then
        systemctl daemon-reload >/dev/null 2>&1 || true
        systemctl enable shiftkeeper-server >/dev/null 2>&1 || true
        systemctl restart shiftkeeper-server >/dev/null 2>&1 || true
    fi
    if command -v ufw >/dev/null 2>&1 && ufw status 2>/dev/null | grep -q "Status: active"; then
        ufw allow 45678/udp >/dev/null 2>&1 || true
        ufw allow 45679/tcp >/dev/null 2>&1 || true
    fi
    echo ""
    echo "倒班助手服务端已安装并启动（systemd：shiftkeeper-server）"
    echo "  控制台：http://<本机IP>:45679/admin   默认密码 123456（登录后请修改）"
    echo "  状态  ：systemctl status shiftkeeper-server"
    echo "  日志  ：journalctl -u shiftkeeper-server -f"
    echo ""
fi
exit 0
"""

PRERM = """#!/bin/sh
# prerm：停止服务
set -e
if command -v systemctl >/dev/null 2>&1; then
    systemctl stop shiftkeeper-server >/dev/null 2>&1 || true
    systemctl disable shiftkeeper-server >/dev/null 2>&1 || true
fi
exit 0
"""

POSTRM = """#!/bin/sh
# postrm：purge 时删数据目录（remove 保留数据）
set -e
if command -v systemctl >/dev/null 2>&1; then
    systemctl daemon-reload >/dev/null 2>&1 || true
fi
if [ "$1" = "purge" ]; then
    rm -rf /var/lib/shiftkeeper-server
fi
exit 0
"""


def build(out_dir: str | pathlib.Path = "dist") -> pathlib.Path:
    """生成 .deb，返回路径。"""
    out_dir = pathlib.Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    # ---- data：/opt/shiftkeeper-server/sk_server/** + doc + systemd unit + 数据目录 ----
    pkg_files = _walk_pkg(HERE / "sk_server")
    data_entries: list[tuple[str, bytes | None, int]] = []
    total = 0
    for rel, content, mode in pkg_files:
        data_entries.append(("opt/shiftkeeper-server/" + rel, content, mode))
        total += len(content)
    readme_path = HERE / "README.md"
    readme = readme_path.read_bytes() if readme_path.exists() else f"{APP_NAME} {APP_VERSION} {lb.DEBIAN_TAG_SUFFIX}\n".encode("utf-8")
    data_entries.append(("usr/share/doc/shiftkeeper-server/README.md", readme, 0o644))
    data_entries.append(("lib/systemd/system/" + lb.SYSTEMD_UNIT, lb.unit_text().encode("utf-8"), 0o644))
    data_entries.append(("var/lib/shiftkeeper-server", None, 0o755))     # 目录（postinst 也会 mkdir -p）
    data_entries.append(("var/lib", None, 0o755))
    data_tar = _tar_gz(data_entries)

    # ---- md5sums（相对路径，无前导 ./）----
    md5_lines = []
    for arc, data, _mode in data_entries:
        if data is not None:
            md5_lines.append(f"{hashlib.md5(data).hexdigest()}  {arc}")
    md5sums = ("\n".join(md5_lines) + "\n").encode("utf-8")

    # ---- control.tar.gz ----
    installed_kb = max(1, (total + 1023) // 1024)
    control_entries = [
        ("./control", control_text(installed_kb).encode("utf-8"), 0o644),
        ("./md5sums", md5sums, 0o644),
        ("./postinst", POSTINST.encode("utf-8"), 0o755),
        ("./prerm", PRERM.encode("utf-8"), 0o755),
        ("./postrm", POSTRM.encode("utf-8"), 0o755),
    ]
    control_tar = _tar_gz(control_entries)

    raw = _ar_write([
        ("debian-binary", b"2.0\n"),
        ("control.tar.gz", control_tar),
        ("data.tar.gz", data_tar),
    ])
    out = out_dir / f"倒班助手服务端-{APP_VERSION}{lb.DEBIAN_TAG_SUFFIX}.deb"
    out.write_bytes(raw)
    return out


# ------------------------------------------------------------------ 校验

def verify_deb(path: str | pathlib.Path) -> list[str]:
    """静态校验 .deb 结构；返回问题列表（空 = 通过）。"""
    problems: list[str] = []
    raw = pathlib.Path(path).read_bytes()
    try:
        members = ar_read(raw)
    except Exception as e:  # noqa: BLE001
        return [f"ar 解析失败：{e}"]
    names = [n for n, _ in members]
    if names != ["debian-binary", "control.tar.gz", "data.tar.gz"]:
        problems.append(f"ar 成员顺序不对：{names}")
    m = dict(members)
    if m.get("debian-binary") != b"2.0\n":
        problems.append("debian-binary 内容不是 2.0")

    # control.tar.gz
    try:
        with tarfile.open(fileobj=io.BytesIO(m.get("control.tar.gz", b"")), mode="r:gz") as tf:
            ctl = {x.name.lstrip("./"): tf.extractfile(x).read() for x in tf.getmembers() if x.isfile()}
    except Exception as e:  # noqa: BLE001
        return problems + [f"control.tar.gz 读取失败：{e}"]
    for need in ("control", "postinst", "prerm", "postrm", "md5sums"):
        if need not in ctl:
            problems.append(f"control.tar.gz 缺少 {need}")
    ct = ctl.get("control", b"").decode("utf-8", "replace")
    for field in ("Package: shiftkeeper-server", f"Version: {APP_VERSION}", "Architecture: all",
                  "Depends: python3", "python3-openpyxl", "python3-xlrd"):
        if field not in ct:
            problems.append(f"control 缺字段：{field}")

    # data.tar.gz
    try:
        with tarfile.open(fileobj=io.BytesIO(m.get("data.tar.gz", b"")), mode="r:gz") as tf:
            files = {x.name.lstrip("./"): tf.extractfile(x).read() for x in tf.getmembers() if x.isfile()}
    except Exception as e:  # noqa: BLE001
        return problems + [f"data.tar.gz 读取失败：{e}"]
    for need in ("opt/shiftkeeper-server/sk_server/main.py",
                 "opt/shiftkeeper-server/sk_server/api.py",
                 "opt/shiftkeeper-server/sk_server/api_app.py",
                 "opt/shiftkeeper-server/sk_server/handlers/admin.py",
                 "opt/shiftkeeper-server/sk_server/web/index.html",
                 "opt/shiftkeeper-server/sk_server/web/app.js",
                 "opt/shiftkeeper-server/sk_server/web/app.css",
                 "opt/shiftkeeper-server/sk_server/linux_backend.py",
                 "lib/systemd/system/shiftkeeper-server.service",
                 "usr/share/doc/shiftkeeper-server/README.md"):
        if need not in files:
            problems.append(f"data.tar.gz 缺少 {need}")
    unit = files.get("lib/systemd/system/shiftkeeper-server.service", b"").decode("utf-8", "replace")
    if "ExecStart=/usr/bin/python3 -m sk_server.main --run" not in unit:
        problems.append("systemd unit 的 ExecStart 不对")
    if "--data-dir /var/lib/shiftkeeper-server" not in unit:
        problems.append("systemd unit 的数据目录不对")

    # md5sums 对照实际文件
    for line in ctl.get("md5sums", b"").decode("utf-8", "replace").splitlines():
        if not line.strip():
            continue
        h, rel = line.split("  ", 1)
        if rel not in files:
            problems.append(f"md5sums 指向不存在的文件：{rel}")
        elif hashlib.md5(files[rel]).hexdigest() != h:
            problems.append(f"md5sums 校验失败：{rel}")
    # 不该打进包里的东西
    for bad in ("_secret.py", ".pyc"):
        if any(bad in k for k in files):
            problems.append(f"data 里混进了 {bad}")
    return problems


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="打 Debian/Ubuntu 服务端 .deb 安装包")
    ap.add_argument("--out", default=str(HERE / "dist"), help="输出目录（默认 server/dist）")
    a = ap.parse_args(argv)
    out = build(a.out)
    probs = verify_deb(out)
    size = out.stat().st_size
    print(f"已生成：{out}（{size} 字节）")
    if probs:
        print("自检未通过：")
        for x in probs:
            print("  -", x)
        return 1
    print("自检通过：ar/control/data/systemd unit/md5sums 全部正常")
    return 0


if __name__ == "__main__":
    sys.exit(main())
