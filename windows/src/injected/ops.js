/**
 * Ops per akun (v2.0.0) — port USAGE_OBSERVER_JS Android
 * muse-multi v1.3.1 (MuseWebViewManager.kt), diperketat:
 *
 * - Hanya jalan di https://muse.ai (host persis / subdomain).
 * - Kuota Weekly + Additional: Server Action fetchSubscriptionAction
 *   (POST same-origin dengan header Next-Action, pola Android),
 *   fallback baca panel Usage yang sedang terbuka. Fallback token
 *   lama (token.js) tetap jalan terpisah.
 * - Nama companion, pending approvals, scheduled tasks: hanya dari
 *   konteks akun (judul Chat, elemen identity, panel status),
 *   bukan isi chat.
 * - Status VM/sesi: hanya field vm_state/vm_name/status dari
 *   respons /api/session same-origin, atau HTTP 401 = kedaluwarsa.
 *   Field lain dibuang; tidak ada token/cookie/email yang dibaca,
 *   disimpan, atau di-log.
 * - Kalau tidak terbaca, tidak ada yang dikirim: dashboard
 *   menampilkan "belum terbaca" + terakhir dicek, bukan tebakan.
 */
(function () {
  if (typeof window !== 'undefined' && window.__museOpsReader) return;
  if (typeof window !== 'undefined') window.__museOpsReader = true;

  var FALLBACK_SUB_ACTION_ID = '406cd44441421b58cea8309747129141947de9f499';

  function cleanText(v, max) {
    return String(v == null ? '' : v).replace(/\s+/g, ' ').trim().slice(0, max || 120);
  }
  function clampPct(v) {
    if (typeof v !== 'number' || !isFinite(v)) return null;
    var n = Math.round(v);
    return n >= 0 && n <= 100 ? n : null;
  }

  function parseSubscriptionObject(sub) {
    if (!sub || typeof sub !== 'object') return null;
    var usage = sub.usage && typeof sub.usage === 'object' ? sub.usage : {};
    var weeklyPct = clampPct(usage.percentUsed);
    if (weeklyPct === null && typeof sub.usageRowValueLabel === 'string') {
      var wm = sub.usageRowValueLabel.match(/(\d{1,3})\s*%/);
      if (wm) weeklyPct = clampPct(parseInt(wm[1], 10));
    }
    var resetText = '';
    if (typeof sub.statusSubtitle === 'string' && sub.statusSubtitle.trim()) {
      resetText = sub.statusSubtitle
        .replace(/^weekly\s+limit\s+resets?(?:\s+on)?\s+/i, '')
        .replace(/^resets?(?:\s+on)?\s+/i, '')
        .trim();
    } else if (typeof usage.resetsAt === 'number' && usage.resetsAt > 0) {
      try {
        resetText = new Date(usage.resetsAt * 1000).toLocaleDateString('en-US', {
          month: 'short',
          day: 'numeric',
        });
      } catch (e) {}
    }
    var planName = '';
    if (typeof sub.usageRowLabel === 'string' && sub.usageRowLabel.trim()) {
      planName = sub.usageRowLabel.trim();
    } else if (sub.tier && typeof sub.tier.name === 'string') {
      planName = sub.tier.name.trim();
    }
    var addPct = null;
    var addLeft = '';
    if (typeof sub.topupRowValueLabel === 'string' && sub.topupRowValueLabel.trim()) {
      var am = sub.topupRowValueLabel.match(/(\d{1,3})\s*%\s*used(?:\s*\(([^)]+)\))?/i);
      if (am) {
        addPct = clampPct(parseInt(am[1], 10));
        if (am[2]) addLeft = am[2].trim();
      } else {
        addLeft = sub.topupRowValueLabel.trim();
      }
    }
    if (
      addPct === null &&
      typeof sub.topupTotal === 'number' && sub.topupTotal > 0 &&
      typeof sub.topupBalance === 'number'
    ) {
      addPct = clampPct((1 - sub.topupBalance / sub.topupTotal) * 100);
    }
    var addPermanent = !!(
      (typeof sub.topupTotal === 'number' && sub.topupTotal > 0) ||
      (typeof sub.topupBalance === 'number' && sub.topupBalance > 0) ||
      (typeof sub.topupRowLabel === 'string' && sub.topupRowLabel.trim())
    );
    if (weeklyPct === null && addPct === null) return null;
    return {
      planName: cleanText(planName, 40),
      weeklyUsedPercent: weeklyPct,
      weeklyResetText: cleanText(resetText, 80),
      additionalUsedPercent: addPct,
      additionalLeftText: cleanText(addLeft, 80),
      additionalPermanent: addPermanent,
    };
  }

  function parseRscText(text) {
    var t = String(text || '');
    if (!t || t.indexOf('"subscription"') === -1) return null;
    if (t.length > 2 * 1024 * 1024) return null;
    var lines = t.split(/\r?\n/);
    for (var i = 0; i < lines.length; i++) {
      var line = lines[i].trim();
      var colonIdx = line.indexOf(':');
      var jsonPart = colonIdx > 0 && colonIdx <= 4 ? line.slice(colonIdx + 1) : line;
      if (jsonPart.charAt(0) !== '{') continue;
      try {
        var parsed = JSON.parse(jsonPart);
        if (parsed && parsed.subscription) {
          var quota = parseSubscriptionObject(parsed.subscription);
          if (quota) return quota;
        }
      } catch (e) {}
    }
    return null;
  }

  function cleanDetectedName(value) {
    var name = cleanText(value, 60);
    if (!name || name.length < 2) return '';
    if (/@/.test(name)) return '';
    if (/^(muse|muse ai|chat|new chat|settings|pengaturan)$/i.test(name)) return '';
    return name;
  }

  function extractNameFromTitle(title) {
    var m = String(title || '').match(/Chat\s*[—-]\s*(.+)$/i);
    return m ? cleanDetectedName(m[1]) : '';
  }

  function extractApprovalsCount(panelText) {
    var text = String(panelText || '');
    if (!text.trim()) return null;
    var m = text.match(/Approvals?\s*\(?(\d+)\)?/i);
    if (m) {
      var n = parseInt(m[1], 10);
      return isFinite(n) && n >= 0 && n <= 999 ? n : null;
    }
    return 0;
  }

  function cleanScheduledTasks(list) {
    if (!Array.isArray(list)) return null;
    var out = [];
    for (var i = 0; i < list.length; i++) {
      var item = cleanText(list[i], 120);
      if (!item) continue;
      if (/^scheduled tasks?$/i.test(item)) continue;
      if (/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(item)) continue;
      if (out.indexOf(item) !== -1) continue;
      out.push(item);
      if (out.length >= 6) break;
    }
    return out;
  }

  function parseSessionPayload(data, httpStatus) {
    var expired = httpStatus === 401;
    var obj = data && typeof data === 'object' ? data : {};
    var vmState = cleanText(obj.vm_state || obj.status || '', 40);
    var vmName = cleanText(obj.vm_name || '', 60);
    if (!expired && !(data && typeof data === 'object')) return null;
    return { vmState: vmState, vmName: vmName, expired: expired };
  }

  // Diekspos untuk unit test di luar browser (seperti email/token).
  if (typeof window !== 'undefined') {
    window.__museOpsExtract = {
      parseSubscriptionObject: parseSubscriptionObject,
      parseRscText: parseRscText,
      cleanDetectedName: cleanDetectedName,
      extractNameFromTitle: extractNameFromTitle,
      extractApprovalsCount: extractApprovalsCount,
      cleanScheduledTasks: cleanScheduledTasks,
      parseSessionPayload: parseSessionPayload,
    };
  }

  if (typeof document === 'undefined' || typeof location === 'undefined') return;
  var host = String(location.hostname || '').toLowerCase();
  if (location.protocol !== 'https:' || !(host === 'muse.ai' || host.slice(-8) === '.muse.ai')) {
    return;
  }

  function bridge() {
    return window.MuseOpsBridge || null;
  }

  var lastQuotaKey = '';
  var lastIdentity = '';
  var lastApprovals = null;
  var lastTasksJson = '';
  var lastSessionKey = '';

  function emitQuota(parsed, isManual, source) {
    if (!parsed) return false;
    var payload = {
      planName: parsed.planName,
      weeklyUsedPercent: parsed.weeklyUsedPercent,
      weeklyResetText: parsed.weeklyResetText,
      additionalUsedPercent: parsed.additionalUsedPercent,
      additionalLeftText: parsed.additionalLeftText,
      additionalPermanent: parsed.additionalPermanent,
      source: source || 'server-action',
    };
    var key = JSON.stringify(payload);
    if (!isManual && key === lastQuotaKey) return true;
    lastQuotaKey = key;
    try {
      if (bridge()) bridge().onQuota(key);
    } catch (e) {}
    return true;
  }

  function emitSession(status) {
    if (!status) return;
    var key = JSON.stringify(status);
    if (key === lastSessionKey) return;
    lastSessionKey = key;
    try {
      if (bridge()) bridge().onSessionStatus(status.vmState, status.vmName, !!status.expired);
    } catch (e) {}
  }

  /**
   * Fallback DOM kuota: hanya panel/dialog Usage yang sedang
   * terbuka (bukan seluruh body/chat seperti Android), pola
   * extractDomUsage yang sama di dalam container itu.
   */
  function extractDomUsage() {
    var containers = document.querySelectorAll(
      '[role="dialog"], [data-testid="hatch-status-panel-sliding-surface"]',
    );
    for (var c = 0; c < containers.length; c++) {
      var rawText = containers[c].innerText || '';
      if (!rawText || (rawText.indexOf('% used') === -1 && rawText.indexOf('Weekly limit') === -1)) {
        continue;
      }
      if (!/usage/i.test(rawText)) continue;
      var lines = rawText.split(/\r?\n/).map(function (s) { return s.trim(); }).filter(Boolean);
      var usageIdx = -1;
      for (var i = 0; i < lines.length; i++) {
        if (/^usage$/i.test(lines[i])) { usageIdx = i; break; }
      }
      var slice = usageIdx >= 0 ? lines.slice(usageIdx + 1, usageIdx + 24) : lines;
      var endIdx = slice.length;
      for (var j = 0; j < slice.length; j++) {
        if (/^(language|appearance|meta account|redeem invite code)$/i.test(slice[j])) {
          endIdx = j;
          break;
        }
      }
      var block = slice.slice(0, endIdx);
      var addIdx = -1;
      for (var k = 0; k < block.length; k++) {
        if (/additional\s+tokens/i.test(block[k])) { addIdx = k; break; }
      }
      var weeklyLines = addIdx >= 0 ? block.slice(0, addIdx) : block;
      var addLines = addIdx >= 0 ? block.slice(addIdx) : [];
      var weeklyText = weeklyLines.join('\n');
      var addText = addLines.join('\n');
      var weeklyPctMatch = weeklyText.match(/(\d{1,3})\s*%\s*used/i);
      var weeklyResetMatch = weeklyText.match(/weekly\s+limit\s+resets?(?:\s+on)?\s+([^\n]+)/i);
      var planName = '';
      for (var p = 0; p < weeklyLines.length; p++) {
        var line = weeklyLines[p];
        if (/%|\bweekly\b|\bupgrade\b|\bnever expires\b/i.test(line)) continue;
        if (line.length >= 2 && line.length <= 36) { planName = line; break; }
      }
      var addPctMatch = addText.match(/(\d{1,3})\s*%\s*used(?:\s*\(([^)]+)\))?/i);
      var addLeftMatch = addText.match(/\(([^)]*(?:left|tokens)[^)]*)\)/i);
      var weeklyPct = weeklyPctMatch ? clampPct(parseInt(weeklyPctMatch[1], 10)) : null;
      var addPct = addPctMatch ? clampPct(parseInt(addPctMatch[1], 10)) : null;
      if (weeklyPct === null && addPct === null) continue;
      return {
        planName: cleanText(planName, 40),
        weeklyUsedPercent: weeklyPct,
        weeklyResetText: weeklyResetMatch ? cleanText(weeklyResetMatch[1], 80) : '',
        additionalUsedPercent: addPct,
        additionalLeftText: cleanText(
          addPctMatch && addPctMatch[2] ? addPctMatch[2] : addLeftMatch ? addLeftMatch[1] : '',
          80,
        ),
        additionalPermanent: /never\s+expires/i.test(addText),
      };
    }
    return null;
  }

  function rawFetch() {
    return window.__museRawFetch || window.fetch.bind(window);
  }

  async function resolveSubscriptionActionId() {
    if (window.__museSubActionId) return window.__museSubActionId;
    try {
      var scripts = document.querySelectorAll('script[src*="/_next/static/"]');
      for (var i = 0; i < scripts.length; i++) {
        var src = scripts[i].src;
        if (!src) continue;
        try {
          var u = new URL(src, location.href);
          // Hanya chunk same-origin HTTPS muse.ai.
          if (u.origin !== location.origin || u.pathname.indexOf('/_next/static/') !== 0) continue;
          var res = await rawFetch()(u.toString(), { cache: 'force-cache' });
          if (!res || !res.ok) continue;
          var txt = await res.text();
          var m = txt.match(/["']([0-9a-f]{40,42})["'][^;\n]{0,120}"fetchSubscriptionAction"/);
          if (m && /^[0-9a-f]{40,42}$/.test(m[1])) {
            window.__museSubActionId = m[1];
            return m[1];
          }
        } catch (e) {}
      }
    } catch (e) {}
    return FALLBACK_SUB_ACTION_ID;
  }

  async function fetchQuotaDirect(isManual) {
    if (window.__museQuotaFetching) return false;
    window.__museQuotaFetching = true;
    try {
      var actionId = await resolveSubscriptionActionId();
      if (!/^[0-9a-f]{40,42}$/.test(actionId)) return false;
      var res = await rawFetch()(location.origin + '/', {
        method: 'POST',
        credentials: 'include',
        headers: {
          Accept: 'text/x-component',
          'Content-Type': 'text/plain;charset=UTF-8',
          'Next-Action': actionId,
        },
        body: JSON.stringify([{ includeAgreement: false }]),
      });
      if (res && res.status === 401) emitSession(parseSessionPayload(null, 401));
      if (res && res.ok) {
        var txt = await res.text();
        var parsed = parseRscText(txt);
        if (parsed) return emitQuota(parsed, isManual, 'server-action');
      }
    } catch (e) {
      // Gagal diam-diam: dashboard tetap menampilkan data terakhir.
    } finally {
      window.__museQuotaFetching = false;
    }
    return false;
  }

  window.__museSyncQuotaNow = async function (isManual) {
    var ok = await fetchQuotaDirect(isManual);
    if (!ok) ok = emitQuota(extractDomUsage(), isManual, 'usage-panel');
    if (!ok && isManual) {
      try {
        if (bridge() && bridge().onQuotaSyncFailed) bridge().onQuotaSyncFailed();
      } catch (e) {}
    }
    return ok;
  };
  // Alias nama Android supaya pola pemanggilan sama.
  window.__museSyncUsageNow = window.__museSyncQuotaNow;

  window.addEventListener('muse-quota-sync-requested', function () {
    window.__museSyncQuotaNow(true);
  });

  // Hook fetch: hanya same-origin; hanya field status sesi dan
  // payload RSC kuota yang dibaca, sisanya diteruskan apa adanya.
  if (!window.__museRawFetch) {
    window.__museRawFetch = window.fetch.bind(window);
    window.fetch = async function () {
      var args = arguments;
      var url = '';
      try {
        var raw = typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url) || '';
        url = raw ? new URL(raw, location.href).toString() : '';
      } catch (e) {}
      var res = await window.__museRawFetch.apply(window, args);
      try {
        var sameOrigin = url && new URL(url).origin === location.origin;
        if (sameOrigin) {
          var path = new URL(url).pathname;
          if (path.indexOf('/api/session') !== -1) {
            if (res.status === 401) {
              emitSession(parseSessionPayload(null, 401));
            } else {
              res.clone().json().then(function (data) {
                emitSession(parseSessionPayload(data, res.status));
              }).catch(function () {});
            }
          } else if (res.status === 401) {
            emitSession(parseSessionPayload(null, 401));
          }
          var contentType = '';
          try { contentType = res.headers.get('content-type') || ''; } catch (e) {}
          if (contentType.indexOf('text/x-component') !== -1) {
            res.clone().text().then(function (txt) {
              var parsed = parseRscText(txt);
              if (parsed) emitQuota(parsed, false, 'server-action');
            }).catch(function () {});
          } else if (/\/api\/hatch\/.*(chat|message|run|agent|stream)/i.test(path)) {
            if (window.__musePostChatTimer) clearTimeout(window.__musePostChatTimer);
            window.__musePostChatTimer = setTimeout(function () {
              window.__museSyncQuotaNow(false);
            }, 2200);
          }
        }
      } catch (e) {}
      return res;
    };
  }

  function detectIdentity() {
    try {
      var name = extractNameFromTitle(document.title || '');
      if (!name) {
        var idEl = document.querySelector(
          '[data-testid="hatch-status-panel-sliding-surface"] [data-testid*="identity"], header [data-testid*="user"]',
        );
        if (idEl && idEl.textContent) {
          name = cleanDetectedName(idEl.textContent.trim().split('\n')[0]);
        }
      }
      if (name && name !== lastIdentity) {
        lastIdentity = name;
        if (bridge()) bridge().onIdentity(name);
      }
    } catch (e) {}
  }

  function detectPanelState() {
    try {
      var panel = document.querySelector('[data-testid="hatch-status-panel-sliding-surface"]');
      if (!panel) return;
      var text = panel.innerText || '';
      var apprCount = extractApprovalsCount(text);
      if (apprCount !== null && apprCount !== lastApprovals) {
        lastApprovals = apprCount;
        if (bridge()) bridge().onApprovals(apprCount);
      }
      var tasks = [];
      var headings = panel.querySelectorAll('h3');
      for (var i = 0; i < headings.length; i++) {
        var ht = (headings[i].textContent || '').trim();
        if (/scheduled tasks?/i.test(ht)) {
          var nextEl = headings[i].nextElementSibling;
          if (nextEl) {
            var items = nextEl.querySelectorAll('li, [role="listitem"], p');
            for (var j = 0; j < items.length && tasks.length < 6; j++) {
              var it = (items[j].textContent || '').trim();
              if (it) tasks.push(it);
            }
          }
        }
      }
      var cleaned = cleanScheduledTasks(tasks) || [];
      var tJson = JSON.stringify(cleaned);
      if (tJson !== lastTasksJson) {
        lastTasksJson = tJson;
        if (bridge()) bridge().onScheduledTasks(tJson);
      }
    } catch (e) {}
  }

  function scanOps() {
    detectIdentity();
    detectPanelState();
    var domParsed = extractDomUsage();
    if (domParsed) emitQuota(domParsed, false, 'usage-panel');
  }

  setTimeout(scanOps, 2500);
  var scanTimer = null;
  try {
    new MutationObserver(function () {
      if (scanTimer) clearTimeout(scanTimer);
      scanTimer = setTimeout(scanOps, 600);
    }).observe(document.body, { childList: true, subtree: true, characterData: true });
  } catch (e) {}

  // Sync kuota otomatis sekali sesudah halaman termuat (Android: 1,4 dtk),
  // lalu berkala ringan selama jendela terbuka + saat fokus kembali.
  if (!window.__museInitialQuotaSyncScheduled) {
    window.__museInitialQuotaSyncScheduled = true;
    setTimeout(function () { window.__museSyncQuotaNow(false); }, 1400);
  }
  setInterval(function () { window.__museSyncQuotaNow(false); }, 5 * 60 * 1000);
  var lastFocusSync = 0;
  window.addEventListener('focus', function () {
    var now = Date.now();
    if (now - lastFocusSync < 60 * 1000) return;
    lastFocusSync = now;
    window.__museSyncQuotaNow(false);
  });
})();
