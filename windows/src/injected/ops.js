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

  // --- Parser kuota diperluas (v2.5.0 vc22) ---
  // Label muse.ai berubah bahasa/bentuk sejak sync
  // terakhir yang berhasil: objek subscription bisa
  // bersarang, nama field bervariasi, label Indonesia
  // ("% digunakan", "Batas mingguan", "Token tambahan").
  // Semua pencarian terbatas (kedalaman/node/teks) dan
  // hanya angka/label kuota yang diambil; nilai lain
  // dari payload tidak disimpan/di-log.
  function quotaCleanText(v, max) {
    return String(v == null ? '' : v)
      .replace(/\s+/g, ' ').trim().slice(0, max || 120);
  }
  function quotaNumPct(v) {
    var n = null;
    if (typeof v === 'number' && isFinite(v)) n = v;
    else if (typeof v === 'string') {
      var m = v.trim().match(/^(\d{1,3}(?:[.,]\d+)?)\s*%?$/);
      if (m) n = parseFloat(m[1].replace(',', '.'));
    }
    if (n === null || !isFinite(n)) return null;
    n = Math.round(n);
    return n >= 0 && n <= 100 ? n : null;
  }
  function quotaPick(obj, keys) {
    if (!obj || typeof obj !== 'object') return undefined;
    for (var i = 0; i < keys.length; i++) {
      if (obj[keys[i]] !== undefined && obj[keys[i]] !== null) {
        return obj[keys[i]];
      }
    }
    return undefined;
  }
  function quotaResetEpochMs(v) {
    var ms = 0;
    if (typeof v === 'number' && isFinite(v) && v > 0) {
      ms = Math.round(v > 100000000000 ? v : v * 1000);
    } else if (typeof v === 'string' && v.trim()) {
      var s = v.trim();
      if (/^\d{10,13}$/.test(s)) {
        var n = parseInt(s, 10);
        ms = n > 100000000000 ? n : n * 1000;
      } else {
        var parsed = Date.parse(s);
        if (isFinite(parsed)) ms = parsed;
      }
    }
    return ms >= 1577836800000 && ms <= 4102444800000 ? ms : 0;
  }
  function quotaLabelPct(label) {
    if (typeof label !== 'string') return null;
    var m = label.match(
      /(\d{1,3})\s*%\s*(?:used|digunakan|terpakai)?(?:\s*\(([^)]+)\))?/i
    );
    if (!m) return null;
    var pct = quotaNumPct(parseInt(m[1], 10));
    if (pct === null) return null;
    return { pct: pct, left: m[2] ? m[2].trim() : '' };
  }
  function quotaCleanResetText(s) {
    return quotaCleanText(String(s || '')
      .replace(/^weekly\s+limit\s+resets?(?:\s+on)?\s+/i, '')
      .replace(/^batas\s+mingguan\s+(?:diatur\s+ulang|direset|reset)(?:\s+pada)?\s+/i, '')
      .replace(/^resets?(?:\s+on)?\s+/i, '')
      .replace(/^(?:diatur\s+ulang|direset|reset)(?:\s+pada)?\s+/i, '')
      .replace(/\s*\d{1,3}\s*%.*$/, '')
      .trim(), 80);
  }
  var QUOTA_PCT_KEYS = [
    'percentUsed', 'usedPercent', 'usagePercent',
    'percent_used', 'used_percentage', 'weeklyUsedPercent',
    'weeklyPercentUsed', 'percentageUsed'
  ];
  var QUOTA_RESET_KEYS = [
    'resetsAt', 'resetAt', 'weeklyResetAt', 'resets_at',
    'reset_at', 'weekly_reset_at', 'resetTime', 'resetsOn'
  ];
  function quotaPctFromObjects(objs, labelKeys) {
    var i, v;
    for (i = 0; i < objs.length; i++) {
      v = quotaNumPct(quotaPick(objs[i], QUOTA_PCT_KEYS));
      if (v !== null) return v;
    }
    for (i = 0; i < objs.length; i++) {
      var label = quotaPick(objs[i], labelKeys);
      var lp = quotaLabelPct(
        typeof label === 'string' ? label : ''
      );
      if (lp) return lp.pct;
    }
    return null;
  }
  function parseSubscriptionObject(sub) {
    if (!sub || typeof sub !== 'object' || Array.isArray(sub)) {
      return null;
    }
    var usageObjs = [
      sub.usage, sub.weeklyUsage, sub.weekly, sub.quota,
      sub.limits && sub.limits.weekly, sub
    ].filter(function (o) {
      return o && typeof o === 'object' && !Array.isArray(o);
    });
    var weeklyPct = quotaPctFromObjects(usageObjs, [
      'usageRowValueLabel', 'weeklyRowValueLabel',
      'usageValueLabel', 'weeklyValueLabel', 'usageLabel',
      'weeklyLabel'
    ]);

    var resetAtEpochMs = 0;
    for (var r = 0; r < usageObjs.length && !resetAtEpochMs; r++) {
      resetAtEpochMs = quotaResetEpochMs(
        quotaPick(usageObjs[r], QUOTA_RESET_KEYS)
      );
    }
    var resetText = '';
    var subtitle = quotaPick(sub, [
      'statusSubtitle', 'weeklyResetText', 'resetText',
      'resetLabel', 'weeklySubtitle'
    ]);
    if (typeof subtitle === 'string' && subtitle.trim()) {
      resetText = quotaCleanResetText(subtitle);
      // Subtitle yang hanya berisi persen bukan tanggal.
      if (/^\d{1,3}\s*%/.test(resetText)) resetText = '';
    }
    if (!resetText && resetAtEpochMs > 0) {
      try {
        resetText = new Date(resetAtEpochMs)
          .toLocaleDateString('en-US', {
            month: 'short', day: 'numeric'
          });
      } catch (e) {}
    }

    var planName = '';
    var planLabel = quotaPick(sub, [
      'usageRowLabel', 'planName', 'planLabel',
      'subscriptionLabel', 'tierLabel'
    ]);
    if (typeof planLabel === 'string' && planLabel.trim() &&
        !/%/.test(planLabel)) {
      planName = planLabel.trim();
    } else if (sub.tier && typeof sub.tier.name === 'string') {
      planName = sub.tier.name.trim();
    } else if (sub.plan && typeof sub.plan.name === 'string') {
      planName = sub.plan.name.trim();
    }

    var topupObjs = [
      sub.topup, sub.additional, sub.additionalTokens,
      sub.extra, sub.topUp, sub
    ].filter(function (o) {
      return o && typeof o === 'object' && !Array.isArray(o);
    });
    var addPct = null;
    var addLeft = '';
    var addLabelKeys = [
      'topupRowValueLabel', 'additionalRowValueLabel',
      'topupValueLabel', 'additionalValueLabel',
      'additionalLabel'
    ];
    for (var a = 0; a < topupObjs.length; a++) {
      var al = quotaPick(topupObjs[a], addLabelKeys);
      if (typeof al === 'string' && al.trim()) {
        var alp = quotaLabelPct(al);
        if (alp) {
          addPct = alp.pct;
          addLeft = alp.left;
        } else if (!addLeft) {
          addLeft = al.trim();
        }
        break;
      }
    }
    if (addPct === null) {
      // Objek topup/additional bersarang: persen langsung.
      var nested = topupObjs.slice(0, -1);
      addPct = quotaPctFromObjects(nested, []);
    }
    if (addPct === null) {
      for (var t = 0; t < topupObjs.length; t++) {
        var total = quotaPick(topupObjs[t], [
          'topupTotal', 'total', 'totalTokens', 'quotaTotal'
        ]);
        var balance = quotaPick(topupObjs[t], [
          'topupBalance', 'balance', 'remaining',
          'remainingTokens', 'left', 'tokensLeft'
        ]);
        if (typeof total === 'number' && total > 0 &&
            typeof balance === 'number' && balance >= 0) {
          addPct = quotaNumPct((1 - balance / total) * 100);
          break;
        }
      }
    }
    if (!addLeft) {
      var leftLabel = quotaPick(sub, [
        'topupLeftLabel', 'additionalLeftText',
        'additionalLeftLabel'
      ]);
      if (typeof leftLabel === 'string') {
        addLeft = leftLabel.trim();
      }
    }
    var addPermanent = !!(
      quotaPick(sub, [
        'topupRowLabel', 'additionalRowLabel',
        'additionalLabel'
      ]) ||
      topupObjs.some(function (o) {
        var tot = quotaPick(o, [
          'topupTotal', 'total', 'totalTokens'
        ]);
        var bal = quotaPick(o, [
          'topupBalance', 'balance', 'remaining'
        ]);
        return (typeof tot === 'number' && tot > 0) ||
          (typeof bal === 'number' && bal > 0);
      }) ||
      /tidak\s+(?:pernah\s+)?kedaluwarsa|never\s+expires|permanen/i
        .test(addLeft)
    );

    if (weeklyPct === null && addPct === null) return null;
    return {
      planName: quotaCleanText(planName, 40),
      weeklyUsedPercent: weeklyPct,
      weeklyResetText: quotaCleanText(resetText, 80),
      weeklyResetAtEpochMs: resetAtEpochMs,
      additionalUsedPercent: addPct,
      additionalLeftText: quotaCleanText(addLeft, 80),
      additionalPermanent: addPermanent
    };
  }
  function quotaLooksLikeSubscription(obj) {
    if (!obj || typeof obj !== 'object' || Array.isArray(obj)) {
      return false;
    }
    return !!(
      obj.usage || obj.weeklyUsage || obj.weekly ||
      obj.topup || obj.additional || obj.additionalTokens ||
      obj.usageRowValueLabel || obj.usageRowLabel ||
      obj.statusSubtitle || obj.topupRowValueLabel ||
      quotaPick(obj, QUOTA_PCT_KEYS) !== undefined
    );
  }
  // Cari objek kuota rekursif terbatas; key subscription/
  // usage/quota/billing/plan diprioritaskan. Budget node
  // mencegah payload besar dipindai tanpa batas.
  function findQuotaInObject(root, budget) {
    if (!budget) budget = { nodes: 2000 };
    function visit(node, depth) {
      if (!node || typeof node !== 'object' || depth > 6) {
        return null;
      }
      if (--budget.nodes < 0) return null;
      if (Array.isArray(node)) {
        for (var i = 0; i < Math.min(node.length, 50); i++) {
          var fromArr = visit(node[i], depth + 1);
          if (fromArr) return fromArr;
        }
        return null;
      }
      if (quotaLooksLikeSubscription(node)) {
        var direct = parseSubscriptionObject(node);
        if (direct) return direct;
      }
      var keys = Object.keys(node);
      var priority = keys.filter(function (k) {
        return /subscription|usage|quota|billing|plan|tier|topup|additional/i
          .test(k);
      });
      var rest = keys.filter(function (k) {
        return priority.indexOf(k) === -1;
      });
      var ordered = priority.concat(rest).slice(0, 60);
      for (var j = 0; j < ordered.length; j++) {
        var child = node[ordered[j]];
        if (child && typeof child === 'object') {
          var found = visit(child, depth + 1);
          if (found) return found;
        }
      }
      return null;
    }
    return visit(root, 0);
  }
  // Penanda keberadaan saja untuk diagnostik aman:
  // nama field yang dicari, bukan nilainya.
  function collectQuotaDiagMarkers(text, diag) {
    if (!diag || !text) return;
    var probes = [
      ['subscription', '"subscription"'],
      ['percentUsed', 'percentUsed'],
      ['usedPercent', 'usedPercent'],
      ['resetsAt', 'resetsAt'],
      ['resetAt', 'resetAt'],
      ['usageRow', 'usageRow'],
      ['topup', 'topup'],
      ['batasMingguan', 'Batas mingguan'],
      ['digunakan', '% digunakan']
    ];
    diag.markers = diag.markers || {};
    for (var i = 0; i < probes.length; i++) {
      if (text.indexOf(probes[i][1]) !== -1) {
        diag.markers[probes[i][0]] = true;
      }
    }
  }
  // Ekstrak substring JSON seimbang dari posisi kurung
  // pertama (baris HTML/RSC bisa punya markup sesudahnya).
  function quotaExtractJson(s) {
    var start = -1;
    for (var i = 0; i < s.length; i++) {
      if (s[i] === '{' || s[i] === '[') { start = i; break; }
    }
    if (start < 0) return '';
    var depth = 0;
    var inStr = false;
    var esc = false;
    for (var j = start; j < s.length; j++) {
      var c = s[j];
      if (inStr) {
        if (esc) esc = false;
        else if (c === '\\') esc = true;
        else if (c === '"') inStr = false;
        continue;
      }
      if (c === '"') inStr = true;
      else if (c === '{' || c === '[') depth++;
      else if (c === '}' || c === ']') {
        depth--;
        if (depth === 0) return s.slice(start, j + 1);
      }
    }
    return '';
  }
  function parseRscText(text, diag) {
    if (!text) return null;
    var t = String(text);
    if (t.length > 1048576) t = t.slice(0, 1048576);
    collectQuotaDiagMarkers(t, diag);
    if (!/subscription|percentUsed|usedPercent|resetsAt|usageRow|Batas mingguan|% digunakan/i
        .test(t)) {
      return null;
    }
    // HTML GET '/' menyematkan JSON ter-escape.
    var variants = [t];
    if (t.indexOf('\\"') !== -1) {
      variants.push(t.replace(/\\"/g, '"').replace(/\\\\/g, '\\'));
    }
    for (var v = 0; v < variants.length; v++) {
      var lines = variants[v].split(/\r?\n/);
      var lineLimit = Math.min(lines.length, 600);
      for (var i = 0; i < lineLimit; i++) {
        var line = lines[i].trim();
        if (!line || line.length > 524288) continue;
        if (!/subscription|percentUsed|usedPercent|resetsAt|usageRow/i
            .test(line)) {
          continue;
        }
        var colonIdx = line.indexOf(':');
        var jsonPart = colonIdx > 0 && colonIdx <= 4
          ? line.slice(colonIdx + 1) : line;
        // Baris HTML bisa memuat JSON di tengah markup:
        // mulai dari kurung kurawal pertama bila perlu.
        if (jsonPart.charAt(0) !== '{' &&
            jsonPart.charAt(0) !== '[') {
          var brace = jsonPart.indexOf('{');
          if (brace < 0) continue;
          jsonPart = jsonPart.slice(brace);
        }
        try {
          var parsed;
          try {
            parsed = JSON.parse(jsonPart);
          } catch (e1) {
            var extracted = quotaExtractJson(jsonPart);
            if (!extracted) continue;
            parsed = JSON.parse(extracted);
          }
          if (diag && parsed && typeof parsed === 'object' &&
              !Array.isArray(parsed)) {
            diag.topKeys = Object.keys(parsed).slice(0, 30);
          }
          if (typeof emitEmailFromObject === 'function' &&
              parsed) {
            emitEmailFromObject(parsed, 0, false);
          }
          var quota = findQuotaInObject(parsed);
          if (quota) return quota;
        } catch (e) {}
      }
    }
    return null;
  }
  function extractDomUsageFromText(rawText) {
    var text = String(rawText || '').slice(0, 131072);
    if (!text ||
        !/%\s*(?:used|digunakan|terpakai)|weekly\s+limit|batas\s+mingguan|token\s+tambahan|additional\s+tokens/i
          .test(text)) {
      return null;
    }
    // textContent menggabungkan node tanpa pemisah:
    // sisipkan baris sebelum label kuota yang dikenal.
    text = text
      .replace(/(Usage|Penggunaan|Kuota Token|Batas mingguan|Weekly limit|Token tambahan|Additional tokens|Paket gratis|Free plan|Language|Bahasa|Appearance|Tampilan)/gi,
        '\n$1')
      .replace(/(\d{1,3}\s*%\s*(?:used|digunakan|terpakai)(?:\s*\([^)]+\))?)/gi,
        '$1\n');
    var lines = text.split(/\r?\n/)
      .map(function (s) { return s.trim(); })
      .filter(Boolean);
    var usageIdx = -1;
    var weeklyIdx = -1;
    for (var i = 0; i < lines.length; i++) {
      if (usageIdx < 0 &&
          /^(usage|penggunaan|kuota token|kuota)$/i.test(lines[i])) {
        usageIdx = i;
      }
      if (weeklyIdx < 0 &&
          /batas\s+mingguan|weekly\s+limit/i.test(lines[i])) {
        weeklyIdx = i;
      }
    }
    var start = usageIdx >= 0 ? usageIdx + 1
      : weeklyIdx >= 0 ? Math.max(0, weeklyIdx - 6) : 0;
    var slice = lines.slice(start, start + 28);
    var endIdx = slice.length;
    for (var j = 0; j < slice.length; j++) {
      if (/^(language|bahasa|appearance|tampilan|meta account|akun meta|redeem invite code|tukarkan kode undangan)$/i
          .test(slice[j])) {
        endIdx = j;
        break;
      }
    }
    var block = slice.slice(0, endIdx);
    var addIdx = -1;
    for (var k = 0; k < block.length; k++) {
      if (/additional\s+tokens|token\s+tambahan/i.test(block[k])) {
        addIdx = k;
        break;
      }
    }
    var weeklyLines = addIdx >= 0 ? block.slice(0, addIdx) : block;
    var addLines = addIdx >= 0 ? block.slice(addIdx) : [];
    var weeklyText = weeklyLines.join('\n');
    var addText = addLines.join('\n');

    var weeklyPctMatch = weeklyText.match(
      /(\d{1,3})\s*%\s*(?:used|digunakan|terpakai)/i
    ) || weeklyText.match(/(\d{1,3})\s*%/);
    var weeklyResetMatch = weeklyText.match(
      /(?:weekly\s+limit\s+resets?|batas\s+mingguan\s+(?:diatur\s+ulang|direset|reset)|diatur\s+ulang|direset)(?:\s+(?:on|pada))?\s+([^\n]+)/i
    );
    var planName = '';
    for (var p = 0; p < weeklyLines.length; p++) {
      var line = weeklyLines[p];
      if (/paket|plan|gratis|free|pro|plus|premium/i.test(line) &&
          !/%/.test(line) && line.length <= 40) {
        planName = line;
        break;
      }
    }
    if (!planName) {
      for (var q = 0; q < weeklyLines.length; q++) {
        var cand = weeklyLines[q];
        if (/%|\bweekly\b|batas mingguan|diatur ulang|upgrade|tingkatkan|never expires|tidak kedaluwarsa|token tambahan|additional/i
            .test(cand)) {
          continue;
        }
        if (cand.length >= 2 && cand.length <= 36) {
          planName = cand;
          break;
        }
      }
    }
    var addPctMatch = addText.match(
      /(\d{1,3})\s*%\s*(?:used|digunakan|terpakai)(?:\s*\(([^)]+)\))?/i
    );
    var addLeftMatch = addText.match(
      /\(([^)]*(?:sisa|left|token)[^)]*)\)/i
    );
    var addPermanent = /never\s+expires|tidak\s+(?:pernah\s+)?kedaluwarsa|permanen/i
      .test(addText);
    var weeklyPct = weeklyPctMatch
      ? quotaNumPct(parseInt(weeklyPctMatch[1], 10)) : null;
    var addPct = addPctMatch
      ? quotaNumPct(parseInt(addPctMatch[1], 10)) : null;
    if (weeklyPct === null && addPct === null) return null;
    return {
      planName: quotaCleanText(planName, 40),
      weeklyUsedPercent: weeklyPct,
      weeklyResetText: weeklyResetMatch
        ? quotaCleanResetText(weeklyResetMatch[1]) : '',
      weeklyResetAtEpochMs: 0,
      additionalUsedPercent: addPct,
      additionalLeftText: quotaCleanText(
        addPctMatch && addPctMatch[2]
          ? addPctMatch[2]
          : addLeftMatch ? addLeftMatch[1] : '',
        80
      ),
      additionalPermanent: addPermanent
    };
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
      extractDomUsageFromText: extractDomUsageFromText,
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
    window.__museQuotaSyncedAt = Date.now();
    var payload = {
      planName: parsed.planName,
      weeklyUsedPercent: parsed.weeklyUsedPercent,
      weeklyResetText: parsed.weeklyResetText,
      weeklyResetAtEpochMs: parsed.weeklyResetAtEpochMs || 0,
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
      if (!/usage|penggunaan|kuota/i.test(rawText)) continue;
      var parsed = extractDomUsageFromText(rawText);
      if (parsed) return parsed;
    }
    return null;
  }

  function rawFetch() {
    return window.__museRawFetch || window.fetch.bind(window);
  }

  // --- Jalur panel Pengaturan -> Penggunaan (vc23) ---
  // Diagnostik perangkat: Server Action 409, payload
  // halaman utama tanpa kuota, panel kuota tidak ada di
  // DOM sampai dibuka. Sync MANUAL membuka panel secara
  // programatis hanya lewat label allowlist; label
  // berbahaya (logout/hapus/reset/dsb.) tidak pernah
  // diklik. Sync otomatis tidak mengklik apa pun.
  var QUOTA_DANGEROUS_LABEL_RE = /(logout|log out|sign out|keluar|hapus|delete|remove|reset|nonaktifkan|deactivate|tutup akun|close account|bayar|pay|upgrade|tingkatkan|berlangganan sekarang|subscribe)/i;
  var QUOTA_SETTINGS_LABEL_RE = /^(pengaturan|settings|setelan|akun\s*(?:&|dan|and)\s*(?:pengaturan|settings)|account\s*(?:&|and)\s*settings)(\s|[:\-&]|$)/i;
  var QUOTA_USAGE_LABEL_RE = /^(penggunaan|usage|kuota|quota|langganan|subscription|batas penggunaan|usage limits?)(\s|[:\-]|$)/i;
  var QUOTA_GENERAL_LABEL_RE = /^(umum|general)(\s|[:\-]|$)/i;
  var QUOTA_PROFILE_LABEL_RE = /(profil|profile|akun|account|menu|lainnya|more)/i;
  function quotaWait(ms) {
    return new Promise(function(resolve) {
      setTimeout(resolve, ms);
    });
  }
  function quotaElLabel(el) {
    try {
      var raw = el.getAttribute('aria-label') ||
        el.getAttribute('title') || el.textContent || '';
      return String(raw).replace(/\s+/g, ' ').trim()
        .slice(0, 80);
    } catch (e) { return ''; }
  }
  function quotaElVisible(el, relaxed) {
    try {
      var rect = el.getBoundingClientRect();
      // relaxed (item menu/panel): rect > 0 cukup, abaikan
      // transform/opacity selama transisi buka menu.
      var min = relaxed ? 0 : 2;
      if (!rect || rect.width <= min || rect.height <= min) {
        return false;
      }
      var style = window.getComputedStyle(el);
      return style.display !== 'none' &&
        style.visibility !== 'hidden';
    } catch (e) { return false; }
  }
  function quotaElInMenu(el) {
    try {
      var role = el.getAttribute('role') || '';
      if (/^menuitem/.test(role) || role === 'option') return true;
      return !!(el.closest && el.closest(
        '[role="menu"], [role="listbox"], [role="dialog"]'
      ));
    } catch (e) { return false; }
  }
  function quotaPanelCandidates() {
    var out = [];
    try {
      var els = document.querySelectorAll(
        'button, [role="button"], [role="menuitem"], ' +
        '[role="menuitemradio"], [role="menuitemcheckbox"], ' +
        '[role="tab"], [role="option"], a, [aria-haspopup], ' +
        '[role="menu"] [role="menuitem"], [data-testid], ' +
        '[data-testid*="dock" i], [data-testid*="nav" i], ' +
        '[data-testid*="menu" i], [data-testid*="more" i], ' +
        '[data-testid*="profile" i], ' +
        '[data-testid*="account" i], ' +
        '[data-testid*="settings" i]'
      );
      var limit = Math.min(els.length, 1500);
      for (var i = 0; i < limit; i++) {
        var el = els[i];
        if (!quotaElVisible(el, quotaElInMenu(el))) continue;
        var label = quotaElLabel(el);
        var testid = '';
        try {
          testid = el.getAttribute('data-testid') || '';
        } catch (e) {}
        if (!label && !testid && el.tagName !== 'BUTTON') continue;
        if (QUOTA_DANGEROUS_LABEL_RE.test(label) ||
            QUOTA_DANGEROUS_LABEL_RE.test(testid)) {
          continue;
        }
        out.push({
          el: el, label: label, testid: testid,
          isAnchor: el.tagName === 'A'
        });
      }
    } catch (e) {}
    return out;
  }
  // kind: 'settings' | 'usage' | 'profile'. Skor label
  // persis > testid > label mengandung; anchor kalah
  // dari button agar route tidak berpindah sembarangan.
  function findQuotaPanelTrigger(kind, clicked) {
    var labelRe = kind === 'settings'
      ? QUOTA_SETTINGS_LABEL_RE
      : kind === 'usage'
        ? QUOTA_USAGE_LABEL_RE
        : kind === 'general' ? QUOTA_GENERAL_LABEL_RE : QUOTA_PROFILE_LABEL_RE;
    var testidRe = kind === 'settings'
      ? /(settings|pengaturan)/i
      : kind === 'usage'
        ? /(usage|penggunaan|subscription|langganan|quota|kuota)/i
        : kind === 'general' ? /(general|umum)/i : /(profile|profil|account|akun|avatar|user-menu|dock-more)/i;
    var best = null;
    var bestScore = 0;
    var candidates = quotaPanelCandidates();
    for (var i = 0; i < candidates.length; i++) {
      var cand = candidates[i];
      // Elemen yang sudah diklik tidak diklik lagi; tanpa ini
      // dock-more terpilih ulang tiap langkah dan menu yang
      // baru terbuka malah tertutup lagi (diagnostik vc24).
      if (clicked && clicked[quotaTriggerKey(cand)]) continue;
      var score = 0;
      if (labelRe.test(cand.label)) {
        score = cand.label.length <= 24 ? 100 : 70;
      }
      if (testidRe.test(cand.testid)) {
        score = Math.max(score, 85);
      }
      if (kind === 'profile' &&
          QUOTA_SETTINGS_LABEL_RE.test(cand.label)) {
        score = 0;
      }
      if (cand.isAnchor) score -= 25;
      if (score > bestScore) {
        bestScore = score;
        best = cand;
      }
    }
    return bestScore >= 50 ? best : null;
  }
  function quotaComposerHasDraft() {
    try {
      var els = document.querySelectorAll(
        'textarea, [contenteditable="true"]'
      );
      for (var i = 0; i < Math.min(els.length, 20); i++) {
        var el = els[i];
        if (!quotaElVisible(el)) continue;
        var hint = String(
          el.getAttribute('placeholder') ||
          el.getAttribute('aria-label') || ''
        );
        if (/cari|search/i.test(hint)) continue;
        var text = String(
          el.value || el.textContent || ''
        ).trim();
        if (text.length > 0) return true;
      }
    } catch (e) {}
    return false;
  }
  function quotaClickTrigger(cand) {
    var el = cand.el;
    try {
      el.scrollIntoView({ block: 'nearest' });
    } catch (e) {}
    try {
      if (el.focus) el.focus({ preventScroll: true });
    } catch (e) {}
    // Urutan event realistis seperti ketukan asli: sebagian menu
    // muse.ai hanya bereaksi pada pointerdown/mousedown, bukan
    // el.click() sintetis saja (diagnostik vc24: dock_opened tapi
    // item Pengaturan tidak pernah muncul).
    try {
      var rect = el.getBoundingClientRect();
      var cx = rect ? rect.left + rect.width / 2 : 0;
      var cy = rect ? rect.top + rect.height / 2 : 0;
      var types = [
        'pointerdown', 'mousedown', 'pointerup', 'mouseup', 'click'
      ];
      for (var i = 0; i < types.length; i++) {
        var type = types[i];
        var down = type === 'pointerdown' || type === 'mousedown';
        var init = {
          bubbles: true, cancelable: true, view: window,
          clientX: cx, clientY: cy, button: 0,
          buttons: down ? 1 : 0
        };
        var ev;
        if (type.indexOf('pointer') === 0 &&
            typeof PointerEvent === 'function') {
          init.pointerId = 1;
          init.pointerType = 'mouse';
          init.isPrimary = true;
          ev = new PointerEvent(type, init);
        } else {
          ev = new MouseEvent(type, init);
        }
        el.dispatchEvent(ev);
      }
      return true;
    } catch (e) {
      try {
        el.click();
        return true;
      } catch (e2) { return false; }
    }
  }
  var QUOTA_PANEL_MARKER_RE = /(dock|nav|menu|more|profile|profil|account|akun|settings|pengaturan|usage|penggunaan|subscription|langganan|quota|kuota)/i;
  function collectQuotaPanelMarkers() {
    var markers = [];
    try {
      var els = document.querySelectorAll(
        '[data-testid], [aria-label], [title]'
      );
      var limit = Math.min(els.length, 1200);
      for (var i = 0; i < limit && markers.length < 20; i++) {
        var attrs = [
          els[i].getAttribute('data-testid'),
          els[i].getAttribute('aria-label'),
          els[i].getAttribute('title')
        ];
        for (var j = 0; j < attrs.length; j++) {
          var cand = String(attrs[j] || '').trim().slice(0, 72);
          if (cand && QUOTA_PANEL_MARKER_RE.test(cand) &&
              markers.indexOf(cand) === -1) {
            markers.push(cand);
            if (markers.length >= 20) break;
          }
        }
      }
    } catch (e) {}
    return markers;
  }
  function quotaTrpcSnapshot() {
    try {
      return ((window.__museOpsDiag &&
        window.__museOpsDiag.trpcProcedures) || []).slice();
    } catch (e) { return []; }
  }
  async function quotaPollParse(timeoutMs, onPoll) {
    var waited = 0;
    while (waited <= timeoutMs) {
      if (onPoll) onPoll();
      var parsed = extractDomUsage();
      if (parsed) return parsed;
      await quotaWait(500);
      waited += 500;
    }
    return null;
  }
  function quotaTriggerKey(cand) {
      var key = String(cand.testid || '') + '|' +
        String(cand.label || '').toLowerCase();
      if (key === '|') {
        try {
          var r = cand.el.getBoundingClientRect();
          key += Math.round(r.left) + ',' + Math.round(r.top);
        } catch (e) {}
      }
      return key;
  }
  async function quotaPollNext(clicked, timeoutMs, onPoll, kinds) {
    var waited = 0;
    var allowed = kinds || ['usage', 'settings', 'profile'];
    while (waited <= timeoutMs) {
      if (onPoll) onPoll();
      var parsed = extractDomUsage();
      if (parsed) return { parsed: parsed };
      var hasTrigger = false;
      for (var k = 0; k < allowed.length; k++) {
        if (findQuotaPanelTrigger(allowed[k], clicked)) {
          hasTrigger = true;
          break;
        }
      }
      if (hasTrigger) {
        return { hasTrigger: true };
      }
      await quotaWait(500);
      waited += 500;
    }
    return {};
  }
  // Panel Pengaturan terlihat bila heading Pengaturan/Settings
  // tampil bersama item Umum/General atau Browser, atau kedua
  // item itu tampil bersama (bukti video vc27: daftar
  // Umum/Browser/Konektor/Dompet tertinggal sesudah overlay).
  function quotaSettingsPanelVisible() {
    var heading = false;
    var general = false;
    var browser = false;
    var generalHeading = false;
    try {
      var els = document.querySelectorAll(
        'h1, h2, h3, [role="heading"], button, [role="button"], ' +
        '[role="menuitem"], [role="tab"], a, [data-testid]'
      );
      var limit = Math.min(els.length, 1500);
      for (var i = 0; i < limit; i++) {
        var el = els[i];
        if (!quotaElVisible(el, true)) continue;
        try {
          if (window.getComputedStyle(el).opacity === '0') continue;
        } catch (e) {}
        var label = quotaElLabel(el);
        var tag = el.tagName || '';
        var role = '';
        try { role = el.getAttribute('role') || ''; } catch (e) {}
        if (/^(pengaturan|settings)$/i.test(label) &&
            (/^H[123]$/.test(tag) || role === 'heading')) {
          heading = true;
        } else if (/^(umum|general)$/i.test(label) &&
            (/^H[123]$/.test(tag) || role === 'heading')) {
          generalHeading = true;
        } else if (/^(umum|general)$/i.test(label)) {
          general = true;
        } else if (/^browser$/i.test(label)) {
          browser = true;
        }
      }
    } catch (e) {}
    var generalPage = false;
    if (generalHeading) {
      try {
        var bodyText = (document.body && document.body.innerText) || '';
        generalPage = /(penggunaan|usage|paket gratis|free plan|akun meta)/i
          .test(bodyText);
      } catch (e) {}
    }
    return (heading && (general || browser)) || (general && browser) ||
      generalPage;
  }
  async function quotaWaitPanelClosed(timeoutMs) {
    var waited = 0;
    while (waited <= timeoutMs) {
      if (!quotaSettingsPanelVisible()) return true;
      await quotaWait(200);
      waited += 200;
    }
    return !quotaSettingsPanelVisible();
  }
  // Panah kembali di header subhalaman (mis. Umum): button kecil
  // di kiri heading Umum/Pengaturan, sejajar vertikal dengannya.
  function quotaIsHeaderBackArrow(cand) {
    try {
      var el = cand.el;
      if (!el || (el.tagName !== 'BUTTON' &&
          el.getAttribute('role') !== 'button')) return false;
      if (cand.label && cand.label.length > 24) return false;
      var rect = el.getBoundingClientRect();
      if (!rect || rect.width < 8 || rect.width > 80 ||
          rect.height < 8 || rect.height > 80) return false;
      var heads = document.querySelectorAll(
        'h1, h2, h3, [role="heading"]'
      );
      for (var i = 0; i < Math.min(heads.length, 40); i++) {
        var h = heads[i];
        if (!quotaElVisible(h, true)) continue;
        if (!/^(umum|general|pengaturan|settings)$/i
            .test(quotaElLabel(h))) continue;
        var hr = h.getBoundingClientRect();
        var overlap = Math.min(rect.bottom, hr.bottom) -
          Math.max(rect.top, hr.top);
        if (rect.right <= hr.left + 8 && overlap > 4) return true;
      }
    } catch (e) {}
    return false;
  }
  // Penutupan panel TERVERIFIKASI (vc28): tiap langkah diverifikasi
  // panel benar-benar tidak terlihat lagi sebelum status selesai
  // dilaporkan / overlay native dilepas. Urutan: tombol
  // kembali/tutup header (diulang, mis. Umum -> daftar -> tutup),
  // backdrop, Escape, history.back() bila route berubah.
  // Label berbahaya (Logout dsb) tidak pernah diklik; kandidat
  // sudah tersaring QUOTA_DANGEROUS_LABEL_RE.
  async function closeQuotaPanel(initialPath, noteStage) {
    function note(stage) {
      if (noteStage) {
        try { noteStage(stage); } catch (e) {}
      }
    }
    try {
      if (!quotaSettingsPanelVisible()) {
        note('panel_closed');
        return true;
      }
      var tried = {};
      for (var round = 0; round < 4; round++) {
        var candidates = quotaPanelCandidates();
        var best = null;
        var bestScore = 0;
        for (var i = 0; i < candidates.length; i++) {
          var cand = candidates[i];
          if (tried[quotaTriggerKey(cand)]) continue;
          var score = 0;
          if (quotaIsHeaderBackArrow(cand)) score = 95;
          else if (/^(kembali|back)$/i.test(cand.label)) score = 100;
          else if (/^(tutup|close)$/i.test(cand.label)) score = 90;
          else if (/(^|[-_])back($|[-_])/i.test(cand.testid)) score = 80;
          else if (/(^|[-_])close($|[-_])/i.test(cand.testid)) score = 70;
          if (score > bestScore) {
            bestScore = score;
            best = cand;
          }
        }
        if (!best) break;
        tried[quotaTriggerKey(best)] = true;
        quotaClickTrigger(best);
        if (await quotaWaitPanelClosed(700)) {
          note('panel_closed');
          return true;
        }
      }
      // Klik backdrop/overlay/scrim di luar panel bila ada.
      try {
        var backs = document.querySelectorAll(
          '[data-testid*="backdrop" i], [data-testid*="scrim" i], ' +
          '[class*="backdrop"], [class*="scrim"]'
        );
        for (var b = 0; b < Math.min(backs.length, 3); b++) {
          if (!quotaElVisible(backs[b], true)) continue;
          quotaClickTrigger({ el: backs[b], label: '', testid: '' });
          if (await quotaWaitPanelClosed(700)) {
            note('panel_closed');
            return true;
          }
        }
      } catch (e) {}
      for (var esc = 0; esc < 2; esc++) {
        document.dispatchEvent(new KeyboardEvent('keydown', {
          key: 'Escape', code: 'Escape', bubbles: true
        }));
        document.dispatchEvent(new KeyboardEvent('keyup', {
          key: 'Escape', code: 'Escape', bubbles: true
        }));
        if (await quotaWaitPanelClosed(700)) {
          note('panel_closed');
          return true;
        }
      }
      for (var h = 0; h < 2; h++) {
        if (!initialPath || location.pathname === initialPath ||
            !window.history || window.history.length <= 1) break;
        window.history.back();
        if (await quotaWaitPanelClosed(700)) {
          note('panel_closed');
          return true;
        }
      }
      if (!quotaSettingsPanelVisible()) {
        note('panel_closed');
        return true;
      }
      note('panel_close_failed');
      return false;
    } catch (e) {
      note('panel_close_failed');
      return false;
    }
  }
  // Buka panel kuota sebagai state machine maks 4 klik:
  // dock/profil -> Pengaturan -> Penggunaan (urutan menu muse.ai
  // bisa bertingkat). Tiap langkah: parse dulu, lalu usage,
  // settings, terakhir profile/dock. Elemen yang sudah diklik
  // (testid+label) tidak diklik lagi. Hasil {parsed} atau
  // {failCode}; urutan tahap di diag.panelStages.
  async function openUsagePanelQuota(diag) {
    diag.panelStage = 'not_started';
    diag.panelStages = [];
    var trpcBefore = quotaTrpcSnapshot();
    var initialPath = '';
    try { initialPath = location.pathname; } catch (e) {}
    var result = { failCode: 'failed_sync' };
    var openedPanel = false;
    var settingsOpened = false;
    var clicked = {};
    // Penanda digabung selama alur (termasuk sesudah klik dock),
    // bukan hanya di akhir saat panel mungkin sudah tertutup.
    var panelMarkers = [];
    function noteMarkers() {
      var found = collectQuotaPanelMarkers();
      for (var i = 0; i < found.length; i++) {
        if (panelMarkers.indexOf(found[i]) === -1 &&
            panelMarkers.length < 20) {
          panelMarkers.push(found[i]);
        }
      }
      diag.panelMarkers = panelMarkers.slice();
    }
    function noteStage(stage) {
      diag.panelStage = stage;
      if (diag.panelStages[diag.panelStages.length - 1] !== stage) {
        diag.panelStages.push(stage);
      }
    }
    try {
      noteMarkers();
      for (var step = 0; step < 4; step++) {
        var direct = extractDomUsage();
        if (direct) {
          noteStage('parsed');
          result = { parsed: direct };
          return result;
        }
                        var kind = null;
        var trigger = findQuotaPanelTrigger('usage', clicked);
        if (trigger) {
          kind = 'usage';
        } else if (settingsOpened) {
          // Panel Pengaturan tanpa item Penggunaan (bukti
          // video vc25): klik Umum/General, bukan dock lagi.
          trigger = findQuotaPanelTrigger('general', clicked);
          if (trigger) kind = 'general';
        } else if (!settingsOpened) {
          // vc26: sesudah Pengaturan terbuka JANGAN klik dock/
          // profil lagi (bukti vc25: dock kedua menutup panel
          // dan menimpa kuota yang sudah terbaca).
          trigger = findQuotaPanelTrigger('settings', clicked);
          if (trigger) {
            kind = 'settings';
          } else {
            trigger = findQuotaPanelTrigger('profile', clicked);
            if (trigger) kind = 'profile';
          }
        }
        if (!trigger) break;
        if (trigger.isAnchor && quotaComposerHasDraft()) {
          noteStage('draft_present');
          result = { failCode: 'failed_panel_draft' };
          return result;
        }
        clicked[quotaTriggerKey(trigger)] = true;
        openedPanel = true;
        quotaClickTrigger(trigger);
        if (kind === 'usage') {
          noteStage('usage_opened');
          var parsed = await quotaPollParse(8000, noteMarkers);
          if (parsed) {
            noteStage('parsed');
            result = { parsed: parsed };
          } else {
            noteStage('quota_text_not_found');
            result = { failCode: 'failed_panel_text' };
          }
          return result;
        }
        if (kind === 'general') {
          noteStage('general_opened');
          var afterGeneral = await quotaPollNext(
            clicked, 8000, noteMarkers, ['usage']
          );
          if (afterGeneral.parsed) {
            noteStage('parsed');
            result = { parsed: afterGeneral.parsed };
            return result;
          }
          if (!afterGeneral.hasTrigger) {
            noteStage('quota_text_not_found');
            result = { failCode: 'failed_panel_text' };
            return result;
          }
          continue;
        }
        noteStage(kind === 'settings' ? 'settings_opened' : 'dock_opened');
                if (kind === 'settings') settingsOpened = true;
        // Di panel Pengaturan: polling parse kuota maks 8 dtk,
        // hanya item Penggunaan yang boleh diklik berikutnya.
        var next = settingsOpened
          ? await quotaPollNext(clicked, 8000, noteMarkers, ['usage', 'general'])
          : await quotaPollNext(clicked, 4000, noteMarkers);
        if (next.parsed) {
          noteStage('parsed');
          result = { parsed: next.parsed };
          return result;
        }
        if (!next.hasTrigger) break;
      }
      if (diag.panelStages.indexOf('settings_opened') !== -1) {
        noteStage('usage_item_not_found');
        result = { failCode: 'failed_panel_usage' };
      } else {
        noteStage('settings_trigger_not_found');
        result = { failCode: 'failed_panel_settings' };
      }
      return result;
    } catch (e) {
      return result;
    } finally {
      noteMarkers();
      var trpcAfter = quotaTrpcSnapshot();
      diag.panelTrpcProcedures = trpcAfter.filter(
        function(name) {
          return trpcBefore.indexOf(name) === -1;
        }
      ).slice(0, 20);
      if (openedPanel) {
        await closeQuotaPanel(initialPath, noteStage);
      }
    }
  }
  async function resolveSubscriptionActionId(force) {
    if (force) window.__museSubActionId = null;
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
          var actionNames = '(?:fetchSubscriptionAction|getSubscriptionAction|fetchSubscription|getSubscription|subscriptionAction)';
          var m = txt.match(new RegExp(
            '["\']([0-9a-f]{40,42})["\'][^;\\n]{0,160}["\']' +
            actionNames + '["\']'
          )) || txt.match(new RegExp(
            '["\']' + actionNames +
            '["\'][^;\\n]{0,160}["\']([0-9a-f]{40,42})["\']'
          ));
          if (m && /^[0-9a-f]{40,42}$/.test(m[1])) {
            window.__museSubActionId = m[1];
            return m[1];
          }
        } catch (e) {}
      }
    } catch (e) {}
    return FALLBACK_SUB_ACTION_ID;
  }

  async function postSubscriptionAction(actionId, diag) {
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
    if (diag) diag.actionHttpStatus = res ? res.status : null;
    if (res && res.status === 401) emitSession(parseSessionPayload(null, 401));
    if (res && res.ok) {
      var txt = await res.text();
      return parseRscText(String(txt || '').slice(0, 1048576), diag);
    }
    return null;
  }

  async function fetchQuotaDirect(isManual) {
    if (window.__museQuotaFetching) return false;
    window.__museQuotaFetching = true;
    var diag = { markers: {}, topKeys: [] };
    window.__museQuotaDiag = diag;
    try {
      var actionId = await resolveSubscriptionActionId(false);
      if (!/^[0-9a-f]{40,42}$/.test(actionId)) return false;
      var parsed = await postSubscriptionAction(actionId, diag);
      if (!parsed && isManual) {
        // Id tersimpan bisa basi sesudah deploy muse.ai.
        var freshId = await resolveSubscriptionActionId(true);
        if (freshId && freshId !== actionId &&
            /^[0-9a-f]{40,42}$/.test(freshId)) {
          parsed = await postSubscriptionAction(freshId, diag);
        }
      }
      if (!parsed) {
        // Fallback GET '/' same-origin (payload RSC/HTML awal).
        try {
          var getRes = await rawFetch()(location.origin + '/', {
            method: 'GET',
            credentials: 'include',
            headers: { Accept: 'text/x-component, text/html' },
          });
          diag.getHttpStatus = getRes ? getRes.status : null;
          if (getRes && getRes.ok) {
            var getTxt = await getRes.text();
            parsed = parseRscText(
              String(getTxt || '').slice(0, 1048576), diag,
            );
          }
        } catch (e) {}
      }
      if (parsed) return emitQuota(parsed, isManual, 'server-action');
    } catch (e) {
      // Gagal diam-diam: dashboard tetap menampilkan data terakhir.
    } finally {
      window.__museQuotaFetching = false;
    }
    return false;
  }

  window.__museSyncQuotaNow = async function (isManual) {
    // Sync otomatis dibatasi (pola Android): sukses <60 dtk atau
    // percobaan <30 dtk lalu tidak memicu jaringan lagi.
    if (!isManual && window.__museQuotaSyncedAt &&
        Date.now() - window.__museQuotaSyncedAt < 60000) {
      return true;
    }
    if (!isManual && window.__museQuotaSyncAttemptAt &&
        Date.now() - window.__museQuotaSyncAttemptAt < 30000) {
      return false;
    }
    window.__museQuotaSyncAttemptAt = Date.now();
    var quotaBaselineAt = window.__museQuotaSyncedAt || 0;
    var ok = await fetchQuotaDirect(isManual);
    if (!ok) ok = emitQuota(extractDomUsage(), isManual, 'usage-panel');
    var failCode = 'failed_sync';
    if (!ok && isManual) {
      // Jalur panel Pengaturan -> Penggunaan (allowlist label);
      // sync otomatis tidak mengklik apa pun.
      var diag = window.__museQuotaDiag || { markers: {}, topKeys: [] };
      window.__museQuotaDiag = diag;
      var panel = await openUsagePanelQuota(diag);
      if (panel && panel.parsed) {
        ok = emitQuota(panel.parsed, isManual, 'usage-panel');
      } else if (panel && panel.failCode) {
        failCode = panel.failCode;
      }
    }
    if (!ok && isManual && window.__museQuotaSyncedAt &&
        window.__museQuotaSyncedAt !== quotaBaselineAt) {
      // Rekonsiliasi vc26: kuota terbaca observer selama panel
      // terbuka -> sukses, bukan gagal.
      ok = true;
    }
    if (!ok && isManual) {
      try {
        if (bridge() && bridge().onQuotaSyncFailed) {
          bridge().onQuotaSyncFailed(failCode);
        }
      } catch (e) {}
    }
    return ok;
  };
  // Alias nama Android supaya pola pemanggilan sama.
  window.__museSyncUsageNow = window.__museSyncQuotaNow;

  window.addEventListener('muse-quota-sync-requested', function () {
    window.__museSyncQuotaNow(true);
  });
  // Sync otomatis dari timer/fokus main process (bukan manual:
  // throttle di atas tetap berlaku, gagal tidak memunculkan toast).
  window.addEventListener('muse-quota-sync-auto-requested', function () {
    window.__museSyncQuotaNow(false);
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
