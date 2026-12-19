'use strict';
/**
 * Unit test v2.2.0: backup & restore akun — serialize/parse,
 * pemetaan warna Windows <-> Android, dan rencana merge restore.
 */
const test = require('node:test');
const assert = require('node:assert');
const backup = require('../src/backup');

test('pemetaan warna colorIndex -> accentId dan sebaliknya', () => {
  assert.strictEqual(backup.colorIndexToAccent(0), 'cyan');
  assert.strictEqual(backup.colorIndexToAccent(1), 'mint');
  assert.strictEqual(backup.colorIndexToAccent(2), 'amber');
  assert.strictEqual(backup.colorIndexToAccent(3), 'coral');
  assert.strictEqual(backup.colorIndexToAccent(4), 'lavender');
  assert.strictEqual(backup.colorIndexToAccent(-1), 'mint');
  assert.strictEqual(backup.colorIndexToAccent(99), 'mint');

  assert.strictEqual(backup.accentToColorIndex('cyan'), 0);
  assert.strictEqual(backup.accentToColorIndex('mint'), 1);
  assert.strictEqual(backup.accentToColorIndex('amber'), 2);
  assert.strictEqual(backup.accentToColorIndex('coral'), 3);
  assert.strictEqual(backup.accentToColorIndex('lavender'), 4);
  assert.strictEqual(backup.accentToColorIndex('emerald'), 1);
  assert.strictEqual(backup.accentToColorIndex('MINT'), 1);
  assert.strictEqual(backup.accentToColorIndex('tidak-ada'), null);
  assert.strictEqual(backup.accentToColorIndex(''), null);
});

test('serialize backup sesuai format bersama, tanpa sesi/token', () => {
  const text = backup.serializeBackup(
    [
      {
        label: 'Dhy',
        email: 'dhy@contoh.id',
        emailSource: 'manual',
        muted: true,
        pinned: true,
        colorIndex: 0,
      },
      { label: 'Kerja', email: '', emailSource: '', muted: false, pinned: false, colorIndex: 4 },
    ],
    new Date('2026-12-04T02:17:00.000Z'),
  );
  const data = JSON.parse(text);
  assert.strictEqual(data.app, 'muse-multi-unified');
  assert.strictEqual(data.backupVersion, 1);
  assert.strictEqual(data.exportedAt, '2026-12-04T02:17:00.000Z');
  assert.strictEqual(data.platform, 'windows');
  assert.deepStrictEqual(data.accounts, [
    {
      label: 'Dhy',
      email: 'dhy@contoh.id',
      emailSource: 'manual',
      muted: true,
      pinned: true,
      accentId: 'cyan',
      sortOrder: 0,
      category: '',
    },
    {
      label: 'Kerja',
      email: '',
      emailSource: '',
      muted: false,
      pinned: false,
      accentId: 'lavender',
      sortOrder: 1,
      category: '',
    },
  ]);
  assert.ok(!/cookie|token|session/i.test(text));
});

test('nama file backup default', () => {
  assert.strictEqual(
    backup.backupFilename(new Date(2026, 11, 4, 9, 5)),
    'muse-multi-backup-20261204-0905.json',
  );
});

test('parse backup valid (termasuk dari Android) + normalisasi', () => {
  const parsed = backup.parseBackup(JSON.stringify({
    app: 'muse-multi-unified',
    backupVersion: 1,
    exportedAt: '2026-12-04T02:17:00.000Z',
    platform: 'android',
    accounts: [
      { label: 'Nyx', email: 'nyx@contoh.id', emailSource: '', muted: false, pinned: true, accentId: 'emerald' },
      { label: 'Rusak', email: 'bukan-email', emailSource: 'auto', muted: 'ya', pinned: 1, accentId: 'aneh' },
      { label: '  ', email: 'x@contoh.id' },
    ],
  }));
  assert.strictEqual(parsed.platform, 'android');
  assert.strictEqual(parsed.invalidCount, 1);
  assert.strictEqual(parsed.accounts.length, 2);
  // emailSource kosong tapi email ada -> manual.
  assert.strictEqual(parsed.accounts[0].emailSource, 'manual');
  assert.strictEqual(parsed.accounts[0].colorIndex, 1);
  // Email tidak valid dibuang, accentId asing -> colorIndex null.
  assert.strictEqual(parsed.accounts[1].email, '');
  assert.strictEqual(parsed.accounts[1].emailSource, '');
  assert.strictEqual(parsed.accounts[1].muted, false);
  assert.strictEqual(parsed.accounts[1].pinned, false);
  assert.strictEqual(parsed.accounts[1].colorIndex, null);
});

test('parse backup tidak valid melempar error', () => {
  assert.throws(() => backup.parseBackup('bukan json'), /tidak valid/);
  assert.throws(
    () => backup.parseBackup('{"app":"lain","backupVersion":1,"accounts":[]}'),
    /bukan backup Muse Multi Unified/,
  );
  assert.throws(
    () => backup.parseBackup('{"app":"muse-multi-unified","backupVersion":2,"accounts":[]}'),
    /tidak didukung/,
  );
  assert.throws(
    () => backup.parseBackup('{"app":"muse-multi-unified","backupVersion":1}'),
    /daftar akun tidak ditemukan/,
  );
});

test('plan restore: merge, duplikat dilewati, slot penuh overflow', () => {
  const existing = [
    { label: 'Dhy', email: 'dhy@contoh.id' },
    { label: 'Kerja', email: '' },
  ];
  const incoming = backup.parseBackup(JSON.stringify({
    app: 'muse-multi-unified',
    backupVersion: 1,
    platform: 'android',
    accounts: [
      // Sama persis (case-insensitive) -> dilewati.
      { label: 'dhy', email: 'DHY@contoh.id', accentId: 'mint' },
      // Label sama tapi email beda -> ditambahkan.
      { label: 'Dhy', email: 'lain@contoh.id', accentId: 'amber', pinned: true },
      { label: 'Baru', email: 'baru@contoh.id', accentId: 'coral' },
      // Duplikat di dalam file itu sendiri -> dilewati.
      { label: 'Baru', email: 'baru@contoh.id', accentId: 'coral' },
      { label: 'Tidak Muat', email: 'penuh@contoh.id', accentId: 'cyan' },
    ],
  })).accounts;

  const plan = backup.planRestore(existing, incoming, 4);
  assert.deepStrictEqual(plan.toAdd.map((a) => a.label), ['Dhy', 'Baru']);
  assert.strictEqual(plan.toAdd[0].colorIndex, 2);
  assert.strictEqual(plan.toAdd[0].pinned, true);
  assert.strictEqual(plan.skippedCount, 2);
  assert.strictEqual(plan.overflowCount, 1);
});

test('plan restore: sudah 10 akun, semua overflow', () => {
  const existing = Array.from({ length: 10 }, (_, i) => ({
    label: `Akun ${i + 1}`,
    email: '',
  }));
  const plan = backup.planRestore(
    existing,
    [{ label: 'Ekstra', email: 'ekstra@contoh.id', accentId: 'mint' }],
    10,
  );
  assert.strictEqual(plan.toAdd.length, 0);
  assert.strictEqual(plan.skippedCount, 0);
  assert.strictEqual(plan.overflowCount, 1);
});

test('sortOrder+category round-trip, file lama tetap bisa di-restore', () => {
  const text = backup.serializeBackup(
    [
      { label: 'Satu', pinned: true, colorIndex: 0, sortOrder: 3, category: ' Inti ' },
      { label: 'Dua', colorIndex: 1 },
    ],
    new Date('2026-12-19T14:17:00.000Z'),
  );
  const parsed = backup.parseBackup(text);
  assert.strictEqual(parsed.accounts[0].sortOrder, 3);
  assert.strictEqual(parsed.accounts[0].category, 'Inti');
  // Tanpa sortOrder: urutan file dipakai saat ekspor.
  assert.strictEqual(parsed.accounts[1].sortOrder, 1);
  assert.strictEqual(parsed.accounts[1].category, '');

  const legacy = backup.parseBackup(JSON.stringify({
    app: 'muse-multi-unified',
    backupVersion: 1,
    accounts: [{ label: 'Lama', pinned: true, accentId: 'mint' }],
  }));
  assert.strictEqual(legacy.accounts[0].sortOrder, null);
  assert.strictEqual(legacy.accounts[0].category, '');
  const plan = backup.planRestore([], legacy.accounts, 10);
  assert.strictEqual(plan.toAdd.length, 1);

  assert.strictEqual(backup.cleanCategory('  Inti   Tim '), 'Inti Tim');
  assert.strictEqual(backup.cleanSortOrder(-1), null);
  assert.strictEqual(backup.cleanSortOrder(1.5), null);
  assert.strictEqual(backup.cleanSortOrder(2), 2);
});
