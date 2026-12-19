'use strict';
/**
 * Logika murni v2.0.0 (tanpa Electron) — port pola Android
 * muse-multi v1.3.1 (MuseWebViewManager.kt / Models.kt /
 * MonitorPage.kt) ke fungsi yang bisa di-unit-test di Node.
 *
 * Semua data di sini best-effort dari UI/sesi muse.ai akun itu
 * sendiri. Nilai null / '' berarti "belum terbaca" — tidak pernah
 * diisi tebakan. Modul ini tidak pernah menerima / menyimpan
 * token, cookie, atau isi chat.
 */

const QUICK_ACTIONS = [
  { id: 'chats', label: 'Chats', testId: 'hatch-chat-switcher-trigger' },
  { id: 'search', label: 'Search', testId: 'hatch-nav-search' },
  { id: 'settings', label: 'Settings', testId: 'hatch-dock-more' },
];

function cleanText(value, max) {
  return String(value == null ? '' : value)
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, max || 120);
}

function clampPct(value) {
  if (typeof value !== 'number' || !Number.isFinite(value)) return null;
  const n = Math.round(value);
  return n >= 0 && n <= 100 ? n : null;
}

/** Interval refresh berkala kuota jendela akun terbuka. */
const QUOTA_REFRESH_INTERVAL_MS = 15 * 60 * 1000;
/** Sync lebih lama dari ini dianggap basi walau reset belum lewat. */
const QUOTA_STALE_SYNC_AGE_MS = 24 * 60 * 60 * 1000;

// Rentang epoch reset yang masuk akal (2020..2100 ms).
const MIN_RESET_EPOCH_MS = 1577836800000;
const MAX_RESET_EPOCH_MS = 4102444800000;

/** Epoch ms reset valid atau 0 (belum terbaca). */
function sanitizeResetEpochMs(value) {
  if (typeof value !== 'number' || !Number.isFinite(value)) return 0;
  const n = Math.round(value);
  return n >= MIN_RESET_EPOCH_MS && n <= MAX_RESET_EPOCH_MS ? n : 0;
}

/** usage.resetsAt (detik epoch; nilai sangat besar = ms) -> epoch ms. */
function resetEpochMsFromResetsAt(resetsAt) {
  if (typeof resetsAt !== 'number' || !Number.isFinite(resetsAt) || resetsAt <= 0) return 0;
  return sanitizeResetEpochMs(resetsAt > 100000000000 ? resetsAt : resetsAt * 1000);
}

/**
 * Data kuota tersimpan sudah basi: reset mingguan terlewati tanpa
 * sync sesudahnya, waktu sync tidak diketahui, atau sync terakhir
 * sangat lama. Persen lama tidak boleh tampil sebagai data kini.
 */
function quotaIsStale(quota, nowMs) {
  if (!quota || typeof quota !== 'object') return false;
  const now = typeof nowMs === 'number' ? nowMs : Date.now();
  const syncedAt = typeof quota.checkedAt === 'number' ? quota.checkedAt : 0;
  if (syncedAt <= 0) return true;
  const resetAt = sanitizeResetEpochMs(quota.weeklyResetAtEpochMs);
  if (resetAt > 0 && now >= resetAt && syncedAt < resetAt) return true;
  return now - syncedAt > QUOTA_STALE_SYNC_AGE_MS;
}

/** Kuota perlu sync ulang: belum pernah, >15 menit, atau reset lewat. */
function quotaNeedsSync(quota, nowMs) {
  const now = typeof nowMs === 'number' ? nowMs : Date.now();
  if (!quota || typeof quota !== 'object') return true;
  const syncedAt = typeof quota.checkedAt === 'number' ? quota.checkedAt : 0;
  if (syncedAt <= 0) return true;
  const resetAt = sanitizeResetEpochMs(quota.weeklyResetAtEpochMs);
  if (resetAt > 0 && now >= resetAt && syncedAt < resetAt) return true;
  return now - syncedAt >= QUOTA_REFRESH_INTERVAL_MS;
}

// --- Allowlist label panel Pengaturan -> Penggunaan (vc23) ---
// Hanya label ini yang boleh diklik programatis saat sync manual;
// label berbahaya tidak pernah lolos. Dicerminkan di injected ops
// dan Android QuotaLogic.
const QUOTA_DANGEROUS_LABEL_RE = /(logout|log out|sign out|keluar|hapus|delete|remove|reset|nonaktifkan|deactivate|tutup akun|close account|bayar|pay|upgrade|tingkatkan|berlangganan sekarang|subscribe)/i;
const QUOTA_SETTINGS_LABEL_RE = /^(pengaturan|settings|setelan|akun\s*(?:&|dan|and)\s*(?:pengaturan|settings)|account\s*(?:&|and)\s*settings)(\s|[:\-&]|$)/i;
const QUOTA_USAGE_LABEL_RE = /^(penggunaan|usage|kuota|quota|langganan|subscription|batas penggunaan|usage limits?)(\s|[:\-]|$)/i;
const QUOTA_GENERAL_LABEL_RE = /^(umum|general)(\s|[:\-]|$)/i;
const QUOTA_PROFILE_LABEL_RE = /(profil|profile|akun|account|menu|lainnya|more)/i;

function cleanPanelLabel(label) {
  return String(label || '').trim().replace(/\s+/g, ' ');
}
function isDangerousPanelLabel(label) {
  return QUOTA_DANGEROUS_LABEL_RE.test(cleanPanelLabel(label));
}
function isSettingsPanelLabel(label) {
  const clean = cleanPanelLabel(label);
  return clean.length >= 2 && clean.length <= 60 &&
    !isDangerousPanelLabel(clean) && QUOTA_SETTINGS_LABEL_RE.test(clean);
}
function isUsagePanelLabel(label) {
  const clean = cleanPanelLabel(label);
  return clean.length >= 2 && clean.length <= 60 &&
    !isDangerousPanelLabel(clean) && QUOTA_USAGE_LABEL_RE.test(clean);
}
function isGeneralPanelLabel(label) {
  const clean = cleanPanelLabel(label);
  return clean.length >= 2 && clean.length <= 60 &&
    !isDangerousPanelLabel(clean) && QUOTA_GENERAL_LABEL_RE.test(clean);
}
function isProfilePanelLabel(label) {
  const clean = cleanPanelLabel(label);
  return clean.length >= 2 && clean.length <= 60 &&
    !isDangerousPanelLabel(clean) && !isSettingsPanelLabel(clean) &&
    !isUsagePanelLabel(clean) && !isGeneralPanelLabel(clean) &&
    QUOTA_PROFILE_LABEL_RE.test(clean);
}
// vc26: sesudah Pengaturan terbuka hanya item Penggunaan yang
// boleh diklik; dock/profil lagi menutup panel (bukti vc25).
function quotaPanelTriggerKinds(settingsOpened) {
  return settingsOpened ? ['usage', 'general'] : ['usage', 'settings', 'profile'];
}
// vc26: callback kuota selama attempt manual = sukses walau
// alur panel melaporkan failCode sesudahnya.
function quotaManualSyncSucceeded(baselineAt, latestCapturedAt, capturedDuringAttempt) {
  return !!capturedDuringAttempt ||
    (latestCapturedAt > 0 && latestCapturedAt !== baselineAt);
}
function quotaSyncFailureReason(code) {
  switch (code) {
    case 'failed_panel_settings':
      return 'panel Pengaturan tidak ketemu di halaman akun';
    case 'failed_panel_usage':
      return 'menu Penggunaan tidak ketemu di panel Pengaturan';
    case 'failed_panel_text':
      return 'panel Penggunaan terbuka tapi teks kuota tidak terbaca';
    case 'failed_panel_draft':
      return 'ada draft pesan belum terkirim, panel kuota tidak dibuka agar draft tidak terganggu';
    default:
      return 'kuota belum terbaca dari halaman akun';
  }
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

/** Validasi ketat payload kuota dari halaman sebelum disimpan. */
function validateQuota(payload) {
  if (!payload || typeof payload !== 'object') return null;
  const weekly = clampPct(payload.weeklyUsedPercent);
  const additional = clampPct(payload.additionalUsedPercent);
  if (weekly === null && additional === null) return null;
  return {
    planName: cleanText(payload.planName, 40),
    weeklyUsedPercent: weekly,
    weeklyResetText: cleanText(payload.weeklyResetText, 80),
    weeklyResetAtEpochMs: sanitizeResetEpochMs(payload.weeklyResetAtEpochMs),
    additionalUsedPercent: additional,
    additionalLeftText: cleanText(payload.additionalLeftText, 80),
    additionalPermanent: !!payload.additionalPermanent,
  };
}

/**
 * Nama companion/akun terdeteksi. Hanya dari konteks akun (judul
 * "Chat — <nama>" / elemen identity), bukan isi chat. Email dan
 * label generik ditolak supaya tidak salah tampil sebagai nama.
 */
function cleanDetectedName(value) {
  const name = cleanText(value, 60);
  if (!name || name.length < 2) return '';
  if (/@/.test(name)) return '';
  if (/^(muse|muse ai|chat|new chat|settings|pengaturan)$/i.test(name)) return '';
  return name;
}

function extractNameFromTitle(title) {
  const m = String(title || '').match(/Chat\s*[—-]\s*(.+)$/i);
  return m ? cleanDetectedName(m[1]) : '';
}

/**
 * Jumlah pending approvals dari teks panel status. null = panel
 * tidak terbaca; panel terbaca tanpa angka = 0 (pola Android).
 */
function extractApprovalsCount(panelText) {
  const text = String(panelText || '');
  if (!text.trim()) return null;
  const m = text.match(/Approvals?\s*\(?(\d+)\)?/i);
  if (m) {
    const n = parseInt(m[1], 10);
    return Number.isFinite(n) && n >= 0 && n <= 999 ? n : null;
  }
  return 0;
}

/**
 * Bersihkan daftar scheduled tasks dari panel status: buang judul
 * section-nya sendiri, dedupe, batasi jumlah & panjang. Item yang
 * berbentuk email dibuang (bukan judul tugas).
 */
function cleanScheduledTasks(list) {
  if (!Array.isArray(list)) return null;
  const out = [];
  for (const raw of list) {
    const item = cleanText(raw, 120);
    if (!item) continue;
    if (/^scheduled tasks?$/i.test(item)) continue;
    if (/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(item)) continue;
    if (out.includes(item)) continue;
    out.push(item);
    if (out.length >= 6) break;
  }
  return out;
}

/**
 * Status VM/sesi dari respons /api/session (hanya field status,
 * field lain dibuang) atau HTTP 401 = sesi kedaluwarsa.
 */
function parseSessionPayload(data, httpStatus) {
  const expired = httpStatus === 401;
  const obj = data && typeof data === 'object' ? data : {};
  const vmState = cleanText(obj.vm_state || obj.status || '', 40);
  const vmName = cleanText(obj.vm_name || '', 60);
  // Respons sesi non-401 = sesi tidak kedaluwarsa, walau field VM
  // kosong (VM tetap "belum terbaca", status kedaluwarsa dibersihkan).
  if (!expired && !(data && typeof data === 'object')) return null;
  return { vmState, vmName, expired };
}

function validateSessionStatus(payload) {
  if (!payload || typeof payload !== 'object') return null;
  const vmState = cleanText(payload.vmState, 40);
  const vmName = cleanText(payload.vmName, 60);
  const expired = !!payload.expired;
  return { vmState, vmName, expired };
}

/**
 * Klasifikasi filter dashboard dari data nyata:
 * 'baru' belum pernah dibuka, 'perlu-login' sesi kedaluwarsa /
 * terakhir diketahui belum login, selain itu 'aktif'.
 */
function classifyAccount(stats) {
  const s = stats || {};
  if (!s.lastOpenedAt) return 'baru';
  if (s.sessionExpired || s.loggedIn === false) return 'perlu-login';
  return 'aktif';
}

const ACCOUNT_FILTERS = [
  { id: 'semua', label: 'Semua' },
  { id: 'aktif', label: 'Aktif' },
  { id: 'perlu-login', label: 'Perlu login' },
  { id: 'baru', label: 'Baru' },
];

/** Ringkasan ops semua akun (Monitor + strip dashboard). */
function summarizeOps(accounts) {
  const list = Array.isArray(accounts) ? accounts : [];
  const sum = {
    totalAccounts: list.length,
    openWindows: 0,
    unread: 0,
    pendingApprovals: 0,
    approvalsKnownAccounts: 0,
    scheduledTasks: 0,
    scheduledKnownAccounts: 0,
    expired: 0,
    vmKnownAccounts: 0,
    quotaKnownAccounts: 0,
  };
  for (const acc of list) {
    const s = (acc && acc.stats) || {};
    if (acc && acc.open) sum.openWindows += 1;
    sum.unread += typeof s.unread === 'number' ? s.unread : 0;
    if (typeof s.pendingApprovals === 'number') {
      sum.pendingApprovals += s.pendingApprovals;
      sum.approvalsKnownAccounts += 1;
    }
    if (Array.isArray(s.scheduledTasks)) {
      sum.scheduledTasks += s.scheduledTasks.length;
      sum.scheduledKnownAccounts += 1;
    }
    if (s.sessionExpired) sum.expired += 1;
    if (s.vmState || s.vmName || s.sessionCheckedAt) sum.vmKnownAccounts += 1;
    if (s.quota && typeof s.quota === 'object') sum.quotaKnownAccounts += 1;
  }
  return sum;
}

/** URL muse.ai wajib HTTPS; host lain tidak diatur di sini. */
function isMuseHost(hostname) {
  const h = String(hostname || '').toLowerCase();
  return h === 'muse.ai' || h.endsWith('.muse.ai');
}

function museHttpsUpgrade(url) {
  try {
    const u = new URL(String(url || ''));
    if (isMuseHost(u.hostname) && u.protocol !== 'https:') {
      u.protocol = 'https:';
      return u.toString();
    }
  } catch (_) {}
  return null;
}

function isSafeExternalUrl(url) {
  try {
    const u = new URL(String(url || ''));
    return u.protocol === 'https:';
  } catch (_) {
    return false;
  }
}

/** Nama file download aman: tanpa path separator / karakter Windows ilegal. */
function sanitizeDownloadFilename(filename) {
  const clean = String(filename || 'download')
    .replace(/[\\/:*?"<>|\u0000-\u001f]/g, '_')
    .trim()
    .slice(0, 180);
  return clean && clean !== '.' && clean !== '..' ? clean : 'download';
}

function formatBytes(bytes) {
  const n = typeof bytes === 'number' && Number.isFinite(bytes) ? bytes : null;
  if (n === null || n < 0) return 'belum terbaca';
  if (n < 1024) return `${n} B`;
  const units = ['KB', 'MB', 'GB', 'TB'];
  let v = n / 1024;
  let i = 0;
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024;
    i += 1;
  }
  return `${v >= 100 ? Math.round(v) : v.toFixed(1)} ${units[i]}`;
}

module.exports = {
  QUICK_ACTIONS,
  ACCOUNT_FILTERS,
  cleanText,
  clampPct,
  parseSubscriptionObject,
  parseRscText,
  findQuotaInObject,
  extractDomUsageFromText,
  validateQuota,
  sanitizeResetEpochMs,
  quotaIsStale,
  quotaNeedsSync,
  isDangerousPanelLabel,
  isSettingsPanelLabel,
  isUsagePanelLabel,
  isGeneralPanelLabel,
  isProfilePanelLabel,
  quotaSyncFailureReason,
  quotaPanelTriggerKinds,
  quotaManualSyncSucceeded,
  QUOTA_REFRESH_INTERVAL_MS,
  QUOTA_STALE_SYNC_AGE_MS,
  cleanDetectedName,
  extractNameFromTitle,
  extractApprovalsCount,
  cleanScheduledTasks,
  parseSessionPayload,
  validateSessionStatus,
  classifyAccount,
  summarizeOps,
  isMuseHost,
  museHttpsUpgrade,
  isSafeExternalUrl,
  sanitizeDownloadFilename,
  formatBytes,
};
