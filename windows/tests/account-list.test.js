'use strict';
/**
 * Unit test v2.1.0: pencarian akun, gabungan filter status,
 * urutan pin, dan persistensi pinned di store.
 */
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const list = require('../renderer/account-list');
const { Store } = require('../src/store');

function acc(slotId, name, extra = {}) {
  return {
    slotId,
    name,
    status: extra.status || 'aktif',
    stats: {
      detectedName: extra.detectedName || '',
      email: extra.email || '',
      pinned: !!extra.pinned,
      unread: extra.unread || 0,
      lastOpenedAt: extra.lastOpenedAt || 0,
    },
  };
}

const ACCOUNTS = [
  acc('acc-01', 'Dhy', { detectedName: 'Nyx', email: 'dhy@contoh.id', lastOpenedAt: 100 }),
  acc('acc-02', 'Kerja', { detectedName: 'Cymo', email: 'kerja@contoh.id', status: 'perlu-login', lastOpenedAt: 300 }),
  acc('acc-03', 'Cadangan', { status: 'baru', lastOpenedAt: 200 }),
];

test('pencarian cocok nama, companion, email (case-insensitive)', () => {
  assert.deepStrictEqual(
    list.filterAccounts(ACCOUNTS, { query: 'DHY' }).map((a) => a.slotId), ['acc-01']);
  assert.deepStrictEqual(
    list.filterAccounts(ACCOUNTS, { query: 'cymo' }).map((a) => a.slotId), ['acc-02']);
  assert.deepStrictEqual(
    list.filterAccounts(ACCOUNTS, { query: 'KERJA@CONTOH' }).map((a) => a.slotId), ['acc-02']);
  assert.deepStrictEqual(list.filterAccounts(ACCOUNTS, { query: 'tidak-ada' }), []);
  assert.strictEqual(list.filterAccounts(ACCOUNTS, { query: '  ' }).length, 3);
});

test('pencarian digabung filter status', () => {
  assert.deepStrictEqual(
    list.filterAccounts(ACCOUNTS, { status: 'aktif', query: 'contoh.id' })
      .map((a) => a.slotId), ['acc-01']);
  assert.deepStrictEqual(
    list.filterAccounts(ACCOUNTS, { status: 'perlu-login', query: 'contoh.id' })
      .map((a) => a.slotId), ['acc-02']);
  assert.strictEqual(list.filterAccounts(ACCOUNTS, { status: 'semua' }).length, 3);
});

test('pin tampil paling atas, urutan relatif lain dipertahankan', () => {
  const accounts = [
    acc('acc-01', 'A', { lastOpenedAt: 100 }),
    acc('acc-02', 'B', { lastOpenedAt: 300 }),
    acc('acc-03', 'C', { pinned: true, lastOpenedAt: 50 }),
    acc('acc-04', 'D', { pinned: true, lastOpenedAt: 400 }),
  ];
  // Aktif = acc-02; tanpa pin urutannya B, D, A, C.
  assert.deepStrictEqual(
    list.sortAccounts(accounts, 'acc-02').map((a) => a.slotId),
    ['acc-04', 'acc-03', 'acc-02', 'acc-01']);
  // Pin tetap di atas hasil pencarian/filter.
  const visible = list.filterAccounts(accounts, { query: '' });
  assert.strictEqual(list.sortAccounts(visible, 'acc-02')[0].slotId, 'acc-04');
});

test('store: pinned persisten dan data lama kompatibel', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'muse-store-'));
  const store = new Store(dir);
  const slotId = store.addAccount('Tes');
  assert.strictEqual(store.getStats(slotId).pinned, false);
  store.setPinned(slotId, true);
  assert.strictEqual(new Store(dir).getStats(slotId).pinned, true);
  store.setPinned(slotId, false);
  assert.strictEqual(new Store(dir).getStats(slotId).pinned, false);
});
