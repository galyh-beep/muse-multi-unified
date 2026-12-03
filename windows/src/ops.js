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

/**
 * Parse objek `subscription` dari respons Server Action
 * fetchSubscriptionAction (pola parseSubscriptionObject Android).
 * Return null kalau tidak ada angka kuota yang valid.
 */
function parseSubscriptionObject(sub) {
  if (!sub || typeof sub !== 'object') return null;
  const usage = sub.usage && typeof sub.usage === 'object' ? sub.usage : {};
  let weeklyPct = clampPct(usage.percentUsed);
  if (weeklyPct === null && typeof sub.usageRowValueLabel === 'string') {
    const m = sub.usageRowValueLabel.match(/(\d{1,3})\s*%/);
    if (m) weeklyPct = clampPct(parseInt(m[1], 10));
  }

  let resetText = '';
  if (typeof sub.statusSubtitle === 'string' && sub.statusSubtitle.trim()) {
    resetText = sub.statusSubtitle
      .replace(/^weekly\s+limit\s+resets?(?:\s+on)?\s+/i, '')
      .replace(/^resets?(?:\s+on)?\s+/i, '')
      .trim();
  } else if (typeof usage.resetsAt === 'number' && usage.resetsAt > 0) {
    const d = new Date(usage.resetsAt * 1000);
    if (!Number.isNaN(d.getTime())) {
      resetText = d.toLocaleDateString('en-US', { month: 'short', day: 'numeric' });
    }
  }

  let planName = '';
  if (typeof sub.usageRowLabel === 'string' && sub.usageRowLabel.trim()) {
    planName = sub.usageRowLabel.trim();
  } else if (sub.tier && typeof sub.tier.name === 'string') {
    planName = sub.tier.name.trim();
  }

  let addPct = null;
  let addLeft = '';
  if (typeof sub.topupRowValueLabel === 'string' && sub.topupRowValueLabel.trim()) {
    const m = sub.topupRowValueLabel.match(/(\d{1,3})\s*%\s*used(?:\s*\(([^)]+)\))?/i);
    if (m) {
      addPct = clampPct(parseInt(m[1], 10));
      if (m[2]) addLeft = m[2].trim();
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
  const addPermanent = !!(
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

/**
 * Parse teks RSC (text/x-component) respons Server Action: cari
 * baris JSON yang memuat "subscription" (pola parseRscText Android).
 * Teks mentah tidak disimpan / di-log di mana pun.
 */
function parseRscText(text) {
  const t = String(text || '');
  if (!t || t.indexOf('"subscription"') === -1) return null;
  if (t.length > 2 * 1024 * 1024) return null; // respons wajar jauh di bawah ini
  for (const rawLine of t.split(/\r?\n/)) {
    const line = rawLine.trim();
    const colonIdx = line.indexOf(':');
    const jsonPart = colonIdx > 0 && colonIdx <= 4 ? line.slice(colonIdx + 1) : line;
    if (jsonPart.charAt(0) !== '{') continue;
    try {
      const parsed = JSON.parse(jsonPart);
      if (parsed && parsed.subscription) {
        const quota = parseSubscriptionObject(parsed.subscription);
        if (quota) return quota;
      }
    } catch (_) {
      // Baris bukan JSON utuh — lanjut.
    }
  }
  return null;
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
  validateQuota,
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
