/**
 * Pembaca email akun Muse (v1.2.0) — best-effort, seperti token.js.
 *
 * Fakta: TIDAK ADA API publik untuk email akun yang sedang login.
 * Email biasanya hanya tampil di UI akun muse.ai (menu profil /
 * dialog Settings), jadi script ini memindai HANYA konteks akun
 * tersebut — bukan seluruh isi chat — supaya alamat email yang
 * kebetulan disebut dalam percakapan tidak salah dianggap email
 * akun ini.
 *
 * Sumber yang dipindai, berurutan:
 * 1. Elemen dialog/menu/panel Settings & profil yang sedang terbuka.
 * 2. Atribut title/aria-label di elemen akun/profil.
 * 3. localStorage/sessionStorage dengan kunci berbau user/account/
 *    profile/email/auth (kalau Muse menyimpannya di sana).
 *
 * Kalau tidak ketemu, tidak ada yang dikirim: dashboard menampilkan
 * "Email: belum terbaca", bukan tebakan. User juga bisa mengisi /
 * mengoreksi email manual lewat klik-kanan kartu di dashboard;
 * email manual tidak ditimpa hasil deteksi otomatis (lihat main.js).
 */
(function () {
  if (typeof window !== 'undefined' && window.__museEmailReader) return;
  if (typeof window !== 'undefined') window.__museEmailReader = true;

  var EMAIL_RE = /[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}/gi;
  // Domain/alamat yang jelas bukan email user yang login.
  var BLOCKED_DOMAINS = [
    'example.com',
    'example.org',
    'example.net',
    'muse.ai',
    'meta.com',
    'facebook.com',
    'instagram.com',
    'fb.com',
    'sentry.io',
  ];
  var BLOCKED_LOCAL = /^(noreply|no-reply|donotreply|support|help|info|admin|postmaster|mailer-daemon)$/i;
  var lastSent = '';

  function isPlausibleEmail(email) {
    var e = String(email || '').trim().toLowerCase();
    if (!e || e.length > 254) return false;
    var parts = e.split('@');
    if (parts.length !== 2) return false;
    if (BLOCKED_LOCAL.test(parts[0])) return false;
    for (var i = 0; i < BLOCKED_DOMAINS.length; i++) {
      if (parts[1] === BLOCKED_DOMAINS[i] || parts[1].endsWith('.' + BLOCKED_DOMAINS[i])) {
        return false;
      }
    }
    return true;
  }

  /**
   * Ambil email pertama yang masuk akal dari teks konteks akun.
   * Diekspos sebagai window.__museEmailExtract untuk unit test.
   */
  function extractFromText(text) {
    var matches = String(text || '').match(EMAIL_RE) || [];
    for (var i = 0; i < matches.length; i++) {
      var email = matches[i].replace(/[.,;:)\]]+$/, '');
      if (isPlausibleEmail(email)) return email;
    }
    return '';
  }

  function extractFromStorageValue(key, value) {
    // Hanya kunci yang memang berbau identitas akun; nilai storage
    // lain (draft chat, dsb.) tidak dipindai supaya email yang
    // disebut user di chat tidak ikut terbaca.
    if (!/(user|account|profile|email|auth|identity|session)/i.test(String(key || ''))) {
      return '';
    }
    return extractFromText(value);
  }

  if (typeof window !== 'undefined') {
    window.__museEmailExtract = extractFromText;
    window.__museEmailExtractFromStorage = extractFromStorageValue;
  }

  function scanStorage(storage) {
    try {
      if (!storage) return '';
      for (var i = 0; i < storage.length; i++) {
        var key = storage.key(i);
        if (!key) continue;
        var email = extractFromStorageValue(key, storage.getItem(key));
        if (email) return email;
      }
    } catch (e) {}
    return '';
  }

  function scanDom() {
    try {
      if (typeof document === 'undefined' || !document.querySelectorAll) return '';
      // Konteks akun saja: dialog (Settings), menu (profil), dan
      // elemen yang testid/aria-nya berbau akun/profil/identity.
      var selectors = [
        '[role="dialog"]',
        '[role="menu"]',
        '[data-testid*="identity"]',
        '[data-testid*="profile"]',
        '[data-testid*="account"]',
        '[aria-label*="profile" i]',
        '[aria-label*="account" i]',
        '[aria-label*="akun" i]',
        '[title*="@"]',
      ];
      var seen = [];
      for (var s = 0; s < selectors.length; s++) {
        var els;
        try {
          els = document.querySelectorAll(selectors[s]);
        } catch (e) {
          continue;
        }
        for (var i = 0; i < els.length; i++) {
          var el = els[i];
          if (seen.indexOf(el) !== -1) continue;
          seen.push(el);
          var text = [
            el.innerText || '',
            el.getAttribute ? el.getAttribute('title') || '' : '',
            el.getAttribute ? el.getAttribute('aria-label') || '' : '',
          ].join('\n');
          // Dialog/menu yang isinya bukan konteks akun (mis. dialog
          // konfirmasi hapus chat) tidak dipindai, kecuali teksnya
          // memang menyebut email/akun/profil/settings.
          var isDialogOrMenu = s < 2;
          if (
            isDialogOrMenu &&
            !/(e-?mail|account|akun|profile|profil|settings|pengaturan|usage|subscription|langganan)/i.test(text)
          ) {
            continue;
          }
          var email = extractFromText(text);
          if (email) return email;
        }
      }
    } catch (e) {}
    return '';
  }

  function scan() {
    var email =
      scanDom() ||
      scanStorage(typeof localStorage !== 'undefined' ? localStorage : null) ||
      scanStorage(typeof sessionStorage !== 'undefined' ? sessionStorage : null);
    if (!email || email.toLowerCase() === lastSent.toLowerCase()) return false;
    lastSent = email;
    try {
      window.MuseEmailBridge.onEmailFound(email);
    } catch (e) {}
    return true;
  }

  if (typeof document === 'undefined' || !document.body) return;

  // Pindai berkala (8 detik) + saat DOM berubah (throttle 2 detik),
  // sama seperti token.js. Email jarang berubah, jadi ini cukup.
  setInterval(scan, 8000);
  setTimeout(scan, 1500);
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
