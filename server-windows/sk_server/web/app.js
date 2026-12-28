(function () {
  "use strict";
  var TOKEN_KEY = "sk_admin_token";
  var state = { data: null, file: null, fileName: "", tab: "overview",
                shifts: null, preset: "", shiftsDirty: false };

  function $(id) { return document.getElementById(id); }
  function el(tag, cls, html) {
    var n = document.createElement(tag);
    if (cls) n.className = cls;
    if (html !== undefined) n.innerHTML = html;
    return n;
  }
  function esc(s) {
    return String(s === undefined || s === null ? "" : s)
      .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }
  function token() { return localStorage.getItem(TOKEN_KEY) || ""; }
  function setToken(t) { if (t) localStorage.setItem(TOKEN_KEY, t); else localStorage.removeItem(TOKEN_KEY); }

  function toast(msg, kind) {
    var t = $("toast");
    t.textContent = msg;
    t.className = "toast " + (kind || "");
    t.hidden = false;
    clearTimeout(t._tm);
    t._tm = setTimeout(function () { t.hidden = true; }, 2600);
  }

  function api(path, opts) {
    opts = opts || {};
    var headers = {};
    if (opts.body) headers["Content-Type"] = "application/json";
    if (token()) headers["X-Admin-Token"] = token();
    return fetch(path, {
      method: opts.method || (opts.body ? "POST" : "GET"),
      headers: headers,
      body: opts.body ? JSON.stringify(opts.body) : undefined
    }).then(function (r) {
      if (r.status === 401) {
        setToken("");
        showLogin();
        throw new Error("登录已过期");
      }
      return r.json().then(function (j) {
        if (!r.ok) throw new Error(j.error || ("HTTP " + r.status));
        return j;
      });
    });
  }

  /* ------------------------------------------------------------ 登录 */
  function showLogin() {
    $("login").hidden = false;
    $("console").hidden = true;
    fetch("/admin/api/meta").then(function (r) { return r.json(); }).then(function (m) {
      // 显示「当前正在访问的地址」：用 127.0.0.1 打开就显示 127.0.0.1，
      // 用局域网 IP 打开就显示 IP —— 换电脑使用时不依赖固定地址。
      var here = location.host || (m.ip + ":" + m.httpPort);
      $("loginSub").textContent = "站点 " + m.site + " · " + here +
        " · v" + (m.serverVersion || m.version);
    }).catch(function () {});
  }
  function doLogin() {
    var acct = ($("acct").value || "").trim();
    var pwd = $("pwd").value.trim();
    if (!pwd) { $("loginHint").textContent = acct ? "请输入个人密码" : "请输入管理员密码"; return; }
    $("loginBtn").disabled = true;
    var body = { password: pwd };
    if (acct) body.account = acct;
    fetch("/admin/api/login", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body)
    }).then(function (r) { return r.json().then(function (j) { return { ok: r.ok, j: j }; }); })
      .then(function (res) {
        $("loginBtn").disabled = false;
        if (!res.ok) { $("loginHint").textContent = res.j.error || "登录失败"; return; }
        setToken(res.j.token);
        try {
          localStorage.setItem("sk_me", JSON.stringify({
            role: res.j.role || "admin", who: res.j.who || "",
            perms: res.j.perms || ["*"]
          }));
        } catch (e) { }
        $("acct").value = "";
        $("pwd").value = "";
        $("loginHint").textContent = "";
        enterConsole(res.j.mustChange);
      }).catch(function (e) {
        $("loginBtn").disabled = false;
        $("loginHint").textContent = "登录失败：" + e.message;
      });
  }

  function enterConsole(mustChange) {
    $("login").hidden = true;
    $("console").hidden = false;
    return loadState().then(function () {
      if (mustChange) {
        toast("当前仍是默认密码 123456，请到「设置」修改", "err");
      }
    }).catch(function (e) {
      // 401 时 api() 已经清掉 token 并切回登录页；其余错误（渲染异常/网络抖动）
      // 不能把已登录用户踢回登录页，只提示一下，页面保持可用。
      if (!token()) { showLogin(); return; }
      toast("加载失败：" + ((e && e.message) || "未知错误"), "err");
    });
  }

  /* ------------------------------------------------------------ 数据 */
  function loadState() {
    return api("/admin/api/state").then(function (d) {
      state.data = d;
      renderAll();
    });
  }

  /**
   * 按登录身份显隐模块（与客户端同一套权限）：
   * - 管理员（kind=admin 或 perms 含 *）→ 全部模块
   * - 个人登录 → 概览、班次与排班（schedule:read）、成员与排班（schedule:read）；
   *   职位与权限 / 工号账号 / 设置 / 运行日志 仅管理员
   */
  function applyPerms(me) {
    me = me || { kind: "admin", who: "admin", perms: ["*"] };
    var perms = me.perms || [];
    var isAdmin = me.kind === "admin" || perms.indexOf("*") >= 0;
    var canRead = isAdmin || perms.indexOf("schedule:read") >= 0;
    var vis = {
      overview: true, shifts: canRead, members: canRead,
      positions: isAdmin, accounts: isAdmin, settings: isAdmin, logs: isAdmin
    };
    Array.prototype.forEach.call(document.querySelectorAll(".nav-item"), function (b) {
      var t = b.getAttribute("data-tab");
      if (vis[t] === undefined) return;
      b.hidden = !vis[t];
    });
    var cur = state.tab || "overview";
    if (!vis[cur]) {
      state.tab = "overview";
      Array.prototype.forEach.call(document.querySelectorAll(".nav-item"), function (b) {
        b.classList.toggle("active", b.getAttribute("data-tab") === "overview");
      });
      ["overview", "shifts", "members", "positions", "accounts", "settings", "logs"].forEach(function (k) {
        var el = $("tab-" + k);
        if (el) el.hidden = (k !== "overview");
      });
    }
  }

  function renderAll() {
    var d = state.data;
    if (!d) return;
    // 单个分区渲染出错不应影响其它分区，更不能把整页拖回登录页
    function safe(name, fn) {
      try { fn(); } catch (e) { console.error("渲染失败[" + name + "]", e); }
    }
    safe("perm", function () { applyPerms(d.me); });
    $("pillVersion").textContent = "v" + (d.app.serverVersion || "-") + " · 排班 " + d.app.version;
    $("sideSite").textContent = "站点 " + d.app.site + " · 排班 " + d.app.version;
    $("httpUrl").textContent = "http://" + d.app.ip + ":" + d.app.httpPort;
    $("udpUrl").textContent = d.app.ip + ":" + d.app.udpPort + " (UDP)";
    $("siteIdView").textContent = d.app.site;
    safe("stats", renderStats); safe("cycle", renderCycle); safe("firewall", renderFirewall);
    safe("shifts", renderShifts); safe("members", renderMembers);
    safe("positions", renderPositions); safe("accounts", renderAccounts);
    safe("settings", renderSettings); safe("logs", renderLogs);
  }

  /* ------------------------------------------------------------ 班次与倒班 */
  function kindLabel(k) {
    return { DAY: "白班类", NIGHT: "夜班类", MAINTENANCE: "检修", REST: "休息" }[k] || k;
  }
  function minutesText(m) {
    m = Math.max(0, Math.min(1440, Number(m) || 0));
    var h = Math.floor(m / 60), mm = m % 60;
    return (h < 10 ? "0" : "") + h + ":" + (mm < 10 ? "0" : "") + mm;
  }
  function textMinutes(t) {
    var m = String(t || "").trim().match(/^(\d{1,2})[:：](\d{1,2})$/);
    if (!m) return null;
    var h = +m[1], mm = +m[2];
    if (h > 24 || mm > 59 || (h === 24 && mm > 0)) return null;
    return h * 60 + mm;
  }
  function shiftDraft() {
    if (!state.shifts && state.data) {
      state.shifts = (state.data.shifts || []).map(function (s) { return JSON.parse(JSON.stringify(s)); });
      state.preset = state.data.shiftPreset || "";
    }
    return state.shifts || [];
  }
  function spanText(s) {
    var a = Number(s.startMinute) || 0, b = Number(s.endMinute) || 0;
    var mins = b > a ? b - a : 1440 - a + b;
    var h = mins / 60;
    var txt = (Math.round(h * 10) / 10) + " 小时";
    if (b <= a && a !== b) txt += "（跨天）";
    return txt;
  }
  function applyPresetLocal(p) {
    var arr = shiftDraft();
    arr.forEach(function (s) {
      var rg = (p.times || {})[s.id];
      if (!rg || s.kind === "REST") return;
      s.startMinute = rg[0]; s.endMinute = rg[1];
    });
    state.preset = p.id;
    state.shiftsDirty = true;
    renderShifts();
    // 点选即生效：自动保存并下发（导入模板与下面的班次时间一起换），无需再确认
    saveShifts();
  }
  /**
   * 按倒班制度列出的班次（显示名随制度变化，班次 id 不变）：
   *   两班倒：白班 / 夜班 / 检修 / 休息
   *   三班倒：白班 / 中班 / 夜班 / 检修 / 休息
   *   四班倒：白班 / 中班 / 前夜 / 后夜 / 检修 / 休息
   * 两班倒的 night（前夜）在这里显示为「夜班」，三班倒的 night2（后夜）同理。
   */
  var PRESET_ROWS = {
    two: [["day", "白班"], ["night", "夜班"], ["maint", "检修"], ["rest", "休息"]],
    three: [["day", "白班"], ["mid", "中班"], ["night2", "夜班"], ["maint", "检修"], ["rest", "休息"]],
    four: [["day", "白班"], ["mid", "中班"], ["night", "前夜"], ["night2", "后夜"],
           ["maint", "检修"], ["rest", "休息"]]
  };

  function renderShifts() {
    var d = state.data;
    if (!d) return;
    if (!state.shiftsDirty) {
      state.shifts = (d.shifts || []).map(function (s) { return JSON.parse(JSON.stringify(s)); });
      state.preset = d.shiftPreset || "";
    }
    var row = $("presetRow");
    row.innerHTML = "";
    (d.shiftPresets || []).forEach(function (p) {
      var n = el("div", "preset" + (state.preset === p.id ? " active" : ""));
      n.innerHTML = "<b>" + esc(p.name) + "</b><small>" + esc(p.summary) + "</small>"
        + "<small>周期：" + esc((p.pattern || []).join(" → ")) + "（" + esc(String(p.cycleLength)) + " 天）</small>";
      n.addEventListener("click", function () { applyPresetLocal(p); });
      row.appendChild(n);
    });
    var tb = $("shiftTable");
    var html = "<thead><tr><th>班次</th><th>类型</th><th>开始</th><th>结束</th><th>时长</th></tr></thead><tbody>";
    // 只列当前制度下的班次：两班倒不再显示中班/后夜，三班倒不显示前夜
    var plan = PRESET_ROWS[state.preset] || null;
    var draft = shiftDraft();
    var rows = plan
      ? plan.map(function (r) {
          return { s: draft.filter(function (x) { return x.id === r[0]; })[0], label: r[1] };
        })
      : draft.map(function (s) { return { s: s, label: s.name }; });
    rows.forEach(function (it) {
      var s = it.s;
      if (!s) return;
      var rest = s.kind === "REST";
      html += "<tr><td><b>" + esc(it.label) + "</b> <span class='muted tiny'>" + esc(s.id) + "</span></td>"
        + "<td>" + esc(kindLabel(s.kind)) + "</td>"
        + "<td><input class='timeInput' data-id='" + esc(s.id) + "' data-f='start' value='"
        + minutesText(s.startMinute) + "'" + (rest ? " disabled" : "") + "></td>"
        + "<td><input class='timeInput' data-id='" + esc(s.id) + "' data-f='end' value='"
        + minutesText(s.endMinute) + "'" + (rest ? " disabled" : "") + "></td>"
        + "<td class='muted tiny'>" + (rest ? "不计时" : esc(spanText(s))) + "</td></tr>";
    });
    html += "</tbody>";
    tb.innerHTML = html;
    Array.prototype.forEach.call(tb.querySelectorAll("input[data-id]"), function (inp) {
      inp.addEventListener("change", function () {
        var id = inp.getAttribute("data-id"), field = inp.getAttribute("data-f");
        var item = shiftDraft().filter(function (x) { return x.id === id; })[0];
        if (!item) return;
        var m = textMinutes(inp.value);
        if (m === null) {
          toast("时间格式要像 08:00", "err");
          inp.value = minutesText(field === "start" ? item.startMinute : item.endMinute);
          return;
        }
        if (field === "start") item.startMinute = m; else item.endMinute = m;
        state.preset = "custom";
        state.shiftsDirty = true;
        renderShifts();
      });
    });
    var sy = d.sync || {};
    var pill = $("syncPill");
    if (pill) {
      // 一行写完，不换行也不被绿底截断
      pill.textContent = "v" + (sy.version || d.app.version) + " · "
        + (sy.updated || 0) + "/" + (sy.total || 0) + " 台"
        + (sy.pending ? " · " + sy.pending + " 待拉取" : "");
      pill.className = "pill " + (sy.total && sy.pending ? "warn" : "ok");
    }
  }
  function saveShifts() {
    var times = {};
    shiftDraft().forEach(function (s) { times[s.id] = [s.startMinute, s.endMinute]; });
    var btn = $("saveShiftsBtn");
    btn.disabled = true;
    api("/admin/api/shifts", { body: { preset: state.preset, times: times } }).then(function (r) {
      state.shiftsDirty = false;
      toast("已保存并下发，配置版本 " + r.version);
      return loadState();
    }).catch(function (e) {
      toast("保存失败：" + e.message, "err");
    }).then(function () { btn.disabled = false; });
  }
  function pushAll() {
    api("/admin/api/publish", { body: {} }).then(function (r) {
      toast("已推送：版本 " + r.version + "，手机下次同步即生效");
      return loadState();
    }).catch(function (e) { toast("推送失败：" + e.message, "err"); });
  }

  function renderFirewall() {
    var f = (state.data && state.data.firewall) || {};
    var box = $("fwState"), btn = $("fwFixBtn");
    if (!box) return;
    var text = "未放行", cls = "pill warn";
    if (f.ok) {
      text = f.programRule ? "已放行（程序级）" : "已放行（端口级）";
      cls = "pill ok";
    } else if (f.serviceRunning === false) {
      text = "防火墙服务未运行";
    } else if (f.admin === false) {
      text = "未放行（需管理员）";
    }
    box.textContent = text;
    box.className = cls;
    btn.hidden = !!f.ok;
  }

  function fixFirewall() {
    var btn = $("fwFixBtn");
    btn.disabled = true;
    btn.textContent = "处理中…";
    api("/admin/api/firewall", { body: {} }).then(function (r) {
      toast(r.message || "已处理", r.ok ? "" : "err");
      var tries = 0;
      var timer = setInterval(function () {
        tries += 1;
        loadState().then(function () {
          if ((state.data.firewall || {}).ok || tries >= 4) clearInterval(timer);
        });
      }, 2000);
    }).catch(function (e) {
      toast("操作失败：" + e.message, "err");
    }).then(function () {
      btn.disabled = false;
      btn.textContent = "一键放行防火墙";
    });
  }

  function renderStats() {
    var d = state.data, box = $("statCards");
    box.innerHTML = "";
    var online = d.accounts.filter(function (a) { return a.lastSeen && a.lastSeen !== "-"; }).length;
    var cards = [
      { k: "排班表人员", v: d.roster.persons || d.members.length, s: d.roster.filename || "尚未导入" },
      { k: "覆盖日期", v: (d.roster.dateFrom || "-").slice(5) + " ~ " + (d.roster.dateTo || "-").slice(5),
        s: d.roster.dateFrom ? d.roster.dateFrom.slice(0, 4) + " 年" : "导入后显示" },
      { k: "职位数", v: d.positions.length, s: "手机端可选的职位" },
      { k: "工号账号", v: d.accounts.length, s: "已注册工号" },
      { k: "配置版本", v: d.app.version, s: "变更后递增" },
      { k: "运行时长", v: Math.floor(d.app.uptimeSeconds / 60) + " 分", s: "UDP+HTTP 在跑" }
    ];
    cards.forEach(function (c) {
      var n = el("div", "stat");
      n.appendChild(el("div", "k", esc(c.k)));
      n.appendChild(el("div", "v", esc(String(c.v))));
      n.appendChild(el("div", "s", esc(c.s)));
      box.appendChild(n);
    });
  }

  function patternChips(text) {
    var map = { "白": "day", "夜": "night", "检": "maint", "休": "rest", "中": "day", "值": "day" };
    var chars = String(text || "").split("");
    var groups = [];
    // 每 7 天一组（一周一块），长周期也一眼能数；鼠标悬停显示第几天
    for (var i = 0; i < chars.length; i += 7) {
      var seg = chars.slice(i, i + 7).map(function (ch, k) {
        return '<span class="chip ' + (map[ch] || "other") + '" title="第 ' +
          (i + k + 1) + ' 天 · ' + esc(ch) + '">' + esc(ch) + "</span>";
      }).join("");
      groups.push('<span class="week">' + seg + "</span>");
    }
    return '<span class="chips">' + groups.join("") + "</span>";
  }

  function pad2(n) { return (n < 10 ? "0" : "") + n; }

  /** 某天是否在排班表覆盖范围内（未导入或没有范围时按「都在范围内」） */
  function inRoster(ds) {
    var r = (state.data && state.data.roster) || {};
    if (!r.dateFrom || !r.dateTo) return true;
    return ds >= r.dateFrom && ds <= r.dateTo;
  }

  /** 当前倒班制度下某班次 id 的显示名（两班倒的 night→「夜班」，三班倒的 night2→「夜班」） */
  function shiftLabel(id) {
    var d = state.data || {};
    var plan = PRESET_ROWS[d.shiftPreset || ""] || null;
    if (plan) {
      for (var i = 0; i < plan.length; i++) {
        if (plan[i][0] === id) return plan[i][1];
      }
    }
    var s = (d.shifts || []).filter(function (x) { return x.id === id; })[0];
    return s ? s.name : id;
  }

  /**
   * 概览：按自然月的日历。
   *
   * - 左右按钮切换月份；小字是农历日 / 传统节日；红底=法定假日，蓝底=调休上班
   * - 每天的班次按「默认周期」（pattern + 周期第一天）推出来，颜色随班次类型
   */
  function adminTodayHtml(d) {
    // 管理员不上班：不显示「默认周期」月历，改为今日成员在岗一览
    var now = new Date();
    var ds = now.getFullYear() + "-" + pad2(now.getMonth() + 1) + "-" + pad2(now.getDate());
    var shiftById = {};
    (d.shifts || []).forEach(function (x) { shiftById[x.id] = x; });
    if (!inRoster(ds)) {
      var rr = d.roster || {};
      return '<div class="kv"><span>今日排班</span><code>' + ds + " · 不在排班表范围</code></div>"
        + '<p class="hint">排班表只覆盖 ' + esc(rr.dateFrom || "-") + " ~ " + esc(rr.dateTo || "-")
        + "，今天不在范围内，没有排班。</p>";
    }
    var html = '<div class="kv"><span>今日排班</span><code>' + ds + " · 管理员不参与排班</code></div>";
    html += '<p class="hint">管理员账号不上班，这里不放「默认周期」月历（那只是称呼对不上时的兜底）。'
      + "下面列出排班表成员今天的班次；每位成员的当月日历在「成员与排班」。"
      + "要用自己的月度排班日历，请用个人账号（工号或称呼）登录。</p>";
    html += '<div class="todayList">';
    (d.members || []).forEach(function (m) {
      var pattern = m.pattern || [], anchor = m.anchorDate || "";
      var sid = "";
      if (pattern.length && anchor) {
        var diff = Math.round((new Date(ds + "T00:00:00") - new Date(anchor + "T00:00:00")) / 86400000);
        sid = pattern[((diff % pattern.length) + pattern.length) % pattern.length] || "";
      }
      var sh = shiftById[sid] || null;
      html += '<span class="todayItem"><b>' + esc(m.name) + "</b>" +
        (sh ? '<em class="cal-s k-' + esc(sh.kind) + '">' + esc(shiftLabel(sid)) + "</em>"
            : '<em class="muted tiny">无周期</em>') + "</span>";
    });
    if (!(d.members || []).length) html += '<span class="muted tiny">排班表里还没有成员</span>';
    html += "</div>";
    return html;
  }

  function renderCycle() {
    var d = state.data, box = $("cycleBox");
    if (!box || !d) return;
    // 管理员（不上班）：不展示「默认周期」月历 → 今日成员在岗一览
    if (!(d.me && d.me.kind === "user")) {
      box.innerHTML = adminTodayHtml(d);
      return;
    }
    // 个人登录：只显示「我」的排班周期；不在排班表里就直接说明，不回退默认周期
    var c = d.meCycle;
    if (!c) {
      box.innerHTML = '<p class="hint">当前账号不在排班表成员里（没有个人周期），所以没有可显示的排班。'
        + "请联系管理员在「成员与排班」确认你的称呼/工号。</p>";
      return;
    }
    if (!state.calInit) {
      var t = new Date();
      state.calYear = t.getFullYear();
      state.calMonth = t.getMonth() + 1;
      state.calInit = true;
    }
    var y = state.calYear, m = state.calMonth;
    api("/admin/api/calendar?year=" + y + "&month=" + m).then(function (cal) {
      var byDay = {};
      (cal.days || []).forEach(function (x) { byDay[x.day] = x; });
      var pattern = c.pattern || [];
      var anchor = c.anchorDate || "";
      var shiftById = {};
      (d.shifts || []).forEach(function (x) { shiftById[x.id] = x; });
      var wd = ["一", "二", "三", "四", "五", "六", "日"];
      var first = new Date(y, m - 1, 1);
      var lead = (first.getDay() + 6) % 7;            // 周一为一周第一天
      var daysN = new Date(y, m, 0).getDate();
      var today = new Date();
      var todayStr = today.getFullYear() + "-" + pad2(today.getMonth() + 1) + "-" + pad2(today.getDate());
      var html = "";
      html += '<div class="kv"><span>我的排班周期</span><code>' + esc(c.cycleName || "未设置") +
        "（" + esc(String(c.cycleLength || "-")) + " 天）</code></div>";
      html += '<div class="kv"><span>周期第一天</span><code>' + esc(anchor || "-") + "</code></div>";
      html += '<div class="cal">';
      html += '<div class="cal-bar"><button class="btn ghost tiny-btn" id="calPrev">‹ 上个月</button>' +
        "<b>" + y + " 年 " + m + " 月</b>" +
        '<button class="btn ghost tiny-btn" id="calNext">下个月 ›</button></div>';
      html += '<div class="cal-grid">';
      wd.forEach(function (w) { html += '<div class="cal-wd">' + w + "</div>"; });
      for (var i = 0; i < lead; i++) html += '<div class="cal-cell blank"></div>';
      for (var day = 1; day <= daysN; day++) {
        var ds = y + "-" + pad2(m) + "-" + pad2(day);
        var info = byDay[day] || {};
        var sid = "";
        if (pattern.length && anchor) {
          var diff = Math.round((new Date(ds + "T00:00:00") - new Date(anchor + "T00:00:00")) / 86400000);
          sid = pattern[((diff % pattern.length) + pattern.length) % pattern.length] || "";
        }
        var inR = inRoster(ds);
        var sh = (inR && shiftById[sid]) ? shiftById[sid] : null;
        var cls = "cal-cell" + (inR ? "" : " out");
        if (ds === todayStr) cls += " today";
        if (info.holiday) cls += " holiday";
        if (info.makeup) cls += " makeup";
        var sub = info.festival || info.lunar || "";
        if (info.holiday) sub = info.holiday;
        else if (info.makeup) sub = info.makeup;
        html += '<div class="' + cls + '">' +
          '<div class="cal-d">' + day + "</div>" +
          '<div class="cal-l">' + esc(sub) + "</div>" +
          (sh ? '<div class="cal-s k-' + esc(sh.kind) + '">' + esc(shiftLabel(sid)) + "</div>" : "") +
          "</div>";
      }
      html += "</div></div>";
      html += '<p class="hint">按自然月显示，左右切换月份；小字是农历/传统节日，红底为法定假日、蓝底为调休上班。'
        + "每天的班次按默认周期排布。</p>";
      box.innerHTML = html;
      $("calPrev").onclick = function () {
        state.calMonth--;
        if (state.calMonth < 1) { state.calMonth = 12; state.calYear--; }
        renderCycle();
      };
      $("calNext").onclick = function () {
        state.calMonth++;
        if (state.calMonth > 12) { state.calMonth = 1; state.calYear++; }
        renderCycle();
      };
    }).catch(function () {
      box.innerHTML = '<p class="hint">日历加载失败（可能登录已过期），点右上角刷新重试。</p>';
    });
  }

  function miniCalHtml(m, cal, byDay, shiftById) {
    // 迷你月历：自然月七列（周一首列），每格 日号 + 班次首字；农历/节日/假日放悬停提示
    var pattern = m.pattern || [];
    var anchor = m.anchorDate || "";
    if (!pattern.length || !anchor || !cal) return '<span class="muted tiny">无周期</span>';
    var y = cal.year, mo = cal.month;
    var daysN = new Date(y, mo, 0).getDate();
    var lead = (new Date(y, mo - 1, 1).getDay() + 6) % 7;
    var html = '<div class="mcal"><div class="mcal-hd">' + y + " 年 " + mo + " 月</div>";
    html += '<div class="mcal-grid">';
    ["一", "二", "三", "四", "五", "六", "日"].forEach(function (w) {
      html += '<span class="mcal-wd">' + w + "</span>";
    });
    for (var i = 0; i < lead; i++) html += '<span class="mcal-blank"></span>';
    for (var day = 1; day <= daysN; day++) {
      var ds = y + "-" + pad2(mo) + "-" + pad2(day);
      var diff = Math.round((new Date(ds + "T00:00:00") - new Date(anchor + "T00:00:00")) / 86400000);
      var sid = pattern[((diff % pattern.length) + pattern.length) % pattern.length] || "";
      var inR = inRoster(ds);
      var sh = (inR && shiftById[sid]) ? shiftById[sid] : null;
      var info = byDay[day] || {};
      var tip = ds + " 农历" + (info.lunarMonth || "") + (info.lunar || "") +
        (info.festival ? " · " + info.festival : "") +
        (info.holiday ? " · 法定假日（" + info.holiday + "）" : "") +
        (info.makeup ? " · 调休上班（" + info.makeup + "）" : "") +
        (sh ? " · " + sh.name : "");
      html += '<span class="mcal-cell' + (inR ? "" : " out") + (info.holiday ? " h" : "") + (info.makeup ? " m" : "") +
        '" title="' + esc(tip) + '">' +
        "<i>" + day + "</i>" +
        (sh ? '<b class="k-' + esc(sh.kind) + '">' + esc(shiftLabel(sid).slice(0, 1)) + "</b>" : "") +
        "</span>";
    }
    html += "</div></div>";
    return html;
  }

  function renderMembers() {
    var d = state.data;
    var t = $("memberTable");
    if (!t || !d) return;
    var nowY = new Date().getFullYear(), nowM = new Date().getMonth() + 1;
    api("/admin/api/calendar?year=" + nowY + "&month=" + nowM).then(function (cal) {
      var byDay = {};
      (cal.days || []).forEach(function (x) { byDay[x.day] = x; });
      var shiftById = {};
      (d.shifts || []).forEach(function (x) { shiftById[x.id] = x; });
      var opts = d.positions.map(function (p) {
        return '<option value="' + esc(p.name) + '">' + esc(p.name) + "</option>";
      }).join("");
      var head = "<thead><tr><th>姓名</th><th>职位</th><th>当月排班（自然月日历）</th><th>周期</th>" +
        "<th>白/夜/检/休</th><th>操作</th></tr></thead>";
      var rows = d.members.map(function (m) {
        var s = m.stats || {};
        var sel = '<select data-name="' + esc(m.name) + '" class="posSel">' +
          '<option value="">未设置</option>' + opts + "</select>";
        return "<tr><td><strong>" + esc(m.name) + "</strong></td><td>" + sel + "</td>" +
          "<td>" + miniCalHtml(m, cal, byDay, shiftById) + "</td>" +
          "<td>" + esc(String(m.cycleLength || "-")) + " 天 · " + esc(m.anchorDate || "-") + "</td>" +
          "<td>" + esc([s.day || 0, s.night || 0, s.maint || 0, s.rest || 0].join(" / ")) + "</td>" +
          '<td><button class="btn ghost tiny-btn delMember" data-name="' + esc(m.name) + '">删除</button></td></tr>';
      }).join("");
      t.innerHTML = head + "<tbody>" + rows + "</tbody>";
      $("memberCount").textContent = d.members.length + " 人";

      Array.prototype.forEach.call(t.querySelectorAll(".posSel"), function (sel) {
        var name = sel.getAttribute("data-name");
        var cur = (d.members.filter(function (m) { return m.name === name; })[0] || {}).position || "";
        sel.value = cur;
        sel.addEventListener("change", function () {
          api("/admin/api/members", { body: { action: "setPosition", name: name, position: sel.value } })
            .then(function () { toast("职位已更新", "ok"); loadState(); })
            .catch(function (e) { toast(e.message, "err"); });
        });
      });
      Array.prototype.forEach.call(t.querySelectorAll(".delMember"), function (b) {
        b.addEventListener("click", function () {
          var name = b.getAttribute("data-name");
          if (!confirm("从排班表里删除「" + name + "」？该成员的排班与职位记录会一起删除。")) return;
          api("/admin/api/members", { body: { action: "delete", name: name } })
            .then(function () { toast("已删除", "ok"); loadState(); })
            .catch(function (e) { toast(e.message, "err"); });
        });
      });
    }).catch(function () {
      t.innerHTML = '<tbody><tr><td class="muted">日历加载失败，请刷新重试</td></tr></tbody>';
    });
  }

  function renderPositions() {
    var d = state.data, t = $("positionTable");
    var head = "<thead><tr><th>职位</th><th>排序</th><th>状态</th><th>权限项</th><th>成员数</th><th>操作</th></tr></thead>";
    var rows = d.positions.map(function (p) {
      var cnt = d.members.filter(function (m) { return m.position === p.name; }).length;
      return "<tr><td><strong>" + esc(p.name) + "</strong></td><td>" + esc(String(p.sort)) + "</td>" +
        "<td>" + (p.enabled ? '<span class="tag ok">启用</span>' : '<span class="tag">停用</span>') + "</td>" +
        "<td>" + p.perms.length + " / 24</td><td>" + cnt + "</td>" +
        '<td><button class="btn ghost tiny-btn permBtn" data-id="' + esc(p.id) + '">权限</button> ' +
        '<button class="btn ghost tiny-btn delPos" data-id="' + esc(p.id) + '">删除</button></td></tr>';
    }).join("");
    t.innerHTML = head + "<tbody>" + rows + "</tbody>";

    Array.prototype.forEach.call(t.querySelectorAll(".permBtn"), function (b) {
      b.addEventListener("click", function () { openPositionModal(b.getAttribute("data-id")); });
    });
    Array.prototype.forEach.call(t.querySelectorAll(".delPos"), function (b) {
      b.addEventListener("click", function () {
        var p = d.positions.filter(function (x) { return x.id === b.getAttribute("data-id"); })[0];
        if (!p) return;
        if (!confirm("删除职位「" + p.name + "」？该职位下的人会变成「未设置」。")) return;
        api("/admin/api/positions", { body: { action: "delete", id: p.id } })
          .then(function () { toast("职位已删除", "ok"); loadState(); })
          .catch(function (e) { toast(e.message, "err"); });
      });
    });
  }

  function openPositionModal(id) {
    var d = state.data;
    var p = id ? d.positions.filter(function (x) { return x.id === id; })[0] : null;
    var groups = d.permissions.groups, labels = d.permissions.labels;
    var html = "<h3>" + (p ? "编辑职位「" + esc(p.name) + "」" : "新建职位") + "</h3>";
    html += '<label class="field"><span>职位名称</span><input id="posName" value="' + esc(p ? p.name : "") + '" placeholder="如 值长 / 运行值班员 / 检修人员"></label>';
    html += '<div class="row"><label class="field inline"><span>排序</span><input id="posSort" type="number" value="' + esc(String(p ? p.sort : d.positions.length + 1)) + '"></label>';
    html += '<label class="field inline"><span>启用</span><input id="posEnabled" type="checkbox" ' + (!p || p.enabled ? "checked" : "") + "></label></div>";
    html += '<div class="perm-grid">';
    groups.forEach(function (g) {
      html += '<div class="perm-group"><h4>' + esc(g.name) + "</h4>";
      g.items.forEach(function (k) {
        var checked = p && p.perms.indexOf(k) >= 0 ? " checked" : "";
        html += '<label class="perm-item"><input type="checkbox" class="permChk" value="' + esc(k) + '"' + checked + "><span>" +
          esc(labels[k] || k) + " <code>" + esc(k) + "</code></span></label>";
      });
      html += "</div>";
    });
    html += "</div>";
    html += '<div class="row" style="justify-content:flex-end">' +
      '<button class="btn ghost" id="posCancel">取消</button>' +
      '<button class="btn primary" id="posSave">保存</button></div>';
    var m = $("modal");
    $("modalCard").innerHTML = html;
    m.hidden = false;
    $("posCancel").onclick = function () { m.hidden = true; };
    $("posSave").onclick = function () {
      var perms = Array.prototype.map.call(document.querySelectorAll(".permChk"), function (c) {
        return c.checked ? c.value : null;
      }).filter(Boolean);
      var body = {
        action: p ? "update" : "create",
        name: $("posName").value.trim(),
        sort: parseInt($("posSort").value, 10) || 0,
        enabled: $("posEnabled").checked,
        perms: perms
      };
      if (p) body.id = p.id;
      api("/admin/api/positions", { body: body }).then(function () {
        m.hidden = true; toast("已保存", "ok"); loadState();
      }).catch(function (e) { toast(e.message, "err"); });
    };
  }

  /* 在线状态：3 分钟内有请求算在线；waiting 表示长轮询挂着（推送通道已连上） */
  function presenceText(a) {
    if (a.online) {
      return '<span class="tag ok">在线</span>' +
        (a.waiting ? ' <span class="muted tiny">通道已连</span>' : "");
    }
    var sec = a.seenSecondsAgo;
    var ago;
    if (sec === null || sec === undefined) {
      ago = "本次运行未连接";
    } else if (sec < 60) {
      ago = sec + " 秒前";
    } else if (sec < 3600) {
      ago = Math.floor(sec / 60) + " 分钟前";
    } else {
      ago = Math.floor(sec / 3600) + " 小时前";
    }
    return '<span class="tag">离线</span> <span class="muted tiny">' + ago + "</span>";
  }

  function renderAccounts() {
    var d = state.data, t = $("accountTable");
    var head = "<thead><tr><th>工号</th><th>称呼</th><th>职位</th><th>在线</th><th>设备号</th><th>客户端</th><th>最后上报</th><th>角色</th><th>操作</th></tr></thead>";
    if (!d.accounts.length) {
      t.innerHTML = head + '<tbody><tr><td colspan="9" class="muted">还没有手机注册过。手机端首次设置密码后会出现在这里。</td></tr></tbody>';
      $("accountCount").textContent = "0 个";
      return;
    }
    var rows = d.accounts.map(function (a) {
      var ops = a.managed
        ? '<span class="muted tiny">服务端管理员账号</span>'
        : '<button class="btn ghost tiny-btn pushOne" data-name="' + esc(a.name || "") + '">推送给 TA</button> ' +
          '<button class="btn ghost tiny-btn resetPwd" data-id="' + esc(a.deviceId) + '">重置密码</button> ' +
          '<button class="btn ghost tiny-btn delAcc" data-id="' + esc(a.deviceId) + '">删除</button>';
      return "<tr><td><code>" + esc(a.employeeNo || "-") + "</code></td>" +
        "<td><strong>" + esc(a.name || "(未填称呼)") + "</strong>" +
        (a.mustChange ? ' <span class="tag warn">待改密</span>' : "") + "</td>" +
        "<td>" + esc(a.positionName || "-") + "</td>" +
        "<td>" + presenceText(a) + "</td>" +
        "<td><code>" + esc(a.deviceId || "-") + "</code></td>" +
        "<td>" + esc(a.appVersion || "-") + "</td>" +
        "<td>" + esc(a.lastSeen) + "</td>" +
        "<td>" + (a.isAdmin ? '<span class="tag ok">管理员</span>' : '<span class="tag">普通</span>') + "</td>" +
        "<td>" + ops + "</td></tr>";
    }).join("");
    t.innerHTML = head + "<tbody>" + rows + "</tbody>";
    var online = d.accounts.filter(function (a) { return a.online; }).length;
    $("accountCount").textContent = d.accounts.length + " 个 · " + online + " 在线";

    Array.prototype.forEach.call(t.querySelectorAll(".pushOne"), function (b) {
      b.addEventListener("click", function () {
        var name = b.getAttribute("data-name");
        if (!name) { toast("这个账号还没填称呼，无法定向推送", "err"); return; }
        b.disabled = true;
        api("/admin/api/push_one", { body: { name: name } })
          .then(function (r) { toast("「" + name + "」" + r.message, "ok"); loadState(); })
          .catch(function (e) { toast(e.message, "err"); })
          .then(function () { b.disabled = false; });
      });
    });

    Array.prototype.forEach.call(t.querySelectorAll(".resetPwd"), function (b) {
      b.addEventListener("click", function () {
        var pwd = prompt("给这个账号设置临时密码（至少 6 位）：");
        if (!pwd) return;
        if (pwd.length < 6) { toast("密码太短", "err"); return; }
        api("/admin/api/accounts", { body: { action: "resetPassword", deviceId: b.getAttribute("data-id"), newPassword: pwd } })
          .then(function () { toast("已重置，请把新密码告知本人", "ok"); loadState(); })
          .catch(function (e) { toast(e.message, "err"); });
      });
    });
    Array.prototype.forEach.call(t.querySelectorAll(".delAcc"), function (b) {
      b.addEventListener("click", function () {
        if (!confirm("删除该账号？手机端会退回本地模式，需要重新注册。")) return;
        api("/admin/api/accounts", { body: { action: "delete", deviceId: b.getAttribute("data-id") } })
          .then(function () { toast("已删除", "ok"); loadState(); })
          .catch(function (e) { toast(e.message, "err"); });
      });
    });
  }

  function renderSettings() {
    var d = state.data;
    $("siteInput").value = d.app.site || "";
    $("adminsInput").value = (d.app.admins || []).join(", ");
    renderClientSettings(d.clientSettings || {});
  }

  /* ------------------------------------------------------------ 客户端设置 */
  function renderClientSettings(cs) {
    $("csAlarmEnabled").checked = cs.alarmEnabled !== false;
    $("csVibrate").checked = cs.vibrate !== false;
    $("csOnlyWork").checked = cs.onlyWorkShifts !== false;
    $("csForeground").checked = cs.showForegroundNotification !== false;
    $("csLeadMinutes").value = (cs.leadMinutes === 0 ? 0 : (cs.leadMinutes || 60));
  }

  function saveClientSettings() {
    var minutes = parseInt($("csLeadMinutes").value, 10);
    if (isNaN(minutes) || minutes < 0 || minutes > 1440) {
      toast("提前分钟要在 0 - 1440 之间", "err");
      return;
    }
    api("/admin/api/client_settings", {
      body: {
        settings: {
          alarmEnabled: $("csAlarmEnabled").checked,
          vibrate: $("csVibrate").checked,
          onlyWorkShifts: $("csOnlyWork").checked,
          showForegroundNotification: $("csForeground").checked,
          leadMinutes: minutes
        }
      }
    }).then(function (r) {
      toast("已下发，配置版本 " + r.version, "ok");
      loadState();
    }).catch(function (e) { toast(e.message, "err"); });
  }

  function renderLogs() {
    var d = state.data;
    var box = $("logBox");
    box.textContent = (d.logs || []).map(function (l) {
      var t = new Date(l.ts);
      var hh = ("0" + t.getHours()).slice(-2) + ":" + ("0" + t.getMinutes()).slice(-2) + ":" + ("0" + t.getSeconds()).slice(-2);
      return hh + "  [" + l.level + "]  " + l.msg;
    }).join("\n") || "暂无日志";
  }

  /* ------------------------------------------------------------ 导入 */
  function pickFile() { $("fileInput").click(); }

  function handleFile(file) {
    if (!file) return;
    state.file = file;
    state.fileName = file.name;
    $("importHint").textContent = "已选择：" + file.name + "（" + Math.round(file.size / 1024) + " KB），正在预览…";
    $("importPreview").innerHTML = "";
    var reader = new FileReader();
    reader.onload = function () {
      var b64 = String(reader.result).split(",")[1] || "";
      var year = parseInt($("yearInput").value, 10) || new Date().getFullYear();
      api("/admin/api/import", { body: { filename: file.name, data: b64, year: year, dryRun: true } })
        .then(function (r) { renderPreview(r, b64, year); })
        .catch(function (e) {
          $("importHint").textContent = "预览失败：" + e.message;
        });
    };
    reader.readAsDataURL(file);
  }

  function renderPreview(r, b64, year) {
    $("importHint").textContent = "识别到 " + r.personCount + " 人，日期 " + r.dateFrom + " ~ " + r.dateTo;
    var html = "";
    if (r.warnings && r.warnings.length) {
      var list = r.warnings.slice(0, 12).map(function (w) { return "· " + esc(w); }).join("<br>");
      html += '<div class="warnbox"><strong>有 ' + r.warnings.length + " 条提示</strong><br>" + list +
        (r.warnings.length > 12 ? "<br>…" : "") + "</div>";
    } else {
      html += '<div class="okbox">解析正常，没有遇到异常行。</div>';
    }
    html += '<div class="table-wrap" style="margin-top:12px"><table class="table"><thead><tr>' +
      "<th>姓名</th><th>职位</th><th>上班天数</th><th>周期</th><th>周期第一天</th><th>周期序列</th></tr></thead><tbody>";
    r.preview.forEach(function (p) {
      html += "<tr><td>" + esc(p.name) + "</td><td>" + esc(p.position || "-") + "</td><td>" + p.days + "</td>" +
        "<td>" + p.cycleLength + " 天" + (p.strict ? "" : ' <span class="tag warn">整段循环</span>') + "</td>" +
        "<td>" + esc(p.anchorDate) + "</td><td>" + patternChips(p.patternText) + "</td></tr>";
    });
    html += "</tbody></table></div>";
    html += '<div class="row" style="justify-content:flex-end"><button class="btn primary" id="confirmImport">确认导入并发布</button></div>';
    $("importPreview").innerHTML = html;
    $("confirmImport").onclick = function () {
      $("confirmImport").disabled = true;
      api("/admin/api/import", { body: { filename: state.fileName, data: b64, year: year, publish: true } })
        .then(function (res) {
          toast("导入完成，版本号 -> " + res.version, "ok");
          $("importPreview").innerHTML = "";
          $("importHint").textContent = "已导入 " + res.personCount + " 人，手机端最多 5 分钟内全部更新";
          loadState();
        })
        .catch(function (e) {
          $("confirmImport").disabled = false;
          toast(e.message, "err");
        });
    };
  }

  /* ------------------------------------------------------------ 事件绑定 */
  function bind() {
    $("loginBtn").addEventListener("click", doLogin);
    $("pwd").addEventListener("keydown", function (e) { if (e.key === "Enter") doLogin(); });
    $("logoutBtn").addEventListener("click", function () {
      api("/admin/api/logout", { body: {} }).catch(function () {});
      setToken(""); showLogin();
    });
    $("refreshBtn").addEventListener("click", function () { loadState().then(function () { toast("已刷新", "ok"); }); });
    $("refreshCycle").addEventListener("click", function () { loadState(); });

    Array.prototype.forEach.call(document.querySelectorAll(".nav-item"), function (b) {
      b.addEventListener("click", function () {
        var tab = b.getAttribute("data-tab");
        state.tab = tab;
        Array.prototype.forEach.call(document.querySelectorAll(".nav-item"), function (x) { x.classList.remove("active"); });
        b.classList.add("active");
        var titles = {
          overview: ["概览", "服务运行状态与接入地址"],
          shifts: ["班次与排班", "倒班方式、班次时间与排班表导入，保存即下发手机"],
          import: ["排班表导入", "支持 xlsx / xls / csv，导入后自动发布"],
          members: ["成员与排班", "每个人的排班与手机端职位"],
          positions: ["职位与权限", "权限跟随职位，共 24 项"],
          accounts: ["工号账号", "按工号显示已注册人员与上报状态"],
          settings: ["设置", "站点、管理员名单、控制台密码"],
          logs: ["运行日志", "最近 80 条"]
        };
        $("tabTitle").textContent = titles[tab][0];
        $("tabSub").textContent = titles[tab][1];
        ["overview", "shifts", "members", "positions", "accounts", "settings", "logs"].forEach(function (k) {
          $("tab-" + k).hidden = (k !== tab);
        });
      });
    });

    $("pickFile").addEventListener("click", pickFile);
    $("fwFixBtn").addEventListener("click", fixFirewall);
    $("saveShiftsBtn").addEventListener("click", saveShifts);
    $("pushBtn").addEventListener("click", pushAll);
    $("fileInput").addEventListener("change", function (e) { handleFile(e.target.files[0]); });
    var dz = $("dropZone");
    ["dragenter", "dragover"].forEach(function (ev) {
      dz.addEventListener(ev, function (e) { e.preventDefault(); dz.classList.add("hot"); });
    });
    ["dragleave", "drop"].forEach(function (ev) {
      dz.addEventListener(ev, function (e) { e.preventDefault(); dz.classList.remove("hot"); });
    });
    dz.addEventListener("drop", function (e) {
      if (e.dataTransfer.files && e.dataTransfer.files[0]) handleFile(e.dataTransfer.files[0]);
    });

    $("templateBtn").addEventListener("click", function () {
      window.location.href = "/admin/api/template?token=" + encodeURIComponent(token());
    });
    $("exportBtn").addEventListener("click", function () {
      window.location.href = "/admin/api/export?token=" + encodeURIComponent(token());
    });

    $("newPositionBtn").addEventListener("click", function () { openPositionModal(null); });
    $("pushPositionsBtn").addEventListener("click", function () {
      var b = this;
      b.disabled = true;
      api("/admin/api/publish", { body: {} }).then(function (r) {
        toast("已推送职位与权限：版本 " + r.version, "ok");
        return loadState();
      }).catch(function (e) { toast("推送失败：" + e.message, "err"); })
        .then(function () { b.disabled = false; });
    });
    $("checkSrvUpdateBtn").addEventListener("click", function () {
      var b = this;
      b.disabled = true;
      toast("正在检查服务端更新…", "ok");
      api("/admin/api/check_update").then(function (r) {
        if (r.hasUpdate) {
          // 直接用浏览器下载安装包（不再绕到设置里二次点击）
          if (r.assetUrl) {
            window.open(r.assetUrl, "_blank");
            toast("发现新版本 " + r.latest + "，已打开浏览器下载", "ok");
          } else {
            toast("发现新版本 " + r.latest + "（没有找到安装包附件）", "err");
          }
        } else {
          toast("已是最新版本 " + r.current, "ok");
        }
      }).catch(function (e) { toast("检查失败：" + e.message, "err"); })
        .then(function () { b.disabled = false; });
    });
    $("saveSettingsBtn").addEventListener("click", function () {
      api("/admin/api/settings", {
        body: { siteId: $("siteInput").value.trim(), admins: $("adminsInput").value.trim() }
      }).then(function () { toast("设置已保存", "ok"); loadState(); })
        .catch(function (e) { toast(e.message, "err"); });
    });
    $("savePwdBtn").addEventListener("click", function () {
      var pwd = $("adminPwdInput").value.trim();
      if (pwd.length < 6) { toast("密码至少 6 位", "err"); return; }
      api("/admin/api/settings", { body: { adminPassword: pwd } })
        .then(function () { $("adminPwdInput").value = ""; toast("密码已修改", "ok"); })
        .catch(function (e) { toast(e.message, "err"); });
    });
    $("saveClientSettingsBtn").addEventListener("click", saveClientSettings);

    $("bumpBtn").addEventListener("click", function () {
      api("/admin/api/publish", { body: {} })
        .then(function (r) { toast("版本号 -> " + r.version, "ok"); loadState(); })
        .catch(function (e) { toast(e.message, "err"); });
    });
    $("clearLogsBtn").addEventListener("click", function () {
      api("/admin/api/logs", { body: { action: "clear" } })
        .then(function () { toast("日志已清空", "ok"); loadState(); })
        .catch(function (e) { toast(e.message, "err"); });
    });
    $("modal").addEventListener("click", function (e) {
      if (e.target === $("modal")) $("modal").hidden = true;
    });
  }

  document.addEventListener("DOMContentLoaded", function () {
    bind();
    $("yearInput").value = new Date().getFullYear();
    if (token()) {
      // 浏览器刷新（F5）后 token 还在 localStorage 里：直接进控制台，
      // 以前这里只调 loadState()，登录页默认可见、控制台默认隐藏，于是刷新后
      // 看着像「又要重新登录」。进控制台 + 拉数据一步到位。
      enterConsole(false);
    } else {
      showLogin();
    }
  });
})();
