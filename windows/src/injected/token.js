/**
 * Pembaca sisa token Muse (v1.1.0) — best-effort, seperti NOTIFY_JS.
 *
 * Fakta: TIDAK ADA API publik untuk angka token. Satu-satunya sumber
 * adalah layar Usage di dalam muse.ai (Settings -> General -> Usage):
 * panel "Free plan, X% used, weekly limit resets <tanggal>" + baris
 * "Additional tokens, Y% used (ZB tokens left)". Panel ini BUKAN URL
 * tersendiri — dia dialog Settings di dalam SPA muse.ai — jadi script
 * ini mengawasi halaman dan membaca panel saat panel itu muncul.
 *
 * Cara kerja:
 * - scan() jalan berkala + saat DOM berubah: cari teks "Usage" +
 *   "token", lalu ekstrak % terpakai (sisa = 100 - terpakai), teks
 *   reset, dan saldo token tambahan lewat regex defensif. TIDAK
 *   mengasumsikan satu struktur DOM pasti — kalau pola tidak cocok,
 *   tidak ada angka yang dikirim (dashboard menampilkan
 *   "belum terbaca", bukan angka tebakan).
 * - Saat user menekan "Cek token" di dashboard, main process mengirim
 *   event 'muse-token-check-requested'; script lalu mencoba MEMANDU
 *   (klik tombol Settings, lalu tab General) supaya panel Usage
 *   terbuka — hanya sesudah user menekan tombol itu, tidak pernah
 *   otomatis. Kalau langkah panduan gagal, berhenti diam-diam dan
 *   user tinggal buka sendiri Settings -> General -> Usage; begitu
 *   panel terlihat, scan() tetap menangkap angkanya.
 * - Data dikirim ke main process lewat window.MuseTokenBridge hanya
 *   kalau nilainya berubah (dedupe), supaya dashboard tidak
 *   berkedip dan file JSON tidak ditulis terus-menerus.
 */
(function () {
  if (window.__museTokenReader) return;
  window.__museTokenReader = true;

  var lastSentKey = '';
  var checkRequested = false;
  var autoOpenStep = 0; // 0 = cari Settings, 1 = cari General, 2 = selesai
  var autoOpenTries = 0;
  var MAX_AUTO_OPEN_TRIES = 14;

  function clean(s, max) {
    return String(s || '').replace(/\s+/g, ' ').trim().slice(0, max || 120);
  }

  /**
   * Ekstrak data token dari teks halaman. Mengembalikan null kalau
   * tidak ada angka % pemakaian yang terikat konteks Usage/token.
   * Diekspos sebagai window.__museTokenExtract supaya bisa diuji
   * di luar browser (unit test).
   */
  function extractFromText(text, href) {
    var t = String(text || '');
    if (!/usage|pemakaian/i.test(t)) return null;
    if (!/token/i.test(t)) return null;

    // Fokus ke blok sekitar kata "Usage" pertama (panel Usage),
    // bukan seluruh halaman chat yang bisa menyebut kata token.
    var idx = t.search(/usage|pemakaian/i);
    var block = t.slice(idx, idx + 1600);

    var unlimited = /unlimited/i.test(block);

    var usedMatch = block.match(/(\d{1,3})\s*%\s*(used|terpakai|digunakan)/i);
    var remainingMatch = block.match(/(\d{1,3})\s*%\s*(sisa|remaining|tersisa|left|remains)/i);

    var usedPct = usedMatch ? parseInt(usedMatch[1], 10) : null;
    var remainingPct = remainingMatch ? parseInt(remainingMatch[1], 10) : null;
    if (usedPct !== null && (usedPct < 0 || usedPct > 100)) usedPct = null;
    if (remainingPct !== null && (remainingPct < 0 || remainingPct > 100)) remainingPct = null;
    if (remainingPct === null && usedPct !== null) remainingPct = 100 - usedPct;
    if (usedPct === null && remainingPct !== null) usedPct = 100 - remainingPct;

    // Tanpa angka % dan bukan paket unlimited -> belum bisa dibaca.
    if (!unlimited && remainingPct === null) return null;

    var resetText = '';
    var resetMatch =
      block.match(/week(?:ly)?\s+limit\s+resets?\s*(?:on|in|at)?\s*([^\n]{1,60})/i) ||
      block.match(/resets?\s*(?:on|in|at)?\s*([^\n]{1,60})/i) ||
      block.match(/reset\s*(?:pada|tanggal)?\s*:?\s*([^\n]{1,60})/i);
    if (resetMatch) {
      var r = clean(resetMatch[1] || resetMatch[0], 60).replace(/^(on|in|at)\s+/i, '');
      // Potong di kalimat berikutnya / label lain yang ikut terbawa.
      r = r.split(/\.|Additional|Upgrade|Language|Appearance/i)[0].trim();
      if (r) resetText = 'Reset ' + r;
    }

    var additionalText = '';
    // innerText memisahkan baris dengan \n ("Additional tokens\n0%
    // used (16B tokens left)") — jadi izinkan newline di dalam match,
    // lalu potong di label berikutnya.
    var addMatch = block.match(/additional\s+tokens?[\s\S]{0,140}/i);
    if (addMatch) {
      additionalText = clean(addMatch[0], 140)
        .split(/Never expires|Upgrade|Language|Appearance/i)[0]
        .trim();
    }

    var plan = '';
    var planMatch = block.match(/(free|power|maximum)\s*plan/i);
    if (planMatch) plan = planMatch[1].charAt(0).toUpperCase() + planMatch[1].slice(1);

    return {
      remainingPct: remainingPct,
      usedPct: usedPct,
      plan: plan,
      resetText: resetText,
      additionalText: additionalText,
      unlimited: !!unlimited,
    };
  }
  window.__museTokenExtract = extractFromText;

  function scan() {
    try {
      var body = document.body;
      if (!body) return false;
      // Gerbang murah (textContent, tanpa layout): tidak ada kata
      // "Usage" -> tidak ada panel Usage yang terbuka, jangan lanjut.
      var quick = body.textContent || '';
      if (!/usage|pemakaian/i.test(quick)) return false;
      var data = extractFromText(body.innerText || '', location.href);
      if (!data) return false;
      var key = JSON.stringify([
        data.remainingPct,
        data.usedPct,
        data.resetText,
        data.additionalText,
        data.unlimited,
        data.plan,
      ]);
      if (key === lastSentKey) return true;
      lastSentKey = key;
      try {
        window.MuseTokenBridge.onTokenFound(JSON.stringify(data));
      } catch (e) {}
      return true;
    } catch (e) {
      return false;
    }
  }

  /** Cari tombol/menu yang teksnya persis sama (klik panduan "Cek token"). */
  function findClickable(labelRe) {
    try {
      var els = document.querySelectorAll('button, [role="button"], a, [role="menuitem"]');
      for (var i = 0; i < els.length; i++) {
        var txt = (els[i].innerText || '').trim();
        if (txt.length > 0 && txt.length < 40 && labelRe.test(txt)) return els[i];
      }
    } catch (e) {}
    return null;
  }

  /** Satu langkah panduan membuka Settings -> General -> Usage. */
  function tryAutoOpen() {
    if (!checkRequested) return;
    if (autoOpenTries >= MAX_AUTO_OPEN_TRIES) {
      // Menyerah diam-diam: user tinggal buka sendiri
      // Settings -> General -> Usage; scan() tetap menangkap angkanya.
      checkRequested = false;
      return;
    }
    autoOpenTries++;
    if (autoOpenStep === 0) {
      var settingsBtn = findClickable(/^(settings|pengaturan)$/i);
      if (settingsBtn) {
        settingsBtn.click();
        autoOpenStep = 1;
      }
    } else if (autoOpenStep === 1) {
      var generalTab = findClickable(/^(general|umum)$/i);
      if (generalTab) {
        generalTab.click();
        autoOpenStep = 2;
      }
    }
  }

  function tick() {
    var found = scan();
    if (found) {
      // Panel Usage sudah terbaca — panduan tidak perlu lagi.
      checkRequested = false;
      return;
    }
    if (checkRequested) tryAutoOpen();
  }

  window.addEventListener('muse-token-check-requested', function () {
    checkRequested = true;
    autoOpenStep = 0;
    autoOpenTries = 0;
    tick();
  });

  // scan() berkala (6 detik) + saat DOM berubah (throttle 2 detik).
  setInterval(tick, 6000);
  var lastObserverRun = 0;
  try {
    new MutationObserver(function () {
      var now = Date.now();
      if (now - lastObserverRun < 2000) return;
      lastObserverRun = now;
      scan();
    }).observe(document.body, { childList: true, subtree: true, characterData: true });
  } catch (e) {}
})();
