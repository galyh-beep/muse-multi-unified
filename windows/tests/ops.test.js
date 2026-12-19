'use strict';
/**
 * Unit test logika murni v2.0.0: parsing kuota Server Action,
 * ops (approvals/scheduled/VM/nama), filter, ringkasan, validasi
 * URL/download, dan persistensi store. Jalan dengan: npm test
 */
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const vm = require('vm');
const ops = require('../src/ops');
const { Store } = require('../src/store');

function loadInjectedOps() {
  const code = fs.readFileSync(
    path.join(__dirname, '..', 'src', 'injected', 'ops.js'),
    'utf8',
  );
  const sandbox = { window: {}, console };
  vm.createContext(sandbox);
  vm.runInContext(code, sandbox);
  return sandbox.window.__museOpsExtract;
}

const SUBSCRIPTION = {
  usage: { percentUsed: 74.4, resetsAt: 1798761600 },
  statusSubtitle: 'Weekly limit resets on Jan 3',
  usageRowLabel: 'Free plan',
  topupRowValueLabel: '25% used (16B tokens left)',
  topupRowLabel: 'Additional tokens',
};

test('parseSubscriptionObject: Weekly + Additional dari objek subscription', () => {
  const q = ops.parseSubscriptionObject(SUBSCRIPTION);
  assert.strictEqual(q.planName, 'Free plan');
  assert.strictEqual(q.weeklyUsedPercent, 74);
  assert.strictEqual(q.weeklyResetText, 'Jan 3');
  assert.strictEqual(q.weeklyResetAtEpochMs, 1798761600 * 1000);
  assert.strictEqual(q.additionalUsedPercent, 25);
  assert.strictEqual(q.additionalLeftText, '16B tokens left');
  assert.strictEqual(q.additionalPermanent, true);
});

test('parseSubscriptionObject: fallback label & saldo topup', () => {
  const q = ops.parseSubscriptionObject({
    usageRowValueLabel: '40% used',
    topupTotal: 200,
    topupBalance: 50,
  });
  assert.strictEqual(q.weeklyUsedPercent, 40);
  assert.strictEqual(q.additionalUsedPercent, 75);
  assert.strictEqual(ops.parseSubscriptionObject({}), null);
  assert.strictEqual(ops.parseSubscriptionObject(null), null);
  assert.strictEqual(
    ops.parseSubscriptionObject({ usage: { percentUsed: 140 } }),
    null,
  );
});

test('parseSubscriptionObject: teks reset bahasa Indonesia dibersihkan', () => {
  const q = ops.parseSubscriptionObject({
    usage: { percentUsed: 64, resetsAt: 1798761600 },
    statusSubtitle: 'Batas mingguan diatur ulang pada 10 Des',
  });
  assert.strictEqual(q.weeklyResetText, '10 Des');
  assert.strictEqual(q.weeklyResetAtEpochMs, 1798761600 * 1000);
  const ext = loadInjectedOps();
  assert.strictEqual(
    ext.parseSubscriptionObject({
      usage: { percentUsed: 47 },
      statusSubtitle: 'Batas mingguan diatur ulang pada 10 Des',
    }).weeklyResetText,
    '10 Des',
  );
});

test('parseRscText: baris RSC Server Action, teks lain ditolak', () => {
  const rsc = `0:{"a":1}\n1:${JSON.stringify({ subscription: SUBSCRIPTION })}\n`;
  const q = ops.parseRscText(rsc);
  assert.strictEqual(q.weeklyUsedPercent, 74);
  assert.strictEqual(ops.parseRscText('halo dunia'), null);
  assert.strictEqual(ops.parseRscText('1:{"subscription":'), null);
  assert.strictEqual(ops.parseRscText(''), null);
});

test('parser injected ops.js konsisten dengan src/ops.js', () => {
  const ext = loadInjectedOps();
  const rsc = `1:${JSON.stringify({ subscription: SUBSCRIPTION })}`;
  assert.deepStrictEqual(
    JSON.parse(JSON.stringify(ext.parseRscText(rsc))),
    ops.parseRscText(rsc),
  );
  assert.strictEqual(ext.extractNameFromTitle('Chat — Boo'), 'Boo');
  assert.strictEqual(ext.extractApprovalsCount('Approvals (3)'), 3);
});

test('parser kuota diperluas: bersarang, variasi field, label Indonesia', () => {
  // Objek subscription bersarang dalam data/account, field
  // usedPercent string, reset ISO, additional bersarang.
  const nested = ops.findQuotaInObject({
    data: {
      account: {
        subscription: {
          planName: 'Paket gratis',
          weeklyUsage: {
            usedPercent: '64%',
            resetAt: '2026-12-17T00:00:00Z',
          },
          additional: { percentUsed: 0, remaining: 4000000, total: 4000000 },
        },
      },
    },
  });
  assert.strictEqual(nested.weeklyUsedPercent, 64);
  assert.strictEqual(nested.planName, 'Paket gratis');
  assert.strictEqual(nested.additionalUsedPercent, 0);
  assert.ok(nested.weeklyResetAtEpochMs > 0);

  // RSC: subscription di dalam array, label topup Indonesia.
  const rsc = '1:' + JSON.stringify({
    result: {
      data: [{
        subscription: {
          usage: { usagePercent: 47, weeklyResetAt: 1798761600 },
          statusSubtitle: 'Batas mingguan diatur ulang pada 17 Des',
          topupRowValueLabel: '0% digunakan (sisa 1 M token)',
        },
      }],
    },
  });
  const q = ops.parseRscText(rsc);
  assert.strictEqual(q.weeklyUsedPercent, 47);
  assert.strictEqual(q.weeklyResetText, '17 Des');
  assert.strictEqual(q.additionalUsedPercent, 0);
  assert.strictEqual(q.additionalLeftText, 'sisa 1 M token');

  // JSON ter-escape di HTML GET '/' tetap terbaca.
  const html = '<script>push([1,"{\\"subscription\\":' +
    '{\\"usage\\":{\\"percentUsed\\":12,' +
    '\\"resetsAt\\":1798761600}}}"])</script>';
  assert.strictEqual(ops.parseRscText(html).weeklyUsedPercent, 12);

  // Diagnostik penanda: keberadaan field saja, tanpa nilai.
  const diag = { markers: {}, topKeys: [] };
  ops.parseRscText(rsc, diag);
  assert.strictEqual(diag.markers.subscription, true);
  assert.strictEqual(diag.markers.topup, true);
  assert.deepStrictEqual(diag.topKeys, ['result']);
});

test('extractDomUsageFromText: panel Indonesia & Inggris', () => {
  // textContent menggabungkan node tanpa pemisah baris.
  const id = ops.extractDomUsageFromText(
    'PenggunaanPaket gratisBatas mingguan diatur ulang pada 17 Des' +
    '64% digunakanToken tambahan0% digunakan (sisa 4 M token)Bahasa',
  );
  assert.strictEqual(id.weeklyUsedPercent, 64);
  assert.strictEqual(id.weeklyResetText, '17 Des');
  assert.strictEqual(id.planName, 'Paket gratis');
  assert.strictEqual(id.additionalUsedPercent, 0);
  assert.strictEqual(id.additionalLeftText, 'sisa 4 M token');

  const en = ops.extractDomUsageFromText(
    'Usage\nFree plan\nWeekly limit resets on Dec 17\n64% used\n' +
    'Additional tokens\n0% used (4M tokens left)',
  );
  assert.strictEqual(en.weeklyUsedPercent, 64);
  assert.strictEqual(en.additionalLeftText, '4M tokens left');
  assert.strictEqual(ops.extractDomUsageFromText('halo dunia'), null);

  // Injected konsisten untuk fixture Indonesia yang sama.
  const ext = loadInjectedOps();
  const extId = ext.extractDomUsageFromText(
    'PenggunaanPaket gratisBatas mingguan diatur ulang pada 17 Des' +
    '64% digunakanToken tambahan0% digunakan (sisa 4 M token)Bahasa',
  );
  assert.deepStrictEqual(JSON.parse(JSON.stringify(extId)), id);
});

test('validateQuota: validasi ketat payload dari halaman', () => {
  assert.strictEqual(ops.validateQuota(null), null);
  assert.strictEqual(ops.validateQuota({ weeklyUsedPercent: '74' }), null);
  assert.strictEqual(ops.validateQuota({ weeklyUsedPercent: 101 }), null);
  const q = ops.validateQuota({
    planName: 'Free plan',
    weeklyUsedPercent: 74,
    additionalUsedPercent: null,
    weeklyResetText: 'Jan 3',
  });
  assert.strictEqual(q.weeklyUsedPercent, 74);
  assert.strictEqual(q.additionalUsedPercent, null);
  // Data lama tanpa epoch reset = 0; epoch rusak ditolak jadi 0.
  assert.strictEqual(q.weeklyResetAtEpochMs, 0);
  assert.strictEqual(
    ops.validateQuota({ weeklyUsedPercent: 10, weeklyResetAtEpochMs: 'besok' })
      .weeklyResetAtEpochMs,
    0,
  );
  assert.strictEqual(
    ops.validateQuota({ weeklyUsedPercent: 10, weeklyResetAtEpochMs: 1798761600000 })
      .weeklyResetAtEpochMs,
    1798761600000,
  );
});

test('kuota basi / perlu sync: reset lewat, umur sync, data lama', () => {
  const now = 1800000000000;
  const reset = now + 3 * 24 * 60 * 60 * 1000;
  const fresh = { weeklyResetAtEpochMs: reset, checkedAt: now - 60000 };
  assert.strictEqual(ops.quotaIsStale(fresh, now), false);
  assert.strictEqual(ops.quotaNeedsSync(fresh, now), false);
  // >15 menit: perlu sync berkala, belum basi.
  const quarter = { weeklyResetAtEpochMs: reset, checkedAt: now - ops.QUOTA_REFRESH_INTERVAL_MS };
  assert.strictEqual(ops.quotaNeedsSync(quarter, now), true);
  assert.strictEqual(ops.quotaIsStale(quarter, now), false);
  // Reset terlewati tanpa sync sesudahnya: basi + perlu sync.
  const passed = { weeklyResetAtEpochMs: now - 60000, checkedAt: now - 120000 };
  assert.strictEqual(ops.quotaIsStale(passed, now), true);
  assert.strictEqual(ops.quotaNeedsSync(passed, now), true);
  // Sync sesudah reset: segar lagi.
  assert.strictEqual(
    ops.quotaIsStale({ weeklyResetAtEpochMs: now - 60000, checkedAt: now - 30000 }, now),
    false,
  );
  // Sync sangat lama / tidak diketahui / belum ada kuota.
  assert.strictEqual(
    ops.quotaIsStale({ weeklyResetAtEpochMs: 0, checkedAt: now - ops.QUOTA_STALE_SYNC_AGE_MS - 1 }, now),
    true,
  );
  assert.strictEqual(ops.quotaIsStale({ weeklyResetAtEpochMs: reset, checkedAt: 0 }, now), true);
  assert.strictEqual(ops.quotaIsStale(null, now), false);
  assert.strictEqual(ops.quotaNeedsSync(null, now), true);
  // resetsAt dalam ms juga diterima; nilai rusak jadi 0.
  assert.strictEqual(
    ops.parseSubscriptionObject({ usage: { percentUsed: 10, resetsAt: 1798761600000 } })
      .weeklyResetAtEpochMs,
    1798761600000,
  );
  assert.strictEqual(
    ops.parseSubscriptionObject({ usage: { percentUsed: 10, resetsAt: 'x' } })
      .weeklyResetAtEpochMs,
    0,
  );
});

test('nama terdeteksi: hanya konteks akun, email/generik ditolak', () => {
  assert.strictEqual(ops.extractNameFromTitle('Chat — Boo'), 'Boo');
  assert.strictEqual(ops.extractNameFromTitle('Muse'), '');
  assert.strictEqual(ops.cleanDetectedName('seseorang@gmail.com'), '');
  assert.strictEqual(ops.cleanDetectedName('Muse'), '');
  assert.strictEqual(ops.cleanDetectedName('  Boo  '), 'Boo');
});

test('approvals & scheduled tasks: belum terbaca vs nol/tidak ada', () => {
  assert.strictEqual(ops.extractApprovalsCount(''), null);
  assert.strictEqual(ops.extractApprovalsCount('Panel status'), 0);
  assert.strictEqual(ops.extractApprovalsCount('Approvals (2) menunggu'), 2);
  assert.deepStrictEqual(
    ops.cleanScheduledTasks(['Scheduled tasks', 'Cek email pagi', 'Cek email pagi', 'a@b.com', '']),
    ['Cek email pagi'],
  );
  assert.deepStrictEqual(ops.cleanScheduledTasks([]), []);
  assert.strictEqual(ops.cleanScheduledTasks('bukan array'), null);
});

test('status VM/sesi: hanya field status, 401 = kedaluwarsa', () => {
  assert.deepStrictEqual(
    ops.parseSessionPayload({ vm_state: 'running', vm_name: 'vm-1', secret: 'x' }, 200),
    { vmState: 'running', vmName: 'vm-1', expired: false },
  );
  assert.deepStrictEqual(
    ops.parseSessionPayload(null, 401),
    { vmState: '', vmName: '', expired: true },
  );
  assert.deepStrictEqual(
    ops.parseSessionPayload({ user: {} }, 200),
    { vmState: '', vmName: '', expired: false });
  assert.strictEqual(ops.parseSessionPayload(null, 200), null);
});

test('classifyAccount: filter Semua/Aktif/Perlu login/Baru dari data nyata', () => {
  assert.strictEqual(ops.classifyAccount({ lastOpenedAt: 0, loggedIn: true }), 'baru');
  assert.strictEqual(
    ops.classifyAccount({ lastOpenedAt: 1, loggedIn: false }), 'perlu-login');
  assert.strictEqual(
    ops.classifyAccount({ lastOpenedAt: 1, loggedIn: true, sessionExpired: true }),
    'perlu-login');
  assert.strictEqual(
    ops.classifyAccount({ lastOpenedAt: 1, loggedIn: true }), 'aktif');
});

test('summarizeOps: total ops, yang belum terbaca tidak dihitung palsu', () => {
  const sum = ops.summarizeOps([
    { open: true, stats: { unread: 2, pendingApprovals: 1, scheduledTasks: ['a', 'b'], quota: {}, vmState: 'running' } },
    { open: false, stats: { unread: 0, pendingApprovals: null, scheduledTasks: null, sessionExpired: true } },
  ]);
  assert.strictEqual(sum.openWindows, 1);
  assert.strictEqual(sum.unread, 2);
  assert.strictEqual(sum.pendingApprovals, 1);
  assert.strictEqual(sum.approvalsKnownAccounts, 1);
  assert.strictEqual(sum.scheduledTasks, 2);
  assert.strictEqual(sum.scheduledKnownAccounts, 1);
  assert.strictEqual(sum.expired, 1);
  assert.strictEqual(sum.quotaKnownAccounts, 1);
});

test('validasi URL & nama file download', () => {
  assert.strictEqual(
    ops.museHttpsUpgrade('http://muse.ai/chat'), 'https://muse.ai/chat');
  assert.strictEqual(ops.museHttpsUpgrade('https://muse.ai/chat'), null);
  assert.strictEqual(ops.museHttpsUpgrade('http://contoh.com/'), null);
  assert.strictEqual(ops.isSafeExternalUrl('https://github.com/x'), true);
  assert.strictEqual(ops.isSafeExternalUrl('http://github.com/x'), false);
  assert.strictEqual(ops.sanitizeDownloadFilename('../../etc/passwd'), '.._.._etc_passwd');
  assert.strictEqual(ops.sanitizeDownloadFilename('a/b:c.txt'), 'a_b_c.txt');
  assert.strictEqual(ops.sanitizeDownloadFilename(''), 'download');
  assert.strictEqual(ops.formatBytes(1536), '1.5 KB');
  assert.strictEqual(ops.formatBytes(null), 'belum terbaca');
});

test('store v2: ops tersimpan, data lama tanpa field ops tetap terbaca', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'muse-ops-test-'));
  try {
    const store = new Store(dir);
    const slotId = store.addAccount('Dhy');
    // Simulasi dashboard.json lama (v1.2.0) tanpa field ops.
    fs.writeFileSync(
      path.join(dir, 'dashboard.json'),
      JSON.stringify({ [slotId]: { unread: 3, email: 'lama@gmail.com', emailSource: 'manual' } }),
    );
    let stats = store.getStats(slotId);
    assert.strictEqual(stats.unread, 3);
    assert.strictEqual(stats.email, 'lama@gmail.com');
    assert.strictEqual(stats.quota, null);
    assert.strictEqual(stats.pendingApprovals, null);
    assert.strictEqual(stats.scheduledTasks, null);
    assert.strictEqual(stats.detectedName, '');

    assert.ok(store.setQuota(slotId, ops.parseSubscriptionObject(SUBSCRIPTION), 'server-action'));
    assert.strictEqual(store.setQuota(slotId, { weeklyUsedPercent: 'x' }, 'server-action'), null);
    assert.strictEqual(store.setDetectedName(slotId, 'Boo'), 'Boo');
    assert.strictEqual(store.setPendingApprovals(slotId, 2), 2);
    assert.deepStrictEqual(store.setScheduledTasks(slotId, ['Tugas A']), ['Tugas A']);
    assert.ok(store.setSessionStatus(slotId, { vmState: 'running', vmName: 'vm-1', expired: false }));

    stats = store.getStats(slotId);
    assert.strictEqual(stats.quota.weeklyUsedPercent, 74);
    assert.strictEqual(stats.quota.weeklyResetAtEpochMs, 1798761600 * 1000);
    assert.strictEqual(stats.quota.source, 'server-action');
    assert.ok(stats.quotaCheckedAt > 0);
    assert.strictEqual(stats.detectedName, 'Boo');
    assert.strictEqual(stats.pendingApprovals, 2);
    assert.deepStrictEqual(stats.scheduledTasks, ['Tugas A']);
    assert.strictEqual(stats.vmState, 'running');
    // Email manual lama tidak ikut berubah oleh ops.
    assert.strictEqual(stats.email, 'lama@gmail.com');
    assert.strictEqual(store.setEmail(slotId, 'auto@gmail.com', 'auto'), 'lama@gmail.com');

    // Sesi kedaluwarsa menandai perlu login.
    store.setSessionStatus(slotId, { vmState: '', vmName: '', expired: true });
    stats = store.getStats(slotId);
    assert.strictEqual(stats.sessionExpired, true);
    assert.strictEqual(stats.loggedIn, false);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('allowlist label panel Pengaturan -> Penggunaan (vc23)', () => {
  assert.strictEqual(ops.isSettingsPanelLabel('Pengaturan'), true);
  assert.strictEqual(ops.isSettingsPanelLabel('Settings'), true);
  assert.strictEqual(ops.isSettingsPanelLabel('Pengaturan akun'), true);
  assert.strictEqual(ops.isSettingsPanelLabel('Pengaturan & privasi'), true);
  assert.strictEqual(ops.isSettingsPanelLabel('Settings & privacy'), true);
  assert.strictEqual(ops.isSettingsPanelLabel('Akun & pengaturan'), true);
  assert.strictEqual(ops.isSettingsPanelLabel('Account & settings'), true);
  assert.strictEqual(ops.isProfilePanelLabel('Akun & pengaturan'), false);
  assert.strictEqual(
    ops.isSettingsPanelLabel('Hapus akun & pengaturan'), false);
  assert.strictEqual(ops.isSettingsPanelLabel('Penggunaan'), false);
  assert.strictEqual(ops.isUsagePanelLabel('Penggunaan'), true);
  assert.strictEqual(ops.isUsagePanelLabel('Usage'), true);
  assert.strictEqual(ops.isUsagePanelLabel('Langganan'), true);
  assert.strictEqual(ops.isUsagePanelLabel('Subscription'), true);
  assert.strictEqual(ops.isUsagePanelLabel('Pengaturan'), false);
  assert.strictEqual(ops.isProfilePanelLabel('Profil'), true);
  assert.strictEqual(ops.isProfilePanelLabel('Account menu'), true);
  assert.strictEqual(ops.isProfilePanelLabel('Pengaturan'), false);
  // Label berbahaya tidak pernah lolos allowlist.
  assert.strictEqual(ops.isSettingsPanelLabel('Keluar dari Pengaturan'), false);
  assert.strictEqual(ops.isUsagePanelLabel('Hapus langganan'), false);
  assert.strictEqual(ops.isProfilePanelLabel('Logout'), false);
  assert.strictEqual(ops.isDangerousPanelLabel('Reset kata sandi'), true);
  assert.strictEqual(ops.isUsagePanelLabel(''), false);
  assert.strictEqual(ops.isSettingsPanelLabel(null), false);
  assert.ok(ops.quotaSyncFailureReason('failed_panel_usage')
    .includes('Penggunaan'));
  assert.ok(ops.quotaSyncFailureReason('failed_panel_draft')
    .includes('draft'));
  assert.ok(ops.quotaSyncFailureReason('kode_asing')
    .includes('belum terbaca'));
  // Injected ops memuat jalur panel + pola action-id diperluas.
  const injected = fs.readFileSync(
    path.join(__dirname, '..', 'src', 'injected', 'ops.js'), 'utf8');
  assert.ok(injected.includes('openUsagePanelQuota'));
  assert.ok(injected.includes('QUOTA_DANGEROUS_LABEL_RE'));
  assert.ok(injected.includes('getSubscriptionAction'));
  assert.ok(injected.includes('failed_panel_settings'));
  // State machine panel maks 4 klik: dock -> Pengaturan ->
  // Penggunaan, elemen terklik tidak diklik lagi.
  assert.ok(injected.includes('dock_opened'));
  assert.ok(injected.includes('panelStages'));
  assert.ok(injected.includes('quotaTriggerKey'));
  assert.ok(injected.includes('step < 4'));
  // vc25: klik realistis pointer/mouse, elemen terklik dilewati,
  // kandidat + penanda panel diperluas, penanda digabung selama alur.
  assert.ok(injected.includes("'pointerdown', 'mousedown'"));
  assert.ok(injected.includes("'pointerup', 'mouseup', 'click'"));
  assert.ok(injected.includes('clicked[quotaTriggerKey(cand)]'));
  assert.ok(injected.includes('[aria-haspopup]'));
  assert.ok(injected.includes('[role="menu"] [role="menuitem"]'));
  assert.ok(injected.includes('QUOTA_PANEL_MARKER_RE'));
  assert.ok(injected.includes('noteMarkers'));
  // vc26 simulasi dock -> settings -> parse: sesudah Pengaturan
  // terbuka hanya usage, tidak klik dock/profil lagi; kuota
  // terbaca selama attempt direkonsiliasi jadi sukses.
  assert.deepStrictEqual(
    ops.quotaPanelTriggerKinds(false),
    ['usage', 'settings', 'profile']);
  assert.deepStrictEqual(ops.quotaPanelTriggerKinds(true), ['usage', 'general']);
  assert.strictEqual(ops.quotaManualSyncSucceeded(1000, 2000, false), true);
  assert.strictEqual(ops.quotaManualSyncSucceeded(1000, 1000, true), true);
  assert.strictEqual(ops.quotaManualSyncSucceeded(1000, 1000, false), false);
  assert.strictEqual(ops.quotaManualSyncSucceeded(0, 0, false), false);
  assert.ok(injected.includes('settingsOpened'));
  assert.ok(injected.includes("['usage']"));
  assert.ok(injected.includes('quotaBaselineAt'));
  assert.ok(injected.includes('quotaPollNext(clicked, 8000'));
  assert.strictEqual(ops.isGeneralPanelLabel('Umum'), true);
  assert.strictEqual(ops.isGeneralPanelLabel('General'), true);
  assert.strictEqual(ops.isGeneralPanelLabel('Logout'), false);
  assert.ok(injected.includes('general_opened'));
  // vc28 penutupan panel terverifikasi: verifikasi panel tidak
  // terlihat lagi tiap langkah (back/close, backdrop, Escape,
  // history.back), tahap panel_closed/panel_close_failed.
  assert.ok(injected.includes('quotaSettingsPanelVisible'));
  assert.ok(injected.includes('quotaWaitPanelClosed'));
  assert.ok(injected.includes('panel_closed'));
  assert.ok(injected.includes('panel_close_failed'));
  assert.ok(injected.includes('closeQuotaPanel(initialPath, noteStage)'));
  assert.ok(injected.includes('window.history.back()'));
  // vc29 subhalaman Umum: deteksi heading Umum + Penggunaan/
  // Paket gratis/Akun Meta, panah kembali header Umum, lalu
  // daftar Pengaturan ditutup sampai terverifikasi (simulasi
  // urutan Umum -> Pengaturan -> tertutup).
  assert.ok(injected.includes('generalHeading'));
  assert.ok(injected.includes('generalPage'));
  assert.ok(injected.includes('akun meta'));
  assert.ok(injected.includes('quotaIsHeaderBackArrow'));
});
