            (function() {
              if (window.__museNotifyBridge) return;
              window.__museNotifyBridge = true;
              var generating = false;
              var stopSeen = false;
              var lastLen = 0;
              var stableChecks = 0;
              var growthChecks = 0;
              var initialized = false;
              var lastRun = 0;
              var startedNotified = false;
              function notifyStarted() {
                if (startedNotified) return;
                startedNotified = true;
                try { window.MuseNotifyBridge.onReplyStarted(); } catch (e) {}
              }
              function rootEl() {
                try { return document.querySelector('main') || document.body; }
                catch (e) { return document.body; }
              }
              function rootTextLen() {
                try {
                  var r = rootEl();
                  var t = r ? (r.innerText || '') : '';
                  return t.length;
                } catch (e) { return 0; }
              }
              function stopPresent() {
                var sels = [
                  '[aria-label*="Stop" i]',
                  '[aria-label*="Berhenti" i]',
                  '[aria-label*="Hentikan" i]',
                  '[title*="Stop" i]',
                  '[title*="Berhenti" i]',
                  '[title*="Hentikan" i]'
                ];
                for (var i = 0; i < sels.length; i++) {
                  try { if (document.querySelector(sels[i])) return true; } catch (e) {}
                }
                var els = document.querySelectorAll('button, [role="button"]');
                for (var j = 0; j < els.length; j++) {
                  var t = (els[j].innerText || '').trim().toLowerCase();
                  if (t === 'stop' || t === 'berhenti' || t === 'hentikan' ||
                      t === 'stop generating' || t === 'batalkan') return true;
                }
                return false;
              }
              function lastReplyText() {
                var sels = [
                  '[data-message-author-role="assistant"]',
                  '[data-role="assistant"]',
                  '[class*="assistant"]'
                ];
                for (var i = 0; i < sels.length; i++) {
                  var els = document.querySelectorAll(sels[i]);
                  for (var j = els.length - 1; j >= 0; j--) {
                    var t = (els[j].innerText || '').replace(/\s+/g, ' ').trim();
                    if (t.length > 10) return t;
                  }
                }
                return '';
              }
              function finish() {
                generating = false;
                stopSeen = false;
                stableChecks = 0;
                growthChecks = 0;
                lastLen = 0;
                startedNotified = false;
                try { window.MuseNotifyBridge.onReplyFinished(lastReplyText().slice(0, 140)); } catch (e) {}
              }
              function check() {
                var stop = stopPresent();
                var len = rootTextLen();
                if (!initialized) {
                  initialized = true;
                  lastLen = len;
                  if (stop) { stopSeen = true; generating = true; }
                  return;
                }
                if (stop) {
                  stopSeen = true;
                  generating = true;
                  stableChecks = 0;
                  growthChecks = 0;
                  lastLen = len;
                  notifyStarted();
                  return;
                }
                if (generating && stopSeen) { finish(); return; }
                var growth = len - lastLen;
                if (growth > 0) {
                  lastLen = len;
                  stableChecks = 0;
                  if (growth > 20) {
                    growthChecks++;
                    if (growthChecks >= 2) {
                      generating = true;
                      notifyStarted();
                    }
                  }
                  return;
                }
                if (growth < 0) { lastLen = len; stableChecks = 0; return; }
                if (generating) {
                  stableChecks++;
                  if (stableChecks >= 2) finish();
                } else {
                  growthChecks = 0;
                }
              }
              function checkThrottled() {
                var now = Date.now();
                if (now - lastRun < 500) return;
                lastRun = now;
                check();
              }
              new MutationObserver(checkThrottled).observe(document.body, {
                childList: true, subtree: true, characterData: true
              });
              setInterval(check, 1500);
            })();
        
