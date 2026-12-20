# -*- coding: utf-8 -*-
"""农历换算 + 法定节假日（移植自客户端 core/LunarCalendar.kt、core/HolidayData.kt）。

服务端控制台「概览」的自然月日历用：
- 每天显示农历日（初一/十五…）、农历传统节日（春节/端午/中秋…）
- 法定节假日（放假）与调休上班
- 供 /admin/api/calendar 返回某月数据
"""
from __future__ import annotations

import calendar as _cal
import datetime as dt

# 1900-2100 年农历数据表（位含义与客户端一致）
LUNAR_INFO = [
    0x04bd8, 0x04ae0, 0x0a570, 0x054d5, 0x0d260, 0x0d950, 0x16554, 0x056a0,
    0x09ad0, 0x055d2, 0x04ae0, 0x0a5b6, 0x0a4d0, 0x0d250, 0x1d255, 0x0b540,
    0x0d6a0, 0x0ada2, 0x095b0, 0x14977, 0x04970, 0x0a4b0, 0x0b4b5, 0x06a50,
    0x06d40, 0x1ab54, 0x02b60, 0x09570, 0x052f2, 0x04970, 0x06566, 0x0d4a0,
    0x0ea50, 0x06e95, 0x05ad0, 0x02b60, 0x186e3, 0x092e0, 0x1c8d7, 0x0c950,
    0x0d4a0, 0x1d8a6, 0x0b550, 0x056a0, 0x1a5b4, 0x025d0, 0x092d0, 0x0d2b2,
    0x0a950, 0x0b557, 0x06ca0, 0x0b550, 0x15355, 0x04da0, 0x0a5b0, 0x14573,
    0x052b0, 0x0a9a8, 0x0e950, 0x06aa0, 0x0aea6, 0x0ab50, 0x04b60, 0x0aae4,
    0x0a570, 0x05260, 0x0f263, 0x0d950, 0x05b57, 0x056a0, 0x096d0, 0x04dd5,
    0x04ad0, 0x0a4d0, 0x0d4d4, 0x0d250, 0x0d558, 0x0b540, 0x0b6a0, 0x195a6,
    0x095b0, 0x049b0, 0x0a974, 0x0a4b0, 0x0b27a, 0x06a50, 0x06d40, 0x0af46,
    0x0ab60, 0x09570, 0x04af5, 0x04970, 0x064b0, 0x074a3, 0x0ea50, 0x06b58,
    0x055c0, 0x0ab60, 0x096d5, 0x092e0, 0x0c960, 0x0d954, 0x0d4a0, 0x0da50,
    0x07552, 0x056a0, 0x0abb7, 0x025d0, 0x092d0, 0x0cab5, 0x0a950, 0x0b4a0,
    0x0baa4, 0x0ad50, 0x055d9, 0x04ba0, 0x0a5b0, 0x15176, 0x052b0, 0x0a930,
    0x07954, 0x06aa0, 0x0ad50, 0x05b52, 0x04b60, 0x0a6e6, 0x0a4e0, 0x0d260,
    0x0ea65, 0x0d530, 0x05aa0, 0x076a3, 0x096d0, 0x04afb, 0x04ad0, 0x0a4d0,
    0x1d0b6, 0x0d250, 0x0d520, 0x0dd45, 0x0b5a0, 0x056d0, 0x055b2, 0x049b0,
    0x0a577, 0x0a4b0, 0x0aa50, 0x1b255, 0x06d20, 0x0ada0, 0x14b63, 0x09370,
    0x049f8, 0x04970, 0x064b0, 0x168a6, 0x0ea50, 0x06b20, 0x1a6c4, 0x0aae0,
    0x0a2e0, 0x0d2e3, 0x0c960, 0x0d557, 0x0d4a0, 0x0da50, 0x05d55, 0x056a0,
    0x0a6d0, 0x055d4, 0x052d0, 0x0a9b8, 0x0a950, 0x0b4a0, 0x0b6a6, 0x0ad50,
    0x055a0, 0x0aba4, 0x0a5b0, 0x052b0, 0x0b273, 0x06930, 0x07337, 0x06aa0,
    0x0ad50, 0x14b55, 0x04b60, 0x0a570, 0x054e4, 0x0d160, 0x0e968, 0x0d520,
    0x0daa0, 0x16aa6, 0x056d0, 0x04ae0, 0x0a9d4, 0x0a2d0, 0x0d150, 0x0f252,
    0x0d520,
]
MIN_YEAR, MAX_YEAR = 1900, 2100
MONTH_NAMES = ["正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊"]
DAY_NAMES = [
    "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
    "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
    "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十",
]
# 基准：1900 年 1 月 31 日为农历 1900 年正月初一
_BASE = dt.date(MIN_YEAR, 1, 31)


def _info(year: int) -> int:
    return LUNAR_INFO[year - MIN_YEAR]


def _leap_month(year: int) -> int:
    return _info(year) & 0xF


def _leap_days(year: int) -> int:
    if _leap_month(year) == 0:
        return 0
    return 30 if (_info(year) & 0x10000) else 29


def _year_days(year: int) -> int:
    s = 348
    i = 0x8000
    while i > 0x8:
        if _info(year) & i:
            s += 1
        i >>= 1
    return s + _leap_days(year)


def _month_days(year: int, month: int) -> int:
    return 30 if (_info(year) & (0x10000 >> month)) else 29


def lunar_of(date: dt.date) -> dict | None:
    """公历 → 农历（1900-2100），返回 {year,month,day,isLeap,monthText,dayText,ganzhi,zodiac}。"""
    if date.year < MIN_YEAR or date.year > MAX_YEAR:
        return None
    offset = (date - _BASE).days
    lunar_year = MIN_YEAR
    while lunar_year <= MAX_YEAR:
        temp = _year_days(lunar_year)
        if offset < temp:
            break
        offset -= temp
        lunar_year += 1
    if lunar_year > MAX_YEAR:
        return None

    leap = _leap_month(lunar_year)
    is_leap = False
    lunar_month = 1
    while lunar_month <= 12:
        if leap > 0 and lunar_month == leap + 1 and not is_leap:
            temp = _leap_days(lunar_year)
            is_leap = True
            if offset < temp:
                break
            offset -= temp
            is_leap = False
        temp = _month_days(lunar_year, lunar_month)
        if offset < temp:
            break
        offset -= temp
        lunar_month += 1
    if lunar_month > 12:
        return None

    day = offset + 1
    month_text = ("闰" if is_leap else "") + MONTH_NAMES[min(max(lunar_month - 1, 0), 11)] + "月"
    return {
        "year": lunar_year, "month": lunar_month, "day": day, "isLeap": is_leap,
        "monthText": month_text, "dayText": DAY_NAMES[min(max(day - 1, 0), 29)],
        "isNewYearEve": lunar_month == 12 and day == _month_days(lunar_year, 12),
    }


def traditional_festival(date: dt.date) -> str | None:
    l = lunar_of(date)
    if not l:
        return None
    m, d = l["month"], l["day"]
    table = {
        (1, 1): "春节", (1, 15): "元宵", (2, 2): "龙抬头", (5, 5): "端午",
        (7, 7): "七夕", (7, 15): "中元", (8, 15): "中秋", (9, 9): "重阳",
        (12, 8): "腊八", (12, 23): "小年",
    }
    if (m, d) in table:
        return table[(m, d)]
    if l["isNewYearEve"]:
        return "除夕"
    return None


# 法定节假日（国务院办公厅安排，与客户端 HolidayData.kt 一致）
# (name, kind, start, end)  kind: "holiday" 放假 / "makeup" 调休上班
HOLIDAYS = [
    # 2026
    ("元旦", "holiday", dt.date(2026, 1, 1), dt.date(2026, 1, 3)),
    ("元旦", "makeup", dt.date(2026, 1, 4), dt.date(2026, 1, 4)),
    ("春节", "holiday", dt.date(2026, 2, 15), dt.date(2026, 2, 23)),
    ("春节", "makeup", dt.date(2026, 2, 14), dt.date(2026, 2, 14)),
    ("春节", "makeup", dt.date(2026, 2, 28), dt.date(2026, 2, 28)),
    ("清明", "holiday", dt.date(2026, 4, 4), dt.date(2026, 4, 6)),
    ("劳动节", "holiday", dt.date(2026, 5, 1), dt.date(2026, 5, 5)),
    ("劳动节", "makeup", dt.date(2026, 5, 9), dt.date(2026, 5, 9)),
    ("端午", "holiday", dt.date(2026, 6, 19), dt.date(2026, 6, 21)),
    ("中秋", "holiday", dt.date(2026, 9, 25), dt.date(2026, 9, 27)),
    ("国庆", "holiday", dt.date(2026, 10, 1), dt.date(2026, 10, 7)),
    ("国庆", "makeup", dt.date(2026, 9, 20), dt.date(2026, 9, 20)),
    ("国庆", "makeup", dt.date(2026, 10, 10), dt.date(2026, 10, 10)),
    # 2027
    ("元旦", "holiday", dt.date(2027, 1, 1), dt.date(2027, 1, 3)),
    ("春节", "holiday", dt.date(2027, 2, 5), dt.date(2027, 2, 13)),
    ("春节", "makeup", dt.date(2027, 1, 31), dt.date(2027, 1, 31)),
    ("春节", "makeup", dt.date(2027, 2, 14), dt.date(2027, 2, 14)),
    ("清明", "holiday", dt.date(2027, 4, 3), dt.date(2027, 4, 5)),
    ("劳动节", "holiday", dt.date(2027, 5, 1), dt.date(2027, 5, 5)),
    ("劳动节", "makeup", dt.date(2027, 5, 8), dt.date(2027, 5, 8)),
    ("端午", "holiday", dt.date(2027, 6, 9), dt.date(2027, 6, 9)),
    ("中秋", "holiday", dt.date(2027, 9, 15), dt.date(2027, 9, 15)),
    ("国庆", "holiday", dt.date(2027, 10, 1), dt.date(2027, 10, 7)),
    ("国庆", "makeup", dt.date(2027, 9, 26), dt.date(2027, 9, 26)),
    ("国庆", "makeup", dt.date(2027, 10, 9), dt.date(2027, 10, 9)),
]


def holiday_of(date: dt.date) -> dict | None:
    """命中法定假日/调休则返回 {name, kind}。"""
    for name, kind, s, e in HOLIDAYS:
        if s <= date <= e:
            return {"name": name, "kind": kind}
    return None


def month_calendar(year: int, month: int) -> dict:
    """某自然月的日历信息：每天农历、传统节日、法定假日、调休。"""
    year, month = int(year), int(month)
    days_n = _cal.monthrange(year, month)[1]
    days = []
    for day in range(1, days_n + 1):
        d = dt.date(year, month, day)
        l = lunar_of(d)
        h = holiday_of(d)
        days.append({
            "day": day,
            "weekday": d.isoweekday() % 7,          # 0=周日
            "lunar": (l["dayText"] if l else ""),
            "lunarMonth": (l["monthText"] if l else ""),
            "festival": traditional_festival(d) or "",
            "holiday": (h["name"] if h and h["kind"] == "holiday" else ""),
            "makeup": (h["name"] if h and h["kind"] == "makeup" else ""),
        })
    return {"year": year, "month": month, "days": days}
