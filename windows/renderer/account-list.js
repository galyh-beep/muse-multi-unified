'use strict';
/**
 * Logika murni daftar akun dashboard (v2.1.0): pencarian akun,
 * gabungan filter status, dan urutan kartu dengan pin di atas.
 * Dipakai renderer (window.MuseAccountList) dan unit test Node.
 */
(function (root, factory) {
  const api = factory();
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (root) root.MuseAccountList = api;
})(typeof window !== 'undefined' ? window : null, function () {
  function normalizeSearch(value) {
    return String(value || '').trim().toLowerCase();
  }

  /** Cocok bila query ada di nama akun, nama companion, atau email. */
  function accountMatchesSearch(account, query) {
    const q = normalizeSearch(query);
    if (!q) return true;
    const stats = (account && account.stats) || {};
    return [account && account.name, stats.detectedName, stats.email]
      .some((field) => normalizeSearch(field).includes(q));
  }

  /** Filter status (semua/aktif/perlu-login/baru) + pencarian sekaligus. */
  function filterAccounts(accounts, options) {
    const opts = options || {};
    const status = opts.status || 'semua';
    return (accounts || []).filter((account) =>
      (status === 'semua' || account.status === status) &&
      accountMatchesSearch(account, opts.query));
  }

  function isPinned(account) {
    return !!(account && account.stats && account.stats.pinned);
  }

  /**
   * Urutan kartu: ter-pin paling atas; di dalam kelompok pin maupun
   * non-pin urutan lama dipertahankan (AKTIF, belum dibaca terbanyak,
   * terakhir dibuka). Sort stabil menjaga urutan relatif sisanya.
   */
  function sortAccounts(accounts, activeSlotId) {
    return [...(accounts || [])].sort((a, b) => {
      if (isPinned(a) !== isPinned(b)) return isPinned(a) ? -1 : 1;
      if ((a.slotId === activeSlotId) !== (b.slotId === activeSlotId)) {
        return a.slotId === activeSlotId ? -1 : 1;
      }
      const au = a.stats.unread > 0;
      const bu = b.stats.unread > 0;
      if (au !== bu) return au ? -1 : 1;
      if (a.stats.unread !== b.stats.unread) return b.stats.unread - a.stats.unread;
      return b.stats.lastOpenedAt - a.stats.lastOpenedAt;
    });
  }

  return { normalizeSearch, accountMatchesSearch, filterAccounts, isPinned, sortAccounts };
});
