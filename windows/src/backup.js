'use strict';
/**
 * Backup & restore akun (v2.2.0) — logika murni, tanpa Electron,
 * supaya bisa ditest Node. Format JSON bersama lintas platform
 * (Android memakai format yang sama persis):
 *
 * {
 *   "app": "muse-multi-unified",
 *   "backupVersion": 1,
 *   "exportedAt": "<ISO-8601>",
 *   "platform": "windows",
 *   "accounts": [
 *     { "label": "...", "email": "...", "emailSource": "auto|manual|",
 *       "muted": false, "pinned": false, "accentId": "mint",
 *       "sortOrder": 0, "category": "" }
 *   ]
 * }
 *
 * Backup HANYA berisi daftar akun + pengaturan dashboard.
 * Cookie/sesi login/token TIDAK pernah ikut diekspor — akun hasil
 * restore perlu login ulang.
 */
const { cleanEmail } = require('./store');

const BACKUP_APP = 'muse-multi-unified';
const BACKUP_VERSION = 1;

/** Kategori bebas akun (vc30): trim, rapatkan spasi, maks 40. */
function cleanCategory(value) {
  return String(value || '').trim().replace(/\s+/g, ' ').slice(0, 40).trim();
}

/** sortOrder backup: bilangan bulat >=0, selain itu null (file lama). */
function cleanSortOrder(value) {
  return Number.isInteger(value) && value >= 0 ? value : null;
}

/**
 * Pemetaan warna Windows <-> Android.
 * Windows colorIndex: 0 Biru, 1 Teal, 2 Oranye, 3 Merah muda, 4 Ungu.
 * Android accentId: mint, amber, coral, lavender, emerald, cyan.
 */
const COLOR_INDEX_TO_ACCENT = ['cyan', 'mint', 'amber', 'coral', 'lavender'];
const ACCENT_TO_COLOR_INDEX = {
  cyan: 0,
  mint: 1,
  amber: 2,
  coral: 3,
  lavender: 4,
  // emerald tidak punya padanan persis di Windows -> Teal.
  emerald: 1,
};

/** colorIndex Windows -> accentId Android. Tidak valid -> 'mint'. */
function colorIndexToAccent(index) {
  return COLOR_INDEX_TO_ACCENT[index] || 'mint';
}

/** accentId Android -> colorIndex Windows. Tidak dikenal -> null. */
function accentToColorIndex(accentId) {
  const key = String(accentId || '').trim().toLowerCase();
  return Object.prototype.hasOwnProperty.call(ACCENT_TO_COLOR_INDEX, key)
    ? ACCENT_TO_COLOR_INDEX[key]
    : null;
}

/** Nama file default: muse-multi-backup-YYYYMMDD-HHmm.json */
function backupFilename(date) {
  const d = date instanceof Date ? date : new Date(date || Date.now());
  const pad = (n) => String(n).padStart(2, '0');
  return (
    `muse-multi-backup-${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}` +
    `-${pad(d.getHours())}${pad(d.getMinutes())}.json`
  );
}

/** Label dibersihkan seperti Store.addAccount (maks 30, tanpa ; : newline). */
function cleanLabel(value) {
  return String(value || '').trim().replace(/[;:\n]/g, '').slice(0, 30).trim();
}

function cleanEmailSource(value, email) {
  if (!email) return '';
  return value === 'auto' || value === 'manual' ? value : 'manual';
}

/**
 * Normalisasi satu entri akun backup. Return null kalau labelnya
 * kosong (entri tidak bisa ditambahkan). Email tidak valid dibuang
 * (jadi ''), accentId tidak dikenal -> colorIndex null (warna
 * default slot dipakai).
 */
function normalizeBackupAccount(entry) {
  if (!entry || typeof entry !== 'object') return null;
  const label = cleanLabel(entry.label != null ? entry.label : entry.name);
  if (!label) return null;
  const email = cleanEmail(entry.email) || '';
  return {
    label,
    email,
    emailSource: cleanEmailSource(entry.emailSource, email),
    muted: entry.muted === true,
    pinned: entry.pinned === true,
    accentId: String(entry.accentId || '').trim().toLowerCase(),
    colorIndex: accentToColorIndex(entry.accentId),
    sortOrder: cleanSortOrder(entry.sortOrder),
    category: cleanCategory(entry.category),
  };
}

/**
 * Susun objek backup dari akun Windows saat ini.
 * accounts: [{ label|name, email, emailSource, muted, pinned, colorIndex,
 *              sortOrder, category }]
 */
function buildBackup(accounts, exportedAt) {
  const when =
    exportedAt instanceof Date
      ? exportedAt
      : new Date(exportedAt || Date.now());
  return {
    app: BACKUP_APP,
    backupVersion: BACKUP_VERSION,
    exportedAt: when.toISOString(),
    platform: 'windows',
    accounts: (Array.isArray(accounts) ? accounts : []).map((a, index) => {
      const email = cleanEmail(a && a.email) || '';
      return {
        label: cleanLabel(a && (a.label != null ? a.label : a.name)),
        email,
        emailSource: cleanEmailSource(a && a.emailSource, email),
        muted: !!(a && a.muted),
        pinned: !!(a && a.pinned),
        accentId: colorIndexToAccent(a && a.colorIndex),
        sortOrder: cleanSortOrder(a && a.sortOrder) ?? index,
        category: cleanCategory(a && a.category),
      };
    }),
  };
}

/** Backup sebagai teks JSON siap tulis ke file. */
function serializeBackup(accounts, exportedAt) {
  return JSON.stringify(buildBackup(accounts, exportedAt), null, 2) + '\n';
}

/**
 * Parse + validasi isi file backup (teks JSON atau objek).
 * Melempar Error berbahasa Indonesia kalau tidak valid — pemanggil
 * menampilkan pesannya dan TIDAK mengubah data apa pun.
 * Return { exportedAt, platform, accounts } dengan accounts sudah
 * dinormalisasi (entri tanpa label dibuang ke `invalidCount`).
 */
function parseBackup(input) {
  let data = input;
  if (typeof input === 'string') {
    try {
      data = JSON.parse(input);
    } catch (_) {
      throw new Error('File backup tidak valid: bukan JSON yang bisa dibaca.');
    }
  }
  if (!data || typeof data !== 'object' || Array.isArray(data)) {
    throw new Error('File backup tidak valid: formatnya tidak dikenal.');
  }
  if (data.app !== BACKUP_APP) {
    throw new Error('File backup tidak valid: bukan backup Muse Multi Unified.');
  }
  if (data.backupVersion !== BACKUP_VERSION) {
    throw new Error(
      `File backup tidak valid: versi backup ${String(data.backupVersion)} tidak didukung.`,
    );
  }
  if (!Array.isArray(data.accounts)) {
    throw new Error('File backup tidak valid: daftar akun tidak ditemukan.');
  }
  const accounts = [];
  let invalidCount = 0;
  for (const entry of data.accounts) {
    const normalized = normalizeBackupAccount(entry);
    if (normalized) accounts.push(normalized);
    else invalidCount += 1;
  }
  return {
    exportedAt: typeof data.exportedAt === 'string' ? data.exportedAt : '',
    platform: typeof data.platform === 'string' ? data.platform : '',
    accounts,
    invalidCount,
  };
}

function accountKey(label, email) {
  return `${cleanLabel(label).toLowerCase()}\n${String(email || '').trim().toLowerCase()}`;
}

/**
 * Rencana restore GABUNG (merge):
 * - akun dengan label+email sama persis (case-insensitive) dengan
 *   akun yang sudah ada (atau sudah masuk rencana) dilewati;
 * - sisanya ditambahkan sampai slot penuh (maks total maxAccounts);
 * - yang tidak muat dihitung sebagai overflow.
 * existing: [{ label|name, email }], incoming: hasil parseBackup.
 * Return { toAdd, skippedCount, overflowCount }.
 */
function planRestore(existing, incoming, maxAccounts) {
  const max = typeof maxAccounts === 'number' && maxAccounts > 0 ? maxAccounts : 10;
  const current = Array.isArray(existing) ? existing : [];
  const seen = new Set(
    current.map((a) =>
      accountKey(a && (a.label != null ? a.label : a.name), a && a.email),
    ),
  );
  let free = Math.max(0, max - current.length);
  const toAdd = [];
  let skippedCount = 0;
  let overflowCount = 0;
  for (const entry of Array.isArray(incoming) ? incoming : []) {
    const normalized = normalizeBackupAccount(entry);
    if (!normalized) {
      skippedCount += 1;
      continue;
    }
    const key = accountKey(normalized.label, normalized.email);
    if (seen.has(key)) {
      skippedCount += 1;
      continue;
    }
    if (free <= 0) {
      overflowCount += 1;
      continue;
    }
    free -= 1;
    seen.add(key);
    toAdd.push(normalized);
  }
  return { toAdd, skippedCount, overflowCount };
}

module.exports = {
  BACKUP_APP,
  BACKUP_VERSION,
  COLOR_INDEX_TO_ACCENT,
  ACCENT_TO_COLOR_INDEX,
  colorIndexToAccent,
  accentToColorIndex,
  backupFilename,
  cleanLabel,
  cleanCategory,
  cleanSortOrder,
  normalizeBackupAccount,
  buildBackup,
  serializeBackup,
  parseBackup,
  planRestore,
};
