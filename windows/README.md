# Muse Multi-Account — Windows

Satu aplikasi Windows untuk membuka banyak akun Muse (muse.ai)
sekaligus — tiap akun login sendiri-sendiri, dan loginnya tidak
saling menimpa.

Awalnya port dari aplikasi Android **Muse Multi-Account v0.22**;
sejak **v2.0.0 (unified)** fitur Android muse-multi v1.3.1 dan
Android lama v0.29 digabungkan ke sini (kuota otomatis, ops,
Monitor/Sesi, quick-bar — lihat di bawah). Dibuat karena satu
jendela Muse biasa cuma bisa satu akun:
begitu login akun kedua, akun pertama ketendang. Aplikasi ini
menyelesaikan masalah itu di Windows.

## Kapasitas akun

**Maksimal 10 akun.** Aplikasi menyediakan 10 slot akun
(`persist:acc-01` s.d. `persist:acc-10`), dan tiap slot punya
sesi login/cookie sendiri yang tidak saling menimpa. Akun
ke-11 tidak bisa ditambahkan sebelum salah satu akun yang ada
dihapus (menghapus akun ikut menghapus sesi login slot itu).

## Download

Ambil installer terbaru di halaman Releases:

**[Halaman Releases](https://github.com/galyh-beep/muse-multi-unified/releases)**

Versi kode saat ini **v2.3.2**. Nama file hasil build-nya:

- **Installer (disarankan):** `Muse Multi-Account-v2.3.2-windows-x64.exe`
- **Portable (tanpa instal):** `Muse Multi-Account-v2.3.2-windows-x64.zip` — ekstrak lalu jalankan `Muse Multi-Account.exe`

Cara pasang (installer):

1. Buka link di atas dari browser.
2. Jalankan file `.exe`.
3. Windows SmartScreen akan muncul karena aplikasi ini **unsigned**
   (tanpa sertifikat code signing berbayar): klik **"Info selengkapnya"**
   lalu **"Jalankan saja"**.
4. Ikuti wizard instalasi seperti aplikasi biasa.

Syarat: Windows 10 / 11 64-bit.

## Yang baru di v2.3.2

- **Perbaikan bar status token**: fill bar kuota mingguan, token
  tambahan, dan fallback token lama kini sebesar persen **terpakai**
  (sama seperti Android), bukan persen sisa. Teksnya menampilkan
  "X% terpakai (sisa Y%)"; warna bar tetap berdasarkan sisa kuota
  (hijau/kuning/merah) sebagai peringatan.

## Yang baru di v2.3.1

- **Perbaikan warna tombol**: tombol **Backup akun** dan toast kini
  memakai fill biru solid dengan teks putih, selaras dengan Android,
  supaya tidak ada permukaan hitam yang menyatu dengan outline dan
  hard shadow. Tombol **Buka**/**Tambah** tetap kuning. Ini
  perubahan visual saja; fitur dan data tidak berubah.

## Yang baru di v2.3.0

- **Tema cerah baru**: tampilan dashboard, Monitor/Sesi, modal, menu
  kartu, floating switcher, dan quick-bar diganti ke gaya playful
  neo-brutalist ringan — latar langit pucat dengan gelombang lembut,
  outline tinta navy, hard shadow tanpa blur, sudut membulat, serta
  warna solid jenuh (biru, teal, sky, oranye, kuning, mint).
- **Kartu akun lebih segar**: aksen warna akun, avatar tile inisial,
  chip status pill beroutline, bar kuota tebal membulat, pencarian
  dengan tile ikon kuning, dan tab pill dengan status aktif kuning.
  Indeks warna akun lama dipertahankan, jadi pilihan warna tersimpan
  tidak berubah.
- Ini perubahan visual saja; fitur, data akun, sesi login, dan
  perilaku aplikasi tidak berubah.

## Yang baru di v2.2.0

- **Backup akun**: tombol **Backup akun** di dashboard mengekspor
  daftar akun + pengaturan (nama, email, warna, pin, mute,
  sortOrder, kategori) ke file
  JSON (`muse-multi-backup-YYYYMMDD-HHmm.json`). Formatnya sama
  dengan Android, jadi file backup bisa dipindah antar platform.
  Field `sortOrder`+`category` dari backup Android disimpan dan
  diekspor lagi apa adanya; UI urutan/kategori di Windows belum
  ada (baru Android), dan file backup lama tanpa field itu tetap
  bisa di-restore.
- **Restore akun**: tombol **Restore akun** menggabungkan (merge)
  akun dari file backup ke dashboard — akun yang sudah ada tidak
  diubah, akun dengan nama + email yang sama dilewati, dan akun
  baru masuk slot kosong (maksimal total 10 akun; yang tidak muat
  dilaporkan). Hasil restore dilaporkan: berapa ditambahkan,
  dilewati, dan tidak muat.
- **Sesi login tidak ikut backup.** Cookie/sesi/token tidak pernah
  diekspor, jadi akun hasil restore perlu login ulang. Backup ini
  untuk memindahkan daftar akun + pengaturan, bukan sesi.

## Yang baru di v2.1.0

- **Cari akun**: kolom pencarian di dashboard memfilter kartu
  berdasarkan nama akun, nama companion terdeteksi, atau email
  (tidak peka huruf besar/kecil), dan bisa digabung dengan
  filter status Semua / Aktif / Perlu login / Baru.
- **Pin card akun**: tombol 📌 di tiap kartu untuk mem-pin akun
  ke paling atas dashboard (indikator "Ter-pin" + border oranye).
  Pin tersimpan persisten dan tetap di atas saat pencarian/filter
  aktif; klik lagi untuk melepas pin.

## Yang baru di v2.0.0 (unified)

Semua fitur v1.2.0 tetap ada (email auto/manual/salin, maks 10
akun, statistik dashboard, fallback token Usage, notifikasi
selesai, badge taskbar, mute, warna, balasan/terakhir dibuka,
pill switcher draggable, Enter = baris baru, upload, download
blob/data, cek update). Yang ditambah dari Android:

- **Kuota otomatis Weekly + Additional.** Saat jendela akun dibuka
  (lalu berkala ±15 menit selama jendela terbuka, sesudah chat,
  saat fokus kembali, atau tombol **Sync kuota**), aplikasi
  meminta data langganan ke muse.ai dari dalam sesi akun itu
  sendiri (Server Action `fetchSubscriptionAction`, pola
  Android), lalu menampilkan bar kuota mingguan + token
  tambahan, teks reset, dan jam terakhir dicek. Waktu reset
  mingguan (`usage.resetsAt`) disimpan sebagai epoch; jendela
  tertutup tidak dibuka paksa, jadi bila reset sudah lewat tanpa
  sync sesudahnya atau sync terakhir sangat lama, dashboard +
  Monitor menandai kuota "perlu sync ulang" dan persen lama
  tidak ditampilkan sebagai data kini sampai jendela akun
  dibuka lagi. Kalau gagal, fallback lama tetap ada: tombol
  **Cek token** membaca panel Usage. Parser menerima label
  Indonesia ("Batas mingguan", "% digunakan", "Token tambahan"),
  objek subscription bersarang, dan variasi nama field; sync
  manual mencoba ulang dengan action-id hasil resolve baru lalu
  fallback parse payload GET `/` same-origin. Server Action
  ditolak 409 di perangkat Android dan payload halaman utama
  tidak memuat kuota, jadi sync manual kini juga membuka panel
  Pengaturan → Penggunaan secara programatis bertahap maks 4 klik
  (dock/profil → Pengaturan → Penggunaan, elemen yang sudah
  diklik tidak diklik lagi) hanya lewat label
  allowlist Indonesia/Inggris (label logout/hapus/reset tidak
  pernah diklik, draft tidak diganggu, panel ditutup lagi
  sesudah parse; sync otomatis tidak mengklik apa pun) dengan
  alasan gagal per tahap. Belum terbaca =
  tampil "belum terbaca", bukan angka tebakan. Perilaku reset
  dan parser baru ini belum terverifikasi live. Paritas vc25:
  klik pemicu panel memakai urutan event pointer/mouse realistis,
  elemen yang sudah diklik dilewati, kandidat menu + penanda
  diagnostik panel diperluas dan digabung selama alur, varian
  label Pengaturan & privasi/Akun & pengaturan diterima; belum
  terverifikasi live. Di perangkat vc25 angka kuota berhasil terupdate lewat panel Pengaturan (Sync 15 Des 05:39, Weekly 12%, Reset 17 Des) tetapi toast masih gagal karena alur mengklik dock lagi sesudah Pengaturan terbuka; vc26 tidak mengklik dock/profil lagi sesudah settings_opened, polling parse kuota maks 8 detik di panel Pengaturan (item Penggunaan bila ada, kalau tidak ada klik Umum/General lalu polling parse di halaman Umum; panel selalu ditutup sesudahnya dan toast gagal menyebut alasan tahap spesifik, bukan menyuruh login ulang), dan merekonsiliasi sukses native+JS (callback kuota selama attempt manual = sukses) untuk tombol Sync ulang kartu dan tombol sync workspace. Status sukses vc26 belum terverifikasi live.
- **Nama companion terdeteksi** per akun (dari judul Chat / elemen
  identity konteks akun, bukan isi chat).
- **Badge belum dibaca + pending approvals** di kartu akun, plus
  **ringkasan scheduled tasks** per akun dan total ops di atas
  dashboard. Approvals/tugas dibaca dari panel status muse.ai
  saat panel itu tampil; kalau belum pernah terbaca, kartunya
  bilang begitu.
- **Status VM/sesi**: keadaan VM dan sesi kedaluwarsa (dari respons
  status sesi muse.ai / HTTP 401) tampil di kartu; sesi
  kedaluwarsa ditandai "Sesi kedaluwarsa".
- **Filter status akun**: Semua / Aktif / Perlu login / Baru,
  dihitung dari data nyata (terakhir dibuka + status login/sesi).
- **Halaman Monitor**: memori aplikasi & sistem, ukuran storage
  data aplikasi, versi Electron/Chromium/Node, latensi + status
  HTTP probe muse.ai (tombol Refresh), dan ringkasan ops +
  kuota per akun.
- **Halaman Sesi**: jendela warm/terbuka per akun, ada/tidaknya
  cookie sesi tersimpan (nilainya tidak dibaca), status VM/sesi,
  terakhir dibuka, dan aksi Buka/Fokus/Tutup jendela.
- **Quick-bar di jendela sesi**: menu pill kini punya baris
  **Chats / Search / Settings** yang memicu tombol web muse.ai
  yang sama seperti Android. Pill tetap bisa di-drag; menu bisa
  dilipat (klik pill lagi, tombol —, atau klik di luar).

**Kompatibilitas data:** `appId`, nama produk, dan partition sesi
(`persist:acc-01` s.d. `persist:acc-10`) tidak berubah, jadi
update dari v1.2.0 tidak perlu login ulang dan data dashboard
lama (termasuk email manual) tetap terbaca; field ops baru mulai
dari "belum terbaca" sampai sync pertama berhasil.

## Yang baru di v1.2.0

- **Email tiap akun tampil di dashboard.** Di bawah nama akun pada
  tiap kartu kini tampil email akun yang login di slot itu. Email
  terdeteksi otomatis dari UI akun muse.ai (menu profil / dialog
  Settings) saat jendela akun dibuka — best-effort, sama seperti
  sisa token. Kalau belum terbaca, kartu menampilkan
  "Email: belum terbaca" (bukan tebakan); email juga bisa diisi
  atau dikoreksi manual lewat klik-kanan kartu → **Ubah email**,
  dan email manual tidak ditimpa deteksi otomatis. Klik email di
  kartu untuk menyalinnya.

## Yang baru di v1.1.1

- **Tombol "Muat ulang" dihapus dari dashboard** (atas permintaan user).
  Aksi cepat tiap kartu akun kini: **Buka, Bisukan, Cek token** — ketiganya
  mengisi baris aksi secara merata. Tidak ada fitur lain yang berubah.

## Yang baru di v1.1.0

- **Dashboard lebih seamless.** Ringkasan atas jadi 4 tile statistik
  (Akun • Online • Balasan hari ini • Belum dibaca) dengan angka besar,
  kartu akun lebih rapi (jarak, sudut, dan tombol diseragamkan),
  dan header lebih bersih tanpa paragraf panjang.
- **Sisa token % per akun.** Tiap kartu akun menampilkan bar token:
  persen sisa + progress bar (hijau di atas 50%, kuning 20–50%,
  merah di bawah 20%) + kapan kuota reset + saldo token tambahan.
  Klik **"Cek token"** di kartu akun untuk membaca angka terbaru
  dari layar Usage akun itu. Kalau belum pernah terbaca, tampil
  "Token: belum terbaca" — tidak ada angka tebakan.

## Fitur

- **Banyak akun, login terpisah.** Tiap akun punya jendela dan tempat
  simpan sendiri (session partition `persist:acc-01` s.d. `persist:acc-10`),
  jadi cookie akun satu tidak menimpa akun lain.
- **Menu utama mulai kosong.** Tidak ada akun bawaan — semua akun
  ditambah sendiri.
- **Tambah akun sampai 10.** Klik "+ Tambah akun Muse", ketik
  nama, lalu login seperti biasa di halaman Muse.
- **Nama akun bebas.** Nama ditulis sendiri saat tambah akun, dan
  bisa diubah kapan saja dengan klik-kanan kartu akun di menu utama.
- **Pindah akun tanpa balik ke menu.** Ada tombol nama akun di dalam
  sesi — klik untuk pindah ke akun lain.
- **Tombol pindah akun bisa digeser.** Tahan tombolnya lalu seret ke
  mana saja di layar. Posisi terakhir tersimpan.
- **Hapus akun dari menu utama.** Klik tombol × di kartu akun.
  Sesi login akun itu ikut terhapus, dan tidak bisa dibatalkan.
  Slot yang kosong bisa dipakai akun baru.
- **Enter = baris baru.** Di keyboard, Enter pindah ke baris baru,
  bukan mengirim pesan. Pesan dikirim lewat tombol kirim di layar.
- **Notifikasi saat Muse selesai menjawab.** Kalau Muse di salah
  satu akun selesai menjawab perintahmu, muncul notifikasi dengan
  nama akun itu (misal judulnya "Dhy", isinya cuplikan jawaban).
  Klik notifikasi untuk langsung membuka sesi akun itu.
- **Dashboard akun (v1.1.0).** Menu utama menampilkan 4 tile
  ringkasan (jumlah akun, yang online, balasan hari ini, belum dibaca)
  dan satu kartu per akun: titik warna + nama + badge status (Online /
  Perlu login / AKTIF), statistik (balasan hari ini, belum dibaca,
  terakhir dibuka), bar sisa token, dan aksi cepat (Buka, Bisukan,
  Cek token). Kartu diurutkan: akun aktif dulu, lalu yang ada
  belum dibaca, lalu sisanya. Status login bersifat terakhir diketahui —
  tidak ada pengecekan background. Klik-kanan kartu untuk ubah nama,
  ubah warna (5 warna), atau hapus akun.
- **Email per akun di dashboard (v1.2.0).** Tiap kartu menampilkan
  email akun yang login di slot itu (terdeteksi otomatis dari UI
  akun muse.ai, best-effort; bisa diisi/dikoreksi manual lewat
  klik-kanan kartu → Ubah email). Klik email untuk menyalinnya.
- **Badge belum dibaca.** Angka total balasan belum dibaca (akun
  yang tidak dibisukan) tampil sebagai overlay di ikon taskbar.
  Angka berkurang saat akun dibuka, hilang saat sudah 0.
- **Cek update otomatis.** Maksimal 1x sehari ke GitHub Releases.
  Kalau ada versi baru, tampil banner di dashboard + tombol
  Download. Ada juga tombol manual "Periksa update". Kalau
  offline, aplikasi diam saja.
- **Tombol + bisa kirim file.** Lampiran dari chat bisa di-upload
  dari PC.
- **Download file apa saja.** File dari Muse — termasuk lampiran
  chat (link blob: dan data:) — tersimpan ke folder Downloads
  Windows. Ada notifikasi kalau sudah selesai.
- **Update tanpa login ulang.** Data akun dan sesi login tersimpan
  di `%APPDATA%\Muse Multi-Account` yang tidak disentuh installer
  saat update — sesi yang sudah login tetap aman.

## Cara pakai

### Tambah akun

1. Di menu utama, klik **"+ Tambah akun Muse"**.
2. Ketik nama akunnya (bebas, misal Dhy) lalu klik
   **"Tambah & buka"**.
3. Login ke Muse seperti biasa di halaman yang terbuka.
4. Ulangi untuk akun lain, sampai 10 akun.

### Pindah akun

Klik tombol nama akun (misal "Dhy ▾") di layar, lalu pilih akun
lain. Tidak perlu kembali ke menu utama.

### Ubah nama akun

Di menu utama, klik-kanan kartu akunnya, lalu "Ubah nama".

### Hapus akun

Di menu utama, klik tombol **×** di kartu akun, lalu konfirmasi.
Akun dan sesi loginnya ikut terhapus. Tidak ada tombol undo.

### Email akun di dashboard

Tidak perlu diatur apa-apa: buka jendela akunnya, login seperti
biasa, dan kalau emailnya tampil di UI akun muse.ai (menu profil /
dialog Settings), email itu tersimpan dan muncul di kartu akun di
dashboard. Kalau kartunya masih "Email: belum terbaca", buka
Settings di jendela akun itu sekali, atau isi manual lewat
klik-kanan kartu → **Ubah email**. Klik email di kartu untuk
menyalinnya.

Jujur saja: **deteksi email itu best-effort.** Muse tidak punya API
publik untuk email akun yang sedang login — aplikasi membacanya
dari tampilan UI akun di dalam sesi login itu, dan hanya dari
konteks akun (dialog Settings / menu profil), bukan dari isi chat.
Kalau Muse mengubah tampilannya, email bisa belum terbaca sampai
diisi manual.

### Cek sisa token

Klik **"Cek token"** di kartu akun. Jendela akun itu dibuka (atau
difokuskan), lalu aplikasi mencoba membuka layar Usage akun tersebut
(Settings → General → Usage) dan membaca meter pemakaiannya:
persen sisa kuota mingguan, kapan reset, dan saldo token tambahan.
Begitu terbaca, angka tersimpan dan tampil di kartu akun, plus
toast "Token Dhy: sisa 26%".

Jujur saja: **pembacaan token itu best-effort.** Muse tidak punya
API publik untuk angka ini — aplikasi membacanya dari tampilan
layar Usage di dalam sesi login akun itu. Kalau Muse mengubah
tampilan Usage, angka bisa tidak terbaca (kartu menampilkan
"Token: belum terbaca") sampai aplikasi disesuaikan lagi. Angka
yang tampil selalu yang terakhir berhasil dibaca, lengkap dengan
jam terakhir dicek. Kalau akun belum login, token tidak bisa dibaca.

### Notifikasi "Muse selesai menjawab"

Tidak perlu diatur apa-apa. Begitu Muse selesai menjawab di akun
mana pun, muncul notifikasi: judulnya nama akun (misal "Dhy"),
isinya cuplikan awal jawabannya. Kalau cuplikan tidak ketemu,
isinya "Muse selesai menjawab".

- Notifikasi cuma muncul kalau sesi akun itu **tidak sedang dibuka**
  — kalau kamu sedang melihat jawabannya langsung, tidak ada notif.
- Klik notifikasi untuk membuka sesi akun itu.
- Tiap akun punya notifikasinya sendiri-sendiri, jadi notif Dhy
  dan Myon tidak saling menimpa.
- Akun yang dibisukan tetap menghitung statistik tapi tidak
  memunculkan notifikasi.

Jujur saja: deteksi "selesai"-nya menebak dari pertumbuhan teks
halaman muse.ai (script yang sama dengan Android v0.17+). Kalau
Muse mengubah tampilan halamannya, deteksi bisa gagal dan notif
tidak muncul. Aplikasi tetap jalan normal.

## Kenapa login-nya tidak ketuker

Di Electron, satu aplikasi bisa punya banyak "partition" — tiap
partition punya cookie, cache, dan localStorage sendiri. Aplikasi
ini memberi tiap akun partition sendiri (`persist:acc-01` s.d.
`persist:acc-10`) plus jendelanya sendiri, jadi data login
masing-masing akun tidak saling sentuh. Itulah kenapa satu akun
bisa tetap login walau akun lain dibuka.

## Batasan

- **Maksimal 10 akun.** Slotnya ditentukan dari awal. Kalau butuh
  lebih, slotnya harus ditambah di code.
- **Windows 10 / 11 64-bit.** Tidak ada versi 32-bit.
- **Installer unsigned.** SmartScreen akan muncul saat pertama
  dipasang (klik "Jalankan saja"). Sertifikat code signing
  berbayar belum ada.
- **Makan RAM.** Tiap akun yang terbuka makan sekitar 80–150 MB
  (Chromium per jendela). Tiga akun jalan bareng sekitar 250–450 MB.
- **Ini pembungkus web muse.ai, bukan aplikasi resmi Muse.** Kalau
  Muse mengubah sistem loginnya, sesi bisa ke-logout dan harus
  login ulang.
- **Download file yang sangat besar bisa lambat.** File yang
  di-download lewat lampiran chat dikirim lewat memori dulu,
  jadi file ratusan MB bisa terasa lambat.
- **Enter kirim pesan itu best-effort.** Kalau muse.ai mengubah
  tombol kirimnya, fitur ini perlu disesuaikan lagi.
- **Notifikasi juga best-effort.** Deteksinya mengawasi pertumbuhan
  teks halaman muse.ai; kalau tampilan halaman berubah, notif bisa
  tidak muncul.
- **Email akun juga best-effort.** Alamatnya dibaca dari UI akun
  muse.ai (menu profil / dialog Settings) di
  dalam sesi login tiap akun; tidak ada API resmi. Kalau belum
  terbaca, kartu menampilkan "Email: belum terbaca" dan email bisa
  diisi manual lewat klik-kanan kartu.
- **Sisa token juga best-effort.** Angkanya dibaca dari layar Usage
  (Settings → General → Usage) di dalam sesi login tiap akun; tidak
  ada API resmi. Kalau Muse mengubah tampilan Usage, pembacaan bisa
  gagal dan kartu menampilkan "Token: belum terbaca".
- **Kuota otomatis, nama companion, approvals, scheduled tasks,
  dan status VM juga best-effort (v2.0.0).** Semuanya dibaca dari
  dalam sesi login akun itu sendiri (respons langganan/status
  muse.ai dan panel status), hanya dari konteks akun — bukan isi
  chat — dan tidak ada token/cookie/email yang di-log. Kalau Muse
  mengubah API internal atau tampilannya, data bisa berhenti
  terbaca; yang tampil selalu bacaan terakhir + jam terakhir
  dicek, atau "belum terbaca". Approvals dan scheduled tasks
  hanya terbaca saat panel status muse.ai tampil di jendela akun.
- **Probe Monitor** hanya jalan saat tombol Refresh di halaman
  Monitor ditekan (HEAD ke muse.ai), bukan terus-menerus.

## Buat yang mau ngoprek

Mau build sendiri (di Windows):

1. Clone repo ini, masuk folder `windows/`.
2. `npm ci`
3. `npm test` — unit test logika murni (kuota/ops/email).
4. `npm run dist` — hasilnya installer `.exe` + portable `.zip`
   di folder `dist/`.

Struktur proyek:

| File | Isinya |
| --- | --- |
| `src/main.js` | Main process: jendela dashboard + jendela akun, IPC, notifikasi, download, badge, cek update |
| `src/store.js` | Port AccountStore.kt + DashboardStore.kt (akun & statistik, JSON di %APPDATA%) |
| `src/updater.js` | Port UpdateChecker.kt (cek GitHub Releases, max 1x/hari) |
| `src/badge.js` | Badge taskbar (overlay icon jumlah belum dibaca) |
| `src/preload-account.js` | Bridge jendela akun + suntik 3 script Android |
| `src/preload-dashboard.js` | Bridge dashboard |
| `src/injected/enter-newline.js` | ENTER_NEWLINE_JS dari MuseActivity.kt (verbatim) |
| `src/injected/notify.js` | NOTIFY_JS dari MuseActivity.kt (verbatim) |
| `src/injected/token.js` | Pembaca sisa token dari layar Usage muse.ai (v1.1.0, best-effort) |
| `src/injected/email.js` | Pembaca email akun dari UI akun muse.ai (v1.2.0, best-effort) |
| `src/injected/download-bridge.js` | DOWNLOAD_BRIDGE_JS dari MuseActivity.kt (verbatim) |
| `src/ops.js` | Logika murni v2.0.0: parsing kuota/ops, filter, ringkasan, validasi URL/download (di-unit-test) |
| `src/injected/ops.js` | Kuota Server Action + nama/approvals/tugas/VM dari konteks akun (v2.0.0, best-effort) |
| `src/injected/pill.js` | Tombol pill nama akun (drag + menu pindah akun + quick-bar Chats/Search/Settings) |
| `renderer/` | Dashboard tab Akun/Monitor/Sesi: index.html + styles.css + renderer.js |
| `tests/` | Unit test Node (`npm test`): email + ops/kuota |
