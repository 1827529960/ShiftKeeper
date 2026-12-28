# ShiftKeeper

> Shift scheduling and shift reminders for rotating-shift teams, synced automatically between Android and a LAN server. Current stable release: **v0.1.2.0**

**ShiftKeeper** is a shift-schedule reminder tool for rotating-shift jobs: an Android client plus a LAN server (Windows, or Debian/Ubuntu 24.04). Phones on the same Wi-Fi discover the server and sync automatically. Administrators import an Excel roster on the server; phones ring and vibrate like a system alarm when a shift starts, even with the screen off.

> **Privacy**: ShiftKeeper contains no ads, analytics or third-party push SDKs and does not collect device identifiers; data only travels between your phone and your LAN server.

## Features

### Scheduling & sync
- Switch between 2/3/4-team rotation presets, or create custom cycles and set the first day of the cycle
- Excel roster import / export (`.xlsx` / `.xls` / `.csv`); the exported template automatically lists registered employee accounts (column A name, B position, C employee number)
- HTTP long-poll pushes roster changes to phones within seconds; positions, permissions and settings sync together
- Registered users without a schedule show "未排班" (unscheduled) instead of falling back to a default cycle

### Server connection
- Automatic LAN discovery over UDP 45678
- After a successful handshake the server IP and port are filled in automatically; if an auto-configured address stops working it is cleared and discovery resumes
- You can also enter the server address and port manually under Settings → Server connection (default port 45679) and connect immediately

### Reminders & home
- Early alarm per shift (looping system alarm tone + vibration + high-priority notification), adjustable lead time; only work-type shifts are reminded by default
- Home shows today's shift / next shift / month calendar (lunar dates, holidays), with pull-to-refresh
- First-run guide detects your phone brand (Xiaomi / Huawei / Honor / OPPO / vivo / Samsung / Meizu, etc.) and walks you through autostart, battery whitelist, exact alarms and lock-screen notifications

### Server
- Admin console at `http://<server-ip>:45679/admin`: roster import/export, shift times, positions and permissions, employee accounts, runtime logs
- Windows server lives in the system tray, ships with a standalone `uninstall.exe`, and supports auto-start and firewall rules
- Debian / Ubuntu server runs as the systemd service `shiftkeeper-server` and ships as a `.deb`

## Quick start

### 1. Server on Windows
Download `倒班助手服务端-<version>-安装包.exe` from [Releases](https://gitee.com/Alabatens/ShiftKeeper/releases) and run it (one UAC prompt). After installation it stays in the system tray; open the console at `http://<local-ip>:45679/admin` with the default password `123456` (change it on first login).

Build it yourself (in `server-windows/`):

```bat
build.ps1 -NoDeps
```

Outputs go to `dist\`: `ShiftKeeperServer.exe` and `倒班助手服务端-<version>-安装包.exe`.

### 2. Server on Debian / Ubuntu 24.04
```bash
sudo dpkg -i 倒班助手服务端-0.1.2.0-Debian.deb   # from the v0.1.2.0 release
sudo apt -f install                              # python3-openpyxl / python3-xlrd if missing
```

The systemd service `shiftkeeper-server` starts automatically; data lives in `/var/lib/shiftkeeper-server`, and the console address is the same as above.

### 3. Android client
Download `倒班助手-<version>.apk` from [Releases](https://gitee.com/Alabatens/ShiftKeeper/releases) and install it. On first launch follow the guide to enter your name, employee number and position, then set a password. Once connected to the server, your schedule syncs automatically.

### 4. Build the client from source
Requires JDK 17 + Android SDK:

```bash
./build.sh assembleRelease        # or open app/ in Android Studio
```

Signing keys / Gitee token go in your local `local.properties` (git-ignored); builds also work without them (debug signing, anonymous update check).

## Layout

| Path | What's inside |
|---|---|
| `app/` | Android client (Kotlin + Compose): `core/` scheduling, alarm and sync logic; `ui/` screens and dialogs |
| `server-windows/` | Windows server (Python 3.11+, packaged as exe with PyInstaller); see `server-windows/README.md` |
| `server-debian/` | Debian / Ubuntu server (same business code, systemd + `.deb`); see `server-debian/README.md` |
| `docs/` | `protocol.md` (protocol and `/config` fields), `ARCHITECTURE.md`, `PERMISSIONS.md`, `VERSIONING.md` |
| `tools/check_versions.py` | pre-release version consistency check |

## Versions & updates

- Program version `A.B.C.D`; `versionCode = A*10000000 + B*100000 + C*1000 + D` (e.g. `0.1.2.0 → 102000`)
- Stable releases (`D=0`) use the same version across all three parts; test versions (`D≠0`) may differ
- One release per version (tag `vA.B.C.D`); stable releases include APK + Windows exe + Debian deb
- Each part picks its own asset: `.apk` / `.exe` / `.deb`

## Documentation

- [`docs/protocol.md`](docs/protocol.md) — client ↔ server protocol
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — architecture and permission flow
- [`docs/PERMISSIONS.md`](docs/PERMISSIONS.md) — permission codes
- [`docs/VERSIONING.md`](docs/VERSIONING.md) — versioning and release rules

## Download

Releases: <https://gitee.com/Alabatens/ShiftKeeper/releases> (v0.1.2.0 includes all three packages)

## License

This project is released under the **ShiftKeeper Non-Commercial License** — see [LICENSE](LICENSE) (the Chinese version prevails):

- Free to use, copy, modify and distribute for personal, educational, research and other non-profit purposes (keep the copyright and license notice; mark any changes)
- **Commercial use is prohibited** without written permission: selling, renting, paid distribution, paid services, bundling into commercial products, internal business operations, etc.
- For commercial licensing, please contact the author
- Third-party components remain under their own licenses
