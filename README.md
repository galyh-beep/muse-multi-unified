# Muse Multi Unified v2.4.0

Satu proyek terpadu untuk membuka banyak akun Muse (muse.ai) sekaligus — tiap akun login sendiri-sendiri dan sesinya tidak saling menimpa — untuk **Windows** dan **Android**.

Versi terpadu ini mengintegrasikan ulang fitur dari tiga sumber:

1. **Windows v1.2.0** (Electron) — email akun di dashboard (otomatis/manual/salin), maks. 10 akun, statistik dashboard, token Usage, notifikasi selesai, badge taskbar, mute, warna akun, balasan hari ini, terakhir dibuka, floating switcher, Enter = baris baru, upload/download, cek update.
2. **Android v0.29** — fitur setara Windows di Android, token via Server Action, deteksi nama/status sesi/VM.
3. **Android `muse-multi` v1.3.1** (Kotlin + Jetpack Compose) — isolasi profil WebView (`ProfileStore`), halaman Akun/Monitor/Sesi, telemetri, kuota Weekly + Additional otomatis, deteksi nama companion, notifikasi pesan masuk & approval, status VM/sesi kedaluwarsa, scheduled tasks (MUSE OPS), floating switcher + quick-bar Chats/Search/Settings.

Fitur-fitur tersebut disatukan supaya saling mengisi: identitas akun (nama + email), kuota, status operasional (unread, approval, VM, scheduled tasks), dan pemantauan (Monitor/Sesi) tersedia di kedua platform sejauh masuk akal untuk platformnya. Rincian per fitur ada di [docs/FEATURE_MATRIX.md](docs/FEATURE_MATRIX.md).

## Yang baru di v2.4.0

- Android: mode tab akun di layar workspace — bar atas berisi chip akun yang bisa digeser, tambah akun, refresh, dan home ke dashboard, untuk pindah akun satu ketuk. Dashboard, Monitor, Sesi, dan tema tetap dipertahankan.

## Yang baru di v2.3.3

- Android: pemindaian status VM/approval diperluas ke respons jaringan dan DOM muse.ai, plus diagnostik aman di Monitor (hanya nama field dan penanda panel, tanpa data pribadi) untuk menemukan sumber status live.

## Yang baru di v2.3.2

- Android Monitor jujur soal status ops: VM/approval yang belum terbaca tampil "belum terbaca" beserta coverage, bukan 0; probe VM kini aktif saat akun dibuka; label unread diluruskan menjadi Balasan baru.
- Bar token Windows tidak lagi terbalik: bar terisi sebesar persen terpakai (sama seperti Android), teks tetap menyebut sisa.

## Yang baru di v2.3.0

- **Tema baru** di Windows dan Android: latar langit pucat dengan bukit lembut, outline navy tebal, bayangan keras offset, tile warna jenuh membulat besar, dan navigasi pill dengan item aktif kuning. Fungsi dan data tidak berubah.

## Yang baru di v2.2.0

- **Backup & restore akun** di Windows dan Android dengan format file JSON yang sama, jadi backup dari satu platform bisa di-restore di platform lain. Restore bersifat menggabung (akun yang sudah ada dilewati). Sesi login/cookie tidak ikut diekspor demi keamanan, jadi akun hasil restore perlu login ulang.

## Yang baru di v2.1.0

- **Cari akun** di dashboard Windows dan Android berdasarkan nama akun, nama companion terdeteksi, atau email.
- **Pin card akun** supaya akun favorit selalu tampil paling atas; status pin tersimpan.
- Perbaikan deteksi email otomatis Android dari data terstruktur akun/sesi.

## Kapasitas akun

| Platform | Kapasitas akun |
|---|---|
| **Windows** | **Maksimal 10 akun** — tersedia 10 slot sesi terpisah (`persist:acc-01` s.d. `persist:acc-10`), masing-masing dengan jendela dan cookie sendiri. |
| **Android** | **Tanpa batas jumlah tetap** — profil akun bisa ditambah sebanyak yang dibutuhkan; batas praktisnya adalah penyimpanan dan RAM perangkat. Agar tetap ringan, maksimal 3 WebView akun yang dipertahankan hangat di RAM sekaligus. |

> Ini pembungkus web muse.ai, **bukan aplikasi resmi Muse**. Semua pembacaan data akun (email, nama, kuota, unread, approval, VM, scheduled tasks) bersifat *best-effort* dari sesi login akun itu sendiri; Muse tidak menyediakan API publik untuk data tersebut. Bila gagal terbaca, aplikasi menampilkan "belum terbaca"/waktu terakhir dicek — tidak ada angka tebakan.

## Struktur

```
muse-multi-unified/
├── windows/    # Electron (basis v1.2.0), appId & partisi data dipertahankan
├── android/    # Kotlin + Jetpack Compose (basis muse-multi v1.3.1, com.museai.container)
├── docs/
│   └── FEATURE_MATRIX.md
└── .github/workflows/   # build Windows & Android
```

## Build

### Windows

Syarat: Node.js 20+, Windows 10/11 64-bit untuk menjalankan hasilnya.

```bash
cd windows
npm ci
npm test
npm run dist   # installer NSIS + portable .zip di windows/dist/
```

### Android

Syarat: JDK 17, Android SDK platform 34 + build-tools 34.0.0.

```bash
cd android
./gradlew assembleDebug     # APK debug
./gradlew assembleRelease   # perlu keystore.properties (lihat keystore.properties.example)
```

## Kompatibilitas & migrasi

- **Windows**: identitas aplikasi (`appId`, nama produk) dan partisi sesi per akun dipertahankan dari v1.2.0, sehingga data akun dan sesi login lama tetap terbaca setelah update.
- **Android**: basisnya adalah `muse-multi` (`com.museai.container`, isolasi `ProfileStore`). Package dan penyimpanan profilnya **berbeda dari Android v0.29**, jadi sesi login dari v0.29 **tidak otomatis pindah** — akun perlu ditambah dan login ulang. Pengguna `muse-multi` v1.3.1 dapat update di tempat (versionCode naik).

## Keamanan & privasi

- Ekstraksi email/nama hanya dari konteks akun (menu profil/dialog Settings/identity), bukan isi chat.
- Email, token, dan cookie tidak pernah ditulis ke log; tidak ada kredensial yang disimpan aplikasi.
- Koneksi dibatasi HTTPS; URL unduhan divalidasi.
- Notifikasi tidak membocorkan isi pesan secara berlebihan.

## Status rilis & langkah berikutnya

Repo publik proyek ini adalah [github.com/galyh-beep/muse-multi-unified](https://github.com/galyh-beep/muse-multi-unified). Update checker Windows dan Android menunjuk GitHub Releases repo tersebut. Binary rilis resmi diterbitkan melalui halaman Releases setelah build release diverifikasi.
