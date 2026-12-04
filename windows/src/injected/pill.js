/**
 * Tombol pill nama akun di dalam sesi muse.ai — padanan switchButton di
 * MuseActivity.kt (Android).
 *
 * Dijalankan di dunia halaman (main world) lewat <script> yang disuntik
 * preload, jadi bisa memakai window.museMulti (contextBridge) dan
 * window.MuseNotifyBridge / window.MuseDownloadBridge.
 *
 * - Pill cerah beroutline tinta di pojok kanan atas, menampilkan nama akun + "▾".
 * - Bisa DI-DRAG ke mana saja; posisi tersimpan sebagai fraksi layar
 *   (tetap proporsional walau jendela diubah ukurannya).
 * - Klik (tanpa drag) = menu pindah akun / menu utama / tambah akun.
 * - Quick-bar v2.0.0 di atas menu: Chats / Search / Settings yang
 *   memicu elemen web muse.ai (data-testid pola triggerWebAction
 *   Android muse-multi v1.3.1, fallback aria-label/teks persis).
 *   Menu bisa dilipat (klik pill lagi / tombol lipat / klik luar);
 *   pill tetap draggable seperti sebelumnya.
 * - Kalau muse.ai (SPA) menghapus pill dari DOM, dipasang lagi otomatis.
 */
(function () {
  if (window.__museMultiPill) return;
  window.__museMultiPill = true;
  var bridge = window.museMulti;
  if (!bridge) return;

  var PILL_ID = 'muse-multi-pill';
  var MENU_ID = 'muse-multi-pill-menu';
  var currentName = bridge.accountName || 'Akun';

  function pillStyle(el) {
    el.id = PILL_ID;
    el.innerHTML = '';
    var dot = document.createElement('span');
    dot.style.cssText =
      'width:7px;height:7px;flex:none;border-radius:50%;background:#FFC531;border:2px solid #102A33;';
    var name = document.createElement('span');
    name.setAttribute('data-muse-account-name', '');
    name.textContent = currentName;
    var chevron = document.createElement('span');
    chevron.textContent = '▾';
    chevron.style.cssText = 'color:#4A6572;font-size:12px;';
    el.appendChild(dot);
    el.appendChild(name);
    el.appendChild(chevron);
    el.style.cssText =
      'position:fixed;top:16px;right:16px;z-index:2147483647;display:inline-flex;align-items:center;gap:8px;' +
      'background:#FFFFFF;color:#102A33;font-family:"Segoe UI Variable Text","Segoe UI",system-ui,Arial,sans-serif;' +
      'font-size:14px;font-weight:750;padding:10px 16px;border:2px solid #102A33;border-radius:999px;' +
      'cursor:pointer;box-shadow:3px 3px 0 #102A33;user-select:none;-webkit-user-select:none;' +
      'white-space:nowrap;';
  }

  var QUICK_ACTIONS = [
    { label: 'Chats', testId: 'hatch-chat-switcher-trigger' },
    { label: 'Search', testId: 'hatch-nav-search' },
    { label: 'Settings', testId: 'hatch-dock-more' },
  ];

  /** Picu elemen web muse.ai (triggerWebAction Android). */
  function triggerWebAction(action) {
    try {
      var el = document.querySelector('[data-testid="' + action.testId + '"]');
      if (!el) {
        var candidates = document.querySelectorAll('button, [role="button"], a');
        for (var i = 0; i < candidates.length; i++) {
          var label = (
            candidates[i].getAttribute('aria-label') ||
            candidates[i].innerText ||
            ''
          ).trim();
          if (label.toLowerCase() === action.label.toLowerCase()) {
            el = candidates[i];
            break;
          }
        }
      }
      if (el) {
        el.click();
        return true;
      }
    } catch (e) {}
    return false;
  }
  window.__museTriggerWebAction = triggerWebAction;

  function closeMenu() {
    var m = document.getElementById(MENU_ID);
    if (m) m.remove();
  }

  function openMenu(pill) {
    // Klik pill saat menu terbuka = lipat quick-bar/menu.
    if (document.getElementById(MENU_ID)) {
      closeMenu();
      return;
    }
    var menu = document.createElement('div');
    menu.id = MENU_ID;
    menu.style.cssText =
      'position:fixed;z-index:2147483647;min-width:220px;max-width:300px;' +
      'background:#FFFFFF;color:#102A33;border:2px solid #102A33;border-radius:16px;' +
      'box-shadow:3px 3px 0 #102A33;padding:7px;' +
      'font-family:"Segoe UI Variable Text","Segoe UI",system-ui,Arial,sans-serif;font-size:14px;';
    var r = pill.getBoundingClientRect();
    menu.style.top = Math.min(window.innerHeight - 40, r.bottom + 8) + 'px';
    menu.style.right = Math.max(8, window.innerWidth - r.right) + 'px';

    // Quick-bar: baris Chats/Search/Settings + tombol lipat.
    var quickRow = document.createElement('div');
    quickRow.style.cssText = 'display:flex;gap:6px;padding:2px 2px 8px;';
    QUICK_ACTIONS.forEach(function (action) {
      var b = document.createElement('button');
      b.textContent = action.label;
      b.style.cssText =
        'flex:1;background:#E9F5F9;color:#102A33;border:2px solid #102A33;' +
        'padding:8px 4px;border-radius:12px;cursor:pointer;font-size:13px;' +
        'font-weight:750;font-family:inherit;white-space:nowrap;';
      b.addEventListener('mouseenter', function () { b.style.background = '#FFC531'; });
      b.addEventListener('mouseleave', function () { b.style.background = '#E9F5F9'; });
      b.addEventListener('click', function () {
        closeMenu();
        if (!triggerWebAction(action)) {
          b.textContent = 'Tidak ketemu';
          document.body.appendChild(menu);
          setTimeout(closeMenu, 1200);
        }
      });
      quickRow.appendChild(b);
    });
    var collapseBtn = document.createElement('button');
    collapseBtn.textContent = '—';
    collapseBtn.title = 'Lipat';
    collapseBtn.style.cssText =
      'background:#FFFFFF;color:#4A6572;border:2px solid #102A33;' +
      'padding:8px 10px;border-radius:12px;cursor:pointer;font-size:13px;font-family:inherit;';
    collapseBtn.addEventListener('click', closeMenu);
    quickRow.appendChild(collapseBtn);
    menu.appendChild(quickRow);

    function item(label, onClick, bold) {
      var b = document.createElement('button');
      b.textContent = label;
      b.style.cssText =
        'display:block;width:100%;text-align:left;background:transparent;color:#102A33;border:0;' +
        'padding:10px 12px;border-radius:10px;cursor:pointer;font-size:14px;' +
        (bold ? 'font-weight:800;background:#FFF4D6;box-shadow:inset 4px 0 0 #FFC531;' : '') +
        'font-family:inherit;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;';
      b.addEventListener('mouseenter', function () { b.style.background = '#FFC531'; });
      b.addEventListener('mouseleave', function () { b.style.background = 'transparent'; });
      b.addEventListener('click', function () { closeMenu(); onClick(); });
      menu.appendChild(b);
      return b;
    }

    bridge.getAccounts().then(function (res) {
      var accounts = (res && res.accounts) || [];
      var current = res && res.currentSlotId;
      if (!accounts.length) {
        item('Belum ada akun', function () {});
      }
      accounts.forEach(function (a) {
        item((a.slotId === current ? '✓ ' : '') + a.name, function () {
          if (a.slotId !== current) bridge.switchAccount(a.slotId);
        }, a.slotId === current);
      });
      var sep = document.createElement('div');
      sep.style.cssText = 'height:2px;background:#D8EEF2;margin:6px 4px;';
      menu.appendChild(sep);
      item('Menu utama', function () { bridge.openDashboard(); });
      item('+ Tambah akun', function () { bridge.requestAddAccount(); });
    }).catch(function () {
      item('Menu utama', function () { bridge.openDashboard(); });
    });

    document.body.appendChild(menu);
    setTimeout(function () {
      document.addEventListener('pointerdown', function onDocDown(e) {
        if (!menu.contains(e.target) && e.target !== pill) {
          closeMenu();
          document.removeEventListener('pointerdown', onDocDown);
        }
      });
    }, 0);
  }

  function refreshName() {
    bridge.getAccounts().then(function (res) {
      var me = ((res && res.accounts) || []).find(function (a) { return a.slotId === bridge.slotId; });
      if (me && me.name && me.name !== currentName) {
        currentName = me.name;
        var pill = document.getElementById(PILL_ID);
        var nameEl = pill && pill.querySelector('[data-muse-account-name]');
        if (nameEl) nameEl.textContent = currentName;
      }
    }).catch(function () {});
  }

  function createPill() {
    if (document.getElementById(PILL_ID) || !document.body) return null;
    var pill = document.createElement('button');
    pillStyle(pill);
    document.body.appendChild(pill);

    // Tempelkan posisi tersimpan (fraksi layar); kalau belum ada, tetap pojok kanan atas.
    bridge.getPillPosition().then(function (pos) {
      if (!pos) return;
      var maxX = Math.max(0, window.innerWidth - pill.offsetWidth);
      var maxY = Math.max(0, window.innerHeight - pill.offsetHeight);
      pill.style.left = Math.min(maxX, Math.max(0, pos.fx * window.innerWidth)) + 'px';
      pill.style.top = Math.min(maxY, Math.max(0, pos.fy * window.innerHeight)) + 'px';
      pill.style.right = 'auto';
    }).catch(function () {});

    var drag = null;
    pill.addEventListener('pointerdown', function (e) {
      drag = { x: e.clientX, y: e.clientY, left: pill.offsetLeft, top: pill.offsetTop, moved: false };
      pill.setPointerCapture(e.pointerId);
      e.preventDefault();
    });
    pill.addEventListener('pointermove', function (e) {
      if (!drag) return;
      var dx = e.clientX - drag.x;
      var dy = e.clientY - drag.y;
      if (!drag.moved && (Math.abs(dx) > 5 || Math.abs(dy) > 5)) drag.moved = true;
      if (drag.moved) {
        var maxX = Math.max(0, window.innerWidth - pill.offsetWidth);
        var maxY = Math.max(0, window.innerHeight - pill.offsetHeight);
        pill.style.left = Math.min(maxX, Math.max(0, drag.left + dx)) + 'px';
        pill.style.top = Math.min(maxY, Math.max(0, drag.top + dy)) + 'px';
        pill.style.right = 'auto';
      }
    });
    pill.addEventListener('pointerup', function () {
      if (!drag) return;
      if (!drag.moved) {
        openMenu(pill);
      } else {
        // Simpan posisi sebagai fraksi (proporsional walau jendela diubah ukuran).
        var fx = window.innerWidth > 0 ? pill.offsetLeft / window.innerWidth : 0;
        var fy = window.innerHeight > 0 ? pill.offsetTop / window.innerHeight : 0;
        try { bridge.setPillPosition(fx, fy); } catch (_) {}
      }
      drag = null;
    });
    pill.addEventListener('pointercancel', function () { drag = null; });

    window.addEventListener('resize', function () {
      var maxX = Math.max(0, window.innerWidth - pill.offsetWidth);
      var maxY = Math.max(0, window.innerHeight - pill.offsetHeight);
      pill.style.left = Math.min(maxX, Math.max(0, pill.offsetLeft)) + 'px';
      pill.style.top = Math.min(maxY, Math.max(0, pill.offsetTop)) + 'px';
    });
    return pill;
  }

  function ensurePill() {
    if (!document.body) return;
    createPill();
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', ensurePill);
  } else {
    ensurePill();
  }
  // SPA muse.ai bisa merombak DOM: pasang lagi pill kalau hilang.
  var observer = new MutationObserver(function () {
    if (!document.getElementById(PILL_ID)) ensurePill();
  });
  function watch() {
    if (document.body) observer.observe(document.body, { childList: true, subtree: false });
  }
  if (document.body) watch();
  else document.addEventListener('DOMContentLoaded', watch);
  window.addEventListener('focus', refreshName);
})();
