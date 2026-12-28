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

  // ---------------- 记住「不跳转直连」要用的原料 ----------------
  // 1) window.__MWA_QURL：钱包自己发的一条 generalActivity 请求 URL（带完整公共参数），
  //    后面自己拼 clickTask / completeTask / luckDraw 时拿它当模板。
  // 2) window.__MWA_TASK：getTask / getTaskList 里「浏览组」任务当前的 browsTaskId / browsClickUrlId。
  function noteNet(u, res) {
    try {
      u = String(u || '');
      if (u.indexOf('generalActivity/') < 0) return;
      if (u.indexOf('tid=') > 0 && u.indexOf('oaid=') > 0 && u.indexOf('device=') > 0 && u.indexOf('appLimit=') > 0) {
        window.__MWA_QURL = u;
      }
      if (res && /generalActivity\/getTask(List)?\?/.test(u)) {
        var j = JSON.parse(res), v = j && j.value;
        var list = v && (v.taskInfoList || (v.taskInfo ? [v.taskInfo] : null));
        if (list && list.length) {
          for (var i = 0; i < list.length; i++) {
            var t = list[i], g = t && t.generalActivityUrlInfo;
            if (!g || g.id == null || !g.browsClickUrlId) continue;
            window.__MWA_TASK = {
              taskId: t.taskId, taskCode: t.taskCode,
              browsTaskId: String(g.id), browsClickUrlId: String(g.browsClickUrlId),
              name: g.taskUrlName || '', url: g.taskUrl || ''
            };
            break;
          }
        }
      }
    } catch (e) {}
  }

  // ---------------- 不跳转直连完成「看X秒 领会员」 ----------------
  // 官方流程其实是三个接口：clickTask（点了）→ 等 ≥10 秒 → completeTask（返回 userTaskId）→ luckDraw（发奖）。
  // 中间「跳去小红书/抖音浏览 10 秒」只是页面配合做的动作，接口不校验；
  // 所以不点按钮（不触发 MIUI 跳转确认窗，也不用目标 App 已安装），自己按同样格式发这三个 GET。
  var DC_CLICK_KEYS = ['tid','device','appLimit','activityCode','taskId','taskCode','app','oaid','regId','versionCode','versionName','sdk','release','isNfcPhone','channel','deviceType','system','visitEnvironment','userExtra','newBrowsTask','browsTaskId','browsClickUrlId','_deviceInfos'];
  var DC_DONE_KEYS = ['tid','activityCode','app','oaid','regId','versionCode','versionName','sdk','release','isNfcPhone','channel','deviceType','system','visitEnvironment','userExtra','taskId','taskCode','browsTaskId','browsClickUrlId','clickEntryType','adInfoId','triggerId','festivalStatus','isTablet','componentStatus','_deviceInfos'];
  var DC_DRAW_KEYS = ['tid','imei','device','appLimit','activityCode','userTaskId','app','oaid','regId','versionCode','versionName','sdk','release','isNfcPhone','channel','deviceType','system','visitEnvironment','userExtra','_deviceInfos'];

  function dcQuery(kind, T, qurl, utid) {
    if (!qurl || qurl.indexOf('?') < 0) return '';
    var kv = {};
    (qurl.split('?')[1] || '').split('&').forEach(function (p) {
      var i = p.indexOf('=');
      if (i > 0) kv[p.substring(0, i)] = p.substring(i + 1);
    });
    if (!kv.tid || !kv.oaid || !kv.regId) return '';
    kv.imei = '';
    if (kind !== 'draw') {
      if (!T) return '';
      kv.taskId = String(T.taskId); kv.taskCode = T.taskCode;
      kv.browsTaskId = T.browsTaskId; kv.browsClickUrlId = T.browsClickUrlId;
      kv.clickEntryType = ''; kv.adInfoId = ''; kv.triggerId = '';
      kv.festivalStatus = '0'; kv.isTablet = 'false'; kv.componentStatus = '1';
      kv.newBrowsTask = 'true';
    }
    kv.userTaskId = utid || '';
    var keys = kind === 'click' ? DC_CLICK_KEYS : (kind === 'done' ? DC_DONE_KEYS : DC_DRAW_KEYS);
    var out = [];
    for (var i = 0; i < keys.length; i++) if (kv[keys[i]] != null) out.push(keys[i] + '=' + kv[keys[i]]);
    var name = kind === 'click' ? 'clickTask' : (kind === 'done' ? 'completeTask' : 'luckDraw');
    return '/mp/api/generalActivity/' + name + '?' + out.join('&');
  }

  function dcGet(url, cb) {
    var nm = url.indexOf('clickTask') > 0 ? 'clickTask' : (url.indexOf('completeTask') > 0 ? 'completeTask' : 'luckDraw');
    try {
      var x = new XMLHttpRequest();
      x.open('GET', url, true);
      x.setRequestHeader('Accept', 'application/json, text/plain, */*');
      x.onload = function () {
        var j = null; try { j = JSON.parse(x.responseText); } catch (e) {}
        L('直连 ' + nm + ' st=' + x.status + ' code=' + (j ? j.code : '?') + ' err=' + (j && j.error ? j.error : '')
          + (j && j.value != null ? ' val=' + String(typeof j.value === 'string' ? j.value : JSON.stringify(j.value)).slice(0, 60) : ''));
        try { cb(x.status, j); } catch (e) {}
      };
      x.onerror = function () { L('直连 ' + nm + ' 网络失败'); try { cb(-1, null); } catch (e) {} };
      x.send();
    } catch (e) { L('直连 ' + nm + ' 异常 ' + e); try { cb(-2, null); } catch (e2) {} }
  }

  // 返回 true 表示本拍由直连接管，主线不要再点按钮
  function directTick(targetTx) {
    var t = now();
    if (S.dcDead) return false;
    if (!/看\d+秒/.test(targetTx)) return false;
    var dc = S.dc;
    if (!dc || !dc.st) { dc = S.dc = { st: 'ready', at: t }; }

    if (dc.st === 'won') {
      // 上一轮直连领完了：页面刷新后若又冒出「看X秒」，说明还有下一轮机会，重新走一遍
      if (t - dc.at < 5000) return true;
      L('直连：又出现「' + targetTx + '」，还有机会，再来一轮');
      dc.st = 'ready'; dc.at = t; dc.utid = ''; saveS();
    }

    if (dc.st === 'ready') {
      var T = window.__MWA_TASK, Q = window.__MWA_QURL;
      if (!T || !Q) {
        if (t - (dc.at || t) > 20000) { L('直连：拿不到任务/公共参数，改回点按钮'); S.dcDead = 1; saveS(); return false; }
        if (S.tick % 5 === 0) L('直连：等参数 task=' + (!!T) + ' q=' + (!!Q));
        return true;
      }
      var u = dcQuery('click', T, Q);
      if (!u) { L('直连：拼不出 clickTask 参数，改回点按钮'); S.dcDead = 1; saveS(); return false; }
      dc.st = 'clicking'; dc.at = t; saveS();
      L('直连：clickTask taskId=' + T.taskId + ' ' + T.taskCode + ' browsTaskId=' + T.browsTaskId + ' urlId=' + T.browsClickUrlId + ' (' + T.name + ')');
      say('不跳转，直接做任务');
      dcGet(u, function (st, j) {
        if (j && j.code === 0) { dc.st = 'wait'; dc.at = now(); L('直连：clickTask 成功，等 12 秒'); }
        else if ((S.grewTotal || 0) > 0) {
          dc.st = 'dead'; S.dcDead = 1;
          L('直连：clickTask 没成功，但今天已经领到过了，收尾');
          finish('ok', '今天领到 ' + (Math.round(S.grewTotal * 10) / 10) + ' 小时会员时长，明天这个点再来');
        } else { dc.st = 'dead'; S.dcDead = 1; L('直连：clickTask 没成功，改回点按钮'); }
        saveS();
      });
      return true;
    }
    if (dc.st === 'clicking') { if (t - dc.at > 15000) { dc.st = 'dead'; S.dcDead = 1; saveS(); } return true; }
    if (dc.st === 'wait') {
      if (t - dc.at < 12000) { if (S.tick % 5 === 0) L('直连：等 ' + Math.round((t - dc.at) / 1000) + 's 再 completeTask'); return true; }
      var u2 = dcQuery('done', window.__MWA_TASK, window.__MWA_QURL);
      if (!u2) { S.dcDead = 1; saveS(); return false; }
      dc.st = 'completing'; dc.at = t; saveS();
      L('直连：completeTask');
      dcGet(u2, function (st, j) {
        if (j && j.code === 0 && j.value != null) {
          dc.st = 'drawing'; dc.at = now(); dc.utid = String(j.value); saveS();
          L('直连：completeTask 成功 userTaskId=' + dc.utid + '，接着 luckDraw 发奖');
          var u3 = dcQuery('draw', null, window.__MWA_QURL, dc.utid);
          if (!u3) { S.dcDead = 1; L('直连：拼不出 luckDraw'); saveS(); return; }
          dcGet(u3, function (st3, j3) {
            if (j3 && j3.code === 0) {
              var pi = (j3.value && j3.value.prizeInfo) || {};
              dc.st = 'won'; dc.at = now();
              var hh = toHours(pi.prizeName || '');
              L('直连：luckDraw 成功 prize=' + (pi.prizeName || '') + ' desc=' + (pi.prizeDesc || '') + ' amount=' + pi.amount + ' -> ' + hh + 'h');
              if (hh > 0) {
                S.claimH = hh; S.claim = String(pi.prizeName || '');
                S.grewTotal = Math.round(((S.grewTotal || 0) + hh) * 10) / 10;
                try { CLAIMNUM(S.grewTotal); } catch (e) {}
              }
              S.coolUntil = now() + 20000; S.wantReload = 1; S.reloadAt = now() + 2500;
              saveS();
            } else {
              dc.st = 'dead'; S.dcDead = 1; L('直连：luckDraw 失败 ' + (j3 ? j3.code + ' ' + j3.error : ''));
              saveS();
            }
          });
        } else { dc.st = 'dead'; S.dcDead = 1; L('直连：completeTask 失败 ' + (j ? j.code + ' ' + j.error : '')); saveS(); }
      });
      return true;
    }
    if (dc.st === 'completing') { if (t - dc.at > 15000) { dc.st = 'dead'; S.dcDead = 1; saveS(); } return true; }
    if (dc.st === 'drawing') { if (t - dc.at > 15000) { dc.st = 'dead'; S.dcDead = 1; saveS(); } return true; }
    return false;
  }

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
            try { noteNet(self.__mwaU, res); } catch (e) {}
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
                  try { noteNet(u, t); } catch (e) {}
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
  function tapNative(el, dx, dy) {
    if (remindEl(el)) { L('skip 提醒元素 tap'); return; }
    try {
      var r = el.getBoundingClientRect();
      var x = r.left + r.width / 2 + (dx || 0), y = r.top + r.height / 2 + (dy || 0);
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
  // 「开提醒」这类跟提醒有关的东西一律不碰：不管哪段逻辑选中了它，这里直接拦下
  function remindEl(el) {
    try { return !!el && /提醒/.test(txt(el)); } catch (e) { return false; }
  }
  function click(el) {
    if (remindEl(el)) { L('skip 提醒元素'); return false; }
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

  // 活动页主按钮在 DOM 里有多份模板副本（有的在视口外 y=-462 / 有的隐藏），
  // querySelector 拿到的经常不是屏幕上那个，点到屏幕外自然毫无反应。
  // 这里只挑被浏览器认为可见、且完整落在当前视口里的那一份。
  function pickBtn(allowRemind) {
    var list = qa('.ad-btn-wrap,.center-btn');
    var vh = window.innerHeight || 800;
    var best = null, bestScore = -1;
    for (var i = 0; i < list.length; i++) {
      var el = list[i];
      if (!visible(el)) continue;
      var r = el.getBoundingClientRect();
      if (r.width < 60 || r.height < 20) continue;
      if (r.top < -4 || r.bottom > vh + 4) continue;      // 必须整个在视口里
      var t = txt(el);
      if (t.length > 30) continue;
      if (!allowRemind && /提醒/.test(t)) continue;   // 「开提醒」这类一律不碰（只读不算点）
      var sc = 1;
      if (/领会员|点击领|继续领|看\d+秒|领时长/.test(t)) sc += 10;
      if (/今日会员已领取/.test(t)) sc += 3;
      if (r.top > vh * 0.25) sc += 2;
      // .ad-btn-wrap 才是按钮本身；.center-btn 是外层容器，innerText 会把弹窗文字一起吞进来
      if ((el.className || '').indexOf('center-btn') >= 0) sc -= 4;
      if (t.length > 14) sc -= 4;
      if (sc > bestScore) { bestScore = sc; best = { el: el, t: t, r: r }; }
    }
    if (!best) {
      for (var j = 0; j < list.length; j++) {
        var e2 = list[j];
        if (!visible(e2)) continue;
        var r2 = e2.getBoundingClientRect();
        if (r2.width < 60) continue;
        var t2 = txt(e2);
        if (!t2 || t2.length > 30) continue;
        if (!allowRemind && /提醒/.test(t2)) continue;   // 兜底这里也不许碰提醒
        best = { el: e2, t: t2, r: r2 };
        break;
      }
    }
    return best;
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
      S.deadline = now() + 10 * 60 * 1000; S.lastLog = '';
      S.grewTotal = 0;
      L('agent start');
    } else {
      S.tick = 0; S.done = false;
      S.deadline = now() + 10 * 60 * 1000;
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
        tapTx: S.tapTx, tapN: S.tapN, manualTries: S.manualTries,
        offPage: S.offPage, riskReported: S.riskReported,
        balFirst: S.balFirst, balLast: S.balLast,
        grewTotal: S.grewTotal, coolUntil: S.coolUntil, doneSeenAt: S.doneSeenAt,
        offAt: S.offAt, wantReload: S.wantReload, reloadAt: S.reloadAt,
        dc: S.dc, dcDead: S.dcDead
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

  // 收尾：把这次实际领到的时长报上去（一轮里可能领了好几次，累加）
  function wrapUp(why) {
    S.videoDone = true;
    var grew = 0;
    if (S.grewTotal > 0) grew = Math.round(S.grewTotal * 10) / 10;
    else if (S.claimH > 0) grew = Math.round(S.claimH * 10) / 10;
    else if (S.balFirst != null && S.balLast != null && S.balLast > S.balFirst)
      grew = Math.round((S.balLast - S.balFirst) * 24 * 10) / 10;
    if (grew > 0) finish('ok', '今天领到 ' + grew + ' 小时会员时长，明天这个点再来');
    else finish('fail', '这一轮没领到（' + why + '），明天再试');
  }

  // ---------------- 开奖 / 收割奖励 ----------------
  // 返回 true 表示本轮动作被它占用，主线本 tick 不再推进。
  function reap() {
    S.reapTry = S.reapTry || {}; S.reapSkip = S.reapSkip || {};
    var cands = [
      { tag: 'open', re: /^(开|開)$/, ex: null, label: '点开奖弹窗' },
      { tag: 'claim', re: /^(领取|可领取|点击领取|立即领取|领取奖励)$/,
        ex: '.ad-btn-wrap,.center-btn,.task-list-entry,.popup-main,.mask-main,.popup-wrap', label: '领取奖励' }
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
  // 这个弹窗出现＝浏览任务已经做完了，只差把「開」点一下，别再跳任何网页。
  // 坑：同一套弹窗在 DOM 里有多份模板副本，querySelector 取到的常常是隐藏的那一份，
  // 于是屏幕上明明开着「领取奖励」，程序却判成"没有弹窗"。必须遍历全部节点，
  // 按「有尺寸 + 文字像领奖」来挑真正显示出来的那一个。
  function redPacketEl() {
    var list = qa('.popup-main,.popup-wrap,.mask-main');
    var best = null, bestA = 0;
    for (var i = 0; i < list.length; i++) {
      var e = list[i];
      var t = txt(e);
      if (!t || t.length > 90) continue;
      if (!/领取奖励|恭喜获得|视频会员时长|开红包/.test(t)) continue;
      var r = e.getBoundingClientRect();
      if (r.width < 100 || r.height < 100) continue;
      var a = r.width * r.height;
      if (a > bestA) { bestA = a; best = e; }
    }
    if (best) return best;
    // 兜底：这个弹窗是挂在主按钮 .center-btn 里面的，容器文字带上「领取奖励」就说明它开着
    var cbs = qa('.center-btn');
    for (var j = 0; j < cbs.length; j++) {
      var tt = txt(cbs[j]);
      if (!/领取奖励/.test(tt)) continue;
      var pops = [];
      try { pops = Array.prototype.slice.call(cbs[j].querySelectorAll('.popup-main,.popup-wrap')); } catch (e2) {}
      for (var k = 0; k < pops.length; k++) {
        var pr = pops[k].getBoundingClientRect();
        if (pr.width > 80 && pr.height > 80) return pops[k];
      }
      if (S.rpDiag !== 2) { S.rpDiag = 2; L('rp: center-btn 有「领取奖励」但弹窗节点没尺寸'); }
    }
    return null;
  }
  function redPacketOn() { return redPacketEl(); }

  function openRedPacket() {
    var pop = redPacketEl();
    if (!pop) {
      if (S.rpWhy !== 'off') { S.rpWhy = 'off'; L('rp: 没有开奖弹窗'); }
      return false;
    }
    var pt = txt(pop);
    if (!pt) { try { pt = String(pop.textContent || '').replace(/[\s\u00a0]+/g, ' ').trim(); } catch (e) {} }
    if (!/领取|获得|恭喜|会员时长|小时|天|開|开/.test(pt)) {
      if (S.rpWhy !== 'other') { S.rpWhy = 'other'; L('rp: other popup "' + pt.slice(0, 40) + '"'); }
      return false;
    }
    S.rpWhy = '';
    if (!S.dumpRP) {
      S.dumpRP = 1;
      DUMP('REDPACKET');
      // 把弹窗里每个节点的 class 和位置都记下来，「開」是图片，只能靠位置定位
      try {
        var kids = pop.querySelectorAll('*'), info = [];
        for (var x = 0; x < kids.length && x < 40; x++) {
          var kr = kids[x].getBoundingClientRect();
          info.push(kids[x].tagName + '.' + String(kids[x].className || '').slice(0, 30)
            + '[' + Math.round(kr.left) + ',' + Math.round(kr.top) + ',' + Math.round(kr.width) + 'x' + Math.round(kr.height) + ']');
        }
        L('rp kids: ' + info.join(' | '));
      } catch (e) {}
    }
    var t = now();
    // 先读弹窗上的数字：显示「0小时」是还没开的红包，出现正数就是已经领到了
    var bts = qa('.back-time');
    for (var bi = 0; bi < bts.length; bi++) {
      var v = txt(bts[bi]);
      if (v && !/^\s*0\s*小时\s*$/.test(v)) {
        S.claim = v;
        var hh = toHours(v);
        if (hh > 0 && hh !== S.claimH) { S.claimH = hh; L('claim read ' + v); }
        saveS();
        break;
      }
    }
    if (S.rpAt && t - S.rpAt < 5000) return true;   // 开奖动画播完再动
    // 弹窗里的「0小时 / 视频会员时长」说明是还没开的红包；读到非 0 的数字就是已经领到了
    if (S.claimH > 0) {
      // 领到就关窗，但绝不在这里收工：一天会放好几轮，领完这一轮还要看有没有下一轮。
      var cl = q('.popup-close');
      if (cl && visible(cl)) { click(cl); tapNative(cl); L('rp: 领到了 ' + (S.claim || '') + '，关窗'); }
      else {
        var c2 = findTextButton(/^(开心收下|知道了|关闭|确定)$/, null);
        if (c2) { click(c2.el); tapNative(c2.el); L('rp: 领到了 ' + (S.claim || '') + '，收下'); }
      }
      S.grewTotal = Math.round(((S.grewTotal || 0) + S.claimH) * 10) / 10;
      L('rp: 这一步领到 ' + S.claimH + ' 小时，今天累计 ' + S.grewTotal);
      try { CLAIMNUM(S.grewTotal); } catch (e) {}
      say('领到时长，看看还有没有下一轮');
      S.claimH = 0; S.claim = '';
      S.rpAt = 0; S.rpCount = 0; S.dumpRP = 0; S.rpDone = 0;
      S.tapAt = 0; S.tapTx = ''; S.fbTries = 0; S.tries = 0; S.rounds = 0;
      S.doneSeenAt = 0;
      // 刚领完页面按钮会短暂停在「今日会员已领取」，这是过渡态，
      // 得留出时间等它变成「再看10秒 继续领时长」，否则会误判成今天领完了。
      S.coolUntil = now() + 20000;
      S.wantReload = 1;
      S.reloadAt = now() + 2500;
      setPhase('check', '领到一次，等页面刷新看下一轮');
      saveS();
      return true;
    }
    if ((S.rpCount || 0) >= 10) return false;
    // 「開」在 DOM 里就是这张图：img.open-icon（红包正中的开字）
    var icon = null;
    try { icon = pop.querySelector('img.open-icon,.open-icon,[class*="open-icon"]'); } catch (e) {}
    if (icon && visible(icon)) {
      S.rpAt = t; S.rpCount = (S.rpCount || 0) + 1;
      var ir = icon.getBoundingClientRect();
      L('red packet open-icon ' + Math.round(ir.left + ir.width / 2) + ',' + Math.round(ir.top + ir.height / 2));
      click(icon); tapNative(icon); saveS(); say('开红包');
      return true;
    }
    var b = findTextButton(/^(開|开)$/, null);
    if (b) {
      S.rpAt = t; S.rpCount = (S.rpCount || 0) + 1;
      click(b.el); tapNative(b.el); L('red packet text 開'); saveS(); say('开红包');
      return true;
    }
    var r = pop.getBoundingClientRect();
    // 找不到 open-icon 时按位置猜：实测开字中心在弹窗纵向 0.45 附近
    var pts = [[0.5, 0.45], [0.5, 0.50], [0.5, 0.40], [0.5, 0.55], [0.5, 0.60],
               [0.5, 0.35], [0.5, 0.65], [0.5, 0.48], [0.5, 0.70], [0.5, 0.42]];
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

  // 浏览页（漫画页 noAdFallback）本来就没有活动页那些字（"兑换会员/做任务/领会员"），
  // 而它一进来是全新的脚本环境、phase 默认是 wait —— 不能拿活动页的「没加载好」门槛把它拦在门外，
  // 否则会整晚空等（实测 12-24 00:10 就卡在漫画页 4 分钟一动不动）。
  var isFbPage = false;
  try { isFbPage = (location.pathname || '').indexOf('noAdFallback') >= 0; } catch (e) {}
  var ready = /兑换会员|做任务|玩家视界|领会员/.test(text);
  if (!ready && S.phase === 'wait' && !isFbPage) return;

  // 页面被锁屏或别的界面挡住时，WebView 会一直报"不可见"，这时候点什么都没用。
  // 不能傻等：超过 25 秒就让 Java 那边亮屏、上滑解锁，把活动页抢回前台。
  try {
    if (document.visibilityState && document.visibilityState !== 'visible') {
      // 刚点了「看10秒 领会员」后，钱包会另开一个页面（浏览页/广告页）盖在上面，
      // 本页这时候「不可见」是正常的：安静等着它走完回来。
      // 不许去抢前台（上滑/返回会把新页面搅乱），更不许当成被锁屏挡住提前收工。
      if (S.tapAt) {
        var covMs = now() - S.tapAt;
        // 兜底：正常十几秒后浏览页会自己关掉回来；超过 1 分钟还没回来说明子页面那边卡住了，
        // 直接请 Java 把那张子页面关掉，让本页继续（最多试 3 次，每次隔 20 秒）。
        if (S.covAt && S.covAt < S.tapAt) { S.covAt = 0; S.covN = 0; }
        if (covMs > 60000 && (!S.covAt || now() - S.covAt > 20000) && (S.covN || 0) < 3) {
          S.covAt = now(); S.covN = (S.covN || 0) + 1;
          L('covered ' + Math.round(covMs / 1000) + 's after tap -> close subpage #' + S.covN);
          try { if (window.mwAuto && window.mwAuto.closeBrowse) window.mwAuto.closeBrowse(); } catch (e) {}
        }
        if (S.tick % 5 === 0) L('page covered after tap ' + Math.round(covMs / 1000) + 's, waiting');
        return;
      }
      S.hiddenAt = S.hiddenAt || now();
      var hidMs = now() - S.hiddenAt;
      if (S.tick % 5 === 0) L('page hidden ' + Math.round(hidMs / 1000) + 's, waiting');
      if (hidMs > 100000) {
        // 亮屏、上滑、重开页面都试过还是不可见，说明手机停在密码锁屏上，
        // 这种状态页面根本不会动，再等下去只是白耗电，直接收工。
        L('页面被锁屏挡住解不开，先收工');
        wrapUp('被锁屏挡住');
        return;
      }
      if (!S.regrabAt || now() - S.regrabAt > 25000) {
        S.regrabAt = now();
        var hard = hidMs > 50000;
        L('page hidden too long -> regrab hard=' + hard);
        try { if (window.mwAuto && window.mwAuto.regrab) window.mwAuto.regrab(hard); } catch (e) {}
      }
      return;
    }
    S.hiddenAt = 0;
  } catch (e) {}

  // 开奖 / 领奖优先级最高，任何页面、任何阶段都先处理
  // 开奖弹窗一出现就只做一件事：把「開」点开。奖励是浏览任务做完才发的，
  // 弹窗就是最后一步，绝不能再跳网页、也不能点弹窗以外的任何东西。
  if (redPacketOn()) {
    // 弹窗开着就只干一件事：点「開」。点不到也继续等下一次 tick，
    // 绝不再去点背景按钮、更不许跳网页（跳到漫画页就是这个原因）。
    if (!openRedPacket() && (S.rpCount || 0) >= 10 && !S.rpDone) {
      S.rpDone = 1;
      L('rp: 点了 10 次都没动静，收尾');
      wrapUp('领奖弹窗点不开');
    }
    return;
  }

  // 只在本活动页干活；跳到记录页/榜单页/外部页就等着
  if (S.phase !== 'browse') {
    var path = '';
    try { path = location.pathname || ''; } catch (e) {}
    var onActivity = /\/mp\/activity\/videoActivity$/.test(path) || path === '/mp/activity/videoActivity'
            || /\/mp\/activity\/videoActivity\/noAdFallback/.test(path);
    if (!onActivity) {
      if (!S.offPage) { S.offPage = 1; S.offAt = now(); L('off-activity page, idle: ' + path); }
      // 点「看10秒 领会员」会跳到漫画页/广告页，那边浏览完本来就该自己回来。
      // 但锁屏、页面卡住、或者那边不跳回来时，会一直干等（实测干等了两分钟）。
      // 所以离开超过 25 秒就自己跳回活动页；页面正在放广告/倒计时时不打扰。
      var offMs = now() - (S.offAt || now());
      if (S.tick % 5 === 0) L('off-activity ' + Math.round(offMs / 1000) + 's p=' + path);
      var busy = /秒|倒计时|广告|播放中|加载/.test(text);
      if (offMs > 25000 && !busy) {
        L('离开活动页太久，自己跳回去');
        S.offPage = 0; S.offAt = 0; saveS();
        location.href = 'https://m.jr.airstarfinance.net/mp/activity/videoActivity'
          + '?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true'
          + '&_statusBarHeight=127&mwaSilent=1';
      }
      return;
    }
    S.offPage = 0; S.offAt = 0;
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

  if (manualClaim()) return;
  if (S.phase !== 'browse' && reap()) return;

  // 兜底浏览页（没有广告时官方给的「浏览本页面10秒领 1~6 小时」页面）：
  // 停留够 10 秒再回活动页，奖励会在活动页弹出「开」
  try {
    if ((location.pathname || '').indexOf('noAdFallback') >= 0) {
      // 已经叫过「关掉本页」了：等 4 秒还没退出去就直接本页跳回活动页（别再从头计时）
      if (S.fbByeAt) {
        if (now() - S.fbByeAt > 4000) {
          S.fbByeAt = 0;
          L('closeBrowse no effect, goto activity url');
          location.href = 'https://m.jr.airstarfinance.net/mp/activity/videoActivity'
            + '?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true'
            + '&_statusBarHeight=127&mwaSilent=1';
        }
        return;
      }
      var fbSaved = 0;
      try { fbSaved = parseFloat(localStorage.getItem('__MWA_FB') || '0') || 0; } catch (e) {}
      // 隔了很久的旧时间戳不能算（否则一到页面就当成「已停留够 10 秒」直接跳走，白浏览）
      if (fbSaved && (now() - fbSaved > 5 * 60 * 1000 || fbSaved > now())) fbSaved = 0;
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
      S.fbByeAt = now();
      L('fallback page done (' + Math.round(fbPassed / 1000) + 's), back to activity');
      say('浏览完成，回活动页领时长');
      S.fbAt = 0;
      try { localStorage.removeItem('__MWA_FB'); } catch (e) {}
      saveS();
      // 请 Java 把这张浏览页（LinkableActivity 子页面）关掉，回到下面一直等着的活动页；
      // 和手动按返回键是同一条路：回去后点一下入口，页面就会弹出「领取奖励」。
      try { if (window.mwAuto && window.mwAuto.closeBrowse) window.mwAuto.closeBrowse(); } catch (e) {}
      return;
    }
  } catch (e) {}

  // ---- 阶段 1：判断今日是否已领 + 多轮「再看X秒继续领会员」 ----
  if (S.phase === 'check') {
    // 领到一次后请求过一次刷新，目的是让页面放出下一轮的入口
    if (S.wantReload && now() > (S.reloadAt || 0)) {
      S.wantReload = 0; saveS();
      L('刷新活动页，看看还有没有下一轮');
      try { location.reload(); return; } catch (e) {}
    }

    var pb = pickBtn();
    var adBtn = pb ? pb.el : null;
    var t1 = pb ? pb.t : '';
    // 大按钮的原文（连「开提醒」这种也读出来，只用来判断今天是不是领完了，绝不会去点它）
    var pbAny = pickBtn(true);
    var tAny = pbAny ? pbAny.t : '';
    var dis = adBtn && (adBtn.className || '').indexOf('disabled') >= 0;
    L('check ad-btn="' + t1 + '" any="' + tAny + '" disabled=' + dis + ' y=' + (pb ? Math.round(pb.r.top) : ((pbAny && pbAny.r) ? Math.round(pbAny.r.top) : -1))
      + ' round=' + (S.rounds || 0) + ' got=' + (S.grewTotal || 0));
    if (!S.dumpCheck) { S.dumpCheck = 1; DUMP('CHECK r' + (S.rounds || 0)); }

    // 唯一的结束判断：大按钮（.ad-btn-wrap/.center-btn）自己变成没有入口的样子。
    // 实测（2026-12-23 锁屏手动跑通）：当天所有机会都领完后，大按钮变成「开提醒 会员不漏领」，
    // 并不是「今日会员已领取」；两种都算领完了。
    // 顶部那个「提醒」小开关不是 .center-btn/.ad-btn-wrap，不在候选里，不会被拿来判断；
    // 也不拿整页文字兜底：页面上有大量隐藏的模板副本，整页搜很容易误判成"今天领完了"。
    if (/今日会员已领取|开提醒/.test(tAny)) {
      if (S.coolUntil && now() < S.coolUntil) {
        if (S.tick % 5 === 0) L('刚领完，等页面放出下一轮');
        return;
      }
      S.doneSeenAt = S.doneSeenAt || now();
      if (now() - S.doneSeenAt < 4000) {
        if (S.tick % 5 === 0) L('确认是不是真的领完了');
        return;
      }
      say('今天的会员时长已经领好了');
      finish('ok', (S.grewTotal > 0)
        ? '今天领到 ' + (Math.round(S.grewTotal * 10) / 10) + ' 小时会员时长，明天这个点再来'
        : '今天的会员时长已经领好了（页面已经没有可领的入口），明天这个点再来');
      return;
    }
    S.doneSeenAt = 0;
    var target = null, targetTx = '';
    if (adBtn && !dis && /领|看|秒|视频/.test(t1) && !/提醒|下载|邀请/.test(t1)) {
      target = adBtn; targetTx = t1;
    }
    if (!target) {
      // 视频页/弹层里的「再看10秒继续领会员」「点击领会员」
      var again = findTextButton(/^(再看\d+秒.*|继续领.*|看\d+秒.*领.*|点击领会员|立即领会员|去领会员|领时长)$/,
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
      // 「看X秒 领会员」这类要跳外部 App 的任务：不点按钮，走不跳转直连（自己发 clickTask→completeTask→luckDraw）
      if (directTick(targetTx)) return;
      // 领够几轮就收，别一直空转
      if ((S.rounds || 0) >= 12) {
        say('领了几轮，收尾');
        wrapUp('已经连领好几轮了');
        return;
      }
      // 文案变了，说明上一下点有效，重新排队
      if (S.tapTx && targetTx !== S.tapTx) { S.tapAt = 0; S.tapTx = ''; }
      if (!S.tapAt) {
        S.tapAt = tNow2;
        S.tapTx = targetTx;
        S.tapN = 1;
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
      if (tNow2 - S.tapAt < 12000) {
        if (S.tick % 5 === 0) L('wait after tap ' + Math.round((tNow2 - S.tapAt) / 1000) + 's');
        return;
      }
      // 点了没反应：可能落点偏了，换个位置再点，最多补两次
      if ((S.tapN || 1) < 3) {
        S.tapN = (S.tapN || 1) + 1;
        S.tapAt = tNow2;
        var dx = S.tapN === 2 ? 0 : 22, dy = S.tapN === 2 ? 26 : -26;
        L('retap #' + S.tapN + ' offset ' + dx + ',' + dy);
        say('再点一次');
        click(target);
        tapNative(target, dx, dy);
        S.actions++;
        saveS();
        return;
      }
      // 点了页面没任何变化：绝不主动跳网页（用户明确要求别去看漫画页），
      // 大概率是领奖弹窗已经开着、只是这一拍没抓到，歇一会儿再点一次。
      S.tapAt = 0; S.tapTx = '';
      S.fbTries = (S.fbTries || 0) + 1;
      saveS();
      if (S.fbTries < 6) {
        L('no response, retry #' + S.fbTries);
        say('页面没反应，再等等');
        return;
      }
      S.videoDone = true;
      say('入口点了没反应，收尾');
      wrapUp('按钮点了页面没反应');
      return;
    }

    // 找不到按钮别急着收工：页面还在加载、刚刷出下一轮、或者窗口被别的界面盖住，
    // 这几种情况下 DOM 里明明有字，但元素量不到尺寸，点什么都没反应（实测能白等好几分钟）。
    // 所以这里不干等：读不到主按钮就请 Java 把活动页抢回前台、亮屏，给它足够时间自己恢复。
    if (pb == null) {
      if (!S.missAt || now() - S.missAt > 15000) {
        S.missAt = now();
        S.missN = (S.missN || 0) + 1;
        L('读不到主按钮，请把活动页抢回前台 #' + S.missN);
        try { if (window.mwAuto && window.mwAuto.regrab) window.mwAuto.regrab(S.missN > 1); } catch (e) {}
      }
    } else {
      S.missAt = 0; S.missN = 0;
    }
    if (S.tries++ < 90) {
      if (S.tick % 5 === 0) L('no entry yet ' + S.tries + 's');
      return;
    }
    say('今天已经没有可领的入口了');
    wrapUp('页面没有可点的领会员入口');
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
      wrapUp('页面显示时长已到账');
      return;
    }
    // 回 check 继续判定下一轮（「再看10秒继续领会员」就在这里被接上）
    setPhase('check', 'video round done');
    return;
  }

  // ---- 任务面板不再参与（「做任务领会员」里的任务都做不了，一律不碰）----
  if (S.phase === 'tasks' || S.phase === 'scan' || S.phase === 'browse' || S.phase === 'taskwait') {
    wrapUp('任务面板里的任务做不了，不做');
    return;
  }
})();
