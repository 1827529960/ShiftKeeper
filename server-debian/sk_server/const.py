# -*- coding: utf-8 -*-
"""常量：端口、权限项、班次定义与班次代码别名。

权限项与客户端 core/Perms.kt、docs/PERMISSIONS.md 一一对应，共 24 项。
"""
from __future__ import annotations

APP_NAME = "倒班助手服务端"
APP_ID = "ShiftKeeperServer"

# ---------------------------------------------------------------- 版本号
# 两个版本号，含义不同，别混：
#
# 1. 服务端**程序版本** = A.B.C.D，与客户端 build.gradle.kts 完全一致
#    （当前 0.1.0.0 / 100000，Gitee tag 用 v0.1.0.0 —— 客户端/服务端同一个 release）
# 2. **配置版本**（班次与倒班）= YYYYMMDDXX
#    YYYYMMDD = 保存当天，XX = 当天第几次（从 01 起，次日重计），
#    由 store.bump_version() 生成，例：2026-12-15 第 1 次 → 2026121501
#
# 客户端首页两个都显示：「服务端 0.1.0.0 · 排班 2026121501」
APP_VERSION = "0.1.0.0"
APP_VERSION_CODE = 100000



def version_code(name: str) -> int:
    """版本名 -> 版本码。

    - A.B.C.D（程序版本）：与客户端 build.gradle.kts 的 versionCode 对齐
      （0.0.1.26 -> 10126）
    - YYYYMMDDXX（配置版本，10 位数字）：数字本身，按大小比较新旧
    """
    s = (name or "").strip().lstrip("vV")
    if s.isdigit() and len(s) == 10:
        return int(s)
    parts = [int(x) for x in s.split(".")]
    while len(parts) < 4:
        parts.append(0)
    major, minor, patch, build = parts[:4]
    # 版本码 = A*10000000 + B*100000 + C*1000 + D（0.1.0.0 -> 100000，与客户端 versionCode 一致）
    return major * 10000000 + minor * 100000 + patch * 1000 + build


def is_beta(name: str = APP_VERSION) -> bool:
    """日期版号没有「测试版」概念；旧的四段版号第 4 段非 0 才算测试版。"""
    s = (name or "").strip()
    if s.isdigit() and len(s) == 10:
        return False
    parts = [int(x) for x in s.split(".")]
    return len(parts) >= 4 and parts[3] != 0


UDP_PORT = 45678
HTTP_PORT = 45679

DEFAULT_ADMIN_PASSWORD = "123456"
DEFAULT_SITE_ID = "default"

DISCOVER_PREFIX = "SK_DISCOVER:"
ANNOUNCE_PREFIX = "SK_ANNOUNCE"

# ---------------------------------------------------------------- 客户端设置下发
# 服务端可以接管的客户端设置（白名单）。
# 只放「提醒与展示行为」这类运营开关，不动隐私授权、账号、更新渠道等本机设置。
# 键名与客户端 core/Models.kt 的 AlarmConfig / AppConfig 字段一一对应。
DEFAULT_CLIENT_SETTINGS: dict = {
    "alarmEnabled": True,                # 按排班自动提醒（AlarmConfig.enabled）
    "leadMinutes": 60,                   # 提前多少分钟（AlarmConfig.leadMinutes）
    "onlyWorkShifts": True,              # 只提醒上班班次（AlarmConfig.onlyWorkShifts）
    "vibrate": True,                     # 提醒时震动（AlarmConfig.vibrate）
    "showForegroundNotification": True,  # 通知栏常驻（AppConfig.showForegroundNotification）
    "personalizedAds": True,             # 个性化广告（AdManager.personalized）
}

# ---------------------------------------------------------------- 权限项 24
P_SCHEDULE_READ = "schedule:read"
P_SCHEDULE_SYNC = "schedule:sync"
P_SCHEDULE_WRITE = "schedule:write"
P_SCHEDULE_PUBLISH = "schedule:publish"
P_SCHEDULE_EXPORT = "schedule:export"

P_POSITION_READ = "position:read"
P_POSITION_CREATE = "position:create"
P_POSITION_UPDATE = "position:update"
P_POSITION_DELETE = "position:delete"
P_POSITION_ASSIGN = "position:assign"
P_MEMBER_READ = "member:read"
P_MEMBER_MOVE = "member:move"

P_REMINDER_PERSONAL = "reminder:personal"
P_REMINDER_CONFIG = "reminder:config"
P_REMINDER_OTHERS = "reminder:others"

P_PROFILE_SELF = "profile:self"
P_PROFILE_READ_ALL = "profile:read_all"
P_PROFILE_RESET_PWD = "profile:reset_pwd"

P_SYSTEM_LOG = "system:log"
P_SYSTEM_CLEAR_LOG = "system:clear_log"
P_SYSTEM_CLEAR_DATA = "system:clear_data"
P_SYSTEM_SERVICE = "system:service"

P_APP_UPDATE = "app:update"
P_APP_FEEDBACK = "app:feedback"

ALL_PERMISSIONS = [
    P_SCHEDULE_READ, P_SCHEDULE_SYNC, P_SCHEDULE_WRITE, P_SCHEDULE_PUBLISH, P_SCHEDULE_EXPORT,
    P_POSITION_READ, P_POSITION_CREATE, P_POSITION_UPDATE, P_POSITION_DELETE,
    P_POSITION_ASSIGN, P_MEMBER_READ, P_MEMBER_MOVE,
    P_REMINDER_PERSONAL, P_REMINDER_CONFIG, P_REMINDER_OTHERS,
    P_PROFILE_SELF, P_PROFILE_READ_ALL, P_PROFILE_RESET_PWD,
    P_SYSTEM_LOG, P_SYSTEM_CLEAR_LOG, P_SYSTEM_CLEAR_DATA, P_SYSTEM_SERVICE,
    P_APP_UPDATE, P_APP_FEEDBACK,
]

# 权限中文名（管理后台勾选用）
PERMISSION_LABELS = {
    P_SCHEDULE_READ: "查看排班表与日历",
    P_SCHEDULE_SYNC: "拉取服务端排班配置",
    P_SCHEDULE_WRITE: "修改排班周期、班次时间",
    P_SCHEDULE_PUBLISH: "排班变更后推动全员生效",
    P_SCHEDULE_EXPORT: "导出排班表",
    P_POSITION_READ: "查看职位与成员",
    P_POSITION_CREATE: "新建职位",
    P_POSITION_UPDATE: "修改职位",
    P_POSITION_DELETE: "删除职位",
    P_POSITION_ASSIGN: "给职位分配权限",
    P_MEMBER_READ: "查看成员名单",
    P_MEMBER_MOVE: "调整成员职位",
    P_REMINDER_PERSONAL: "自己的班次提醒",
    P_REMINDER_CONFIG: "修改提醒参数",
    P_REMINDER_OTHERS: "查看他人提醒状态",
    P_PROFILE_SELF: "修改自己的资料与密码",
    P_PROFILE_READ_ALL: "查看所有人称呼与职位",
    P_PROFILE_RESET_PWD: "重置他人密码",
    P_SYSTEM_LOG: "查看运行日志",
    P_SYSTEM_CLEAR_LOG: "清空日志",
    P_SYSTEM_CLEAR_DATA: "清除本机数据",
    P_SYSTEM_SERVICE: "管理服务端本身",
    P_APP_UPDATE: "检查并安装新版本",
    P_APP_FEEDBACK: "提交反馈",
}

PERMISSION_GROUPS = [
    ("排班数据", [P_SCHEDULE_READ, P_SCHEDULE_SYNC, P_SCHEDULE_WRITE,
                  P_SCHEDULE_PUBLISH, P_SCHEDULE_EXPORT]),
    ("职位与成员", [P_POSITION_READ, P_POSITION_CREATE, P_POSITION_UPDATE,
                    P_POSITION_DELETE, P_POSITION_ASSIGN, P_MEMBER_READ, P_MEMBER_MOVE]),
    ("提醒与闹钟", [P_REMINDER_PERSONAL, P_REMINDER_CONFIG, P_REMINDER_OTHERS]),
    ("个人信息", [P_PROFILE_SELF, P_PROFILE_READ_ALL, P_PROFILE_RESET_PWD]),
    ("系统与运维", [P_SYSTEM_LOG, P_SYSTEM_CLEAR_LOG, P_SYSTEM_CLEAR_DATA, P_SYSTEM_SERVICE]),
    ("版本与反馈", [P_APP_UPDATE, P_APP_FEEDBACK]),
]

# 普通职位默认权限（与 docs/PERMISSIONS.md 的「运行值班员」一致）
DEFAULT_POSITION_PERMISSIONS = [
    P_SCHEDULE_READ, P_SCHEDULE_SYNC,
    P_REMINDER_PERSONAL, P_REMINDER_CONFIG,
    P_PROFILE_SELF,
    P_APP_UPDATE, P_APP_FEEDBACK,
]

# 值班长默认权限
LEADER_PERMISSIONS = DEFAULT_POSITION_PERMISSIONS + [
    P_SCHEDULE_WRITE, P_POSITION_READ, P_MEMBER_READ,
]

# ---------------------------------------------------------------- 班次定义
# 与客户端 core/Models.kt 的 DEFAULT_SHIFT_TYPES 逐字段对齐：
#   ShiftType("day","白班",DAY, 8*60, 20*60, 0) 等
# id / 名称 / kind / 起止分钟 / 颜色都要一致，否则手机端认不出来。
# startMinute / endMinute = 当天 0 点起的分钟数；start > end 表示跨天。
SHIFT_DEFS = {
    "day":    {"id": "day",    "name": "白班", "kind": "DAY",         "startMinute": 480,  "endMinute": 1200, "colorIndex": 0},
    "mid":    {"id": "mid",    "name": "中班", "kind": "DAY",         "startMinute": 960,  "endMinute": 1440, "colorIndex": 1},
    "night":  {"id": "night",  "name": "前夜", "kind": "NIGHT",       "startMinute": 1200, "endMinute": 480,  "colorIndex": 2},
    "night2": {"id": "night2", "name": "后夜", "kind": "NIGHT",       "startMinute": 120,  "endMinute": 480,  "colorIndex": 3},
    "maint":  {"id": "maint",  "name": "检修", "kind": "MAINTENANCE", "startMinute": 480,  "endMinute": 1020, "colorIndex": 4},
    "rest":   {"id": "rest",   "name": "休息", "kind": "REST",        "startMinute": 0,    "endMinute": 0,    "colorIndex": 5},
}
SHIFT_ORDER = ["day", "mid", "night", "night2", "maint", "rest"]

# 排班表里出现的写法 -> 班次 id（全称与简写都认）
CODE_ALIASES = {
    "白班": "day", "白": "day", "日班": "day", "日": "day", "DAY": "day", "D": "day",
    "中班": "mid", "中": "mid", "MID": "mid",
    "前夜": "night", "夜班": "night", "夜": "night", "NIGHT": "night", "N": "night",
    "后夜": "night2", "下夜": "night2", "夜2": "night2", "NIGHT2": "night2", "N2": "night2",
    "检修": "maint", "检": "maint", "维修": "maint", "MAINT": "maint", "M": "maint",
    "休息": "rest", "休": "rest", "公休": "rest", "REST": "rest", "R": "rest",
    "-": "rest", "—": "rest", "": "rest",
    # 客户端没有「值班」这个班次，统一并入白班并给出提示
    "值班": "day", "值": "day", "长白": "day", "常白": "day", "DUTY": "day",
}
# 这些写法是「近似映射」，导入时提示用户核对
APPROX_ALIASES = {"值班", "值", "长白", "常白", "DUTY"}

# ---------------------------------------------------------------- 倒班方式
# 与客户端 core/ShiftPresets.kt 的三个预设一致（含每个班次的起止时间与建议周期）
SHIFT_PRESETS = [
    {"id": "two", "name": "两班倒",
     "summary": "白班 08:00-20:00 · 夜班 20:00-08:00",
     "times": {"day": (480, 1200), "night": (1200, 480)},
     "pattern": ["day", "night"], "cycleLength": 2},
    {"id": "three", "name": "三班倒",
     "summary": "白班 08:00-16:00 · 中班 16:00-24:00 · 夜班 00:00-08:00",
     "times": {"day": (480, 960), "mid": (960, 1440), "night2": (0, 480)},
     "pattern": ["day", "mid", "night2"], "cycleLength": 3},
    {"id": "four", "name": "四班倒",
     "summary": "白班 08:00-14:00 · 中班 14:00-20:00 · 前夜 20:00-02:00 · 后夜 02:00-08:00",
     "times": {"day": (480, 840), "mid": (840, 1200), "night": (1200, 120), "night2": (120, 480)},
     "pattern": ["day", "mid", "night", "night2"], "cycleLength": 4},
]
DEFAULT_PRESET = "two"


def preset_by_id(pid: str) -> dict | None:
    for p in SHIFT_PRESETS:
        if p["id"] == pid:
            return p
    return None


def apply_preset(preset_id: str, defs: dict | None = None) -> dict:
    """把预设的班次时间套到班次定义上（只改预设里出现的班次，检修/休息不动）。"""
    base = {k: dict(v) for k, v in (defs or SHIFT_DEFS).items()}
    preset = preset_by_id(preset_id)
    if not preset:
        return base
    for sid, (start, end) in preset["times"].items():
        if sid in base and base[sid]["kind"] != "REST":
            base[sid]["startMinute"], base[sid]["endMinute"] = int(start), int(end)
    return base


# 默认两天一倒的示例周期（未导入排班表时下发）
FALLBACK_CYCLE = {
    "cycleId": "c_default",
    "cycleName": "两班两倒（默认）",
    "cycleLength": 4,
    "anchorDate": "2026-01-05",
    "pattern": ["day", "day", "rest", "rest"],
}

CYCLE_NAME_PREFIX = "排班表"
