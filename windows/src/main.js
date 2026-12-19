'use strict';
/**
 * Muse Multi-Account — Windows (Electron) v2.3.0 (unified).
 *
 * Port Android v0.22 (Kotlin) ke Windows. Satu akun = satu BrowserWindow
 * dengan session partition sendiri (persist:acc-01 s.d. persist:acc-10),
 * padanan Android "1 proses + 1 WebView data directory per akun": cookie,
 * cache, dan localStorage tiap akun tidak saling sentuh.
 *
 * Sesi login aman saat update: semua data (akun, statistik, partition
 * tiap akun) tinggal di userData Windows (%APPDATA%\Muse Multi-Account)
 * yang TIDAK disentuh installer saat update menimpa file program.
 */
const { app, BrowserWindow, Notification, dialog, ipcMain, shell, session } = require('electron');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { Store, SLOTS, AVATAR_COLORS } = require('./store');
const { checkNow, isNewer } = require('./updater');
const { backupFilename, serializeBackup, parseBackup, planRestore } = require('./backup');
const { syncBadge } = require('./badge');
const {
  summarizeOps,
  classifyAccount,
  quotaNeedsSync,
  quotaSyncFailureReason,
  QUOTA_REFRESH_INTERVAL_MS,
  museHttpsUpgrade,
  isSafeExternalUrl,
  sanitizeDownloadFilename,
} = require('./ops');

app.setAppUserModelId('com.masdien.musemulti.windows');

const MUSE_URL = 'https://muse.ai';
const MAX_ACCOUNTS = SLOTS.length;

let store = null;
let dashboardWin = null;
/** slotId -> BrowserWindow */
const accountWins = new Map();
/** Info update terakhir (dari cache / cek terakhir). */
let latestUpdate = null;
/** Slot yang diminta "Cek token": event dikirim ke jendela akun
 * begitu halamannya selesai dimuat (lihat openAccount). */
const pendingTokenCheck = new Set();
/** Slot yang diminta "Sync kuota" sebelum jendelanya selesai dimuat. */
const pendingQuotaSync = new Set();
/** slotId -> timer refresh kuota berkala jendela akun terbuka. */
const quotaRefreshTimers = new Map();

/**
 * Sync kuota otomatis satu jendela akun bila datanya perlu sync
 * (belum pernah / >15 menit / reset mingguan sudah lewat).
 * Jendela tertutup tidak dibuka paksa; throttle JS halaman tetap
 * berlaku karena ini jalur non-manual.
 */
function syncQuotaIfNeeded(slotId) {
  const win = accountWins.get(slotId);
  if (!win || win.isDestroyed()) return;
  const quota = store.getStats(slotId).quota;
  if (quotaNeedsSync(quota, Date.now())) {
    win.webContents.send('quota-sync-auto-requested');
  }
}
/** Cache telemetry Monitor (probe muse.ai + ukuran storage). */
let lastProbe = null;
let storageCache = { bytes: null, at: 0 };

function allWindows() {
  const wins = [];
  if (dashboardWin && !dashboardWin.isDestroyed()) wins.push(dashboardWin);
  for (const w of accountWins.values()) if (!w.isDestroyed()) wins.push(w);
  return wins;
}

function accountName(slotId) {
  const a = store.loadAccounts().find((x) => x.slotId === slotId);
  return a ? a.name : 'Akun';
}

function refreshBadge() {
  syncBadge(allWindows(), store.totalUnreadUnmuted());
}

function broadcastState() {
  if (dashboardWin && !dashboardWin.isDestroyed()) {
    dashboardWin.webContents.send('dashboard-state-changed');
  }
}

/** Status login terakhir diketahui — heuristik URL saja, seperti Android. */
function urlLooksLikeLogin(url) {
  const lower = String(url || '').toLowerCase();
  return (
    lower.includes('login') ||
    lower.includes('signin') ||
    lower.includes('sign-in') ||
    lower.includes('/auth')
  );
}

function getState() {
  const accounts = store.loadAccounts().map((a) => ({
    slotId: a.slotId,
    name: a.name,
    stats: store.getStats(a.slotId),
    color: AVATAR_COLORS[
      store.getStats(a.slotId).colorIndex >= 0
        ? store.getStats(a.slotId).colorIndex
        : SLOTS.findIndex((s) => s.id === a.slotId) % AVATAR_COLORS.length
    ],
    open: accountWins.has(a.slotId),
    focused: !!(
      accountWins.get(a.slotId) &&
      !accountWins.get(a.slotId).isDestroyed() &&
      accountWins.get(a.slotId).isFocused()
    ),
    status: classifyAccount(store.getStats(a.slotId)),
  }));
  const stats = accounts.map((a) => a.stats);
  const updateCache = store.getUpdateCache();
  return {
    version: app.getVersion(),
    accounts,
    summary: {
      total: accounts.length,
      online: stats.filter((s) => s.loggedIn && !s.sessionExpired).length,
      repliesToday: stats.reduce((n, s) => n + s.repliesToday, 0),
      unread: stats.reduce((n, s) => n + s.unread, 0),
    },
    ops: summarizeOps(accounts),
    update:
      updateCache && updateCache.tag
        ? {
            tag: updateCache.tag,
            downloadUrl: updateCache.downloadUrl,
            isNewer: isNewer(updateCache.tag, app.getVersion()),
          }
        : null,
    maxAccounts: MAX_ACCOUNTS,
  };
}

function createDashboardWindow() {
  if (dashboardWin && !dashboardWin.isDestroyed()) {
    dashboardWin.focus();
    return dashboardWin;
  }
  dashboardWin = new BrowserWindow({
    width: 1020,
    height: 780,
    minWidth: 860,
    minHeight: 620,
    title: 'Muse Multi-Account',
    backgroundColor: '#E9F5F9',
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload-dashboard.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false,
    },
  });
  dashboardWin.loadFile(path.join(__dirname, '..', 'renderer', 'index.html'));
  dashboardWin.on('focus', () => {
    refreshBadge();
    // Kembali ke dashboard: tandai basi dihitung ulang renderer,
    // jendela akun terbuka yang kuotanya perlu sync disync.
    for (const slotId of accountWins.keys()) syncQuotaIfNeeded(slotId);
    broadcastState();
  });
  dashboardWin.on('closed', () => {
    dashboardWin = null;
  });
  return dashboardWin;
}

function openAccount(slotId, opts = {}) {
  const slot = SLOTS.find((s) => s.id === slotId);
  if (!slot) return;
  if (!store.loadAccounts().some((a) => a.slotId === slotId)) return;
  const existing = accountWins.get(slotId);
  if (existing && !existing.isDestroyed()) {
    existing.focus();
    store.markOpened(slotId);
    refreshBadge();
    broadcastState();
    // "Cek token": minta script token di jendela itu memandu ke
    // layar Usage (Settings -> General -> Usage). Tidak memuat
    // ulang halaman — sesi/chat user tidak diganggu.
    if (opts.usage) existing.webContents.send('token-check-requested');
    if (opts.quota) existing.webContents.send('quota-sync-requested');
    else syncQuotaIfNeeded(slotId);
    return existing;
  }
  if (opts.usage) pendingTokenCheck.add(slotId);
  if (opts.quota) pendingQuotaSync.add(slotId);
  const name = accountName(slotId);
  const win = new BrowserWindow({
    width: 1280,
    height: 860,
    minWidth: 900,
    minHeight: 600,
    title: `${name} — Muse Multi-Account`,
    backgroundColor: '#E9F5F9',
    autoHideMenuBar: true,
    webPreferences: {
      partition: `persist:${slotId}`,
      preload: path.join(__dirname, 'preload-account.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false,
    },
  });
  win.__slotId = slotId;
  accountWins.set(slotId, win);
  store.markOpened(slotId);
  refreshBadge();
  broadcastState();

  const updateLoginStatus = () => {
    try {
      store.setLoggedIn(slotId, !urlLooksLikeLogin(win.webContents.getURL()));
    } catch (_) {}
    broadcastState();
  };
  win.webContents.on('did-finish-load', updateLoginStatus);
  win.webContents.on('did-finish-load', () => {
    if (pendingTokenCheck.has(slotId)) {
      pendingTokenCheck.delete(slotId);
      win.webContents.send('token-check-requested');
    }
    if (pendingQuotaSync.has(slotId)) {
      pendingQuotaSync.delete(slotId);
      // Beri script ops waktu terpasang sebelum sync manual.
      setTimeout(() => {
        if (!win.isDestroyed()) win.webContents.send('quota-sync-requested');
      }, 1600);
    }
  });

  // Keamanan navigasi: muse.ai wajib HTTPS. Host login pihak
  // ketiga (OAuth) tetap boleh HTTPS supaya login tidak rusak.
  win.webContents.on('will-navigate', (event, url) => {
    const upgraded = museHttpsUpgrade(url);
    if (upgraded) {
      event.preventDefault();
      win.loadURL(upgraded);
    }
  });
  win.webContents.setWindowOpenHandler(({ url }) => {
    const upgraded = museHttpsUpgrade(url);
    if (upgraded) {
      win.loadURL(upgraded);
      return { action: 'deny' };
    }
    if (isSafeExternalUrl(url)) shell.openExternal(url);
    return { action: 'deny' };
  });
  win.webContents.on('did-navigate-in-page', updateLoginStatus);
  win.webContents.on('did-navigate', updateLoginStatus);

  // Download http/https biasa: simpan langsung ke folder Downloads
  // Windows (tanpa dialog), lalu toast saat selesai — seperti Android.
  win.webContents.session.on('will-download', (event, item) => {
    // Hanya download http/https/blob/data yang wajar dari sesi ini.
    const itemUrl = String(item.getURL() || '');
    if (!/^(https?:|blob:|data:)/i.test(itemUrl)) {
      event.preventDefault();
      return;
    }
    const savePath = uniqueDownloadPath(item.getFilename());
    item.setSavePath(savePath);
    item.once('done', (e, state) => {
      if (state === 'completed') {
        new Notification({
          title: 'Download selesai',
          body: path.basename(savePath),
        }).show();
      }
    });
  });

  win.on('focus', () => {
    // Akun dibuka = tandai sudah dibaca + catat waktu dibuka (Android: onResume).
    store.markOpened(slotId);
    refreshBadge();
    // Fokus kembali: sync kuota bila basi / reset sudah lewat.
    syncQuotaIfNeeded(slotId);
    broadcastState();
  });
  // Timer main process (timer halaman bisa ditahan saat jendela
  // diminimalkan): cek tiap 15 menit selama jendela terbuka.
  const quotaTimer = setInterval(() => {
    if (win.isDestroyed()) {
      clearInterval(quotaTimer);
      quotaRefreshTimers.delete(slotId);
      return;
    }
    syncQuotaIfNeeded(slotId);
  }, QUOTA_REFRESH_INTERVAL_MS);
  quotaRefreshTimers.set(slotId, quotaTimer);
  win.on('closed', () => {
    clearInterval(quotaTimer);
    quotaRefreshTimers.delete(slotId);
    accountWins.delete(slotId);
    refreshBadge();
    broadcastState();
  });
  win.loadURL(MUSE_URL);
  return win;
}

function uniqueDownloadPath(filename) {
  const dir = app.getPath('downloads');
  const clean = sanitizeDownloadFilename(filename);
  const ext = path.extname(clean);
  const base = path.basename(clean, ext) || 'download';
  let candidate = path.join(dir, clean);
  let n = 1;
  while (fs.existsSync(candidate)) {
    candidate = path.join(dir, `${base} (${n})${ext}`);
    n += 1;
  }
  return candidate;
}

async function deleteAccount(slotId) {
  const quotaTimer = quotaRefreshTimers.get(slotId);
  if (quotaTimer) {
    clearInterval(quotaTimer);
    quotaRefreshTimers.delete(slotId);
  }
  const win = accountWins.get(slotId);
  if (win && !win.isDestroyed()) {
    accountWins.delete(slotId);
    win.destroy();
  }
  // Hapus data sesi akun itu (cookie, cache, localStorage) dari partition-nya.
  try {
    const ses = session.fromPartition(`persist:${slotId}`);
    await ses.clearStorageData();
    await ses.clearCache();
  } catch (_) {
    // Best effort — daftar akun sudah terhapus.
  }
  store.removeAccount(slotId);
  store.clearSlot(slotId);
  refreshBadge();
  broadcastState();
}

/** Slot milik jendela pengirim IPC — payload slotId dari halaman tidak dipercaya. */
function senderSlotId(event) {
  const win = BrowserWindow.fromWebContents(event.sender);
  const slotId = (win && win.__slotId) || '';
  return store.loadAccounts().some((a) => a.slotId === slotId) ? slotId : '';
}

async function dirSizeBytes(dir, budget) {
  let total = 0;
  let entries;
  try {
    entries = await fs.promises.readdir(dir, { withFileTypes: true });
  } catch (_) {
    return 0;
  }
  for (const entry of entries) {
    if (budget.count <= 0) break;
    budget.count -= 1;
    const full = path.join(dir, entry.name);
    try {
      if (entry.isDirectory()) total += await dirSizeBytes(full, budget);
      else if (entry.isFile()) total += (await fs.promises.stat(full)).size;
    } catch (_) {}
  }
  return total;
}

/** Probe latensi/status muse.ai (HEAD, fallback GET range) — pola TelemetryCollector Android. */
async function probeMuse() {
  const started = Date.now();
  const attempt = async (method, headers) => {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 4500);
    try {
      const res = await fetch(MUSE_URL, {
        method,
        headers: { 'User-Agent': 'MuseMultiAccount-Windows', ...(headers || {}) },
        signal: controller.signal,
        redirect: 'follow',
      });
      try { await res.body?.cancel(); } catch (_) {}
      return res.status;
    } finally {
      clearTimeout(timer);
    }
  };
  try {
    let status = await attempt('HEAD');
    if (status === 405 || status === 501) status = await attempt('GET', { Range: 'bytes=0-0' });
    lastProbe = {
      online: status >= 200 && status < 500,
      httpStatus: status,
      latencyMs: Math.max(1, Date.now() - started),
      checkedAt: Date.now(),
    };
  } catch (_) {
    lastProbe = { online: false, httpStatus: null, latencyMs: null, checkedAt: Date.now() };
  }
  return lastProbe;
}

/**
 * Snapshot Monitor/Sesi: telemetry lokal nyata (memori app/sistem,
 * storage userData, versi Electron/Chromium), probe muse.ai
 * (hanya bila diminta), ringkasan ops, dan status sesi tersimpan
 * per akun (ada/tidaknya cookie muse.ai — nilainya tidak dibaca).
 */
async function getMonitor(probe) {
  const state = getState();
  const metrics = app.getAppMetrics();
  const appWorkingSetBytes = metrics.reduce(
    (n, m) => n + ((m.memory && m.memory.workingSetSize) || 0) * 1024,
    0,
  );
  const now = Date.now();
  if (storageCache.bytes === null || now - storageCache.at > 30000) {
    storageCache = {
      bytes: await dirSizeBytes(app.getPath('userData'), { count: 20000 }),
      at: now,
    };
  }
  const sessions = [];
  for (const acc of state.accounts) {
    let hasCookies = null;
    try {
      const cookies = await session
        .fromPartition(`persist:${acc.slotId}`)
        .cookies.get({ domain: 'muse.ai' });
      hasCookies = cookies.length > 0;
    } catch (_) {
      hasCookies = null;
    }
    sessions.push({
      slotId: acc.slotId,
      name: acc.name,
      detectedName: acc.stats.detectedName || '',
      open: acc.open,
      focused: acc.focused,
      status: acc.status,
      loggedIn: acc.stats.loggedIn,
      sessionExpired: !!acc.stats.sessionExpired,
      vmState: acc.stats.vmState || '',
      vmName: acc.stats.vmName || '',
      sessionCheckedAt: acc.stats.sessionCheckedAt || 0,
      lastOpenedAt: acc.stats.lastOpenedAt || 0,
      hasCookies,
    });
  }
  return {
    version: app.getVersion(),
    electronVersion: process.versions.electron || '',
    chromeVersion: process.versions.chrome || '',
    nodeVersion: process.versions.node || '',
    appMemoryBytes: appWorkingSetBytes,
    processRssBytes: process.memoryUsage().rss,
    systemTotalBytes: os.totalmem(),
    systemFreeBytes: os.freemem(),
    storageBytes: storageCache.bytes,
    storageCheckedAt: storageCache.at,
    warmWindows: accountWins.size,
    ops: state.ops,
    accounts: state.accounts,
    sessions,
    probe: probe ? await probeMuse() : lastProbe,
    collectedAt: Date.now(),
  };
}

/**
 * Backup akun (v2.2.0): ekspor daftar akun + pengaturan dashboard
 * ke file JSON format bersama lintas platform. Cookie/sesi/token
 * TIDAK ikut — lihat src/backup.js.
 */
async function exportBackup() {
  const accounts = store.loadAccounts().map((a) => {
    const stats = store.getStats(a.slotId);
    return {
      label: a.name,
      email: stats.email || '',
      emailSource: stats.emailSource || '',
      muted: !!stats.muted,
      pinned: !!stats.pinned,
      sortOrder: stats.sortOrder,
      category: stats.category || '', 
      // Warna efektif yang tampil di kartu (default slot bila
      // user belum pernah memilih warna sendiri).
      colorIndex:
        stats.colorIndex >= 0
          ? stats.colorIndex
          : SLOTS.findIndex((s) => s.id === a.slotId) % AVATAR_COLORS.length,
    };
  });
  const result = await dialog.showSaveDialog(dashboardWin, {
    title: 'Backup akun Muse Multi',
    defaultPath: path.join(app.getPath('documents'), backupFilename(new Date())),
    filters: [{ name: 'Backup JSON', extensions: ['json'] }],
  });
  if (result.canceled || !result.filePath) return { ok: false, canceled: true };
  try {
    fs.writeFileSync(result.filePath, serializeBackup(accounts, new Date()));
  } catch (_) {
    return { ok: false, error: 'Gagal menulis file backup' };
  }
  return { ok: true, count: accounts.length, filePath: result.filePath };
}

/**
 * Restore akun (v2.2.0): GABUNG (merge) dari file backup.
 * Akun label+email sama persis dilewati, sisanya masuk slot kosong
 * (maks total 10). File tidak valid = error, data tidak berubah.
 * Sesi login tidak ikut backup — akun hasil restore login ulang.
 */
async function restoreBackup() {
  const result = await dialog.showOpenDialog(dashboardWin, {
    title: 'Restore akun Muse Multi',
    properties: ['openFile'],
    filters: [{ name: 'Backup JSON', extensions: ['json'] }],
  });
  if (result.canceled || !result.filePaths.length) return { ok: false, canceled: true };
  let parsed;
  try {
    parsed = parseBackup(fs.readFileSync(result.filePaths[0], 'utf8'));
  } catch (err) {
    return { ok: false, error: err.message || 'File backup tidak valid' };
  }
  const existing = store.loadAccounts().map((a) => ({
    label: a.name,
    email: store.getStats(a.slotId).email || '',
  }));
  const plan = planRestore(existing, parsed.accounts, MAX_ACCOUNTS);
  const skipped = plan.skippedCount + parsed.invalidCount;
  if (!plan.toAdd.length) {
    return { ok: true, added: 0, skipped, overflow: plan.overflowCount };
  }
  const confirm = await dialog.showMessageBox(dashboardWin, {
    type: 'question',
    title: 'Restore backup akun?',
    message: `${plan.toAdd.length} akun akan ditambahkan (digabung) ke dashboard.`,
    detail:
      'Akun yang sudah ada tidak diubah; akun dengan nama + email ' +
      'yang sama dilewati. Sesi login TIDAK ikut backup, jadi akun ' +
      'hasil restore perlu login ulang.',
    buttons: ['Restore', 'Batal'],
    defaultId: 1,
    cancelId: 1,
  });
  if (confirm.response !== 0) return { ok: false, canceled: true };
  let added = 0;
  let overflow = plan.overflowCount;
  for (const entry of plan.toAdd) {
    const slotId = store.addAccount(entry.label);
    if (!slotId) {
      overflow += 1;
      continue;
    }
    // Slot hasil restore mulai bersih: buang statistik lama slot itu
    // (kalau ada sisa) sebelum mengisi dari backup.
    store.clearSlot(slotId);
    if (entry.email) store.setEmail(slotId, entry.email, entry.emailSource);
    store.setMuted(slotId, entry.muted);
    store.setPinned(slotId, entry.pinned);
    store.setSortOrder(slotId, entry.sortOrder);
    store.setCategory(slotId, entry.category);
    if (entry.colorIndex != null) store.setColorIndex(slotId, entry.colorIndex);
    added += 1;
  }
  refreshBadge();
  broadcastState();
  return { ok: true, added, skipped, overflow };
}

function registerIpc() {
  // Info akun untuk preload jendela akun (sinkron, sebelum halaman jalan).
  ipcMain.on('account-info', (event) => {
    const win = BrowserWindow.fromWebContents(event.sender);
    const slotId = (win && win.__slotId) || '';
    event.returnValue = { slotId, name: accountName(slotId) };
  });

  ipcMain.handle('get-accounts', (event) => {
    const win = BrowserWindow.fromWebContents(event.sender);
    return {
      accounts: store.loadAccounts(),
      currentSlotId: (win && win.__slotId) || null,
    };
  });

  ipcMain.on('switch-account', (event, slotId) => openAccount(slotId));
  ipcMain.on('open-dashboard', () => createDashboardWindow());
  ipcMain.on('request-add-account', () => {
    const win = createDashboardWindow();
    win.webContents.send('dashboard-open-add-dialog');
  });
  ipcMain.handle('get-pill-position', (event, slotId) => store.getPillPosition(slotId));
  ipcMain.on('set-pill-position', (event, slotId, fx, fy) => {
    store.setPillPosition(slotId, fx, fy);
  });

  // ---- Notifikasi "Muse selesai menjawab" (NotifyBridge Android) ----
  ipcMain.on('reply-started', () => {
    // Sinyal deteksi saja; tidak ada aksi (sama seperti Android v0.19+).
  });
  ipcMain.on('reply-finished', (event, _slotId, snippet) => {
    const slotId = senderSlotId(event);
    if (!slotId) return;
    const win = accountWins.get(slotId);
    const isForeground = !!(win && !win.isDestroyed() && win.isFocused());
    // Statistik selalu dicatat; "belum dibaca" cuma naik kalau user
    // tidak sedang melihat sesi ini.
    store.recordReply(slotId, !isForeground);
    refreshBadge();
    broadcastState();
    if (isForeground) return; // User sudah melihat jawabannya langsung.
    if (store.getStats(slotId).muted) return; // Dibisukan: statistik jalan, notif tidak.
    const name = accountName(slotId);
    const text = String(snippet || '').trim() || 'Muse selesai menjawab';
    const notif = new Notification({ title: name, body: text });
    notif.on('click', () => openAccount(slotId));
    notif.show();
  });

  // ---- Sisa token (v1.1.0, best-effort — lihat injected/token.js) ----
  ipcMain.on('token-found', (event, _slotId, payload) => {
    const slotId = senderSlotId(event);
    if (!slotId) return;
    let data = null;
    try {
      data = JSON.parse(String(payload || ''));
    } catch (_) {
      return;
    }
    if (!data || typeof data !== 'object') return;
    // Tanpa angka % dan bukan paket unlimited -> bukan bacaan valid.
    if (data.remainingPct == null && data.usedPct == null && !data.unlimited) return;
    const saved = store.setToken(slotId, data);
    refreshBadge();
    broadcastState();
    // Toast ke dashboard (bukan notifikasi sistem — angka token
    // bukan kejadian penting yang perlu mengganggu user).
    if (dashboardWin && !dashboardWin.isDestroyed()) {
      const name = accountName(slotId);
      let msg;
      if (saved.unlimited) {
        msg = `Token ${name}: tanpa batas`;
      } else {
        msg = `Token ${name}: sisa ${saved.remainingPct}%`;
        if (saved.resetText) msg += ` • ${saved.resetText}`;
      }
      dashboardWin.webContents.send('token-toast', msg);
    }
  });

  // ---- Email akun (v1.2.0, best-effort — lihat injected/email.js) ----
  ipcMain.on('email-found', (event, _slotId, email) => {
    // Hanya slot milik jendela pengirim yang boleh menyimpan email.
    const slotId = senderSlotId(event);
    if (!slotId) return;
    const before = store.getStats(slotId).email;
    const saved = store.setEmail(slotId, email, 'auto');
    if (saved && saved !== before) broadcastState();
  });

  // ---- Ops v2.0.0 (port Android muse-multi v1.3.1) ----
  // Semua handler memverifikasi slot dari jendela pengirim dan
  // memvalidasi payload di store/ops. Tidak ada log identitas.
  ipcMain.on('ops-identity', (event, name) => {
    const slotId = senderSlotId(event);
    if (!slotId) return;
    const before = store.getStats(slotId).detectedName;
    const saved = store.setDetectedName(slotId, name);
    if (saved && saved !== before) broadcastState();
  });
  ipcMain.on('ops-quota', (event, payload) => {
    const slotId = senderSlotId(event);
    if (!slotId) return;
    let data = null;
    try {
      data = JSON.parse(String(payload || ''));
    } catch (_) {
      return;
    }
    const saved = store.setQuota(slotId, data, data && data.source);
    if (!saved) return;
    // Kuota terbaca = sesi login hidup; bersihkan tanda kedaluwarsa.
    const stats = store.getStats(slotId);
    if (stats.sessionExpired) {
      store.setSessionStatus(slotId, {
        vmState: stats.vmState, vmName: stats.vmName, expired: false,
      });
      store.setLoggedIn(slotId, true);
    }
    broadcastState();
  });
  ipcMain.on('ops-quota-failed', (event, code) => {
    const slotId = senderSlotId(event);
    if (!slotId) return;
    if (dashboardWin && !dashboardWin.isDestroyed()) {
      dashboardWin.webContents.send(
        'token-toast',
        `Sync kuota ${accountName(slotId)} gagal: ` +
          quotaSyncFailureReason(String(code || '')),
      );
    }
  });
  ipcMain.on('ops-approvals', (event, count) => {
    const slotId = senderSlotId(event);
    if (!slotId) return;
    if (store.setPendingApprovals(slotId, count) !== null) broadcastState();
  });
  ipcMain.on('ops-scheduled-tasks', (event, payload) => {
    const slotId = senderSlotId(event);
    if (!slotId) return;
    let list = null;
    try {
      list = JSON.parse(String(payload || ''));
    } catch (_) {
      return;
    }
    if (store.setScheduledTasks(slotId, list) !== null) broadcastState();
  });
  ipcMain.on('ops-session-status', (event, vmState, vmName, expired) => {
    const slotId = senderSlotId(event);
    if (!slotId) return;
    const saved = store.setSessionStatus(slotId, { vmState, vmName, expired: !!expired });
    if (saved) broadcastState();
  });

  // ---- Download blob:/data: (DownloadBridge Android) ----
  ipcMain.on('download-blob', (event, _slotId, base64, filename, mimeType) => {
    if (!senderSlotId(event)) return;
    try {
      const encoded = String(base64 || '');
      // Batas wajar lewat IPC/memori (~75 MB file); lebih besar ditolak jujur.
      if (encoded.length > 100 * 1024 * 1024) throw new Error('file terlalu besar');
      const bytes = Buffer.from(encoded, 'base64');
      const savePath = uniqueDownloadPath(filename || 'download');
      fs.writeFileSync(savePath, bytes);
      new Notification({
        title: 'Download selesai',
        body: path.basename(savePath),
      }).show();
    } catch (_) {
      new Notification({ title: 'Download gagal', body: String(filename || '') }).show();
    }
  });
  ipcMain.on('download-error', (event, _slotId, message) => {
    if (!senderSlotId(event)) return;
    new Notification({ title: 'Download gagal', body: String(message || '') }).show();
  });

  // ---- Dashboard ----
  ipcMain.handle('dashboard-get-state', () => getState());
  ipcMain.handle('dashboard-add-account', (event, name) => {
    const slotId = store.addAccount(name);
    if (!slotId) return { ok: false, error: `Slot penuh — maksimal ${MAX_ACCOUNTS} akun` };
    refreshBadge();
    broadcastState();
    return { ok: true, slotId };
  });
  ipcMain.handle('dashboard-rename-account', (event, slotId, name) => {
    const ok = store.renameAccount(slotId, name);
    const win = accountWins.get(slotId);
    if (win && !win.isDestroyed()) win.setTitle(`${accountName(slotId)} — Muse Multi-Account`);
    broadcastState();
    return { ok };
  });
  ipcMain.handle('dashboard-delete-account', async (event, slotId) => {
    await deleteAccount(slotId);
    return { ok: true };
  });
  ipcMain.handle('dashboard-set-color', (event, slotId, index) => {
    store.setColorIndex(slotId, index);
    broadcastState();
    return { ok: true };
  });
  ipcMain.handle('dashboard-set-email', (event, slotId, email) => {
    // Isi/koreksi email manual (klik-kanan kartu). Kosong = hapus.
    const saved = store.setEmail(slotId, email, 'manual');
    if (saved === null) return { ok: false, error: 'Format email tidak valid' };
    broadcastState();
    return { ok: true, email: saved };
  });
  ipcMain.handle('dashboard-set-muted', (event, slotId, muted) => {
    store.setMuted(slotId, muted);
    refreshBadge();
    broadcastState();
    return { ok: true };
  });
  ipcMain.handle('dashboard-set-pinned', (event, slotId, pinned) => {
    store.setPinned(slotId, pinned);
    broadcastState();
    return { ok: true };
  });
  ipcMain.handle('dashboard-backup-accounts', () => exportBackup());
  ipcMain.handle('dashboard-restore-accounts', () => restoreBackup());
  ipcMain.on('dashboard-open-account', (event, slotId) => openAccount(slotId));
  ipcMain.handle('dashboard-sync-quota', (event, slotId) => {
    if (!store.loadAccounts().some((a) => a.slotId === slotId)) return { ok: false };
    openAccount(slotId, { quota: true });
    return { ok: true };
  });
  ipcMain.handle('dashboard-get-monitor', async (event, probe) => getMonitor(!!probe));
  ipcMain.handle('dashboard-close-account', (event, slotId) => {
    const win = accountWins.get(slotId);
    if (win && !win.isDestroyed()) win.close();
    broadcastState();
    return { ok: true };
  });
  ipcMain.handle('dashboard-check-token', (event, slotId) => {
    // Buka/fokuskan jendela akun itu, lalu minta script token memandu
    // ke layar Usage. Hanya jalan karena user menekan "Cek token".
    openAccount(slotId, { usage: true });
    return { ok: true };
  });
  ipcMain.handle('dashboard-check-update', async () => {
    const result = await checkNow(store, app.getVersion(), true);
    latestUpdate = result.info || latestUpdate;
    broadcastState();
    return result;
  });
  ipcMain.on('dashboard-open-external', (event, url) => {
    // Download update TIDAK PERNAH diam-diam: buka URL release di
    // browser, user yang mengonfirmasi instalasi (sama seperti Android).
    // Hanya URL update GitHub HTTPS yang dibuka ke browser.
    try {
      const u = new URL(String(url || ''));
      if (u.protocol === 'https:' && (u.hostname === 'github.com' || u.hostname.endsWith('.github.com'))) {
        shell.openExternal(u.toString());
      }
    } catch (_) {}
  });
}

async function checkUpdateAuto() {
  try {
    const result = await checkNow(store, app.getVersion(), false);
    if (result.info) latestUpdate = result.info;
    if (result.status === 'update') broadcastState();
  } catch (_) {
    // Offline / error API: diam saja.
  }
}

app.whenReady().then(() => {
  // Satu instance saja — instance kedua cukup memunculkan dashboard.
  const gotLock = app.requestSingleInstanceLock();
  if (!gotLock) {
    app.quit();
    return;
  }
  app.on('second-instance', () => createDashboardWindow());

  store = new Store(app.getPath('userData'));
  registerIpc();
  createDashboardWindow();
  refreshBadge();
  // Cek update otomatis (v0.21 Android): maksimal 1x/hari, background.
  checkUpdateAuto();
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});
