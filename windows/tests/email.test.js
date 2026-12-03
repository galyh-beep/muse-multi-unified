'use strict';
/**
 * Unit test fitur email per akun (v1.2.0).
 * Jalan dengan: npm test   (node --test, tanpa dependensi tambahan)
 */
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const vm = require('vm');
const { Store, cleanEmail } = require('../src/store');

// Muat script injected dengan window palsu (tanpa document, jadi
// hanya fungsi ekstraksinya yang terdaftar — sama seperti token.js).
function loadEmailExtractor() {
  const code = fs.readFileSync(
    path.join(__dirname, '..', 'src', 'injected', 'email.js'),
    'utf8',
  );
  const sandbox = { window: {}, console };
  vm.createContext(sandbox);
  vm.runInContext(code, sandbox);
  return sandbox.window;
}

test('extractFromText mengambil email dari konteks akun', () => {
  const w = loadEmailExtractor();
  assert.strictEqual(
    w.__museEmailExtract('Settings\nAccount\narza.contoh@gmail.com\nUsage'),
    'arza.contoh@gmail.com',
  );
});

test('extractFromText menolak email contoh / sistem', () => {
  const w = loadEmailExtractor();
  assert.strictEqual(w.__museEmailExtract('hubungi support@muse.ai'), '');
  assert.strictEqual(w.__museEmailExtract('user@example.com'), '');
  assert.strictEqual(w.__museEmailExtract('tidak ada email di sini'), '');
});

test('extractFromStorage hanya membaca kunci identitas akun', () => {
  const w = loadEmailExtractor();
  assert.strictEqual(
    w.__museEmailExtractFromStorage('user-profile', '{"email":"a@b.co.id"}'),
    'a@b.co.id',
  );
  // Draft chat bukan konteks akun: email di dalamnya tidak dibaca.
  assert.strictEqual(
    w.__museEmailExtractFromStorage('chat-draft', 'kirim ke a@b.co.id ya'),
    '',
  );
});

test('cleanEmail memvalidasi format', () => {
  assert.strictEqual(cleanEmail('  a@b.com '), 'a@b.com');
  assert.strictEqual(cleanEmail(''), '');
  assert.strictEqual(cleanEmail('bukan-email'), null);
  assert.strictEqual(cleanEmail('a@b'), null);
});

test('store: email auto tersimpan, manual tidak ditimpa auto', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'muse-email-test-'));
  try {
    const store = new Store(dir);
    const slotId = store.addAccount('Dhy');
    assert.ok(slotId);
    assert.strictEqual(store.getStats(slotId).email, '');

    assert.strictEqual(store.setEmail(slotId, 'auto@gmail.com', 'auto'), 'auto@gmail.com');
    assert.strictEqual(store.getStats(slotId).email, 'auto@gmail.com');
    assert.strictEqual(store.getStats(slotId).emailSource, 'auto');

    // Koreksi manual menang atas deteksi otomatis berikutnya.
    assert.strictEqual(store.setEmail(slotId, 'manual@gmail.com', 'manual'), 'manual@gmail.com');
    assert.strictEqual(store.setEmail(slotId, 'auto2@gmail.com', 'auto'), 'manual@gmail.com');
    assert.strictEqual(store.getStats(slotId).email, 'manual@gmail.com');

    // Format tidak valid ditolak, email lama tidak berubah.
    assert.strictEqual(store.setEmail(slotId, 'rusak', 'manual'), null);
    assert.strictEqual(store.getStats(slotId).email, 'manual@gmail.com');

    // Kosongkan manual = hapus + auto boleh mengisi lagi.
    assert.strictEqual(store.setEmail(slotId, '', 'manual'), '');
    assert.strictEqual(store.setEmail(slotId, 'baru@gmail.com', 'auto'), 'baru@gmail.com');
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
