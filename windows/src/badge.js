'use strict';
/**
 * Badge jumlah belum dibaca di Windows — padanan BadgeHelper.kt (Android v0.21).
 *
 * Android memakai notifikasi ringkasan ongoing supaya launcher menampilkan
 * angka; di Windows padanannya adalah overlay icon di taskbar
 * (BrowserWindow.setOverlayIcon) + app.setBadgeCount. Angka = total unread
 * dari akun yang TIDAK dibisukan. Total 0 = overlay dicabut (badge hilang).
 */
const { nativeImage, app } = require('electron');

function badgeImage(count) {
  const label = count > 99 ? '99+' : String(count);
  const fontSize = label.length > 2 ? 20 : 28;
  const svg =
    `<svg xmlns="http://www.w3.org/2000/svg" width="64" height="64">` +
    `<circle cx="32" cy="32" r="28" fill="#F2542D" stroke="#102A33" stroke-width="4"/>` +
    `<text x="32" y="41" font-family="Segoe UI, Arial, sans-serif" font-size="${fontSize}" font-weight="bold" fill="#FFFFFF" text-anchor="middle">${label}</text>` +
    `</svg>`;
  return nativeImage.createFromDataURL(
    'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg),
  );
}

/** Terapkan badge ke semua jendela aplikasi. */
function syncBadge(windows, total) {
  for (const win of windows) {
    try {
      if (win && !win.isDestroyed()) {
        win.setOverlayIcon(
          total > 0 ? badgeImage(total) : null,
          total > 0 ? `${total} balasan belum dibaca` : '',
        );
      }
    } catch (_) {
      // Abaikan — badge hanya kosmetik.
    }
  }
  try {
    app.setBadgeCount(total);
  } catch (_) {
    // setBadgeCount tidak didukung di semua platform — abaikan.
  }
}

module.exports = { syncBadge };
