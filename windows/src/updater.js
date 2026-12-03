'use strict';
/**
 * Port UpdateChecker.kt (Android v0.21) ke Electron.
 *
 * Membandingkan versi terpasang dengan release terbaru di GitHub lewat
 * API publik (tanpa auth). Cache: cek otomatis jalan maksimal 1x/hari;
 * cek manual selalu memaksa ke jaringan. Offline / error API = gagal
 * diam-diam (tanpa banner, tanpa toast) — sama seperti Android.
 */
const REPO = 'galyh-beep/muse-multi-unified';
const API_URL = `https://api.github.com/repos/${REPO}/releases/latest`;
const CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000;
const TIMEOUT_MS = 8000;

/** "v1.0.0-windows" -> "1.0.0"; buang prefix v dan suffix sesudah "-". */
function normalize(v) {
  return String(v || '').trim().replace(/^v/, '').split('-')[0];
}

/** Bandingkan versi per segmen angka ("0.9" < "0.10"). */
function compareVersions(a, b) {
  const pa = a.split('.');
  const pb = b.split('.');
  const n = Math.max(pa.length, pb.length);
  for (let i = 0; i < n; i++) {
    const x = parseInt(pa[i], 10) || 0;
    const y = parseInt(pb[i], 10) || 0;
    if (x !== y) return x < y ? -1 : 1;
  }
  return 0;
}

/** true kalau tag terbaru lebih baru dari versi terpasang. */
function isNewer(latestTag, currentVersion) {
  return compareVersions(normalize(latestTag), normalize(currentVersion)) > 0;
}

async function fetchLatest() {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
  try {
    const res = await fetch(API_URL, {
      headers: { Accept: 'application/vnd.github+json', 'User-Agent': 'MuseMultiAccount-Windows' },
      signal: controller.signal,
    });
    if (!res.ok) throw new Error(`GitHub API HTTP ${res.status}`);
    const json = await res.json();
    const tag = json.tag_name || '';
    if (!tag) throw new Error('tag_name kosong');
    let downloadUrl = '';
    const assets = Array.isArray(json.assets) ? json.assets : [];
    // Utamakan installer .exe Windows; kalau tidak ada, pakai .zip.
    const exe = assets.find((a) => (a.name || '').toLowerCase().endsWith('.exe'));
    const zip = assets.find((a) => (a.name || '').toLowerCase().endsWith('.zip'));
    if (exe) downloadUrl = exe.browser_download_url || '';
    else if (zip) downloadUrl = zip.browser_download_url || '';
    if (!downloadUrl) downloadUrl = json.html_url || '';
    return { tag, downloadUrl };
  } finally {
    clearTimeout(timer);
  }
}

/**
 * @returns {status: 'update'|'up-to-date'|'failed'|'not-due', info?: {tag, downloadUrl}}
 */
async function checkNow(store, currentVersion, force) {
  const cached = store.getUpdateCache();
  const now = Date.now();
  if (!force && cached && cached.lastCheckMs && now - cached.lastCheckMs < CHECK_INTERVAL_MS) {
    return { status: 'not-due', info: cached };
  }
  let info;
  try {
    info = await fetchLatest();
  } catch (_) {
    return { status: 'failed', info: cached || null };
  }
  const saved = { tag: info.tag, downloadUrl: info.downloadUrl, lastCheckMs: now };
  store.setUpdateCache(saved);
  return {
    status: isNewer(info.tag, currentVersion) ? 'update' : 'up-to-date',
    info: saved,
  };
}

module.exports = { checkNow, isNewer, normalize, compareVersions, REPO };
