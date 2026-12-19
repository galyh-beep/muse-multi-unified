'use strict';
/**
 * Preload jendela akun muse.ai.
 *
 * - Mengekspos bridge ke dunia halaman (main world) lewat contextBridge:
 *   window.museMulti (pill + navigasi), window.MuseNotifyBridge dan
 *   window.MuseDownloadBridge (dipakai script hasil port dari
 *   MuseActivity.kt — NOTIFY_JS dan DOWNLOAD_BRIDGE_JS memanggil
 *   kedua objek ini, persis seperti JavascriptInterface di Android).
 * - Menyuntikkan 3 script Android (enter-newline, notify, download-bridge)
 *   + pill switch akun sebagai <script> supaya jalan di main world.
 */
const { contextBridge, ipcRenderer } = require('electron');
const fs = require('fs');
const path = require('path');

function loadInjected(name) {
  return fs.readFileSync(path.join(__dirname, 'injected', name), 'utf8');
}

const ENTER_NEWLINE_JS = loadInjected('enter-newline.js');
const NOTIFY_JS = loadInjected('notify.js');
const DOWNLOAD_BRIDGE_JS = loadInjected('download-bridge.js');
const TOKEN_JS = loadInjected('token.js');
const EMAIL_JS = loadInjected('email.js');
const OPS_JS = loadInjected('ops.js');
const PILL_JS = loadInjected('pill.js');

// Info akun jendela ini — diambil sinkron dari main process sebelum
// halaman sempat jalan, supaya bridge sudah lengkap saat script disuntik.
const info = ipcRenderer.sendSync('account-info') || {};
const slotId = info.slotId || '';
const accountName = info.name || 'Akun';

contextBridge.exposeInMainWorld('museMulti', {
  slotId,
  accountName,
  getAccounts: () => ipcRenderer.invoke('get-accounts'),
  switchAccount: (id) => ipcRenderer.send('switch-account', id),
  openDashboard: () => ipcRenderer.send('open-dashboard'),
  requestAddAccount: () => ipcRenderer.send('request-add-account'),
  getPillPosition: () => ipcRenderer.invoke('get-pill-position', slotId),
  setPillPosition: (fx, fy) => ipcRenderer.send('set-pill-position', slotId, fx, fy),
});

contextBridge.exposeInMainWorld('MuseNotifyBridge', {
  onReplyStarted: () => ipcRenderer.send('reply-started', slotId),
  onReplyFinished: (snippet) =>
    ipcRenderer.send('reply-finished', slotId, String(snippet || '').slice(0, 140)),
});

contextBridge.exposeInMainWorld('MuseDownloadBridge', {
  onFileData: (base64, filename, mimeType) =>
    ipcRenderer.send('download-blob', slotId, base64, filename, mimeType),
  onFileError: (message) =>
    ipcRenderer.send('download-error', slotId, String(message || '')),
});

contextBridge.exposeInMainWorld('MuseTokenBridge', {
  onTokenFound: (json) =>
    ipcRenderer.send('token-found', slotId, String(json || '')),
});

contextBridge.exposeInMainWorld('MuseOpsBridge', {
  onIdentity: (name) => ipcRenderer.send('ops-identity', String(name || '').slice(0, 60)),
  onQuota: (json) => ipcRenderer.send('ops-quota', String(json || '').slice(0, 4096)),
  onQuotaSyncFailed: (code) =>
    ipcRenderer.send('ops-quota-failed', String(code || '').slice(0, 40)),
  onApprovals: (count) => ipcRenderer.send('ops-approvals', Number(count)),
  onScheduledTasks: (json) => ipcRenderer.send('ops-scheduled-tasks', String(json || '').slice(0, 4096)),
  onSessionStatus: (vmState, vmName, expired) =>
    ipcRenderer.send(
      'ops-session-status',
      String(vmState || '').slice(0, 40),
      String(vmName || '').slice(0, 60),
      !!expired,
    ),
});

contextBridge.exposeInMainWorld('MuseEmailBridge', {
  onEmailFound: (email) =>
    ipcRenderer.send('email-found', slotId, String(email || '').slice(0, 254)),
});

// "Cek token" dari dashboard: teruskan ke script token di dunia
// halaman sebagai CustomEvent (dunia preload & halaman berbagi
// objek window yang sama untuk event DOM).
ipcRenderer.on('token-check-requested', () => {
  window.dispatchEvent(new CustomEvent('muse-token-check-requested'));
});
ipcRenderer.on('quota-sync-requested', () => {
  window.dispatchEvent(new CustomEvent('muse-quota-sync-requested'));
});
ipcRenderer.on('quota-sync-auto-requested', () => {
  window.dispatchEvent(new CustomEvent('muse-quota-sync-auto-requested'));
});

function inject(code) {
  try {
    const s = document.createElement('script');
    s.textContent = code;
    (document.head || document.documentElement).appendChild(s);
    s.remove();
  } catch (_) {
    // Halaman belum siap — percobaan berikutnya saat DOMContentLoaded.
  }
}

function injectAll() {
  inject(ENTER_NEWLINE_JS);
  inject(NOTIFY_JS);
  inject(DOWNLOAD_BRIDGE_JS);
  inject(TOKEN_JS);
  inject(EMAIL_JS);
  inject(OPS_JS);
  inject(PILL_JS);
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', injectAll);
} else {
  injectAll();
}
