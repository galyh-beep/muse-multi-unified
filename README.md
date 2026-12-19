# Muse Multi Unified v2.5.0

Satu proyek terpadu untuk membuka banyak akun Muse (muse.ai) sekaligus — tiap akun login sendiri-sendiri dan sesinya tidak saling menimpa — untuk **Windows** dan **Android**.

Versi terpadu ini mengintegrasikan ulang fitur dari tiga sumber:

1. **Windows v1.2.0** (Electron) — email akun di dashboard (otomatis/manual/salin), maks. 10 akun, statistik dashboard, token Usage, notifikasi selesai, badge taskbar, mute, warna akun, balasan hari ini, terakhir dibuka, floating switcher, Enter = baris baru, upload/download, cek update.
2. **Android v0.29** — fitur setara Windows di Android, token via Server Action, deteksi nama/status sesi/VM.
3. **Android `muse-multi` v1.3.1** (Kotlin + Jetpack Compose) — isolasi profil WebView (`ProfileStore`), halaman Akun/Monitor/Sesi, telemetri, kuota Weekly + Additional otomatis, deteksi nama companion, notifikasi pesan masuk & approval, status VM/sesi kedaluwarsa, scheduled tasks (MUSE OPS), floating switcher + quick-bar Chats/Search/Settings.

Fitur-fitur tersebut disatukan supaya saling mengisi: identitas akun (nama + email), kuota, status operasional (unread, approval, VM, scheduled tasks), dan pemantauan (Monitor/Sesi) tersedia di kedua platform sejauh masuk akal untuk platformnya. Rincian per fitur ada di [docs/FEATURE_MATRIX.md](docs/FEATURE_MATRIX.md).

## Yang baru di v2.5.0

- Android: **Broadcast** — satu pesan ke akun pilihan dengan pratinjau, konfirmasi, progres, dan laporan per akun. Akun warm diproses dulu lalu cold (vc31, urutan manual/pin dipertahankan di dalam tiap kelompok); keduanya dipasang sementara di belakang UI Broadcast agar halamannya hidup (warm dilepas lagi tanpa dihancurkan, cold dibuka berurutan lalu ditutup); akun berdraft dilewati dan dilaporkan, draft tidak ditimpa. Batas waktu keras per akun + status proses per akun menjaga UI tidak terkunci. Status terkirim hanya dinyatakan dengan bukti positif teks pesan tampil di luar composer (composer kosong saja tidak cukup); tanpa bukti dalam jendela verifikasi ~8 detik hasilnya gagal "tidak terverifikasi terkirim". Akun gagal/dilewati bisa dikirim ulang dari laporan dengan pesan yang sama (per akun, atau "Kirim ulang yang gagal" bila lebih dari satu); akun terkirim tidak bisa dikirim ulang agar tidak dobel. Verifikasi ujung-ke-ujung di perangkat masih menunggu tes ulang.
- Android: **manajemen akun (vc30)** — mode **Atur urutan** di dashboard (tampilan ringkas otomatis, tahan handle garis lalu geser naik/turun atau tombol panah, Selesai menyimpan; akun ter-pin tetap kelompok teratas dan urutan manual berlaku di dalam kelompok pin/non-pin, juga di tab workspace, pemilih akun, dan daftar Broadcast), **kategori bebas** per akun (menu kartu → Kategori Akun, dengan saran kategori yang sudah ada; chip filter Semua kategori/tiap kategori/Tanpa kategori, opsi Kelompokkan kategori dengan header, pencarian ikut mencocokkan kategori), dan pilihan tampilan card **Lengkap/Minimalis** (Minimalis satu baris: avatar inisial, nama, kategori, Weekly %, badge balasan, pin; tersimpan persisten). Backup/restore membawa `sortOrder`+`category`; file backup lama tanpa field itu tetap bisa di-restore. Belum terverifikasi live di perangkat.
- Android: **tema Kaca** — pilihan tema tambahan yang jauh lebih transparan (highlight tepi, inner glow, blob warna latar, indikator navigasi liquid elastis) di atas latar langit/bukit yang sama; palet kita dipertahankan persis (outline navy, tile warna akun jenuh, aksen kuning), hanya transparansi/gradien/highlight. Tanpa blur berat.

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

> Ini pembungkus web muse.ai, **bukan aplikasi resmi Muse**. Semua pembacaan data akun (email, nama, kuota, unread, approval, VM, scheduled tasks) bersifat *best-effort* dari sesi login akun itu sendiri; Muse tidak menyediakan API publik untuk data tersebut. Bila gagal terbaca, aplikasi menampilkan "belum terbaca"/waktu terakhir dicek — tidak ada angka tebakan. Kuota akun warm/jendela terbuka disync ulang berkala (±15 menit) dan saat kembali foreground/fokus; data yang reset mingguannya sudah lewat ditandai "perlu sync ulang" alih-alih menampilkan persen lama sebagai data kini. Di Android, tombol Sync ulang pada kartu akun memaksa sync manual termasuk akun cold (dibuka sementara di belakang dashboard, tanpa masuk workspace); Parser kuota menerima label bahasa Indonesia/Inggris dan variasi bentuk payload subscription; sync manual melewati cache action-id lama dan mencoba fallback GET halaman awal bila Server Action gagal. Bila tetap tidak terbaca di Android, diagnostik aman (status HTTP, keberadaan nama field, key tingkat atas, penanda DOM — tanpa nilai/email/token/isi chat) tersimpan dan bisa disalin dari Monitor. Di Windows jendela akun tertutup tetap perlu dibuka untuk sync. Diagnostik perangkat menunjukkan Server Action kuota ditolak 409 dan payload halaman utama tidak memuat kuota, jadi sync manual kini membuka panel Pengaturan → Penggunaan secara programatis bertahap maks 4 klik (dock/profil → Pengaturan → Penggunaan, elemen yang sudah diklik tidak diklik lagi, urutan tahap tercatat di diagnostik) hanya lewat label allowlist Indonesia/Inggris (label logout/hapus/reset tidak pernah diklik, draft tidak diganggu, panel ditutup lagi sesudah parse; sync otomatis tidak mengklik apa pun), dengan alasan gagal per tahap dan diagnostik tambahan (action-id ketemu ya/tidak tanpa nilainya, tahap panel, penanda DOM panel, nama prosedur tRPC selama panel dibuka). Di Android tombol mic chat kini meminta izin runtime mikrofon hanya untuk origin muse.ai (kamera tetap ditolak) dan terkonfirmasi bisa dipakai di perangkat. Diagnostik vc24 menunjukkan tahap dock_opened → settings_trigger_not_found, jadi vc25 mengklik pemicu panel dengan urutan event pointer/mouse realistis, melewati elemen yang sudah diklik, memperluas kandidat menu dan penanda diagnostik panel (digabung selama alur), serta menerima varian label Pengaturan & privasi/Akun & pengaturan; jalur panel ini belum terverifikasi live. Di perangkat vc25 angka kuota berhasil terupdate lewat panel Pengaturan (Sync 15 Des 05:39, Weekly 12%, Reset 17 Des) tetapi toast masih gagal karena alur mengklik dock lagi sesudah Pengaturan terbuka; vc26 tidak mengklik dock/profil lagi sesudah settings_opened, polling parse kuota maks 8 detik di panel Pengaturan (item Penggunaan bila ada, kalau tidak ada klik Umum/General lalu polling parse di halaman Umum; panel selalu ditutup sesudahnya dan toast gagal menyebut alasan tahap spesifik, bukan menyuruh login ulang), dan merekonsiliasi sukses native+JS (callback kuota selama attempt manual = sukses) untuk tombol Sync ulang kartu dan tombol sync workspace. Status sukses vc26 belum terverifikasi live. vc27: sync manual dari ikon hijau QueryStats workspace ditutup overlay native sync kuota di atas area WebView (WebView tetap terpasang hidup di baliknya agar timer/klik programatis jalan, sentuhan diblokir, dobel-tap ditolak, overlay dibersihkan pada sukses/gagal/timeout/pindah akun/keluar workspace) sehingga panel Pengaturan → Umum tidak terlihat; belum terverifikasi live. vc28: penutupan panel Pengaturan sesudah sync diverifikasi (heading Pengaturan + item Umum/Browser tidak lagi terlihat) sebelum overlay native dilepas/status selesai; urutan tutup tombol kembali/tutup header (diulang), backdrop, Escape, history.back() bila route berubah, tahap panel_closed/panel_close_failed tercatat di diagnostik; belum terverifikasi live. Teks tema Kaca tidak ikut efek kaca: warna solid opak kontras tinggi (teks sekunder/muted digelapkan khusus Kaca, tanpa alpha/blur) agar tajam, permukaan kaca tetap semi-transparan. vc29: deteksi panel terlihat diperluas ke subhalaman Umum (heading Umum/General + Penggunaan/Paket gratis/Akun Meta) karena vc28 masih menyisakan laman Umum sesudah overlay hilang; penutupan mengklik panah kembali di header Umum lalu menutup daftar Pengaturan sampai terverifikasi tertutup sebelum overlay dilepas, dan teks overlay menjadi "Sync kuota ..." tanpa subteks; belum terverifikasi live.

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
