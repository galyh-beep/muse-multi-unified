# Matriks Fitur Muse Multi Unified v2.2.0

Sumber fitur: **W** = Windows v1.2.0, **A29** = Android v0.29, **MM** = Android `muse-multi` v1.3.1.
Status: ✅ ada · ⚠️ ada dengan catatan/limitasi · ❌ tidak ada (dengan alasan/padanan).

| Fitur | Sumber | Windows v2.2.0 | Android v2.2.0 | Catatan |
|---|---|---|---|---|
| Multi-akun, login terpisah per akun | W, A29, MM | ✅ partisi Electron `persist:acc-*`, maks. 10 akun | ✅ `ProfileStore`/`WebViewCompat.setProfile` | Mekanisme isolasi khas platform; hasil setara. |
| Email akun di kartu dashboard (auto) | W, A29 | ✅ | ✅ | Scan hanya konteks akun (menu profil/Settings/identity), bukan isi chat. Best-effort. |
| Email manual (tidak ditimpa auto) + ketuk untuk salin | W, A29 | ✅ | ✅ | Nilai manual selalu menang atas deteksi otomatis. |
| Nama companion/akun terdeteksi (`detectedName`) | MM, A29 | ✅ | ✅ | Subtitle kartu akun; best-effort. |
| Nama akun bebas + rename | W, A29, MM | ✅ | ✅ | |
| Warna akun | W, A29 | ✅ | ✅ | |
| Mute per akun (notifikasi + badge) | W, A29 | ✅ | ✅ | Akun bisu tidak memunculkan notifikasi dan tidak dihitung badge. |
| Balasan hari ini + terakhir dibuka | W, A29 | ✅ | ✅ | Reset harian untuk balasan. |
| Filter status akun | MM | ✅ | ✅ | Semua/Aktif/Perlu login/Baru atau setara data nyata. |
| Kuota Weekly + Additional otomatis (Server Action) | MM, A29 | ✅ | ✅ | Best-effort dari sesi login; tampilkan terakhir dicek. |
| Token dari layar Usage (fallback) | W | ✅ | ❌ | Android sudah punya jalur Server Action; fallback Usage tidak diperlukan. |
| Unread count + badge kartu | MM, W, A29 | ✅ | ✅ | |
| Pending approvals + badge/notifikasi | MM | ✅ | ✅ | |
| Status VM + sesi kedaluwarsa | MM, A29 | ✅ | ✅ | Dari ringkasan `/api/session`; best-effort. |
| Scheduled tasks / ringkasan MUSE OPS | MM | ✅ | ✅ | |
| Halaman/panel Monitor (telemetri + latensi muse.ai) | MM | ✅ | ✅ | Metrik menyesuaikan platform (memori app/sistem, storage, versi runtime/WebView). |
| Halaman/panel Sesi (warm + sesi tersimpan) | MM | ✅ | ✅ | Windows: jendela terbuka + status sesi tersimpan. Android: tab WebView warm + profil ber-cookie. |
| Floating switcher akun (draggable) | W, A29, MM | ✅ | ✅ | Posisi terakhir tersimpan. |
| Quick-bar Chats/Search/Settings | MM | ✅ | ✅ | Memicu elemen web muse.ai; best-effort bila UI web berubah. |
| Notifikasi "Muse selesai menjawab" | W, A29 | ✅ | ⚠️ | Android mengandalkan notifikasi pesan masuk MM; deteksi selesai terpisah tidak diduplikasi. |
| Notifikasi pesan masuk + deep-link akun | MM | ⚠️ | ✅ | Windows: notifikasi selesai + badge taskbar sebagai padanan. |
| Badge launcher/taskbar | W, A29 | ✅ overlay taskbar | ⚠️ | Android: badge in-app + notifikasi ringkasan standar `setNumber(total unread unmuted)`; angka di ikon bergantung launcher. |
| Enter = baris baru | W, A29 | ✅ | ✅ | Injected JS; best-effort. |
| Upload file dari chat | W, A29, MM | ✅ | ✅ | |
| Download file (termasuk blob:/data:) | W, A29, MM | ✅ | ✅ | Validasi URL/ukuran; HTTPS. |
| Reset sesi / hapus akun | MM, W, A29 | ✅ hapus akun + sesi | ✅ rename/reset/hapus | |
| Cek update | W, A29 | ✅ GitHub Releases | ✅ GitHub Releases | Keduanya menunjuk repo terpadu `galyh-beep/muse-multi-unified`. |
| Statistik dashboard (akun/online/balasan/unread) | W, A29 | ✅ | ✅ | Android lewat kartu Akun + Monitor. |
| Cari akun (nama/companion/email) | — | ✅ | ✅ | Sejak v2.1.0. |
| Pin card akun | — | ✅ | ✅ | Sejak v2.1.0; akun ter-pin tampil paling atas. |
| Backup & restore akun (JSON) | — | ✅ | ✅ | Sejak v2.2.0; format sama lintas platform, restore menggabung, sesi login tidak ikut. |

## Limitasi bersama

- Semua data akun yang dibaca dari muse.ai (email, nama, kuota, unread, approval, VM, scheduled tasks) bersifat *best-effort*: tidak ada API publik, jadi perubahan UI/sistem login Muse dapat membuat pembacaan gagal. Aplikasi menampilkan "belum terbaca"/waktu terakhir dicek, bukan angka tebakan.
- Ini pembungkus web muse.ai, bukan aplikasi resmi Muse.
- Migrasi Android dari v0.29: package/profil berbeda (`com.museai.container` + `ProfileStore`), sesi lama tidak otomatis pindah; login ulang diperlukan. Windows mempertahankan identitas dan partisi v1.2.0.
