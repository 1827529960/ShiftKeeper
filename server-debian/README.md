# 服务端 · Debian / Ubuntu

同一个服务端的 Linux 版（同一份业务代码，systemd + `.deb`）。

## 安装

```bash
sudo dpkg -i 倒班助手服务端-0.1.0.0-Debian.deb    # 缺依赖：sudo apt -f install
```

装完自动起 systemd 服务 `shiftkeeper-server`，控制台 `http://<本机IP>:45679/admin`（默认密码 `123456`），数据在 `/var/lib/shiftkeeper-server`。

## 这个目录里有啥

- `sk_server/` —— 服务端代码（与 Windows 版同一份业务代码）+ `linux_backend.py`（systemd/ufw 安装命令）、`installer.py`（ufw 防火墙桩）
- `build_debian.py` —— 打 `.deb`（纯 Python，不依赖 dpkg-deb）
- `tests_debian.py` —— 回归测试
- `requirements.txt` —— 运行依赖（apt 装的 python3-openpyxl / python3-xlrd 等价）

## 常用命令

```bash
python3 -m sk_server.main --run --data-dir /tmp/sk   # 前台调试
sudo python3 -m sk_server.main --install             # 装成 systemd 服务（同 deb 流程）
python3 build_debian.py                              # 打 deb
python3 tests_debian.py                              # 回归测试
```

更新检查只认带 `.deb` 附件的 release。详细规则见根目录 README。
