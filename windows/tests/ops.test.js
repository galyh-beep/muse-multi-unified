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
