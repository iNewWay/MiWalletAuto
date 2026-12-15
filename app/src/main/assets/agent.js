/* 玩家视界自动化 · 执行器 agent.js
 * 由原生侧每秒注入驱动（每次注入只推进一步，状态存在 window.__MWA）。
 * 安全策略：只做「看视频 / 浏览 / 签到 / 开奖 / 收割已达成奖励」类；
 *          下载、安装、借款、办卡、理财、充值、邀请好友、分享 一律跳过。
 * 参考 mi-wallet-auto（AutoJs6 脚本）补齐：多轮再看领会员、开奖弹窗、
 *          收割「领取」按钮、浏览类小任务。网络抓包保留，用于后续还原接口。
 */
(function () {
  if (window.top !== window) return;

  // ---------------- 补设备信息（隐藏 WebView 里页面采集为空，广告接口会报“oaid不能为空”） ----------------
  // 真实钱包页面的 _deviceInfos 里带 oaid / androidId 等，缺了广告平台就不给广告，
  // 点「看10秒 领会员」会静默失败。这里把空的 _deviceInfos={} 补成完整设备信息。
  (function () {
    var DEVINFO = '{"country":"CN","deviceMarketName":"Xiaomi+15+Ultra","release":"17","channel":"xiaomi","language":"zh","versionName":"6.116.0.5795.2759","isTablet":"false","nonPersonalized":"false","model":"25019PNF3C","isMiui":"true","networkType":"WIFI","brand":"Xiaomi","androidId":"eee85d0ab46c85c0","oaid":"6c9f54ab08041a9f","app":"com.mipay.wallet","totalMem":"15476012","xiaomiRomVersionCode":"4","incremental":"OS4.0.4.0.XOACNXM","versionCode":"20577702","miuiVersionName":"V816","cpuAbi":"arm64-v8a","system":"1","sdk":"37","device":"xuanyuan","os":"Android","packageName":"com.mipay.wallet"}';
    var enc = encodeURIComponent(DEVINFO);
    function fix(b) {
      if (typeof b !== 'string' || b.length === 0) return b;
      if (b.indexOf('_deviceInfos=%7B%7D') >= 0) return b.replace(/_deviceInfos=%7B%7D/g, '_deviceInfos=' + enc);
      if (b.indexOf('_deviceInfos={}') >= 0) return b.replace(/_deviceInfos=\{\}/g, '_deviceInfos=' + enc);
      return b;
    }
    try {
      var _send = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.send = function (body) {
        try { body = fix(body); } catch (e) {}
        return _send.call(this, body);
      };
    } catch (e) {}
    try {
      var _fetch = window.fetch;
      if (_fetch) {
        window.fetch = function (input, init) {
          try {
            if (init && typeof init.body === 'string') init.body = fix(init.body);
            else if (typeof input === 'string') input = input.replace('_deviceInfos=%7B%7D', '_deviceInfos=' + enc);
          } catch (e) {}
          return _fetch.apply(this, arguments);
        };
      }
    } catch (e) {}
  })();

  // ---------------- 桥 ----------------
  function L(s) { try { if (window.mwAuto && window.mwAuto.log) window.mwAuto.log(String(s)); } catch (e) {} }
  function CAP(o) { try { if (window.mwAuto && window.mwAuto.capture) window.mwAuto.capture(JSON.stringify(o)); } catch (e) {} }
  function DONE(r, d) { try { if (window.mwAuto && window.mwAuto.done) window.mwAuto.done(String(r), String(d || '')); } catch (e) {} }
  function P(m) { try { if (window.mwAuto && window.mwAuto.progress) window.mwAuto.progress(String(m)); } catch (e) {} }
  function BAL(d) { try { if (window.mwAuto && window.mwAuto.balance) window.mwAuto.balance(Number(d) || 0); } catch (e) {} }
  function CLAIMNUM(h) { try { if (window.mwAuto && window.mwAuto.claim) window.mwAuto.claim(Number(h) || 0); } catch (e) {} }
  // 把「4小时 / 0.5天 / 30分钟」统一换算成小时
  function toHours(s) {
    try {
      var m = String(s).match(/([\d.]+)\s*(小时|天|分钟)/);
      if (!m) return 0;
      var n = parseFloat(m[1]);
      if (isNaN(n)) return 0;
      if (m[2] === '天') return n * 24;
      if (m[2] === '分钟') return n / 60;
      return n;
    } catch (e) { return 0; }
  }
  // 从余额接口里读出「账户当前可用时长（天）」
  function tripBalance(u, res) {
    try {
      if (String(u).indexOf('queryUserBalanceWithFrozen') < 0) return;
      var j = JSON.parse(String(res));
      var v = j && j.value;
      if (!v) return;
      var n = (v.availableBalance != null ? v.availableBalance : v.currentBalance);
      if (n == null) return;
      var st = window.__MWA;
      if (st) {
        var d = Number(n) / 100;
        if (st.balFirst == null) st.balFirst = d;
        st.balLast = d;
      }
      BAL(Number(n) / 100);
    } catch (e) {}
  }
  function now() { return Date.now(); }

  // ---------------- 抓包 ----------------
  if (!window.__MWA_NET) {
    window.__MWA_NET = 1;
    try {
      var XO = XMLHttpRequest.prototype.open, XS = XMLHttpRequest.prototype.send,
          XSH = XMLHttpRequest.prototype.setRequestHeader;
      XMLHttpRequest.prototype.open = function (m, u) {
        this.__mwaM = m; this.__mwaU = u; this.__mwaH = {};
        return XO.apply(this, arguments);
      };
      XMLHttpRequest.prototype.setRequestHeader = function (k, v) {
        try { this.__mwaH[k] = v; } catch (e) {}
        return XSH.apply(this, arguments);
      };
      XMLHttpRequest.prototype.send = function (body) {
        var self = this, t0 = now();
        try {
          self.addEventListener('load', function () {
            var res = '';
            try {
              res = (self.responseType === '' || self.responseType === 'text')
                ? self.responseText : '[' + self.responseType + ']';
            } catch (e) { res = '[unreadable]'; }
            CAP({ k: 'xhr', t: now(), m: self.__mwaM, u: String(self.__mwaU), st: self.status,
                  ms: now() - t0, h: self.__mwaH,
                  req: body == null ? '' : String(body).slice(0, 4000),
                  res: String(res).slice(0, 8000) });
            try { tripBalance(self.__mwaU, res); } catch (e) {}
          });
          self.addEventListener('error', function () {
            CAP({ k: 'xhr', t: now(), m: self.__mwaM, u: String(self.__mwaU), st: -1, ms: now() - t0 });
          });
        } catch (e) {}
        return XS.apply(this, arguments);
      };
    } catch (e) {}
    try {
      var F = window.fetch;
      if (F) {
        window.fetch = function (input, init) {
          var u = (typeof input === 'string') ? input : (input && input.url);
          var body = (init && init.body) ? String(init.body).slice(0, 4000) : '';
          var hd = {};
          try {
            if (init && init.headers) {
              if (init.headers.forEach) init.headers.forEach(function (v, k) { hd[k] = v; });
              else hd = init.headers;
            }
          } catch (e) {}
          var t0 = now(), p = F.apply(this, arguments);
          try {
            p.then(function (r) {
              try {
                r.clone().text().then(function (t) {
                  CAP({ k: 'fetch', t: now(), u: String(u), st: r.status, ms: now() - t0,
                        h: hd, req: body, res: String(t).slice(0, 8000) });
                  try { tripBalance(u, t); } catch (e) {}
                }, function () {});
              } catch (e) {}
            }, function () { CAP({ k: 'fetch', t: now(), u: String(u), st: -1, ms: now() - t0 }); });
          } catch (e) {}
          return p;
        };
      }
    } catch (e) {}
  }

  // 调试：把页面结构丢给 Java 落盘，供外部核对真实 DOM
  function DUMP(tag) {
    try {
      if (!window.mwAuto || !window.mwAuto.dump) return;
      var out = ['==== ' + tag + ' ' + new Date().toISOString() + ' path=' + location.pathname + ' ===='];
      try { out.push('UA: ' + navigator.userAgent); } catch (e) {}
      try {
        var ls = [], i2;
        for (i2 = 0; i2 < localStorage.length; i2++) ls.push(localStorage.key(i2) + '=' + String(localStorage.getItem(localStorage.key(i2))).slice(0, 60));
        out.push('LS: ' + ls.join(' | '));
        var ss = [];
        for (i2 = 0; i2 < sessionStorage.length; i2++) { var k3 = sessionStorage.key(i2); if (k3.indexOf('__MWA') !== 0) ss.push(k3 + '=' + String(sessionStorage.getItem(k3)).slice(0, 40)); }
        out.push('SS: ' + ss.join(' | '));
      } catch (e) {}
      try {
        var wk = [];
        for (var k4 in window) { if (/mipay|^mi[A-Z]|jr|wallet|native|bridge|jsbridge/i.test(k4)) wk.push(k4); }
        out.push('WIN: ' + wk.slice(0, 60).join(','));
      } catch (e) {}
      out.push('BODY: ' + bodyText().slice(0, 1500));
      var nodes = Array.prototype.slice.call(document.querySelectorAll('*'));
      var lines = [];
      for (var i = 0; i < nodes.length && lines.length < 160; i++) {
        var el = nodes[i];
        var t = txt(el);
        if (!t || t.length > 40) continue;
        if (!visible(el)) continue;
        var r = el.getBoundingClientRect();
        var cls = (el.className && typeof el.className === 'string') ? el.className.slice(0, 60) : '';
        if (!cls && el.tagName !== 'BUTTON' && el.tagName !== 'A') continue;
        lines.push(el.tagName + '.' + cls + ' "' + t + '" y=' + Math.round(r.top) + ' x=' + Math.round(r.left) + ' ' + Math.round(r.width) + 'x' + Math.round(r.height));
      }
      out.push(lines.join('\n'));
      window.mwAuto.dump(out.join('\n'));
    } catch (e) {}
  }

  // ---------------- 工具 ----------------
  // 真实触摸点击：激励视频这类按钮只认真手势（isTrusted），合成 click 会被忽略
  function tapNative(el) {
    try {
      var r = el.getBoundingClientRect();
      var x = r.left + r.width / 2, y = r.top + r.height / 2;
      if (window.mwAuto && window.mwAuto.tap) { window.mwAuto.tap(x, y); L('native tap request ' + Math.round(x) + ',' + Math.round(y)); }
    } catch (e) {}
  }

  function bodyText() {
    try { return String((document.body && document.body.innerText) || '').replace(/[\s\u00a0]+/g, ' ').trim(); }
    catch (e) { return ''; }
  }
  function q(sel) { try { return document.querySelector(sel); } catch (e) { return null; } }
  function qa(sel) {
    try { return Array.prototype.slice.call(document.querySelectorAll(sel)); } catch (e) { return []; }
  }
  function txt(el) { try { return String((el.innerText || el.textContent || '')).replace(/[\s\u00a0]+/g, ' ').trim(); } catch (e) { return ''; } }
  function visible(el) {
    try {
      if (!el) return false;
      var r = el.getBoundingClientRect();
      if (r.width < 8 || r.height < 8) return false;
      var s = getComputedStyle(el);
      return s.display !== 'none' && s.visibility !== 'hidden' && Number(s.opacity || 1) > 0.05;
    } catch (e) { return false; }
  }
  function click(el) {
    try {
      var r = el.getBoundingClientRect();
      var x = r.left + r.width / 2, y = r.top + r.height / 2;
      ['pointerdown', 'mousedown', 'pointerup', 'mouseup', 'click'].forEach(function (t) {
        try {
          var ev = (t.indexOf('pointer') === 0)
            ? new PointerEvent(t, { bubbles: true, cancelable: true, clientX: x, clientY: y, pointerType: 'touch' })
            : new MouseEvent(t, { bubbles: true, cancelable: true, clientX: x, clientY: y, view: window });
          el.dispatchEvent(ev);
        } catch (e) {}
      });
      if (typeof el.click === 'function') el.click();
      return true;
    } catch (e) { return false; }
  }

  // 按文案找「最内层的小按钮」。比固定选择器稳，文案微调也能命中。
  // 隐藏 WebView 里布局可能不全，严格匹配失败时退回宽松匹配。
  function findTextButton(re, excludeSel) {
    var all;
    try { all = document.querySelectorAll('button,a,div,span,p,i'); } catch (e) { return null; }
    var exact = null, loose = null;
    for (var i = 0; i < all.length && i < 4000; i++) {
      var el = all[i], t = txt(el);
      if (!t || t.length > 20 || !re.test(t)) continue;
      if (excludeSel) { try { if (el.closest(excludeSel)) continue; } catch (e) {} }
      var r = el.getBoundingClientRect();
      var a = (r.width || 1) * (r.height || 1);
      if (!loose || a < loose.a) loose = { el: el, a: a, t: t };
      if (!visible(el)) continue;
      if (!exact || a < exact.a) exact = { el: el, a: a, t: t };
    }
    return exact || loose;
  }

  function hrefKey() {
    try { return location.pathname + location.search; } catch (e) { return ''; }
  }

  // 黑名单：不安全 / 需要下载安装 / 花钱 / 拉人头
  var BLOCK = /下载|安装|借款|借钱|办卡|信用卡|理财|基金|保险|充值|支付|付款|开通|邀请|分享|扫码|授权登录|注册|实名|贷款|分期/;

  // ---------------- 状态机 ----------------
  // 跨页跳转（浏览任务）会重建 JS 上下文，状态存 sessionStorage 续命。
  var S = window.__MWA;
  if (!S) {
    var saved = null;
    try { saved = JSON.parse(sessionStorage.getItem('__MWA_S') || 'null'); } catch (e) {}
    S = window.__MWA = saved || {};
    if (!saved) {
      S.phase = 'wait'; S.t0 = now(); S.tick = 0; S.tries = 0;
      S.videoDone = false; S.taskClicked = {}; S.actions = 0; S.done = false;
      S.deadline = now() + 6 * 60 * 1000; S.lastLog = '';
      L('agent start');
    } else {
      S.tick = 0; S.done = false;
      S.deadline = now() + 6 * 60 * 1000;
      L('agent resume @ ' + S.phase + ' (rounds=' + (S.rounds || 0) + ')');
    }
  }

  function saveS() {
    try {
      sessionStorage.setItem('__MWA_S', JSON.stringify({
        phase: S.phase, t0: S.t0, tries: S.tries, videoDone: S.videoDone,
        taskClicked: S.taskClicked, actions: S.actions, deadline: S.deadline,
        rounds: S.rounds, lastBtnText: S.lastBtnText, videoAt: S.videoAt,
        taskAt: S.taskAt, browseAt: S.browseAt, browseFrom: S.browseFrom,
        backTries: S.backTries, taskList: S.taskList, reapTry: S.reapTry,
        reapSkip: S.reapSkip, lastLog: S.lastLog,
        fbAt: S.fbAt, fbTries: S.fbTries, tapAt: S.tapAt, claim: S.claim, claimH: S.claimH,
        offPage: S.offPage, riskReported: S.riskReported,
        balFirst: S.balFirst, balLast: S.balLast
      }));
    } catch (e) {}
  }

  function setPhase(p, why) {
    if (S.phase === p) return;
    S.phase = p;
    S.tries = 0;
    L('phase -> ' + p + (why ? ' (' + why + ')' : ''));
    saveS();
  }
  function say(m) { if (m !== S.lastLog) { S.lastLog = m; P(m); L('progress ' + m); saveS(); } }
  function finish(r, d) {
    if (S.done) return;
    S.done = true;
    L('finish ' + r + ' | ' + d);
    if (S.claimH > 0) CLAIMNUM(S.claimH);
    try { sessionStorage.removeItem('__MWA_S'); } catch (e) {}
    DONE(r, d);
  }

  // ---------------- 开奖 / 收割奖励 ----------------
  // 返回 true 表示本轮动作被它占用，主线本 tick 不再推进。
  function reap() {
    S.reapTry = S.reapTry || {}; S.reapSkip = S.reapSkip || {};
    var cands = [
      { tag: 'open', re: /^(开|開)$/, ex: null, label: '点开奖弹窗' },
      { tag: 'claim', re: /^(领取|可领取|点击领取|立即领取|领取奖励)$/,
        ex: '.ad-btn-wrap,.center-btn,.task-list-entry', label: '领取奖励' }
    ];
    for (var c = 0; c < cands.length; c++) {
      var cd = cands[c];
      var f = findTextButton(cd.re, cd.ex);
      if (!f) continue;
      var key = cd.tag + '|' + f.t + '|' + Math.round(f.el.getBoundingClientRect().top / 10);
      if (S.reapSkip[key]) continue;
      S.reapTry[key] = (S.reapTry[key] || 0) + 1;
      if (S.reapTry[key] > 3) {
        S.reapSkip[key] = 1;
        L('reap give up ' + key);
        continue;
      }
      click(f.el);
      tapNative(f.el);
      S.actions++;
      L('reap ' + key + ' #' + S.reapTry[key]);
      say(cd.label + '：' + f.t);
      saveS();
      return true;
    }
    return false;
  }

  // 点完「点击领会员」常常先弹一个小窗，里面才是真正能领的「手动领会员」，
  // 点它才直接弹红包。不点这个，页面就一直停在小窗上，最后判成“没广告”。
  function manualClaim() {
    var t = now();
    if (S.manualAt && t - S.manualAt < 2500) return true;   // 点完给页面一点反应时间
    if ((S.manualTries || 0) > 6) return false;
    var f = findTextButton(/^(手动领会员|手动领取|手动领|立即领取|立即领会员|直接领取|领取会员时长)$/, null);
    if (!f) return false;
    S.manualTries = (S.manualTries || 0) + 1;
    S.manualAt = t;
    L('manual claim: "' + f.t + '" #' + S.manualTries);
    say('点「' + f.t + '」');
    click(f.el);
    tapNative(f.el);
    S.actions++;
    saveS();
    return true;
  }

  // 大红包「领取奖励」弹窗：開字是图片，DOM 里没有文字，只能按区域点
  function openRedPacket() {
    var pop = q('.popup-main') || q('.popup-wrap');
    if (!pop || !visible(pop)) return false;
    if (!/领取/.test(txt(pop))) return false;
    if (!S.dumpRP) { S.dumpRP = 1; DUMP('REDPACKET'); }
    var t = now();
    if (S.rpAt && t - S.rpAt < 3500) {           // 开奖动画播完再读数字
      var bt = q('.back-time');
      if (bt) {
        var v = txt(bt);
        if (v && !/^0\s*小时$/.test(v)) {
          S.claim = v;
          var hh = toHours(v);
          if (hh > 0) S.claimH = hh;
          saveS();
        }
      }
      return true;
    }
    if ((S.rpCount || 0) > 10) return false;
    var b = findTextButton(/^(開|开)$/, null);
    if (b) {
      S.rpAt = t; S.rpCount = (S.rpCount || 0) + 1;
      click(b.el); tapNative(b.el); L('red packet text 開'); saveS(); say('开红包');
      return true;
    }
    var r = pop.getBoundingClientRect();
    var pts = [[0.5, 0.45], [0.5, 0.36], [0.5, 0.55], [0.5, 0.28]];
    var n = S.rpCount || 0;
    var px = r.left + r.width * pts[n % pts.length][0];
    var py = r.top + r.height * pts[n % pts.length][1];
    var el = null;
    try { el = document.elementFromPoint(px, py); } catch (e) {}
    if (!el) return false;
    S.rpAt = t; S.rpCount = n + 1;
    L('red packet tap ' + Math.round(px) + ',' + Math.round(py) + ' <' + el.tagName + '.' + (el.className || '') + '>');
    click(el); try { if (window.mwAuto && window.mwAuto.tap) window.mwAuto.tap(px, py); } catch (e) {} saveS(); say('开红包');
    return true;
  }

  // 关掉挡路的浮层（避开活动页主按钮、避开领取奖励弹窗）
  function closeNoise() {
    var pop = q('.popup-main');
    if (pop && visible(pop) && /领取/.test(txt(pop))) return false;
    var c = findTextButton(/^(关闭|我知道了|开心收下|放弃|跳过)$/, '.ad-btn-wrap,.center-btn,.task-list-entry');
    if (c) { click(c.el); L('close noise: ' + c.t); return true; }
    var icons = qa('[class*="close"],[class*="Close"]');
    for (var i = 0; i < icons.length; i++) {
      if (!visible(icons[i])) continue;
      var r = icons[i].getBoundingClientRect();
      if (r.width > 8 && r.width < 80) { click(icons[i]); L('close icon'); return true; }
    }
    return false;
  }

  // 浏览页里模拟真人下滑
  function scrollSim() {
    try {
      var h = document.documentElement.scrollHeight || 2000;
      var y = Math.floor(Math.random() * 260) + 120;
      window.scrollBy(0, y);
      if (window.scrollY > h - 1200) window.scrollTo(0, Math.floor(h * 0.2 + Math.random() * 400));
    } catch (e) {}
  }

  // ---------------- 主流程 ----------------
  S.tick++;
  if (S.tick % 10 === 0) L('hb tick=' + S.tick + ' phase=' + S.phase + ' p=' + (location.pathname || ''));
  if (S.done) return;
  if (now() > S.deadline) {
    finish('timeout', '跑得有点久，先收尾了');
    return;
  }

  var text = bodyText();
  if (!text || text.length < 40) return;                       // 页面还没渲染
  if (/加载中|精彩即将呈现/.test(text) && text.length < 200) return;

  var ready = /兑换会员|做任务|玩家视界|领会员/.test(text);
  if (!ready && S.phase === 'wait') return;

  // 只在本活动页干活；跳到记录页/榜单页/外部页一律不动（浏览阶段例外，它要自己回来）
  if (S.phase !== 'browse') {
    var path = '';
    try { path = location.pathname || ''; } catch (e) {}
    var onActivity = /\/mp\/activity\/videoActivity$/.test(path) || path === '/mp/activity/videoActivity'
            || /\/mp\/activity\/videoActivity\/noAdFallback/.test(path);
    if (!onActivity) {
      if (!S.offPage) { S.offPage = 1; L('off-activity page, idle: ' + path); }
      return;
    }
    S.offPage = 0;
  }

  if (S.phase === 'wait') { setPhase('check'); return; }

  // 从通知点进来时，直接停在「兑换会员」区
  if (!S.exChk && /mwaExchange=1/.test(location.search)) {
    var eb = q('.exchange-btn');
    if (eb) {
      S.exChk = 1;
      click(eb);
      L('open exchange area');
      say('已打开兑换会员');
      saveS();
      return;
    }
  }

  // 风控拦截：页面直接拒绝服务，再点也没用，立刻收尾并说清原因
  if (/钱包版本过低|账号或设备存在异常/.test(text) && !/看10秒|去领取|领会员/.test(text)) {
    if (!S.riskReported) {
      S.riskReported = 1;
      L('RISK blocked by page | text=' + String(text || '').replace(/\s+/g, ' ').slice(0, 200));
      finish('fail', '被活动页拦住了（页面提示要升级钱包或账号异常），这一轮没做成');
    }
    return;
  }

  // 开奖 / 领奖优先级最高，任何阶段先处理
  if (openRedPacket()) return;
  if (manualClaim()) return;
  if (S.phase !== 'browse' && reap()) return;

  // 兜底浏览页（没有广告时官方给的「浏览本页面10秒领 1~6 小时」页面）：
  // 停留够 10 秒再回活动页，奖励会在活动页弹出「开」
  try {
    if ((location.pathname || '').indexOf('noAdFallback') >= 0) {
      var fbSaved = 0;
      try { fbSaved = parseFloat(localStorage.getItem('__MWA_FB') || '0') || 0; } catch (e) {}
      var fbBase = Math.max(S.fbAt || 0, fbSaved) || now();
      if (fbBase > now()) fbBase = now();
      S.fbAt = fbBase;
      if (!fbSaved) { try { localStorage.setItem('__MWA_FB', String(fbBase)); } catch (e) {} }
      var fbPassed = now() - fbBase;
      if (fbPassed < 13000) {
        if (S.tick % 5 === 0) L('fb stay ' + Math.round(fbPassed / 1000) + 's');
        scrollSim();
        return;
      }
      L('fallback page done (' + Math.round(fbPassed / 1000) + 's), back to activity');
      say('浏览完成，回活动页领时长');
      S.fbAt = 0;
      try { localStorage.removeItem('__MWA_FB'); } catch (e) {}
      saveS();
      location.href = 'https://m.jr.airstarfinance.net/mp/activity/videoActivity'
        + '?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true'
        + '&_statusBarHeight=127&mwaSilent=1';
      return;
    }
  } catch (e) {}

  // ---- 阶段 1：判断今日是否已领 + 多轮「再看X秒继续领会员」 ----
  if (S.phase === 'check') {
    var adBtn = q('.ad-btn-wrap') || q('.center-btn');
    var t1 = adBtn ? txt(adBtn) : '';
    var dis = adBtn && (adBtn.className || '').indexOf('disabled') >= 0;
    L('check ad-btn="' + t1 + '" disabled=' + dis + ' round=' + (S.rounds || 0));
    if (!S.dumpCheck) { S.dumpCheck = 1; DUMP('CHECK r' + (S.rounds || 0)); }

    // 终态：今日已领满（按钮变「开提醒」，或页面写明不漏领 / 今日会员已领取）
    if (/开提醒|会员不漏领|今日会员已领取/.test(t1) || /开提醒|今日会员已领取/.test(text)) {
      S.videoDone = true;
      say('今天的会员时长已经领好了');
      var grew0 = (S.balFirst != null && S.balLast != null && S.balLast > S.balFirst)
          ? Math.round((S.balLast - S.balFirst) * 24 * 10) / 10 : 0;
      finish('ok', grew0 > 0
        ? '今天领到 ' + grew0 + ' 小时会员时长，明天这个点再来'
        : '今天的会员时长已经领好了（页面显示今日已领取），明天这个点再来');
      return;
    }
    if (/今日会员已领取|明天再来|做任务 ?领时长/.test(text) && !/再看|继续领会员/.test(t1)) {
      S.videoDone = true;
      say('今日会员时长已领满');
      setPhase('tasks', 'video done');
      return;
    }

    var target = null, targetTx = '';
    if (adBtn && !dis && /领|看|秒|视频/.test(t1) && !/开提醒|下载|邀请/.test(t1)) {
      target = adBtn; targetTx = t1;
    }
    if (!target) {
      // 视频页/弹层里的「再看10秒继续领会员」「点击领会员」
      var again = findTextButton(/^(再看\d+秒.*|继续领会员|看\d+秒.*领.*|点击领会员|立即领会员|去领会员)$/,
        '.task-list-entry');
      if (again) { target = again.el; targetTx = again.t; }
    }
    if (!target) {
      // 浏览完 10 秒后按钮会变成「领取 / 立即领取」，这一下就是领时长的关键
      var got = findTextButton(/^(领取|可领取|点击领取|立即领取|领取奖励|领时长|领取会员时长)$/,
        '.ad-btn-wrap,.center-btn,.task-list-entry');
      if (got) { target = got.el; targetTx = got.t; }
    }

    if (target) {
      var tNow2 = now();
      // 领够几轮就收，别一直空转
      if ((S.rounds || 0) >= 6) {
        S.videoDone = true;
        say('领了几轮，收尾');
        setPhase('tasks', 'round limit');
        return;
      }
      // 文案变了，说明上一下点有效，重新排队
      if (S.tapTx && targetTx !== S.tapTx) { S.tapAt = 0; S.tapTx = ''; }
      if (!S.tapAt) {
        S.tapAt = tNow2;
        S.tapTx = targetTx;
        S.rounds = (S.rounds || 0) + 1;
        S.manualTries = 0;
        L('tap "' + targetTx + '" r' + S.rounds);
        say('点「' + String(targetTx).slice(0, 10) + '」');
        click(target);
        tapNative(target);
        S.actions++;
        saveS();
        return;
      }
      // 原生页（广告页 / 官方浏览页）盖在上面时别打断，等它自己回来
      try {
        if (document.visibilityState && document.visibilityState !== 'visible') {
          if (S.tick % 5 === 0) L('native page on top, waiting');
          return;
        }
      } catch (e) {}
      if (tNow2 - S.tapAt < 13000) {
        if (S.tick % 5 === 0) L('wait after tap ' + Math.round((tNow2 - S.tapAt) / 1000) + 's');
        return;
      }
      // 点了 9 秒页面没任何变化：走官方兜底浏览页（浏览 10 秒领 1~6 小时），回来再点领取
      S.tapAt = 0; S.tapTx = '';
      if ((S.fbTries || 0) < 2) {
        S.fbTries = (S.fbTries || 0) + 1;
        S.fbAt = tNow2;
        try { localStorage.setItem('__MWA_FB', String(S.fbAt)); } catch (e) {}
        saveS();
        L('goto noAdFallback try#' + S.fbTries);
        say('进入浏览领时长页面');
        location.href = 'https://m.jr.airstarfinance.net/mp/activity/videoActivity/noAdFallback'
          + '?_transparentNaviBar=true&_noDarkMode=true&_darkBg=true&_actionBarColor=000000'
          + '&from=GamerAether_adtask&_statusBarHeight=127&mwaSilent=1';
        return;
      }
      S.videoDone = true;
      say('入口点了没反应，转任务');
      setPhase('tasks', 'no change');
      return;
    }

    if (S.tries++ < 6) return;
    S.videoDone = true;
    say('今天已经没有可领的入口了');
    setPhase('tasks', 'no entry');
    return;
  }

  // ---- 阶段 2：等激励视频 / 广告播放完 ----
  if (S.phase === 'video') {
    var passed = now() - (S.videoAt || now());
    if (!S.dumpVideo && passed > 3500) { S.dumpVideo = 1; DUMP('VIDEO r' + (S.rounds || 0)); }
    if (passed < 16000) {              // 播放中：只做开奖，绝不关任何东西，避免打断激励广告
      reap();
      return;
    }
    if (/做任务 ?领时长|今日会员已领取/.test(bodyText())) {
      S.videoDone = true;
      say('今日时长已到账');
      setPhase('tasks', 'claimed');
      return;
    }
    // 回 check 继续判定下一轮（「再看10秒继续领会员」就在这里被接上）
    setPhase('check', 'video round done');
    return;
  }

  // ---- 阶段 3：展开任务面板 ----
  if (S.phase === 'tasks') {
    if (S.tries++ === 0) {
      var opened = false;
      // 优先用文案「去领取」，且必须处在「做任务 / 加速领」的卡片里，
      // 避免误点「我的会员时长」这类跳到记录页的入口。
      var go = findTextButton(/^去领取$/, null);
      if (go) {
        var okCtx = false, pNode = go.el.parentNode;
        for (var gi = 0; gi < 4 && pNode; gi++) {
          if (/做任务|加速领/.test(txt(pNode))) { okCtx = true; break; }
          pNode = pNode.parentNode;
        }
        L('entry 去领取 ctx=' + okCtx + ' top=' + Math.round(go.el.getBoundingClientRect().top));
        if (okCtx) {
          try { go.el.scrollIntoView({ block: 'center' }); } catch (e) {}
          click(go.el); S.actions++; opened = true; L('open task panel (去领取)');
        }
      }
      if (!opened) {
        var lte = q('.task-list-entry');
        if (lte && /做任务|加速领/.test(txt(lte))) {
          click(lte); S.actions++; opened = true; L('open task panel (.task-list-entry)');
        }
      }
      if (!opened) L('no task entry found');
    }
    if (S.tries < 4) return;
    setPhase('scan');
    return;
  }

  // ---- 阶段 4：扫描并执行安全任务 ----
  if (S.phase === 'scan') {
    var items = qa('.item-cont');
    if (!items.length) items = qa('.task-item,.task-cont,.item-wrap');
    // 只留真正带「去下载/去完成」按钮的任务卡片，排除换肤区这类同名容器
    items = items.filter(function (x) {
      try {
        if (x.querySelector('.item-btn')) return true;
      } catch (e) {}
      return /去下载|去完成|去浏览|去查看|逛一逛/.test(txt(x));
    });

    // 任务面板可能需要几秒渲染，先等
    if (!items.length) {
      if (S.tries === 0) {
        L('scan wait: panel not ready, snippet=' + text.slice(0, 140));
        saveS();
      }
      if (S.tries === 2 && !S.dumpScan) { S.dumpScan = 1; DUMP('SCAN'); }
      if (S.tries++ < 7) return;
    }

    var picked = null, pickedTx = '', isBrowse = false;

    for (var j = 0; j < items.length; j++) {
      var it = items[j], t = txt(it);
      if (!t || S.taskClicked[t]) continue;
      var btn = it.querySelector('.item-btn');
      if (!btn) continue;
      if (BLOCK.test(t) || BLOCK.test(txt(btn))) {
        S.taskClicked[t] = 1;
        L('skip blocked: ' + t.slice(0, 40));
        continue;
      }
      picked = it; pickedTx = t; break;
    }

    if (!picked) {
      // 页面上散落的浏览类按钮（去浏览 / 去查看 / 逛一逛）
      var b = findTextButton(/^(去浏览|去查看|逛一逛|去逛逛|立即浏览)$/,
        '.ad-btn-wrap,.center-btn,.task-list-entry');
      if (b) {
        var ctx = '';
        try { var p = b.el.parentNode; for (var k2 = 0; k2 < 3 && p; k2++) { ctx += ' ' + txt(p); p = p.parentNode; } } catch (e) {}
        var bkey = 'browse|' + b.t + '|' + ctx.slice(0, 40);
        if (S.taskClicked[bkey] || BLOCK.test(ctx)) {
          L('skip browse: ' + b.t);
        } else {
          picked = b.el; pickedTx = b.t; isBrowse = true;
          S.taskKey = bkey;
        }
      }
    }

    if (!picked) {
      // 任务全是下载/邀请：试着点「换一个」，可能刷出浏览、看视频类的
      if ((S.swapTries || 0) < 3 && items.length && !(S.swapAt && now() - S.swapAt < 4000)) {
        var sw = findTextButton(/^换一个$/, null);
        if (sw) {
          S.swapTries = (S.swapTries || 0) + 1;
          S.swapAt = now();
          click(sw.el); L('task swap #' + S.swapTries); say('换一个任务看看');
          S.tries = 0; saveS(); return;
        }
      }
      L('scan end: items=' + items.length + ' snippet=' + text.slice(0, 160));
      say('剩下的任务都不适合自动做');
      var gotHours = S.claim || 0;
      if (!gotHours && S.balFirst != null && S.balLast != null && S.balLast > S.balFirst) {
        gotHours = Math.round((S.balLast - S.balFirst) * 24 * 10) / 10;
      }
      if (gotHours > 0) {
        finish('ok', '今天领到 ' + gotHours + ' 会员时长，剩下的任务都是下载或邀请好友，已跳过');
      } else {
        finish('fail', '今天活动页没放出广告（页面自己提示广告没匹配到），这一轮没领到，明天再试');
      }
      return;
    }

    if (isBrowse) {
      S.taskClicked[S.taskKey] = 1;
      S.browseFrom = hrefKey();
      S.browseAt = now();
      S.backTries = 0;
      say('浏览任务：' + pickedTx);
      click(picked); S.actions++;
      setPhase('browse');
      saveS();
      return;
    }

    say('执行任务：' + pickedTx.slice(0, 30));
    S.taskClicked[pickedTx] = 1;
    click(picked.querySelector('.item-btn'));
    S.actions++;
    S.taskAt = now();
    setPhase('taskwait');
    return;
  }

  // ---- 阶段 5：浏览任务停留 15 秒后回活动页 ----
  if (S.phase === 'browse') {
    var el2 = now() - (S.browseAt || now());
    if (el2 < 15000) { scrollSim(); return; }

    if (hrefKey() !== (S.browseFrom || '')) {
      S.backTries = (S.backTries || 0) + 1;
      if (S.backTries <= 3) {
        L('browse back #' + S.backTries);
        try { history.back(); } catch (e) {}
        saveS();
        return;
      }
      try {
        if (S.browseFrom) location.replace(S.browseFrom + (S.browseFrom.indexOf('?') >= 0 ? '&' : '?') + 'mwaSilent=1');
      } catch (e) {}
      S.backTries = 0;
      return;
    }
    S.backTries = 0;
    L('browse done, back to scan');
    setPhase('scan');
    return;
  }

  // ---- 阶段 6：等任务完成 ----
  if (S.phase === 'taskwait') {
    if (now() - (S.taskAt || now()) < 45000) { closeNoise(); return; }
    L('task wait over, back to scan');
    setPhase('scan');
    return;
  }
})();