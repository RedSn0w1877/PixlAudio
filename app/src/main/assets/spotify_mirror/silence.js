/*
 * PixlAudio silence guard. Injected at document start into EVERY frame of the hidden Spotify
 * player (WebViewCompat.addDocumentStartJavaScript), so it also runs inside the SDK's own
 * cross-origin iframe, before any Spotify code. The mirror must never be heard:
 *
 *  1. Every media element is forced muted at volume 0, whatever the page asks: play(), load(),
 *     the volume/muted/defaultMuted setters, elements created later.
 *  2. Web Audio reaches the speakers only through a gain node held at 0.
 *  3. Every 2 s (and on every play) each frame reports how many media elements it holds and how
 *     many are not silent. The app pauses and switches the mirror off for good on any loud
 *     element, and also when no frame confirms a silent element while the mirror plays.
 */
(function () {
  'use strict';
  if (window.__pxGuard) return;
  window.__pxGuard = true;

  function emit(obj) {
    try {
      obj.frame = (window === window.top) ? 'main' : 'sub';
      obj.origin = location.origin;
      window.PixlMirror.postMessage(JSON.stringify(obj));
    } catch (e) {}
  }

  var seen = [];
  function track(el) {
    if (seen.indexOf(el) >= 0) return;
    seen.push(el);
    if (seen.length > 64) {
      // Never evict an actively playing element (e.g. a long-lived SDK audio element at index 0).
      var dropIdx = -1;
      for (var i = 0; i < seen.length - 1; i++) {
        if (seen[i].paused) { dropIdx = i; break; }
      }
      seen.splice(dropIdx >= 0 ? dropIdx : 0, 1);
    }
  }

  var P = HTMLMediaElement.prototype;
  var volDesc = Object.getOwnPropertyDescriptor(P, 'volume');
  var mutedDesc = Object.getOwnPropertyDescriptor(P, 'muted');
  var defMutedDesc = Object.getOwnPropertyDescriptor(P, 'defaultMuted');

  function silence(el) {
    try { mutedDesc.set.call(el, true); } catch (e) {}
    try { volDesc.set.call(el, 0); } catch (e) {}
    try { if (defMutedDesc) defMutedDesc.set.call(el, true); } catch (e) {}
    track(el);
  }

  Object.defineProperty(P, 'volume', {
    configurable: false,
    get: function () { return volDesc.get.call(this); },
    set: function () { volDesc.set.call(this, 0); track(this); }
  });
  Object.defineProperty(P, 'muted', {
    configurable: false,
    get: function () { return mutedDesc.get.call(this); },
    set: function () { mutedDesc.set.call(this, true); track(this); }
  });
  if (defMutedDesc) {
    Object.defineProperty(P, 'defaultMuted', {
      configurable: false,
      get: function () { return defMutedDesc.get.call(this); },
      set: function () { defMutedDesc.set.call(this, true); }
    });
  }
  var origPlay = P.play;
  P.play = function () {
    silence(this);
    var r = origPlay.apply(this, arguments);
    report();
    setTimeout(report, 250);
    return r;
  };
  var origLoad = P.load;
  P.load = function () { silence(this); return origLoad.apply(this, arguments); };

  // The Audio() constructor: muted from birth.
  if (window.Audio) {
    var OrigAudio = window.Audio;
    var PatchedAudio = function (src) { var a = new OrigAudio(src); silence(a); return a; };
    PatchedAudio.prototype = OrigAudio.prototype;
    window.Audio = PatchedAudio;
  }

  // Elements added to the DOM later.
  try {
    new MutationObserver(function (records) {
      records.forEach(function (r) {
        r.addedNodes.forEach(function (n) {
          if (n instanceof HTMLMediaElement) silence(n);
          if (n.querySelectorAll) n.querySelectorAll('audio,video').forEach(silence);
        });
      });
    }).observe(document, { childList: true, subtree: true });
  } catch (e) {}

  // Web Audio: anything connected to the destination goes through a gain node held at 0.
  if (window.AudioNode && window.AudioDestinationNode) {
    var origConnect = AudioNode.prototype.connect;
    AudioNode.prototype.connect = function (target) {
      if (target instanceof AudioDestinationNode) {
        var ctx = target.context;
        if (!ctx.__pxZero) {
          var g = ctx.createGain();
          g.gain.value = 0;
          origConnect.call(g, target);
          ctx.__pxZero = g;
          Object.defineProperty(g.gain, 'value', { configurable: false, get: function () { return 0; }, set: function () {} });
        }
        var args = Array.prototype.slice.call(arguments);
        args[0] = ctx.__pxZero;
        return origConnect.apply(this, args);
      }
      return origConnect.apply(this, arguments);
    };
  }

  function report() {
    try { document.querySelectorAll('audio,video').forEach(track); } catch (e) {}
    var loud = 0, playing = 0;
    seen.forEach(function (el) {
      silence(el);
      if (!mutedDesc.get.call(el) || volDesc.get.call(el) !== 0) loud++;
      if (!el.paused) playing++;
    });
    emit({ type: 'silence', elements: seen.length, playing: playing, loud: loud });
    return loud;
  }
  window.__pxSilenceReport = report;
  // Active ping from the main frame: Chromium throttles setInterval in background/detached
  // cross-origin iframes (up to once a minute), so Kotlin also pings through the main frame.
  window.addEventListener('message', function (e) {
    if (e && e.data === '__pxSilencePing') {
      report();
      try {
        for (var i = 0; i < window.frames.length; i++) {
          try { window.frames[i].postMessage('__pxSilencePing', '*'); } catch (err) {}
        }
      } catch (err) {}
    }
  });
  setInterval(report, 2000);
})();
