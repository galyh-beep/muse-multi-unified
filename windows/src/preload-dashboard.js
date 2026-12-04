'use strict';
/**
 * Preload jendela dashboard (menu utama). Mengekspos API dashboard ke
 * renderer lewat contextBridge — renderer tidak pernah menyentuh
 * ipcRenderer / Node langsung.
 */
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('museDashboard', {
  getState: () => ipcRenderer.invoke('dashboard-get-state'),
  addAccount: (name) => ipcRenderer.invoke('dashboard-add-account', name),
  renameAccount: (slotId, name) => ipcRenderer.invoke('dashboard-rename-account', slotId, name),
  deleteAccount: (slotId) => ipcRenderer.invoke('dashboard-delete-account', slotId),
  setColor: (slotId, index) => ipcRenderer.invoke('dashboard-set-color', slotId, index),
  setMuted: (slotId, muted) => ipcRenderer.invoke('dashboard-set-muted', slotId, muted),
  setPinned: (slotId, pinned) => ipcRenderer.invoke('dashboard-set-pinned', slotId, pinned),
  backupAccounts: () => ipcRenderer.invoke('dashboard-backup-accounts'),
  restoreAccounts: () => ipcRenderer.invoke('dashboard-restore-accounts'),
  setEmail: (slotId, email) => ipcRenderer.invoke('dashboard-set-email', slotId, email),
  openAccount: (slotId) => ipcRenderer.send('dashboard-open-account', slotId),
  checkToken: (slotId) => ipcRenderer.invoke('dashboard-check-token', slotId),
  syncQuota: (slotId) => ipcRenderer.invoke('dashboard-sync-quota', slotId),
  getMonitor: (probe) => ipcRenderer.invoke('dashboard-get-monitor', !!probe),
  closeAccount: (slotId) => ipcRenderer.invoke('dashboard-close-account', slotId),
  checkUpdate: () => ipcRenderer.invoke('dashboard-check-update'),
  openExternal: (url) => ipcRenderer.send('dashboard-open-external', url),
  onStateChanged: (cb) => ipcRenderer.on('dashboard-state-changed', () => cb()),
  onTokenToast: (cb) => ipcRenderer.on('token-toast', (e, msg) => cb(msg)),
  onOpenAddDialog: (cb) => ipcRenderer.on('dashboard-open-add-dialog', () => cb()),
});
