# Muse Multi

**Muse Multi Unified** (`com.museai.container`) adalah aplikasi Android native (Kotlin + Jetpack Compose) yang berfungsi sebagai *container multi-akun* untuk `https://muse.ai`, dengan isolasi sesi penuh per profil melalui `androidx.webkit` (`ProfileStore` & `WebViewCompat.setProfile`). UI memakai bahasa desain cerah neo-brutalist ringan (latar langit pucat #E9F5F9, outline navy #102A33 2dp, bayangan keras offset, radius besar, warna solid jenuh). Versi 2.0.0 menyatukan fitur aplikasi Windows v1.2.0 dan Android v0.29 (`com.masdien.musemulti`) ke basis Android v1.3.1 ini.

> **Versi saat ini:** `v2.3.3` (`versionCode 13`)
>
> **Catatan package:** package aplikasi ini `com.museai.container` berbeda dari Android v0.29 (`com.masdien.musemulti`) dan mekanisme profilnya juga berbeda (`ProfileStore` vs data-directory suffix). Sesi/login lama dari v0.29 **tidak otomatis pindah** — akun perlu ditambahkan dan login ulang di aplikasi ini.

---

## Fitur Utama

### Dasar
- **Isolasi Sesi Multi-Profil (`androidx.webkit`)**: Setiap akun memiliki *cookies*, `localStorage`, dan penyimpanan WebView yang terisolasi melalui `ProfileStore` dan `WebViewCompat.setProfile`, lengkap dengan *Rename*, *Reset Sesi*, dan *Hapus Akun*.
- **3 Halaman Home + Mobile Bottom Navigation (`MobileFloatingNavDock`)**:
  - **Akun (`AccountSwitcherScreen`)**: Daftar profil akun dengan filter status (`Semua`, `Aktif`, `Baru`), indikator *Cookie Tersimpan* & *RAM Aktif*, serta tombol tambah akun (`AddAccountSheet`).
  - **Monitor (`MonitorPage`)**: Ringkasan telemetri lokal (heap JVM, RAM perangkat, storage profil, versi WebView, grafik aktivitas 7 hari, dan probe status/latensi `https://muse.ai`).
  - **Sesi (`SessionsPage`)**: Manajemen tab WebView yang masih aktif (*warm*) di RAM beserta daftar profil yang memiliki cookie tersimpan.
- **Workspace WebView (`WebViewWorkspaceScreen`)**: File chooser untuk upload, `DownloadManager` untuk unduhan, penanganan tombol *Back*, serta tombol pengalih akun **floating & draggable** yang menyimpan posisi terakhir.
- **Sinkronisasi Kuota Token Otomatis (`v1.3.0`)**: Membaca kuota **Weekly** (persentase terpakai & tanggal reset) dan **Additional Tokens** (persentase terpakai, sisa token, status permanen) secara otomatis tanpa membuka menu General, melalui Server Action `fetchSubscriptionAction` pada sesi `muse.ai` yang sudah login.
- **Release Optimization**: R8 minification (`isMinifyEnabled = true`), resource shrinking (`isShrinkResources = true`), akselerasi hardware, dan dukungan high refresh rate.

### Fitur Baru v1.3.1 (deteksi akun & realtime ops)
- **Auto-detect nama akun/companion (`detectedName`)**: Membaca identitas akun yang sedang login (`document.title` & data Identity) lalu menampilkannya sebagai subtitle pada kartu akun.
- **Deteksi pesan masuk & notifikasi Android**: `MuseNotificationHelper` mengirim notifikasi lokal (channel *Pesan Masuk Muse*) dengan *deep-link* ke akun terkait, ditambah badge `unreadCount` pada kartu akun. Membutuhkan izin `POST_NOTIFICATIONS` (Android 13+).
- **Deteksi Approvals tertunda (`pendingApprovalsCount`)**: Badge jumlah permintaan persetujuan yang menunggu tindakan; tersedia juga channel notifikasi *Persetujuan Muse* (`showApprovalAlert`).
- **Status VM & Session Expired**: Ringkasan `/api/session` (`vmState`, `vmName`, `expired`) ditampilkan sebagai `VmStatePill` dan indikator merah saat sesi kedaluwarsa.
- **Ringkasan Scheduled Tasks & Ops di `Monitor`**: Kartu **MUSE OPS** dengan jumlah VM live, total unread, total approval, akun kedaluwarsa, serta daftar `scheduledTasks` per akun.
- **Floating Quick-Bar dengan tombol pintas**: Chip **Chats** (`hatch-chat-switcher-trigger`), **Search** (`hatch-nav-search`), dan **Settings** (`hatch-dock-more`) yang memicu klik elemen web via `MuseWebViewManager.triggerWebAction`; quick-bar tetap ringkas, draggable, dan dapat dilipat.

### Fitur Baru v2.0.0 (penyatuan Windows v1.2.0 + Android v0.29)
- **Email akun di kartu**: deteksi otomatis hanya memindai konteks akun (menu profil/dialog Settings/identity dan storage berkunci identitas), **bukan isi chat**; bila tidak terbaca tampil `Email: belum terbaca`. Email bisa diedit manual lewat menu kartu (**Edit Email**) dan email manual **tidak ditimpa** deteksi otomatis; kosongkan untuk mengaktifkan deteksi otomatis lagi. Ketuk email di kartu untuk menyalin. Format email divalidasi; email tidak pernah ditulis ke log.
- **Mute per akun** (menu kartu **Bisukan Notifikasi**): menekan notifikasi pesan/approval, badge kartu, dan sumbangan badge launcher untuk akun itu. `unreadCount` tetap tercatat sehingga terlihat lagi setelah mute dimatikan.
- **Warna akun** (menu kartu **Warna Akun**): pilihan warna aksen tersimpan per akun dan tampil di avatar/kartu (juga dipilih saat membuat akun).
- **Balasan hari ini + terakhir dibuka**: kartu menampilkan `Balasan hari ini: N` (reset otomatis tiap hari) dan waktu terakhir dibuka. Hitungan naik dari sinyal deteksi balasan yang sudah ada (pesan asisten baru / notifikasi web, di-dedupe di JS); ini sinyal terdekat yang tersedia, bukan jaminan balasan selesai sempurna, dan hanya terdeteksi saat WebView akun masih hidup (*warm*).
- **Enter = baris baru** di kolom chat WebView (kirim lewat tombol kirim di layar), pola injeksi v0.29; best-effort terhadap struktur halaman muse.ai.
- **Unduhan `blob:`/`data:`**: ditangkap lewat bridge injeksi lalu disimpan ke folder Downloads (MediaStore di Android 10+; folder Downloads khusus aplikasi di Android 8–9). Ukuran dibatasi 25 MB dan tipe MIME divalidasi (konten aktif seperti `text/html`/`image/svg+xml` ditolak). Unduhan HTTPS biasa tetap lewat `DownloadManager`; unduhan non-HTTPS ditolak.
- **Badge launcher**: jalur standar Android — notifikasi ringkasan grup berprioritas rendah dengan jumlah unread akun yang tidak dibisukan; launcher yang mendukung (mis. One UI) menampilkan angkanya di ikon. Tanpa dependensi baru. Konsekuensinya notifikasi ringkasan tampil di shade selama masih ada unread. Membutuhkan izin `POST_NOTIFICATIONS` (Android 13+).
- **Notifikasi lebih privat**: isi notifikasi generik (tanpa cuplikan pesan/email). Notifikasi approval kini dikirim saat jumlah approval naik (akun tidak sedang dibuka dan tidak dibisukan).
- **Cari akun + pin card (v2.1.0)**: kolom pencarian di halaman Akun mencocokkan label, nama terdeteksi, dan email (case-insensitive) dan digabung dengan filter status aktif. Akun dapat di-pin lewat tombol pin pada kartu/menu kartu; akun ter-pin selalu tampil paling atas (termasuk saat pencarian/filter) dan status pin tersimpan persisten.
- **Probe diagnostik ops (v2.3.3)**: pemindaian status VM/approval diperluas — hook `fetch`/`XMLHttpRequest` same-origin memindai respons JSON/RSC terbatas ukuran untuk key `vm`/`container`/`machine`/`runtime`/`approval`/`pending`/`scheduled`/`cron`, dan pemindaian DOM tidak lagi hanya panel status lama (juga elemen `data-testid`/`aria-label`/`title` berlabel approval serta teks "Approvals" + angka di header/nav). Status yang tidak ketemu tetap jujur "belum terbaca". Kartu MUSE OPS di Monitor menampilkan **diagnostik aman** akun terakhir dicek (waktu, status HTTP `/api/session`, nama key tingkat atas respons tanpa nilai, penanda DOM kandidat ops, keberadaan panel lama) dengan tombol **Salin diagnostik**; diagnostik disanitasi ketat di JS dan native dan tidak pernah berisi email, token, cookie, isi chat, atau nama akun.
- **Kejujuran status ops Monitor (v2.3.2)**: approval yang panelnya belum terbaca kini `null`/“belum terbaca”, bukan 0; VM menampilkan coverage akun yang state-nya terbaca (unknown tidak lagi tampil `0/N`); label Unread diganti **Balasan baru** (counter lokal, bukan unread server); kartu ops menampilkan terakhir dicek. Probe VM kini aktif memanggil `/api/session` sekali per pemuatan halaman WebView (guard anti-duplikasi) dan mem-parse field state/name secara defensif termasuk nested object; panel approval yang tidak ditemukan/angkanya tidak terbaca dikirim sebagai unknown eksplisit, dan teks jadwal tugas membedakan “belum terbaca” dari “belum ada tugas terdeteksi”. Selector panel dan bentuk respons `/api/session` tetap best-effort dan belum terbukti di perangkat untuk semua akun.
- **Perbaikan warna tombol (v2.3.1)**: tombol primer terisi (Backup, Buka, Buat & Buka Muse AI) yang sebelumnya hitam Ink kini biru solid `#1D7FB8` dengan teks/ikon putih, outline navy 2dp, dan bayangan keras offset lebih kecil (2dp) agar tidak menyatu menjadi blob tebal. Warna primary Material juga diganti ke biru yang sama. Fungsi dan data tidak berubah.
- **Tema baru (v2.3.0)**: redesain visual menyeluruh gaya playful neo-brutalist ringan — latar langit pucat dengan bukit lembut subtil di header, kartu/tile/tombol ber-outline navy 2dp + bayangan keras offset 3dp, radius kartu 20dp, header sapaan besar bold, search bar putih dengan tile ikon kuning, navigasi bawah pill putih melayang dengan item aktif kuning, avatar tile warna akun solid (biru/teal/sky/oranye/kuning/mint). Fungsi dan data tidak berubah.
- **Backup & restore akun (v2.2.0)**: tombol **Backup**/**Restore** di halaman Akun mengekspor/mengimpor daftar akun + pengaturan (label, email, sumber email, mute, pin, warna aksen) sebagai file JSON format bersama lintas platform (`muse-multi-backup-YYYYMMDD-HHmm.json`, `backupVersion: 1`) lewat Storage Access Framework. Restore bersifat menggabungkan (merge): akun yang label+emailnya sama dengan yang sudah ada dilewati, sisanya ditambahkan sebagai profil baru. **Cookie/sesi login/token tidak ikut di-backup**, jadi akun hasil restore perlu login ulang.
- **Kapasitas akun**: tidak ada batas jumlah akun yang ditetapkan di kode — profil dapat ditambah tanpa batas tetap. Batas praktisnya adalah penyimpanan dan RAM perangkat (setiap profil menyimpan cookie/data WebView sendiri), dan aplikasi menjaga maks. 3 WebView hangat (*warm*) di RAM; profil lain tetap tersimpan dan dimuat lagi saat dibuka.
- **Update checker**: URL API rilis terpusat di `AppConfig.RELEASES_API_URL` dan menunjuk GitHub Releases repo terpadu [`galyh-beep/muse-multi-unified`](https://github.com/galyh-beep/muse-multi-unified/releases).

### Limitasi yang diketahui
- Deteksi email/nama/kuota/approval/balasan bersifat best-effort terhadap UI muse.ai yang tidak terdokumentasi; perubahan halaman web bisa membuat deteksi berhenti sampai script injeksi disesuaikan.
- Email otomatis biasanya baru terbaca setelah menu profil/dialog Settings pernah tampil atau storage identitas terisi; selain itu gunakan Edit Email manual.
- File `blob:` di atas 25 MB ditolak; gunakan unduhan HTTPS biasa bila tersedia.
- Badge angka di ikon bergantung dukungan launcher; badge di dalam aplikasi tetap tersedia.

---

## Tech Stack

- **Bahasa**: Kotlin (JVM Target 17)
- **UI**: Jetpack Compose + Material 3 (`compose-bom:2024.10.01`)
- **Multi-Profile Engine**: `androidx.webkit:webkit:1.12.1`
- **Build System**: Gradle Kotlin DSL (`compileSdk = 34`, `minSdk = 26`, `targetSdk = 34`)

---

## Struktur Proyek

```text
app/src/main/
├── AndroidManifest.xml
├── proguard-rules.pro
├── java/com/museai/container/
│   ├── MainActivity.kt              # Entry point, state, lifecycle & handler deep-link notifikasi
│   ├── MuseWebViewManager.kt        # Multi-profile WebView pool, cookie, download (https/blob/data), injeksi email/Enter & triggerWebAction
│   ├── MuseNotificationHelper.kt    # Channel, notifikasi generik pesan/approval, badge launcher + PendingIntent per akun
│   ├── AccountRepository.kt         # Persistensi akun (termasuk email/mute/warna/replies + detectedName/vmState/unread/approvals/tasks)
│   ├── AppConfig.kt                 # Konfigurasi terpusat (RELEASES_API_URL update checker)
│   ├── EmailLogic.kt                # Logika email murni (validasi/ekstraksi/manual-vs-auto)
│   ├── BackupLogic.kt               # Logika murni backup/restore (format JSON bersama + merge)
│   ├── AccountStatsLogic.kt         # Logika murni replies harian & total badge unmuted
│   ├── DownloadLogic.kt             # Validasi murni unduhan blob/data (tipe/ukuran/nama file)
│   ├── UpdateLogic.kt / UpdateChecker.kt # Perbandingan versi + cek rilis (nonaktif selama URL kosong)
│   ├── TelemetryCollector.kt        # Pembacaan memori, storage & probe HTTPS muse.ai
│   └── ui/
│       ├── AccountSwitcherScreen.kt # Navigasi 3 tab (Akun/Monitor/Sesi), kartu akun (email/mute/warna/replies) & status update
│       ├── MonitorPage.kt           # Halaman telemetri, statistik & kartu MUSE OPS (scheduled tasks)
│       ├── SessionsPage.kt          # Halaman manajemen sesi RAM & cookie
│       ├── AddAccountSheet.kt       # Bottom sheet pembuatan profil baru
│       ├── WebViewWorkspaceScreen.kt# WebView + floating account switcher + quick-bar (Chats/Search/Settings)
│       ├── Models.kt                # Data model & enum UI (@Immutable)
│       └── Theme.kt                 # Palet warna & tipografi Neo-Bento
└── res/                             # Ikon adaptif launcher & tema system bar
```

---

## Cara Build Lokal

### Prasyarat
- JDK 17 atau JDK 21
- Android SDK (`platforms;android-34`, `build-tools;34.0.0`)

### 1. Debug Build
```bash
./gradlew assembleDebug
```

### 2. Release Build (Signed + R8)
1. Siapkan Android keystore (`.jks`) dan tempatkan di `keystore/muse-release.jks`.
2. Salin template konfigurasi signing:
   ```bash
   cp keystore.properties.example keystore.properties
   ```
3. Isi `storeFile`, `storePassword`, `keyAlias`, dan `keyPassword` pada `keystore.properties` (file ini diabaikan oleh `.gitignore`).
4. Jalankan build release:
   ```bash
   ./gradlew assembleRelease
   ```
   Output APK berada di `app/build/outputs/apk/release/app-release.apk`.

---

## Catatan Keamanan & Distribusi

- File `keystore/`, `keystore.properties`, `local.properties`, `*.jks`, `*.apk`, dan `*.aab` tidak di-commit ke Git (lihat `.gitignore`). **Jangan pernah menambahkan kredensial atau password keystore ke repositori ini.**
- Binary APK rilis diterbitkan melalui [GitHub Releases](https://github.com/galyh-beep/muse-multi-unified/releases); update checker menunjuk repo yang sama.
- `android:usesCleartextTraffic="false"` aktif pada `AndroidManifest.xml` sehingga koneksi dibatasi hanya ke HTTPS.
- Izin yang diminta: `INTERNET` dan `POST_NOTIFICATIONS` (untuk notifikasi pesan masuk, approval, dan badge launcher).
- Email, token, dan cookie tidak ditulis ke log; notifikasi tidak memuat cuplikan pesan.
- Pemeriksaan logika murni ada di `app/src/test/java/com/museai/container/PureLogicChecks.kt` (tanpa dependensi baru; JUnit belum ada di dependensi proyek — cara menjalankan manual tertulis di berkas itu).
