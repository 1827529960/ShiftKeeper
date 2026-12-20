# 服务端 · Windows

局域网排班服务端（Windows 版）。安装包双击装好托盘常驻，控制台 `http://127.0.0.1:45679/admin`（默认密码 `123456`）。

## 这个目录里有啥

- `sk_server/` —— 服务端代码：`api.py` 入口、`handlers/` 接口、`roster.py` 排班表、`store.py` 存储、`web/` 控制台前端、`updater.py` 更新检查
- `app.py` / `setup_app.py` / `build.ps1` —— PyInstaller 打包入口与脚本（产物在 `dist/`）
- `make_icon.py` / `make_version_info.py` —— 生成图标与 exe 版本资源
- `sk_server/assets/` —— 排班模板、图标
- `tests_update.py` —— 更新逻辑回归测试

## 常用命令

```bat
build.ps1 -NoDeps                      :: 打包
python -m sk_server.main --selftest    :: 本机自检
```

更新检查只认带 `.exe` 附件的 release。详细规则见根目录 README。
