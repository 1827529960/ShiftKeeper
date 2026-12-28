# -*- coding: utf-8 -*-
"""排班表导入：xlsx / xls / csv → 结构化人员排班 + 周期推断。

表格结构（用户提供的模板，可适当修改）：
    第 1 行   月份（可合并单元格，形如「11月」）
    第 2 行   日期（1..31 的数字）
    第 3 行   星期
    第 4 行起 一人一行：A 列姓名，其后每天一个班次代码（白/夜/检/休…）
    末尾列    白班天数 / 夜班天数 / 检修天数 / 休息天数（可选，没填就自动统计）
    备注行    A 列以「备注」「注」开头，导入时跳过

新增的「职位」列：只要表头出现「职位 / 岗位 / 角色」，就按该列识别每个人的职位。
"""
from __future__ import annotations

import csv
import datetime as dt
import io
import os
import re
import sys
import tempfile
import zlib

from .const import (APPROX_ALIASES, CODE_ALIASES, SHIFT_DEFS, SHIFT_ORDER,
                    SHIFT_PRESETS)

STAT_KEYS = {
    "白班天数": "day", "白班": "day", "白": "day",
    "中班天数": "mid", "中班": "mid",
    "前夜天数": "night", "夜班天数": "night", "夜班": "night", "夜": "night",
    "后夜天数": "night2", "后夜": "night2",
    "检修天数": "maint", "检修": "maint", "检": "maint",
    "休息天数": "rest", "休息": "rest", "休": "rest",
    "值班天数": "day", "值班": "day",
}

CN_WEEK = ["一", "二", "三", "四", "五", "六", "日"]


# ------------------------------------------------------------------ 读取表格
def read_grid(data: bytes, filename: str) -> list[list[str]]:
    """把 xlsx / xls / csv 统一读成二维字符串网格。"""
    ext = os.path.splitext(filename or "")[1].lower()
    if ext in (".xlsx", ".xlsm", ".xltx"):
        return _read_xlsx(data)
    if ext == ".xls":
        return _read_xls(data)
    if ext in (".csv", ".txt", ".tsv"):
        return _read_csv(data)
    # 兜底：先按 xlsx 试，再按 csv 试
    try:
        return _read_xlsx(data)
    except Exception:
        return _read_csv(data)


def _cell_text(v) -> str:
    if v is None:
        return ""
    if isinstance(v, bool):
        return "是" if v else "否"
    if isinstance(v, float):
        return str(int(v)) if float(v).is_integer() else str(v)
    if isinstance(v, dt.datetime):
        return v.strftime("%Y-%m-%d")
    if isinstance(v, dt.date):
        return v.isoformat()
    return str(v).strip()


def _read_xlsx(data: bytes) -> list[list[str]]:
    from openpyxl import load_workbook
    wb = load_workbook(io.BytesIO(data), data_only=True, read_only=True)
    ws = wb.worksheets[0]
    grid: list[list[str]] = []
    for row in ws.iter_rows(values_only=True):
        grid.append([_cell_text(v) for v in row])
    wb.close()
    return grid


def _read_xls(data: bytes) -> list[list[str]]:
    import xlrd
    book = xlrd.open_workbook(file_contents=data)
    sh = book.sheet_by_index(0)
    grid: list[list[str]] = []
    for r in range(sh.nrows):
        row: list[str] = []
        for c in range(sh.ncols):
            cell = sh.cell(r, c)
            if cell.ctype == xlrd.XL_CELL_DATE:
                try:
                    y, m, d, *_ = xlrd.xldate_as_tuple(cell.value, book.datemode)
                    row.append(f"{y:04d}-{m:02d}-{d:02d}")
                    continue
                except Exception:
                    pass
            row.append(_cell_text(cell.value))
        grid.append(row)
    return grid


def _read_csv(data: bytes) -> list[list[str]]:
    text = None
    for enc in ("utf-8-sig", "utf-8", "gb18030", "gbk", "big5"):
        try:
            text = data.decode(enc)
            break
        except Exception:
            continue
    if text is None:
        text = data.decode("utf-8", "replace")
    sample = text[:4096]
    delim = ","
    try:
        delim = csv.Sniffer().sniff(sample, delimiters=",;\t").delimiter
    except Exception:
        if "\t" in sample:
            delim = "\t"
    grid = []
    for row in csv.reader(io.StringIO(text), delimiter=delim):
        grid.append([_cell_text(v) for v in row])
    return grid


# ------------------------------------------------------------------ 结构识别
_DATE_LABEL = re.compile(r"^(日期|日\s*期|号|日)$")
_MONTH = re.compile(r"(\d{1,2})\s*月")
_POSITION_HEADER = re.compile(r"(职位|岗位|角色|工种|职务)")
_NAME_HEADER = re.compile(r"^(姓名|名字|人员|员工|人名)$")
_NOTE_PREFIX = re.compile(r"^(备注|注[:：]|说明|注\d|\d+[.、．])")
_SAMPLE_NAME = re.compile(r"^(示例|样例|example|sample)", re.I)
_HEADER_WORDS = {"姓名", "名字", "人员", "员工", "职位", "岗位", "角色", "序号", "编号",
                 "月份", "日期", "星期", "备注", "合计", "小计"}


def _is_int_day(text: str) -> int | None:
    t = (text or "").strip()
    if not t:
        return None
    m = re.fullmatch(r"(\d{1,2})(?:\s*日)?", t)
    if not m:
        return None
    d = int(m.group(1))
    return d if 1 <= d <= 31 else None


def parse_roster(grid: list[list[str]], year: int | None = None) -> dict:
    """解析网格，返回 {dates, persons, warnings, monthLabels, headerRow}。"""
    year = int(year or dt.date.today().year)
    warnings: list[str] = []

    if not grid:
        return {"dates": [], "persons": [], "warnings": ["表格是空的"], "months": []}

    # 1) 找「日期」表头行
    header_idx = -1
    label_col = 0
    for r, row in enumerate(grid[:15]):
        for c, v in enumerate(row):
            if _DATE_LABEL.match((v or "").strip()):
                header_idx, label_col = r, c
                break
        if header_idx >= 0:
            break
    if header_idx < 0:
        # 退一步：找第一行里含 3 个以上 1..31 数字的行
        for r, row in enumerate(grid[:15]):
            days = [c for c, v in enumerate(row) if _is_int_day(v) is not None]
            if len(days) >= 3:
                header_idx = r
                label_col = 0
                break
    if header_idx < 0:
        return {"dates": [], "persons": [],
                "warnings": ["没找到「日期」表头行，请确认第 2 行是 1..31 的日期行"], "months": []}

    header = grid[header_idx] if header_idx < len(grid) else []

    # 2) 归类各列
    date_cols: list[tuple[int, int]] = []      # (列号, 日)
    month_of_col: dict[int, int] = {}
    stat_cols: dict[int, str] = {}
    position_col: int | None = None

    for c, v in enumerate(header):
        txt = (v or "").strip()
        if c == label_col:
            continue
        d = _is_int_day(txt)
        if d is not None:
            date_cols.append((c, d))
            continue
        if _POSITION_HEADER.search(txt):
            position_col = c

    # 职位列也可能出现在表头上一行（合并表头）
    if position_col is None:
        for r in range(max(0, header_idx - 2), header_idx + 1):
            if r >= len(grid):
                continue
            for c, v in enumerate(grid[r]):
                if _POSITION_HEADER.search((v or "").strip()):
                    position_col = c
                    break
            if position_col is not None:
                break

    # 统计列（白班天数等）：表头行及其上方 2 行
    for r in range(0, min(len(grid), header_idx + 2)):
        for c, v in enumerate(grid[r]):
            key = (v or "").strip()
            if not key:
                continue
            for label, kind in STAT_KEYS.items():
                if key.replace(" ", "") == label or (label in key and "天数" in key):
                    stat_cols[c] = kind
                    break

    if not date_cols:
        # 没有日期列：可能是「人员名单」型表格（姓名 + 职位，不含排班）
        listed = _parse_name_list(grid)
        if listed:
            return {"dates": [], "persons": listed, "warnings": [],
                    "months": [], "headerRow": 1, "year": year, "mode": "list"}
        return {"dates": [], "persons": [],
                "warnings": ["「日期」行里没有找到 1..31 的数字"], "months": []}

    # 3) 月份：日期列上方找「N月」
    for c, _d in date_cols:
        for r in range(header_idx - 1, -1, -1):
            if r >= len(grid) or c >= len(grid[r]):
                continue
            m = _MONTH.search(grid[r][c] or "")
            if m:
                month_of_col[c] = int(m.group(1))
                break

    months = [month_of_col.get(c) for c, _ in date_cols]
    months = [m for m in months if m]
    first_month = months[0] if months else dt.date.today().month

    # 4) 生成日期序列（跨年自动 +1 年）
    dates: list[str] = []
    cur_year, prev_month = year, None
    for c, d in date_cols:
        m = month_of_col.get(c, prev_month or first_month)
        if prev_month is not None and m < prev_month - 6:
            cur_year += 1                      # 12月 -> 1月 跨年
        prev_month = m
        try:
            dates.append(dt.date(cur_year, m, d).isoformat())
        except ValueError:
            warnings.append(f"日期 {m}月{d}日 不存在，已跳过")
            dates.append("")

    # 5) 人员行
    persons: list[dict] = []
    seen: set[str] = set()
    approx_hits: dict[str, str] = {}
    # 姓名或工号都收：工号常是「字母+数字」（A1234、SK-01、20240101），
    # 以前只认中文/字母，工号行会被静默跳过 —— 显得「只能导入账号上已有的人」。
    # 允许 1-24 个字符：中文、字母、数字、· . _ - （） 空格。
    name_re = re.compile(r"^[\u4e00-\u9fa5A-Za-z0-9·\._\-（）()\s]{1,24}$")
    for r in range(header_idx + 1, len(grid)):
        row = grid[r]
        name = (row[label_col] if label_col < len(row) else "").strip()
        if not name:
            continue
        if _NOTE_PREFIX.match(name) or "星期" in name:
            continue
        if name in _HEADER_WORDS:
            continue
        cells = [row[c] if c < len(row) else "" for c, _ in date_cols]
        if not any((x or "").strip() for x in cells):
            if name_re.match(name):
                warnings.append(f"{name} 这一行没有任何班次，已跳过")
            continue
        if not name_re.match(name):
            continue
        if name in seen:
            warnings.append(f"{name} 出现重复行，保留第一次出现的排班")
            continue
        seen.add(name)

        codes: list[str] = []
        for x in cells:
            raw = (x or "").strip().replace(" ", "")
            code = CODE_ALIASES.get(raw.upper()) if raw.upper() in CODE_ALIASES else CODE_ALIASES.get(raw)
            if code is None:
                warnings.append(f"{name} 的「{raw}」不是已知班次代码，按休息处理")
                code = "rest"
            elif raw in APPROX_ALIASES:
                approx_hits.setdefault(raw, name)
            codes.append(code)

        position = ""
        if position_col is not None and position_col < len(row):
            position = (row[position_col] or "").strip()

        stats: dict[str, int] = {}
        for c, kind in stat_cols.items():
            if c >= len(row):
                continue
            try:
                stats[kind] = int(float((row[c] or "0").strip() or 0))
            except Exception:
                pass
        computed = {k: 0 for k in SHIFT_ORDER}
        for code in codes:
            computed[code] = computed.get(code, 0) + 1
        for k, v in computed.items():
            stats.setdefault(k, v)

        persons.append({"name": name, "position": position,
                        "codes": codes, "stats": stats})

    if not persons:
        warnings.append("没有识别到任何人员行（A 列姓名 + 班次代码）")
    else:
        samples = [p["name"] for p in persons if _SAMPLE_NAME.match(p["name"])]
        if samples:
            warnings.append("检测到模板示例行（" + "、".join(samples)
                            + "），正式使用前请改成实际人员或删除该行")
    for raw, who in approx_hits.items():
        warnings.append(f"「{raw}」客户端没有对应班次，已按白班处理（首次出现在 {who}），请核对")

    return {"dates": dates, "persons": persons, "warnings": warnings,
            "months": months, "headerRow": header_idx + 1, "year": year}


# ------------------------------------------------------------------ 周期推断
def _parse_name_list(grid: list[list[str]]) -> list[dict]:
    """名单型表格：一列姓名（可带职位列），不含日期。

    用于「只有人员名单、排班另外维护」的场景。
    """
    name_col, pos_col, start = -1, -1, 0
    for r, row in enumerate(grid[:10]):
        for c, v in enumerate(row):
            txt = (v or "").strip()
            if _NAME_HEADER.match(txt):
                name_col, start = c, r + 1
                break
        if name_col >= 0:
            for c, v in enumerate(grid[r]):
                if _POSITION_HEADER.search((v or "").strip()):
                    pos_col = c
                    break
            break
    if name_col < 0:
        return []
    persons: list[dict] = []
    seen: set[str] = set()
    for row in grid[start:]:
        if name_col >= len(row):
            continue
        name = (row[name_col] or "").strip()
        if not name or name in _HEADER_WORDS or _NOTE_PREFIX.match(name):
            continue
        if name in seen:
            continue
        seen.add(name)
        position = ""
        if 0 <= pos_col < len(row):
            position = (row[pos_col] or "").strip()
        persons.append({"name": name, "position": position, "codes": [],
                        "stats": {}, "listOnly": True})
    return persons


def infer_cycle(codes: list[str], max_period: int = 120) -> dict:
    """从一串班次里找最短重复周期。

    返回 {cycleLength, pattern, anchorOffset, strict}
    strict=True 表示在数据范围内验证过重复；False 表示整段无重复，只能整段循环。
    """
    n = len(codes)
    if n == 0:
        return {"cycleLength": 0, "pattern": [], "anchorOffset": 0, "strict": False}
    limit = min(max_period, n)
    for p in range(1, limit + 1):
        if p * 2 > n:
            break                                  # 至少要有两轮才算「验证过重复」
        if all(codes[i] == codes[i + p] for i in range(n - p)):
            return {"cycleLength": p, "pattern": codes[:p], "anchorOffset": 0, "strict": True}
    # 整段一致：只有一个周期
    if n <= 366:
        return {"cycleLength": n, "pattern": codes[:], "anchorOffset": 0, "strict": False}
    return {"cycleLength": 366, "pattern": codes[:366], "anchorOffset": 0, "strict": False}


def build_default_cycle(persons: list[dict], dates: list[str]) -> dict:
    """给「没匹配到个人排班」的手机用的默认周期。

    优先级：出现次数最多 → 班次种类更丰富 → 周期更短。
    全是「检修」或全是「休息」这种单一班次的周期不参与，避免把默认值设成
    「每天都是检修」；实在没有可用周期时回退到内置的两班两倒。
    """
    buckets: dict[tuple, dict] = {}
    for p in persons:
        c = p.get("cycle") or {}
        pattern = c.get("pattern") or []
        if not pattern:
            continue
        if len(set(pattern)) < 2:
            continue                      # 全程只上一种班的人，不适合当默认周期
        key = (c["cycleLength"], tuple(pattern))
        b = buckets.setdefault(key, {"count": 0, "anchor": c.get("anchorDate") or "", "cycle": c})
        b["count"] += 1
        anchor = c.get("anchorDate") or ""
        if anchor and (not b["anchor"] or anchor < b["anchor"]):
            b["anchor"] = anchor
    if not buckets:
        from .const import FALLBACK_CYCLE
        return dict(FALLBACK_CYCLE)
    best = max(buckets.values(),
               key=lambda b: (b["count"], len(set(b["cycle"]["pattern"])),
                              -b["cycle"]["cycleLength"]))
    cycle = dict(best["cycle"])
    if best["anchor"]:
        cycle["anchorDate"] = best["anchor"]
    cycle["cycleName"] = f"排班表（{cycle.get('cycleLength')}天）"
    cycle["cycleId"] = "c_default"
    return cycle


def persons_with_cycles(parsed: dict) -> list[dict]:
    """给每个人补上各自的周期（客户端按称呼匹配，拿到属于自己的那段）。"""
    dates = parsed.get("dates") or []
    out = []
    for p in parsed.get("persons", []):
        codes = p.get("codes") or []
        pairs = [(d, c) for d, c in zip(dates, codes) if d]
        usable = [c for d, c in pairs]
        if not usable:
            # 名单型：只有姓名和职位，没有排班
            p2 = dict(p)
            p2["cycle"] = None
            p2["pairs"] = []
            out.append(p2)
            continue
        info = infer_cycle(usable)
        anchor = pairs[0][0] if pairs else ""
        cid = "c_%08x" % (zlib.crc32(p["name"].encode("utf-8")) & 0xFFFFFFFF)
        cycle = {
            "cycleId": cid,
            "cycleName": f"排班表（{info['cycleLength']}天）",
            "cycleLength": info["cycleLength"],
            "anchorDate": anchor,
            "pattern": info["pattern"],
            "strict": info["strict"],
        }
        p2 = dict(p)
        p2["cycle"] = cycle
        p2["pairs"] = pairs
        out.append(p2)
    return out


# ------------------------------------------------------------------ 模板 / 导出
TEMPLATE_HEADERS = ["姓名", "职位"]


def write_template(path: str, days: int | None = None, year: int | None = None,
                   with_examples: bool = True, preset_id: str = "two",
                   month: int | None = None,
                   accounts: list[dict] | None = None) -> str:
    """生成带「职位」「工号」列的模板（xlsx）。

    班次列与示例按倒班制度（preset_id）生成：
      两班倒：白班 / 夜班 / 检修 / 休息
      三班倒：白班 / 中班 / 夜班 / 检修 / 休息
      四班倒：白班 / 中班 / 前夜 / 后夜 / 检修 / 休息

    accounts：已注册的工号账号（name / employee_no / position），
    列在示例之后（A 列称呼、B 列职位、C 列工号，班次留空待填）。
    """
    from openpyxl import Workbook
    from openpyxl.styles import Alignment, Border, Font, PatternFill, Side
    from openpyxl.utils import get_column_letter

    # 默认用「当前年 + 当前月」：1 月 1 日写死的模板给 12 月导出会出现月份/星期对不上
    year = int(year or dt.date.today().year)
    month = int(month or dt.date.today().month)
    if not (1 <= month <= 12):
        month = 1
    if not days:
        import calendar as _cal
        days = _cal.monthrange(year, month)[1]
    start = dt.date(year, month, 1)
    dates = [start + dt.timedelta(days=i) for i in range(days)]

    wb = Workbook()
    ws = wb.active
    ws.title = "排班表"

    thin = Side(style="thin", color="D0D5DD")
    border = Border(left=thin, right=thin, top=thin, bottom=thin)
    head_fill = PatternFill("solid", fgColor="EEF2FF")
    center = Alignment(horizontal="center", vertical="center")

    # 列布局：A 称呼/姓名，B 职位，C 工号，D 起每天一个班次
    col = 4
    ws["A1"] = "月份"
    ws["B1"] = ""
    ws["C1"] = ""
    i = 0
    while i < len(dates):
        m = dates[i].month
        j = i
        while j < len(dates) and dates[j].month == m:
            j += 1
        ws.cell(row=1, column=col + i, value=f"{m}月")
        if j - i > 1:
            ws.merge_cells(start_row=1, start_column=col + i, end_row=1, end_column=col + j - 1)
        i = j
    ws["A2"] = "日期"
    ws["B2"] = "职位"
    ws["C2"] = "工号"
    for k, d in enumerate(dates):
        ws.cell(row=2, column=col + k, value=d.day)
        ws.cell(row=3, column=col + k, value=CN_WEEK[d.weekday()])
    ws["A3"] = "星期"

    # 示例行（导进服务端能直接解析；正式填表时把它们替换成实际人员）
    # 示例班次跟当前制度一致，避免两班倒的模板里出现「后夜」这种不存在的班次
    sample_map = {
        "two": ["白班", "夜班", "检修", "休息"],
        "three": ["白班", "中班", "夜班", "检修", "休息"],
        "four": ["白班", "中班", "前夜", "后夜", "检修", "休息"],
    }
    sample = sample_map.get(preset_id) or sample_map["two"]
    row = 4
    if with_examples:
        ws["A4"] = "示例·张三"
        ws["B4"] = "运行值班员"
        for k in range(len(dates)):
            ws.cell(row=4, column=col + k, value=sample[k % len(sample)])
        ws["A5"] = "示例·李四"
        ws["B5"] = "检修工程师"
        # 第二个人错开两位，一眼看出「轮着来」
        for k in range(len(dates)):
            ws.cell(row=5, column=col + k, value=sample[(k + 2) % len(sample)])
        row = 6

    # 已注册的工号账号：一人一行，A 列称呼（没填称呼就填工号）、B 列职位、C 列工号，班次留空待填
    account_rows = 0
    for a in (accounts or []):
        if not isinstance(a, dict):
            continue
        name = (a.get("name") or "").strip()
        no = (a.get("employee_no") or "").strip()
        label = name or no
        if not label:
            continue
        ws.cell(row=row, column=1, value=label)
        ws.cell(row=row, column=2, value=(a.get("position") or "").strip())
        ws.cell(row=row, column=3, value=no)
        row += 1
        account_rows += 1

    note_row = row + 1  # 空一行再写备注
    # 短写也随制度变化：两班倒不认／不提示「中班」「后夜」，四班倒才写全
    preset_label = {"two": "两班倒", "three": "三班倒", "four": "四班倒"}.get(preset_id, "两班倒")
    short_forms = {
        "two": "白/夜/检/休",
        "three": "白/中/夜/检/休",
        "four": "白/中/前夜/后夜/检/休",
    }.get(preset_id, "白/夜/检/休")
    notes = [
        f"班次只填这些（按{preset_label}）：" + " / ".join(sample)
        + f"；短写 {short_forms} 也认。",
        ("每人一行；第 1 行月份、第 2 行日期、第 3 行星期不要改。第 4、5 行是示例，请删除或替换成实际人员。"
         "C 列工号仅作参考，导入按 A 列识别人员（填称呼或工号都认）。"
         if with_examples else
         "每人一行；第 1 行月份、第 2 行日期、第 3 行星期不要改。"
         "C 列工号仅作参考，导入按 A 列识别人员（填称呼或工号都认）。"),
    ]
    if account_rows:
        notes.append(f"已注册的工号账号已自动列在下面（{account_rows} 人，班次留空），按实际填写即可。")
    notes.append("倒班方式与各班次时间在服务端「班次与排班」里设置，保存后一键下发到手机。")
    for k, text in enumerate(notes):
        ws.cell(row=note_row + k, column=1, value=("备注：" if k == 0 else "") + text)

    ws.column_dimensions["A"].width = 12
    ws.column_dimensions["B"].width = 14
    ws.column_dimensions["C"].width = 14
    for c in range(1, ws.max_column + 1):
        ws.column_dimensions[get_column_letter(c)].width = max(4.5, ws.column_dimensions[get_column_letter(c)].width or 4.5)
    for row_cells in ws.iter_rows(min_row=1, max_row=3):
        for cell in row_cells:
            cell.alignment = center
            cell.font = Font(bold=True)
            cell.fill = head_fill
            cell.border = border
    # 填写区加边框：示例行、工号账号行与预留的空白人员行都画格子，方便一眼看清该往哪填
    last_fill = max(4, note_row - 1)
    for r in range(4, last_fill + 1):
        for c in range(1, col + len(dates)):
            cell = ws.cell(row=r, column=c)
            cell.border = border
            cell.alignment = center

    for k in range(len(dates)):
        ws.column_dimensions[get_column_letter(col + k)].width = 4.2
    ws.freeze_panes = ws.cell(row=4, column=col)

    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    wb.save(path)
    return path


# ------------------------------------------------------------------ 内置模板
TEMPLATE_NAME = "排班表模板.xlsx"


def assets_dir() -> str:
    """随包资源目录（单文件 exe 运行时被解压到 sys._MEIPASS）。"""
    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        return os.path.join(meipass, "sk_server", "assets")
    return os.path.join(os.path.dirname(os.path.abspath(__file__)), "assets")


def builtin_template_path() -> str:
    return os.path.join(assets_dir(), TEMPLATE_NAME)


def template_bytes(days: int | None = None, year: int | None = None,
                   refresh: bool = False, preset_id: str = "two",
                   month: int | None = None,
                   accounts: list[dict] | None = None) -> bytes:
    """按当前倒班制度现场生成模板。

    不直接返回内置那份文件：制度换了（两班/三班/四班）模板的示例班次与备注
    也要跟着换，旧的 6 班次模板会让两班倒的人填出「后夜」这种不存在的班次。
    """
    target = builtin_template_path()
    try:
        os.makedirs(os.path.dirname(target), exist_ok=True)
        write_template(target, days=days, year=year, preset_id=preset_id, month=month,
                           accounts=accounts)
    except Exception:                       # 只读目录 → 退到临时文件
        target = os.path.join(tempfile.gettempdir(), TEMPLATE_NAME)
        write_template(target, days=days, year=year, preset_id=preset_id, month=month,
                           accounts=accounts)
    with open(target, "rb") as f:
        return f.read()


def verify_template(data: bytes, year: int | None = None) -> dict:
    """用服务端自己的解析器回读模板，证明「导出的模板一定能被自己导入」。"""
    year = int(year or dt.date.today().year)
    parsed = parse_roster(read_grid(data, TEMPLATE_NAME), year)
    issues: list[str] = []
    if not parsed["dates"]:
        issues.append("没有识别到日期列")
    if not parsed["persons"]:
        issues.append("没有识别到人员行")
    for p in parsed["persons"]:
        if not p.get("position"):
            issues.append(f"{p['name']} 没读到职位")
        if not any(c != "rest" for c in p["codes"]):
            issues.append(f"{p['name']} 班次没读到（全是休息）")
    issues.extend(w for w in parsed["warnings"]
                  if "示例" not in w and "没有任何班次" not in w)
    return {
        "ok": not issues,
        "dates": len(parsed["dates"]),
        "dateFrom": parsed["dates"][0] if parsed["dates"] else "",
        "dateTo": parsed["dates"][-1] if parsed["dates"] else "",
        "persons": [{"name": p["name"], "position": p["position"],
                     "days": sum(1 for c in p["codes"] if c != "rest")}
                    for p in parsed["persons"]],
        "warnings": parsed["warnings"],
        "issues": issues,
    }


# 导出时按当前倒班制度显示班次名（两班倒 night→夜班、三班倒 night2→夜班；四班倒保留前夜/后夜）
_EXPORT_NAMES = {
    "two": {"day": "白班", "night": "夜班", "maint": "检修", "rest": "休息"},
    "three": {"day": "白班", "mid": "中班", "night2": "夜班", "maint": "检修", "rest": "休息"},
    "four": {"day": "白班", "mid": "中班", "night": "前夜", "night2": "后夜",
             "maint": "检修", "rest": "休息"},
}


def export_roster_xlsx(path: str, dates: list[str], persons: list[dict],
                       preset_id: str = "two") -> str:
    """把库里的排班导回同样格式的 xlsx（第 2 行 B 列「职位」，与模板一致）。"""
    from openpyxl import Workbook
    from openpyxl.styles import Alignment, Font, PatternFill
    from openpyxl.utils import get_column_letter

    wb = Workbook()
    ws = wb.active
    ws.title = "排班表"
    short = {sid: SHIFT_DEFS[sid]["name"] for sid in SHIFT_ORDER if sid in SHIFT_DEFS}
    short.update(_EXPORT_NAMES.get(preset_id) or {})

    ws["A1"] = "月份"
    ws["B2"] = "职位"          # 与模板一致：职位表头在第 2 行（曾错写到第 1 行）
    col = 3
    months: list[str] = []
    for d in dates:
        months.append(d[5:7])
    i = 0
    while i < len(dates):
        m = months[i]
        j = i
        while j < len(dates) and months[j] == m:
            j += 1
        ws.cell(row=1, column=col + i, value=f"{int(m)}月")
        if j - i > 1:
            ws.merge_cells(start_row=1, start_column=col + i, end_row=1, end_column=col + j - 1)
        i = j
    ws["A2"] = "日期"
    for k, d in enumerate(dates):
        ws.cell(row=2, column=col + k, value=int(d[8:10]))
        try:
            wd = dt.date.fromisoformat(d).weekday()
            ws.cell(row=3, column=col + k, value=CN_WEEK[wd])
        except Exception:
            pass
    ws["A3"] = "星期"

    r = 4
    for p in persons:
        ws.cell(row=r, column=1, value=p["name"])
        ws.cell(row=r, column=2, value=p.get("position", ""))
        codes = p.get("codes") or []
        for k in range(len(dates)):
            code = codes[k] if k < len(codes) else ""
            ws.cell(row=r, column=col + k, value=short.get(code, ""))
        r += 1
    ws.column_dimensions["A"].width = 12
    ws.column_dimensions["B"].width = 14
    for k in range(len(dates)):
        ws.column_dimensions[get_column_letter(col + k)].width = 4.2
    for c in range(1, ws.max_column + 1):
        ws.cell(row=1, column=c).font = Font(bold=True)
        ws.cell(row=1, column=c).alignment = Alignment(horizontal="center", vertical="center")
    wb.save(path)
    return path


def shift_defs_for(pattern: list[str] | None = None, defs: list[dict] | None = None) -> list[dict]:
    """下发给客户端的班次定义：固定 6 个，顺序与客户端 SHIFT_ORDER 一致。

    客户端的 applyRemoteConfig 会用这里的 shifts 整个替换本地班次定义，
    所以必须把 6 个都下发齐；服务端「班次与倒班」页改过的时间也在这里体现。
    """
    ordered: list[dict] = []
    by_id: dict[str, dict] = {}
    if defs:
        for d in defs:
            if d.get("id"):
                by_id[d["id"]] = dict(d)
    for sid in SHIFT_ORDER:
        src = by_id.get(sid) or SHIFT_DEFS.get(sid)
        if src:
            ordered.append(dict(src))
    for sid, src in by_id.items():          # 自定义追加的班次（理论上不会出现）
        if sid not in SHIFT_ORDER:
            ordered.append(dict(src))
    return ordered
