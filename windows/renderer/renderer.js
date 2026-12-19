'use strict';
/**
 * Dashboard (menu utama) — port MainActivity.kt (Android v0.22).
 *
 * - Ringkasan: jumlah akun • online • balasan hari ini • belum dibaca.
 * - Kartu per akun TANPA cuplikan balasan terakhir (dihapus di Android
 *   v0.20 atas permintaan user). Urutan: AKTIF dulu, lalu yang ada
 *   belum dibaca, lalu sisanya berdasarkan terakhir dibuka.
 * - Klik-kanan kartu = ubah nama / ubah email / ubah warna (5 warna) / hapus akun
 *   (padanan long-press di Android). Tombol × di kartu = hapus akun.
 * - Banner update + tombol "Periksa update" (cek manual, offline = diam).
 */
// Palet aksen cerah v2.3.0. Indeks warna lama dipertahankan agar
// data colorIndex pengguna tidak berubah; hanya rona tampilannya dipetakan.
const COLOR_NAMES = ['Biru', 'Teal', 'Oranye', 'Kuning', 'Mint'];
const COLOR_HEX = ['#1D7FB8', '#2BB3A3', '#F2542D', '#FFC531', '#5ED6C5'];
const COLOR_TEXT = ['#FFFFFF', '#FFFFFF', '#FFFFFF', '#102A33', '#102A33'];

const $ = (id) => document.getElementById(id);
let state = null;
let toastTimer = null;
let activeTab = 'akun';
let activeFilter = 'semua';
let searchQuery = '';
let monitorData = null;
let monitorLoading = false;

const FILTERS = [
  { id: 'semua', label: 'Semua' },
  { id: 'aktif', label: 'Aktif' },
  { id: 'perlu-login', label: 'Perlu login' },
  { id: 'baru', label: 'Baru' },
];

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text != null) node.textContent = text;
  return node;
}

function formatBytes(bytes) {
  if (typeof bytes !== 'number' || !Number.isFinite(bytes) || bytes < 0) return 'belum terbaca';
  if (bytes < 1024) return `${bytes} B`;
  const units = ['KB', 'MB', 'GB', 'TB'];
  let v = bytes / 1024;
  let i = 0;
  while (v >= 1024 && i < units.length - 1) { v /= 1024; i += 1; }
  return `${v >= 100 ? Math.round(v) : v.toFixed(1)} ${units[i]}`;
}

/**
 * Kuota basi: reset mingguan sudah lewat tanpa sync sesudahnya,
 * waktu sync tidak diketahui, atau sync terakhir >24 jam.
 * Persen lama tidak ditampilkan sebagai data kini.
 */
function quotaIsStale(quota, nowMs) {
  if (!quota || typeof quota !== 'object') return false;
  const now = typeof nowMs === 'number' ? nowMs : Date.now();
  const syncedAt = typeof quota.checkedAt === 'number' ? quota.checkedAt : 0;
  if (syncedAt <= 0) return true;
  const resetAt = typeof quota.weeklyResetAtEpochMs === 'number'
    ? quota.weeklyResetAtEpochMs : 0;
  if (resetAt > 0 && now >= resetAt && syncedAt < resetAt) return true;
  return now - syncedAt > 24 * 60 * 60 * 1000;
}

function quotaBar(label, usedPct, metaText) {
  const block = el('div', 'token-block');
  const row = el('div', 'token-row');
  row.appendChild(el('span', 'token-label', label));
  const used = typeof usedPct === 'number'
    ? Math.max(0, Math.min(100, usedPct)) : null;
  const remaining = used === null ? null : 100 - used;
  row.appendChild(el('span', 'token-pct',
    used === null ? 'belum terbaca' : `${used}% terpakai (sisa ${remaining}%)`));
  block.appendChild(row);
  if (used !== null) {
    const bar = el('div', 'token-bar');
    const fill = el('div', 'token-fill ' +
      (remaining > 50 ? 'token-green' : remaining >= 20 ? 'token-yellow' : 'token-red'));
    fill.style.width = `${used}%`;
    bar.appendChild(fill);
    block.appendChild(bar);
  }
  if (metaText) block.appendChild(el('div', 'token-meta', metaText));
  return block;
}

function showToast(msg) {
  const t = $('toast');
  t.textContent = msg;
  t.classList.remove('hidden');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => t.classList.add('hidden'), 3500);
}

/** "Terakhir dibuka": jam kalau hari ini, "Kemarin jam" kalau kemarin, tanggal kalau lebih lama. */
function formatLastOpened(millis) {
  if (!millis) return 'belum pernah';
  const d = new Date(millis);
  const now = new Date();
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const startOfYesterday = startOfToday - 24 * 60 * 60 * 1000;
  const hhmm = d.toLocaleTimeString('id-ID', { hour: '2-digit', minute: '2-digit' });
  if (millis >= startOfToday) return hhmm;
  if (millis >= startOfYesterday) return `Kemarin ${hhmm}`;
  return d.toLocaleDateString('id-ID', { day: 'numeric', month: 'short' });
}

function render() {
  if (!state) return;
  const s = state.summary;
  // Ringkasan v1.1.0: 4 tile statistik (angka besar + label kecil).
  const summaryEl = $('summary');
  summaryEl.innerHTML = '';
  const tiles = [
    { value: s.total, label: 'Akun' },
    { value: s.online, label: 'Online' },
    { value: s.repliesToday, label: 'Balasan hari ini' },
    { value: s.unread, label: 'Belum dibaca', alert: s.unread > 0 },
  ];
  for (const t of tiles) {
    const tile = document.createElement('div');
    tile.className = 'stat-tile' + (t.alert ? ' alert' : '');
    const num = document.createElement('div');
    num.className = 'stat-num';
    num.textContent = t.value;
    const label = document.createElement('div');
    label.className = 'stat-label';
    label.textContent = t.label;
    tile.appendChild(num);
    tile.appendChild(label);
    summaryEl.appendChild(tile);
  }
  $('footer-text').textContent =
    `Maksimal ${state.maxAccounts} akun · tiap akun punya jendela & cookie sendiri · v${state.version}`;

  // Strip ops total (v2.0.0): approvals, scheduled tasks, sesi kedaluwarsa.
  const ops = state.ops || {};
  const strip = $('ops-strip');
  strip.innerHTML = '';
  const stripParts = [
    `Approval menunggu: ${ops.pendingApprovals ?? 0} (${ops.approvalsKnownAccounts ?? 0} akun terbaca)`,
    `Scheduled tasks: ${ops.scheduledTasks ?? 0} (${ops.scheduledKnownAccounts ?? 0} akun terbaca)`,
    `Jendela terbuka: ${ops.openWindows ?? 0}`,
  ];
  strip.appendChild(document.createTextNode(stripParts.join(' • ')));
  if (ops.expired > 0) {
    strip.appendChild(document.createTextNode(' • '));
    strip.appendChild(el('span', 'ops-alert', `${ops.expired} sesi kedaluwarsa`));
  }

  // Filter status akun dari data nyata (status dari main process).
  const filterRow = $('filter-row');
  filterRow.innerHTML = '';
  for (const f of FILTERS) {
    const count = f.id === 'semua'
      ? state.accounts.length
      : state.accounts.filter((a) => a.status === f.id).length;
    const chip = el('button',
      'filter-chip' + (activeFilter === f.id ? ' filter-chip-active' : ''),
      `${f.label} (${count})`);
    chip.addEventListener('click', () => { activeFilter = f.id; render(); });
    filterRow.appendChild(chip);
  }

  // Banner "Update tersedia" — cuma tag versi + tombol Download.
  // Download membuka URL release di browser (tidak pernah instal diam-diam).
  const banner = $('update-banner');
  if (state.update && state.update.isNewer) {
    $('update-text').textContent = `Update tersedia ${state.update.tag}`;
    $('update-download').onclick = () => window.museDashboard.openExternal(state.update.downloadUrl);
    banner.classList.remove('hidden');
  } else {
    banner.classList.add('hidden');
  }

  const list = $('account-list');
  list.innerHTML = '';
  if (!state.accounts.length) {
    const empty = document.createElement('p');
    empty.className = 'empty';
    empty.textContent = 'Belum ada akun. Tambah akun Muse dulu di bawah.';
    list.appendChild(empty);
    return;
  }
  // Pencarian (nama/companion/email) digabung filter status (v2.1.0).
  const visibleAccounts = window.MuseAccountList.filterAccounts(state.accounts, {
    status: activeFilter,
    query: searchQuery,
  });
  if (!visibleAccounts.length) {
    list.appendChild(el('p', 'empty', searchQuery.trim()
      ? `Tidak ada akun yang cocok dengan pencarian “${searchQuery.trim()}”.`
      : 'Tidak ada akun dengan status ini.'));
    return;
  }

  // Urutan kartu: ter-pin paling atas, lalu akun yang terakhir dibuka
  // (AKTIF), yang ada belum dibaca (paling banyak dulu), terakhir dibuka.
  const activeSlotId = state.accounts
    .filter((a) => a.stats.lastOpenedAt > 0)
    .sort((a, b) => b.stats.lastOpenedAt - a.stats.lastOpenedAt)[0]?.slotId;
  const sorted = window.MuseAccountList.sortAccounts(visibleAccounts, activeSlotId);

  for (const acc of sorted) {
    const stats = acc.stats;
    const card = document.createElement('div');
    card.className = 'card' + (stats.pinned ? ' card-pinned' : '');
    card.style.setProperty('--account-accent', acc.color);

    const top = document.createElement('div');
    top.className = 'card-top';
    const avatar = document.createElement('div');
    avatar.className = 'avatar';
    avatar.style.background = acc.color;
    avatar.style.color = COLOR_TEXT[COLOR_HEX.indexOf(acc.color)] || '#FFFFFF';
    avatar.textContent = (acc.name[0] || '?').toUpperCase();
    const nameEl = document.createElement('div');
    nameEl.className = 'card-name';
    nameEl.textContent = acc.name;
    const statusPill = document.createElement('span');
    const needsLogin = stats.sessionExpired || !stats.loggedIn;
    statusPill.className = 'pill ' + (needsLogin ? 'pill-offline' : 'pill-online');
    statusPill.textContent = stats.sessionExpired
      ? 'Sesi kedaluwarsa'
      : needsLogin ? 'Perlu login' : 'Online';
    top.appendChild(avatar);
    top.appendChild(nameEl);
    top.appendChild(statusPill);
    if (acc.slotId === activeSlotId) {
      const aktif = document.createElement('span');
      aktif.className = 'pill pill-active';
      aktif.textContent = 'AKTIF';
      top.appendChild(aktif);
    }
    if (stats.pinned) {
      const pinPill = document.createElement('span');
      pinPill.className = 'pill pill-pinned';
      pinPill.textContent = 'Ter-pin';
      top.appendChild(pinPill);
    }
    const pinBtn = document.createElement('button');
    pinBtn.className = 'card-pin' + (stats.pinned ? ' card-pin-active' : '');
    pinBtn.innerHTML =
      '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" ' +
      'stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' +
      '<path d="M9 4h6l-1 6 3 3v2H7v-2l3-3-1-6Z"/>' +
      '<path d="M12 15v6"/></svg>';
    pinBtn.title = stats.pinned ? 'Lepas pin akun ini' : 'Pin akun ini ke atas';
    pinBtn.setAttribute('aria-label', pinBtn.title);
    pinBtn.setAttribute('aria-pressed', stats.pinned ? 'true' : 'false');
    pinBtn.addEventListener('click', async (e) => {
      e.stopPropagation();
      await window.museDashboard.setPinned(acc.slotId, !stats.pinned);
      await refresh();
    });
    top.appendChild(pinBtn);
    const del = document.createElement('button');
    del.className = 'card-delete';
    del.textContent = '×';
    del.title = 'Hapus akun';
    del.addEventListener('click', (e) => {
      e.stopPropagation();
      askDelete(acc);
    });
    top.appendChild(del);
    card.appendChild(top);

    // Email akun (v1.2.0): terdeteksi otomatis dari UI akun
    // muse.ai, atau diisi manual lewat klik-kanan kartu.
    // Belum terbaca -> tampil jujur, TANPA tebakan. Klik email
    // untuk menyalinnya (tidak membuka jendela akun).
    const emailEl = document.createElement('div');
    emailEl.className = 'card-email' + (stats.email ? '' : ' card-email-unknown');
    emailEl.textContent = stats.email
      ? stats.email
      : 'Email: belum terbaca — buka akunnya, atau klik-kanan kartu untuk isi manual';
    if (stats.email) {
      emailEl.title = 'Klik untuk menyalin email';
      emailEl.addEventListener('click', async (e) => {
        e.stopPropagation();
        try {
          await navigator.clipboard.writeText(stats.email);
          showToast(`Email ${acc.name} disalin`);
        } catch (_) {
          showToast(stats.email);
        }
      });
    }
    card.appendChild(emailEl);

    // Nama companion/akun terdeteksi (v2.0.0, konteks akun saja).
    const detectedEl = el('div',
      'card-detected' + (stats.detectedName ? '' : ' card-detected-unknown'),
      stats.detectedName
        ? `Companion: ${stats.detectedName}`
        : 'Companion: belum terbaca');
    card.appendChild(detectedEl);

    // Badge unread + pending approvals (v2.0.0).
    const badgeRow = el('div', 'badge-row');
    if (stats.unread > 0) {
      badgeRow.appendChild(el('span', 'ops-badge ops-badge-alert', `Belum dibaca ${stats.unread}`));
    }
    if (typeof stats.pendingApprovals === 'number') {
      badgeRow.appendChild(el('span',
        'ops-badge' + (stats.pendingApprovals > 0 ? ' ops-badge-warn' : ''),
        `Approval menunggu: ${stats.pendingApprovals}`));
    } else {
      badgeRow.appendChild(el('span', 'ops-badge ops-badge-unknown', 'Approval: belum terbaca'));
    }
    if (acc.open) badgeRow.appendChild(el('span', 'ops-badge', 'Jendela terbuka'));
    card.appendChild(badgeRow);

    // VM/sesi + scheduled tasks ringkas (belum terbaca = jujur).
    const opsLines = [];
    if (stats.sessionExpired) {
      opsLines.push(`VM/sesi: kedaluwarsa${stats.sessionCheckedAt ? ` • dicek ${formatLastOpened(stats.sessionCheckedAt)}` : ''}`);
    } else if (stats.vmState || stats.vmName) {
      opsLines.push(`VM: ${[stats.vmState, stats.vmName].filter(Boolean).join(' • ')}${stats.sessionCheckedAt ? ` • dicek ${formatLastOpened(stats.sessionCheckedAt)}` : ''}`);
    } else {
      opsLines.push('VM/sesi: belum terbaca');
    }
    if (Array.isArray(stats.scheduledTasks)) {
      opsLines.push(stats.scheduledTasks.length
        ? `Scheduled tasks (${stats.scheduledTasks.length}): ${stats.scheduledTasks.slice(0, 3).join(' • ')}`
        : `Scheduled tasks: tidak ada${stats.scheduledCheckedAt ? ` • dicek ${formatLastOpened(stats.scheduledCheckedAt)}` : ''}`);
    } else {
      opsLines.push('Scheduled tasks: belum terbaca');
    }
    card.appendChild(el('div', 'card-ops', opsLines.join('\n')));

    const statsEl = document.createElement('div');
    statsEl.className = 'card-stats';
    statsEl.textContent =
      `Balasan hari ini: ${stats.repliesToday} • Belum dibaca: ${stats.unread} • Terakhir dibuka: ${formatLastOpened(stats.lastOpenedAt)}`;
    card.appendChild(statsEl);

    // Kuota Weekly + Additional (v2.0.0, Server Action/panel Usage).
    // Kalau belum terbaca, fallback bar token lama di bawah tetap ada.
    const quota = stats.quota || null;
    if (quota && (typeof quota.weeklyUsedPercent === 'number' ||
        typeof quota.additionalUsedPercent === 'number')) {
      const stale = quotaIsStale(quota);
      const quotaMeta = stale
        ? 'Perlu sync ulang — data lama, buka akun untuk memperbarui'
        : [
          quota.weeklyResetText ? `Reset ${quota.weeklyResetText}` : '',
          quota.checkedAt ? `Dicek ${formatLastOpened(quota.checkedAt)}` : '',
          quota.source === 'usage-panel' ? 'dari panel Usage' : 'sync otomatis',
        ].filter(Boolean).join(' • ');
      card.appendChild(quotaBar(
        `Kuota mingguan${quota.planName ? ` (${quota.planName})` : ''}`,
        stale ? null : quota.weeklyUsedPercent, quotaMeta));
      const addMeta = stale
        ? 'Perlu sync ulang'
        : [
          quota.additionalLeftText || '',
          quota.additionalPermanent ? 'tidak kedaluwarsa' : '',
        ].filter(Boolean).join(' • ');
      card.appendChild(quotaBar(
        'Token tambahan', stale ? null : quota.additionalUsedPercent, addMeta));
    }

    // Bar token terpakai (fallback v1.1.0): fill = persen terpakai,
    // sama seperti bar kuota utama dan Android; warna dari sisa.
    // Belum pernah terbaca -> "belum terbaca", TANPA angka tebakan.
    const token = stats.token || null;
    if (!quota && token && (token.unlimited || typeof token.remainingPct === 'number')) {
      const block = document.createElement('div');
      block.className = 'token-block';
      const row = document.createElement('div');
      row.className = 'token-row';
      const label = document.createElement('span');
      label.className = 'token-label';
      label.textContent = token.unlimited
        ? 'Token terpakai'
        : `Token terpakai${token.plan ? ` (${token.plan})` : ''}`;
      const pct = document.createElement('span');
      pct.className = 'token-pct';
      const remainingPct = token.unlimited ? null
        : Math.max(0, Math.min(100, token.remainingPct));
      const usedPct = remainingPct === null ? null : 100 - remainingPct;
      pct.textContent = token.unlimited
        ? 'Tanpa batas'
        : `${usedPct}% terpakai (sisa ${remainingPct}%)`;
      row.appendChild(label);
      row.appendChild(pct);
      block.appendChild(row);
      if (!token.unlimited) {
        const bar = document.createElement('div');
        bar.className = 'token-bar';
        const fill = document.createElement('div');
        fill.className = 'token-fill ' +
          (remainingPct > 50 ? 'token-green' : remainingPct >= 20 ? 'token-yellow' : 'token-red');
        fill.style.width = `${usedPct}%`;
        bar.appendChild(fill);
        block.appendChild(bar);
      }
      const meta = document.createElement('div');
      meta.className = 'token-meta';
      const parts = [];
      if (token.resetText) parts.push(token.resetText);
      if (token.additionalText) parts.push(token.additionalText);
      if (token.checkedAt) parts.push(`Dicek ${formatLastOpened(token.checkedAt)}`);
      meta.textContent = parts.join(' • ');
      block.appendChild(meta);
      card.appendChild(block);
    } else if (!quota) {
      const unknown = document.createElement('div');
      unknown.className = 'token-unknown';
      unknown.textContent = 'Kuota/token: belum terbaca — klik Sync kuota atau Cek token';
      card.appendChild(unknown);
    }

    const actions = document.createElement('div');
    actions.className = 'card-actions';
    const openBtn = document.createElement('button');
    openBtn.className = 'btn btn-accent';
    openBtn.textContent = 'Buka';
    openBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      window.museDashboard.openAccount(acc.slotId);
    });
    const muteBtn = document.createElement('button');
    muteBtn.className = 'btn btn-card';
    muteBtn.textContent = stats.muted ? 'Dibisukan' : 'Bisukan';
    muteBtn.addEventListener('click', async (e) => {
      e.stopPropagation();
      await window.museDashboard.setMuted(acc.slotId, !stats.muted);
      await refresh();
    });
    const tokenBtn = document.createElement('button');
    tokenBtn.className = 'btn btn-card';
    tokenBtn.textContent = 'Cek token';
    tokenBtn.title = 'Buka layar Usage di jendela akun ini';
    tokenBtn.addEventListener('click', async (e) => {
      e.stopPropagation();
      await window.museDashboard.checkToken(acc.slotId);
      showToast(`Membuka layar Usage di jendela ${acc.name}…`);
    });
    const quotaBtn = document.createElement('button');
    quotaBtn.className = 'btn btn-card';
    quotaBtn.textContent = 'Sync kuota';
    quotaBtn.title = 'Sync kuota Weekly + Additional dari sesi akun ini';
    quotaBtn.addEventListener('click', async (e) => {
      e.stopPropagation();
      await window.museDashboard.syncQuota(acc.slotId);
      showToast(`Sync kuota ${acc.name}…`);
    });
    actions.appendChild(openBtn);
    actions.appendChild(muteBtn);
    actions.appendChild(quotaBtn);
    actions.appendChild(tokenBtn);
    card.appendChild(actions);

    card.addEventListener('click', () => window.museDashboard.openAccount(acc.slotId));
    card.addEventListener('contextmenu', (e) => {
      e.preventDefault();
      showCardMenu(e.clientX, e.clientY, acc);
    });
    list.appendChild(card);
  }
}

function monitorTile(label, value, sub) {
  const tile = el('div', 'monitor-tile');
  tile.appendChild(el('div', 'monitor-label', label));
  tile.appendChild(el('div', 'monitor-value', value));
  if (sub) tile.appendChild(el('div', 'monitor-sub', sub));
  return tile;
}

function renderMonitor() {
  const body = $('monitor-body');
  body.innerHTML = '';
  if (!monitorData) {
    body.appendChild(el('p', 'empty', monitorLoading ? 'Memuat telemetry…' : 'Belum ada data Monitor.'));
    return;
  }
  const m = monitorData;
  const probe = m.probe;
  const grid = el('div', 'monitor-grid');
  grid.appendChild(monitorTile('Memori aplikasi', formatBytes(m.appMemoryBytes),
    `Proses utama RSS ${formatBytes(m.processRssBytes)}`));
  const sysUsed = m.systemTotalBytes - m.systemFreeBytes;
  const sysPct = m.systemTotalBytes > 0 ? Math.round((sysUsed / m.systemTotalBytes) * 100) : 0;
  grid.appendChild(monitorTile('Memori sistem',
    `${formatBytes(sysUsed)} / ${formatBytes(m.systemTotalBytes)}`, `${sysPct}% terpakai`));
  grid.appendChild(monitorTile('Storage data aplikasi', formatBytes(m.storageBytes),
    `userData • dicek ${formatLastOpened(m.storageCheckedAt)}`));
  grid.appendChild(monitorTile('Versi runtime',
    `Electron ${m.electronVersion || '?'} • Chromium ${m.chromeVersion || '?'}`,
    `Node ${m.nodeVersion || '?'} • aplikasi v${m.version}`));
  grid.appendChild(monitorTile('muse.ai',
    probe ? (probe.online ? `Online • ${probe.latencyMs} ms` : 'Tidak terjangkau') : 'Belum di-probe',
    probe
      ? `HTTP ${probe.httpStatus ?? '—'} • dicek ${formatLastOpened(probe.checkedAt)}`
      : 'Klik Refresh + probe muse.ai'));
  grid.appendChild(monitorTile('Jendela warm/terbuka', String(m.warmWindows),
    `${m.ops.totalAccounts} akun • ${m.ops.quotaKnownAccounts} kuota terbaca`));
  body.appendChild(grid);

  body.appendChild(el('h2', 'section', 'RINGKASAN OPS PER AKUN'));
  if (!m.accounts.length) {
    body.appendChild(el('p', 'empty', 'Belum ada akun.'));
    return;
  }
  const table = el('table', 'ops-table');
  const head = el('tr');
  for (const h of ['Akun', 'Unread', 'Approval', 'Scheduled', 'VM/sesi', 'Kuota mingguan']) {
    head.appendChild(el('th', '', h));
  }
  table.appendChild(head);
  for (const acc of m.accounts) {
    const st = acc.stats;
    const row = el('tr');
    row.appendChild(el('td', '', st.detectedName ? `${acc.name} (${st.detectedName})` : acc.name));
    row.appendChild(el('td', '', String(st.unread)));
    row.appendChild(el('td', '',
      typeof st.pendingApprovals === 'number' ? String(st.pendingApprovals) : 'belum terbaca'));
    row.appendChild(el('td', '',
      Array.isArray(st.scheduledTasks) ? String(st.scheduledTasks.length) : 'belum terbaca'));
    row.appendChild(el('td', '',
      st.sessionExpired ? 'kedaluwarsa' : [st.vmState, st.vmName].filter(Boolean).join(' • ') || 'belum terbaca'));
    row.appendChild(el('td', '',
      st.quota && quotaIsStale(st.quota)
        ? 'perlu sync ulang (data lama)'
        : st.quota && typeof st.quota.weeklyUsedPercent === 'number'
          ? `sisa ${100 - st.quota.weeklyUsedPercent}%`
          : 'belum terbaca'));
    table.appendChild(row);
  }
  body.appendChild(table);
  body.appendChild(el('p', 'empty',
    `Total ops: approval ${m.ops.pendingApprovals} • scheduled tasks ${m.ops.scheduledTasks} • ` +
    `unread ${m.ops.unread} • sesi kedaluwarsa ${m.ops.expired} • dikumpulkan ${formatLastOpened(m.collectedAt)}`));
}

function renderSesi() {
  const body = $('sesi-body');
  body.innerHTML = '';
  if (!monitorData) {
    body.appendChild(el('p', 'empty', monitorLoading ? 'Memuat sesi…' : 'Belum ada data sesi.'));
    return;
  }
  if (!monitorData.sessions.length) {
    body.appendChild(el('p', 'empty', 'Belum ada akun.'));
    return;
  }
  for (const ses of monitorData.sessions) {
    const card = el('div', 'session-card');
    const top = el('div', 'card-top');
    top.appendChild(el('div', 'card-name',
      ses.detectedName ? `${ses.name} (${ses.detectedName})` : ses.name));
    top.appendChild(el('span', 'pill ' + (ses.open ? 'pill-online' : 'pill-offline'),
      ses.open ? (ses.focused ? 'Terbuka • fokus' : 'Terbuka') : 'Tertutup'));
    card.appendChild(top);
    const lines = [
      `Sesi tersimpan: ${ses.hasCookies === null ? 'belum terbaca' : ses.hasCookies ? 'cookie muse.ai ada' : 'cookie muse.ai tidak ada'}`,
      `Status: ${ses.sessionExpired ? 'kedaluwarsa' : ses.loggedIn ? 'terakhir diketahui login' : 'perlu login'}` +
        (ses.vmState || ses.vmName ? ` • VM ${[ses.vmState, ses.vmName].filter(Boolean).join(' • ')}` : ' • VM belum terbaca'),
      `Terakhir dibuka: ${formatLastOpened(ses.lastOpenedAt)}`,
    ];
    card.appendChild(el('div', 'card-ops', lines.join('\n')));
    const actions = el('div', 'card-actions');
    const openBtn = el('button', 'btn btn-accent', ses.open ? 'Fokus' : 'Buka');
    openBtn.addEventListener('click', () => window.museDashboard.openAccount(ses.slotId));
    actions.appendChild(openBtn);
    if (ses.open) {
      const closeBtn = el('button', 'btn btn-card', 'Tutup jendela');
      closeBtn.addEventListener('click', async () => {
        await window.museDashboard.closeAccount(ses.slotId);
        await loadMonitor(false);
        await refresh();
      });
      actions.appendChild(closeBtn);
    }
    card.appendChild(actions);
    body.appendChild(card);
  }
}

async function loadMonitor(probe) {
  if (monitorLoading) return;
  monitorLoading = true;
  renderMonitor();
  renderSesi();
  try {
    monitorData = await window.museDashboard.getMonitor(probe);
  } catch (_) {
    // Telemetry gagal: tampilkan keadaan terakhir, bukan angka palsu.
  } finally {
    monitorLoading = false;
    renderMonitor();
    renderSesi();
  }
}

function switchTab(tab) {
  activeTab = tab;
  document.querySelectorAll('.tab').forEach((b) => {
    b.classList.toggle('tab-active', b.dataset.tab === tab);
  });
  $('tab-akun').classList.toggle('hidden', tab !== 'akun');
  $('tab-monitor').classList.toggle('hidden', tab !== 'monitor');
  $('tab-sesi').classList.toggle('hidden', tab !== 'sesi');
  if (tab === 'monitor' || tab === 'sesi') loadMonitor(false);
}

async function refresh() {
  state = await window.museDashboard.getState();
  render();
}

// ---- Modal tambah / ubah nama ----
let modalMode = 'add';
let modalSlotId = null;

function openModal(mode, acc) {
  modalMode = mode;
  modalSlotId = acc ? acc.slotId : null;
  $('modal-title').textContent =
    mode === 'add' ? 'Tambah akun Muse' : mode === 'email' ? 'Ubah email akun' : 'Ubah nama akun';
  $('modal-desc').textContent =
    mode === 'add'
      ? 'Nama profil bebas, sesuai keinginan sendiri. Akun baru dapat slot sendiri, loginnya tidak akan menimpa akun lain.'
      : mode === 'email'
        ? 'Email ini tampil di kartu dashboard. Biasanya terisi otomatis saat akun dibuka; isi manual kalau belum terbaca. Kosongkan untuk menghapusnya.'
        : 'Nama ini yang tampil di menu utama. Biasanya nama akun Muse yang login di sesi ini.';
  $('modal-ok').textContent = mode === 'add' ? 'Tambah & buka' : 'Simpan';
  $('modal-input').value = acc ? (mode === 'email' ? acc.stats.email || '' : acc.name) : '';
  $('modal-overlay').classList.remove('hidden');
  $('modal-input').focus();
  $('modal-input').select();
}

function closeModal() {
  $('modal-overlay').classList.add('hidden');
}

async function submitModal() {
  const name = $('modal-input').value.trim();
  if (modalMode === 'email') {
    // Email boleh dikosongkan (menghapus email tersimpan).
    const res = await window.museDashboard.setEmail(modalSlotId, name);
    if (!res.ok) {
      showToast(res.error || 'Format email tidak valid');
      return;
    }
    closeModal();
    await refresh();
    return;
  }
  if (!name) {
    showToast('Isi dulu namanya');
    return;
  }
  if (modalMode === 'add') {
    const res = await window.museDashboard.addAccount(name);
    closeModal();
    if (!res.ok) {
      showToast(res.error || 'Gagal menambah akun');
      return;
    }
    await refresh();
    window.museDashboard.openAccount(res.slotId);
  } else {
    const res = await window.museDashboard.renameAccount(modalSlotId, name);
    closeModal();
    if (!res.ok) showToast('Gagal mengubah nama');
    await refresh();
  }
}

function askDelete(acc) {
  if (!window.confirm(
    `Hapus akun ${acc.name}?\n\nAkun dihapus dari daftar dan sesi loginnya ikut kehapus. Kalau nanti ditambah lagi, harus login ulang.`,
  )) {
    return;
  }
  window.museDashboard.deleteAccount(acc.slotId).then(async () => {
    showToast(`Akun ${acc.name} dihapus`);
    await refresh();
  });
}

// ---- Menu klik-kanan kartu (padanan long-press Android) ----
function hideCardMenu() {
  $('card-menu').classList.add('hidden');
  $('card-menu').innerHTML = '';
}

function showCardMenu(x, y, acc) {
  const menu = $('card-menu');
  menu.innerHTML = '';
  const addItem = (label, onClick, danger) => {
    const b = document.createElement('button');
    b.textContent = label;
    if (danger) b.className = 'danger';
    b.addEventListener('click', () => {
      hideCardMenu();
      onClick();
    });
    menu.appendChild(b);
  };
  addItem('Ubah nama', () => openModal('rename', acc));
  addItem('Ubah email', () => openModal('email', acc));
  const label = document.createElement('div');
  label.className = 'menu-label';
  label.textContent = 'Warna akun:';
  menu.appendChild(label);
  const row = document.createElement('div');
  row.className = 'color-row';
  const currentColor = acc.stats.colorIndex >= 0
    ? acc.stats.colorIndex
    : (state.accounts.findIndex((a) => a.slotId === acc.slotId) % COLOR_HEX.length);
  COLOR_HEX.forEach((hex, i) => {
    const dot = document.createElement('button');
    dot.className = 'color-dot' + (i === currentColor ? ' selected' : '');
    dot.style.background = hex;
    dot.title = COLOR_NAMES[i];
    dot.addEventListener('click', async () => {
      hideCardMenu();
      await window.museDashboard.setColor(acc.slotId, i);
      await refresh();
    });
    row.appendChild(dot);
  });
  menu.appendChild(row);
  addItem('Hapus akun', () => askDelete(acc), true);
  menu.classList.remove('hidden');
  const mw = menu.offsetWidth;
  const mh = menu.offsetHeight;
  menu.style.left = Math.min(x, window.innerWidth - mw - 8) + 'px';
  menu.style.top = Math.min(y, window.innerHeight - mh - 8) + 'px';
}

document.addEventListener('click', (e) => {
  if (!$('card-menu').contains(e.target)) hideCardMenu();
});
document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') {
    hideCardMenu();
    closeModal();
  }
});

$('account-search').addEventListener('input', (e) => {
  searchQuery = e.target.value;
  render();
});
$('add-btn').addEventListener('click', () => openModal('add'));
$('modal-cancel').addEventListener('click', closeModal);
$('modal-overlay').addEventListener('click', (e) => {
  if (e.target === $('modal-overlay')) closeModal();
});
$('modal-ok').addEventListener('click', submitModal);
$('modal-input').addEventListener('keydown', (e) => {
  if (e.key === 'Enter') submitModal();
});

// Backup akun (v2.2.0): ekspor daftar akun + pengaturan ke file
// JSON. Sesi login/cookie tidak ikut backup.
$('backup-btn').addEventListener('click', async () => {
  const btn = $('backup-btn');
  btn.disabled = true;
  try {
    const res = await window.museDashboard.backupAccounts();
    if (res.ok) showToast(`Backup ${res.count} akun tersimpan`);
    else if (!res.canceled) showToast(res.error || 'Backup gagal');
  } finally {
    btn.disabled = false;
  }
});

// Restore akun (v2.2.0): gabung (merge) dari file backup; akun
// yang sudah ada tidak diubah, sesi login tidak ikut backup.
$('restore-btn').addEventListener('click', async () => {
  const btn = $('restore-btn');
  btn.disabled = true;
  try {
    const res = await window.museDashboard.restoreAccounts();
    if (res.ok) {
      const parts = [`${res.added} akun ditambahkan`];
      if (res.skipped) parts.push(`${res.skipped} dilewati`);
      if (res.overflow) parts.push(`${res.overflow} tidak muat (maks 10 akun)`);
      showToast(`Restore selesai: ${parts.join(', ')}`);
      await refresh();
    } else if (!res.canceled) {
      showToast(res.error || 'Restore gagal');
    }
  } finally {
    btn.disabled = false;
  }
});

// Periksa update manual: memaksa cek ke GitHub. Gagal (offline) = diam.
$('check-update-btn').addEventListener('click', async () => {
  const btn = $('check-update-btn');
  btn.textContent = 'Memeriksa update…';
  btn.disabled = true;
  try {
    const result = await window.museDashboard.checkUpdate();
    if (result.status === 'update') {
      showToast(`Update tersedia ${result.info.tag}`);
    } else if (result.status === 'up-to-date') {
      showToast('Sudah versi terbaru');
    }
    // 'failed' / 'not-due': diam, sesuai spek Android.
  } finally {
    btn.textContent = 'Periksa update';
    btn.disabled = false;
    await refresh();
  }
});

document.querySelectorAll('.tab').forEach((b) => {
  b.addEventListener('click', () => switchTab(b.dataset.tab));
});
$('monitor-refresh').addEventListener('click', () => loadMonitor(true));
$('sesi-refresh').addEventListener('click', () => loadMonitor(false));

window.museDashboard.onStateChanged(() => {
  refresh();
  if (activeTab === 'monitor' || activeTab === 'sesi') loadMonitor(false);
});
window.museDashboard.onTokenToast((msg) => showToast(msg));
// Tick menit: penanda kuota basi muncul walau dashboard dibiarkan
// terbuka melewati reset mingguan.
setInterval(() => {
  refresh();
  if (activeTab === 'monitor' || activeTab === 'sesi') loadMonitor(false);
}, 60 * 1000);
window.museDashboard.onOpenAddDialog(() => openModal('add'));
refresh();
