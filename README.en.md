# ShiftKeeper

> **About ads**: the Android APK in Releases includes Umeng ads and push (a little pocket money, thanks for understanding). If you want a clean build, feel free to compile from source — the public source has no third-party SDK at all, and both the Windows and Debian servers are ad-free.

A small shift-schedule reminder tool I wrote for my own use: an Android app plus a LAN server (Windows, or Debian/Ubuntu 24.04). Phones on the same Wi-Fi discover it and sync automatically.

## Features

- Shifts: 2/3/4-team rotation, custom cycles, Excel import/export with a template
- Reminders: early alarm per shift (looping alarm tone + vibration + high-priority notification), adjustable lead time
- Sync: UDP discovery + HTTP long-poll; position/permission/config pushed together
- Home: today's shift / next shift / month calendar (lunar dates, holidays), pull to refresh
- First-run guide: detects your phone brand and walks you through autostart, battery whitelist, exact alarms, lock-screen notifications

## Layout

| Path | What's inside |
|---|---|
| `app/` | Android client (Kotlin + Compose): `core/` logic, `ui/` screens & dialogs |
| `server-windows/` | Windows server (Python 3.11+, packaged as exe); see `server-windows/README.md` |
| `server-debian/` | Debian/Ubuntu server (same business code, systemd + .deb); see `server-debian/README.md` |
| `docs/` | `protocol.md`, `ARCHITECTURE.md`, `PERMISSIONS.md`, `VERSIONING.md` |
| `tools/check_versions.py` | pre-release version consistency check |

## Build & run

In `server-windows/`: run `build.ps1 -NoDeps` (outputs to `dist\`).

Debian / Ubuntu 24.04:

```bash
sudo dpkg -i 倒班助手服务端-0.1.0.0-Debian.deb   # from the v0.1.0.0 release
sudo apt -f install                              # python3-openpyxl / python3-xlrd if missing
```

Client (JDK 17 + Android SDK): `./build.sh assembleRelease` (or open `app/` in Android Studio).

Signing keys / Gitee token go in your local `local.properties` (git-ignored); builds also work without them (debug signing, anonymous update check).

## Versions & updates

- Program version `A.B.C.D`; `versionCode = A*10000000 + B*100000 + C*1000 + D` (0.1.0.0 → 100000)
- One release per version (tag `vA.B.C.D`) with APK + Windows exe + Debian deb
- Each side picks its own asset: `.apk` / `.exe` / `.deb`

## Download

Releases: <https://gitee.com/Alabatens/ShiftKeeper/releases>

## License

MIT
