/*
 * PixlAudio silence guard. Injected at document start into EVERY frame of the hidden Spotify
 * player (WebViewCompat.addDocumentStartJavaScript), so it also runs inside the SDK's own
 * cross-origin iframe, before any Spotify code. The mirror must never be heard or seen:
 *
 *  1. Every media element is forced muted at volume 0, whatever the page asks: play(), load(),
 *     the volume/muted/defaultMuted setters, elements created later. An element that was never
 *     audible also never takes audio focus (Chromium: WebMediaPlayerImpl::HasUnmutedAudio).
 *  2. Web Audio reaches the speakers only through a gain node held at 0.
 *  3. navigator.mediaSession is an inert stand-in: no metadata, no actions, no position.
 *  4. Each frame that plays reports every 5 s, and at once when an element starts or its volume
 *     changes, how many media elements it holds, how many are not silent, and where the playing ones
 *     are. The app switches the mirror off on any loud element, and drops the page when a playing song
 *     goes unconfirmed or its audio stands still.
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

  // ─── No media session of our own ───────────────────────────────────────────────────────────
  // WebView ships without this API today (android_webview/lib/aw_main_delegate.cc); this keeps it
  // that way if a future version switches it on.
  try {
    var inertSession = {
      setActionHandler: function () {},
      setPositionState: function () {},
      setMicrophoneActive: function () {},
      setCameraActive: function () {}
    };
    Object.defineProperty(inertSession, 'metadata', { get: function () { return null; }, set: function () {} });
    Object.defineProperty(inertSession, 'playbackState', { get: function () { return 'none'; }, set: function () {} });
    Object.defineProperty(Navigator.prototype, 'mediaSession', {
      configurable: false,
      get: function () { return inertSession; }
    });
  } catch (e) {}

  // ─── Media elements ────────────────────────────────────────────────────────────────────────
  var P = HTMLMediaElement.prototype;
  var volDesc = Object.getOwnPropertyDescriptor(P, 'volume');
  var mutedDesc = Object.getOwnPropertyDescriptor(P, 'muted');
  var defMutedDesc = Object.getOwnPropertyDescriptor(P, 'defaultMuted');

  function isLoud(el) {
    return !mutedDesc.get.call(el) || volDesc.get.call(el) !== 0;
  }

  var seen = [];
  function track(el) {
    if (seen.indexOf(el) >= 0) return;
    seen.push(el);
    try {
      el.addEventListener('playing', report);
      el.addEventListener('volumechange', function () { if (!el.paused || isLoud(el)) report(); });
    } catch (e) {}
    if (seen.length > 64) {
      // Never evict an actively playing element (e.g. a long-lived SDK audio element at index 0).
      var dropIdx = -1;
      for (var i = 0; i < seen.length - 1; i++) {
        if (seen[i].paused) { dropIdx = i; break; }
      }
      if (dropIdx >= 0) seen.splice(dropIdx, 1);
    }
  }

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
    return r;
  };
  var origLoad = P.load;
  P.load = function () { silence(this); return origLoad.apply(this, arguments); };

  // The Audio() constructor: muted from birth.
  if (window.Audio) {
    var OrigAudio = window.Audio;
    var PatchedAudio = function (src) {
      var a = arguments.length ? new OrigAudio(src) : new OrigAudio();
      silence(a);
      return a;
    };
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

  // ─── Reports ───────────────────────────────────────────────────────────────────────────────
  function report() {
    try { document.querySelectorAll('audio,video').forEach(track); } catch (e) {}
    var loud = 0, playing = 0, clock = 0;
    seen.forEach(function (el) {
      // Playing with sound before this correction counts as loud too: it slipped past the locks.
      var wasLoud = !el.paused && isLoud(el);
      silence(el);
      if (wasLoud || isLoud(el)) loud++;
      // The element's own clock stands still when its buffer runs dry; the SDK's position does not.
      if (!el.paused) { playing++; clock += el.currentTime || 0; }
    });
    emit({ type: 'silence', elements: seen.length, playing: playing, loud: loud, clock: Math.round(clock * 1000) });
    return loud;
  }
  window.__pxSilenceReport = report;
  // The app asks through the main frame; each frame answers and passes the question on.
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
  setInterval(function () {
    for (var i = 0; i < seen.length; i++) {
      if (!seen[i].paused) { report(); return; }
    }
  }, 5000);

  // ─── Always worth a try ────────────────────────────────────────────────────────────────────
  // Spotify's player waits for the browser to say "online" before it connects. After a VPN came or
  // went (some apps' do so with the screen) a WebView can go on saying "offline" on a working
  // network, and the player would wait for good. Whether there is a network is the app's business
  // (ListeningShareStateHolder): here it always looks like it, and a connection that breaks off is
  // replaced at once.
  //
  // In return, what the player asks for without a network is asked again until there is an answer
  // (below). Told that it failed, a player that believes it is online gives up: it reports a failed
  // sign-in when it can't find its server, and skips the song when a piece of it doesn't come.
  try {
    Object.defineProperty(Navigator.prototype, 'onLine', { configurable: false, get: function () { return true; } });
    window.addEventListener('offline', function (e) { e.stopImmediatePropagation(); }, true);
  } catch (e) {}

  // ─── How the player signs up with Spotify ──────────────────────────────────────────────────
  // "Its volume can't be changed": the SDK's own change_volume capability. The Spotify app on the
  // same phone is a remote control for whatever the account plays, and Android gives it the volume
  // keys for a player whose volume it may change, on top of PixlAudio's music (AOSP,
  // MediaSessionRecord.canHandleVolumeKey). It also keeps anybody from turning this player up.
  //
  // __pxHideDevice is a developer experiment, off unless the app sets it: the SDK's own
  // disable_connect capability. Whether Spotify can still start such a player, or records its
  // plays, is up to its servers and not knowable from the SDK's code: only "Test hidden sharing"
  // in developer mode turns it on.
  function signUp(body) {
    if (typeof body !== 'string' || body.indexOf('"change_volume":true') < 0) return body;
    var changed = body.replace('"change_volume":true', '"change_volume":false');
    return window.__pxHideDevice === true ? changed.replace('"disable_connect":false', '"disable_connect":true') : changed;
  }
  // The SDK uses fetch where there is one; its other way is XMLHttpRequest.
  if (window.fetch) {
    var origFetch = window.fetch;
    window.fetch = function (input, init) {
      var body = init && init.body, changed = signUp(body);
      if (changed !== body) init = Object.assign({}, init, { body: changed });
      var method = (init && init.method) || (input && input.method) || 'GET';
      return /^get$/i.test(method) ? ask(input, init, Date.now() + 30000) : origFetch.call(window, input, init);
    };
    var ask = function (input, init, until) {
      return origFetch.call(window, input, init).catch(function (e) {
        // Called off by the player itself, or out of patience.
        if ((e && e.name === 'AbortError') || (init && init.signal && init.signal.aborted) || Date.now() > until) throw e;
        return new Promise(function (go) { setTimeout(go, 400); }).then(function () { return ask(input, init, until); });
      });
    };
  }
  if (window.XMLHttpRequest) {
    var origSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.send = function (body) {
      return arguments.length ? origSend.call(this, signUp(body)) : origSend.call(this);
    };
  }
})();
