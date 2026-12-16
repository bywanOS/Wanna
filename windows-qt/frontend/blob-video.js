// Tangkap video di halaman agent, level 2 (2026-12-11).
// Level 1 (1.0.31) cuma bereaksi ke klik unduh/anchor blob dan
// cuma di frame atas: galeri + chat tetap blank, temp kosong.
// Bukti log jaringan: tidak ada request media/mp4 yang kena
// interceptor. Jadi sekarang semua jalur di dalam halaman
// di-hook sejak DocumentCreation, termasuk subframe:
//   1. fetch + XMLHttpRequest: response video di-clone, blob-nya
//      disimpan, dikirim ke pemutar native pas ada niat pengguna
//      (klik video/kartu/play/unduh) atau fetch-nya sendiri
//      datang sesudah klik itu.
//   2. MediaSource/SourceBuffer.appendBuffer: segmen ditampung,
//      dirakit jadi fMP4 pas endOfStream / aliran berhenti.
//   3. MutationObserver elemen <video>: src blob/https dicatat.
//   4. Diagnostik: tiap kejadian -> console WANNA_DIAG -> C++
//      menulis %TEMP%\wanna-video-diag.log. Query string URL
//      TIDAK pernah dicatat (bisa berisi token).
// Isi file dialirkan chunk base64 96 KB lewat console
// WANNA_BLOB_* yang sudah ada; C++ merakit + membuka pemutar
// native. Tidak ada autoplay tanpa klik: galeri bisa preload
// banyak video, pemutar tidak boleh meledak sendiri.
//
// Gambar/GIF chat juga "Image not found" (2026-12-11
// 05:34 WIB): keluarga media yang sama. Blob gambar disimpan
// referensinya, img yang error disajikan ulang dari blob itu
// (atau fetch ulang kredensial) dengan mime hasil sniff magic
// bytes, karena blob octet-stream/salah mime bisa ditolak
// decoder gambar. Hook video DILARANG menangkap image/*.
(function () {
  if (window.__wannaBlobCapture) return;
  window.__wannaBlobCapture = true;

  var blobMap = new Map(); // url -> {type, size, mediaSource, ms}
  var inFlight = new Set();
  var sentAt = new Map(); // kunci -> waktu terakhir dikirim (dedupe)
  var pendingDownloadUntil = 0;
  var pendingIntentUntil = 0; // klik play/video/kartu/unduh
  var counter = 0;
  var CHUNK = 98304; // 96 KB biner -> 128 KB base64 per pesan console
  var lastCapture = null; // {blob, name, at, source}
  var lastVideoUrl = ''; // src https elemen video terakhir
  var lastBlobUrl = ''; // src blob elemen video terakhir (dicatat, tidak dikirim)
  var mediaSources = []; // MediaSource yang pernah dibuat halaman
  var imgCache = new Map(); // origin+path -> {blob, at} hasil fetch gambar
  var imgCacheBytes = 0;

  // --- diagnostik + feedback pill ---
  function safeUrl(u) {
    try {
      var x = new URL(u, location.href);
      if (x.protocol === 'blob:' || x.protocol === 'data:')
        return x.protocol;
      return x.origin + x.pathname; // query dibuang: token
    } catch (e) { return '(url tidak terbaca)'; }
  }
  function diag(ev, detail) {
    try {
      var line = ev + (detail ? ' ' + detail : '');
      console.log('WANNA_DIAG:' +
        encodeURIComponent(line.slice(0, 500)));
    } catch (e) { /* diagnostik tidak boleh menjatuhkan halaman */ }
  }
  var pill = null, pillTimer = 0;
  function status(text, sticky) {
    try {
      if (!pill) {
        pill = document.createElement('div');
        pill.id = 'wanna-blob-status';
        pill.style.cssText = 'position:fixed;right:14px;bottom:58px;' +
          'z-index:2147483647;background:#111;color:#fff;' +
          'border:1px solid #444;border-radius:999px;padding:8px 14px;' +
          'font:600 13px system-ui;opacity:.94;pointer-events:none;' +
          'max-width:80vw;white-space:nowrap;overflow:hidden;' +
          'text-overflow:ellipsis';
        (document.body || document.documentElement).appendChild(pill);
      }
      pill.textContent = text;
      pill.style.display = '';
      clearTimeout(pillTimer);
      if (!sticky)
        pillTimer = setTimeout(function () {
          if (pill) pill.style.display = 'none';
        }, 4000);
    } catch (e) { /* feedback bukan hal kritis */ }
  }

  function isVideoName(name) {
    return /\.(mp4|mov|m4v|webm|mkv)(\?|#|$)/i.test(name || '');
  }
  function isVideoMime(mime) { return /^video\//i.test(mime || ''); }
  function classify(name, mime) {
    if (isImageMime(mime) || isImageName(name)) return 'file';
    if (isVideoName(name) || isVideoMime(mime)) return 'video';
    if (/\.[a-z0-9]{2,5}$/i.test(name || '')) return 'file';
    if (mime && !/octet-stream/i.test(mime)) return 'file';
    return 'unknown';
  }
  function nameFromUrl(u) {
    try {
      var p = new URL(u, location.href).pathname;
      var n = decodeURIComponent(p.split('/').pop() || '');
      return isVideoName(n) ? n : 'video.mp4';
    } catch (e) { return 'video.mp4'; }
  }

  function isImageMime(mime) { return /^image\//i.test(mime || ''); }
  function isImageName(name) {
    return /\.(gif|png|jpe?g|webp|avif|bmp|svg)(\?|#|$)/i.test(name || '');
  }
  // Mime dari magic bytes: blob gambar dari halaman sering
  // octet-stream/kosong/salah label, decoder bisa menolaknya.
  async function sniffImageMime(blob) {
    try {
      var head = new Uint8Array(await blob.slice(0, 16).arrayBuffer());
      var txt = '';
      for (var i = 0; i < head.length; i++)
        txt += String.fromCharCode(head[i]);
      if (txt.indexOf('GIF8') === 0) return 'image/gif';
      if (head[0] === 0x89 && head[1] === 0x50 && head[2] === 0x4e &&
          head[3] === 0x47) return 'image/png';
      if (head[0] === 0xff && head[1] === 0xd8 && head[2] === 0xff)
        return 'image/jpeg';
      if (txt.indexOf('RIFF') === 0 && txt.slice(8, 12) === 'WEBP')
        return 'image/webp';
      if (txt.slice(4, 8) === 'ftyp' &&
          /avif|avis/.test(txt.slice(8, 16))) return 'image/avif';
      if (txt.indexOf('BM') === 0) return 'image/bmp';
      if (/^\s*(<\?xml|<svg)/.test(txt)) return 'image/svg+xml';
    } catch (e) { /* sniff gagal, pemanggil pakai mime blob */ }
    return '';
  }
  function cacheImageBlob(key, blob) {
    if (!key || !blob || !blob.size || blob.size > 32 * 1024 * 1024)
      return;
    var old = imgCache.get(key);
    if (old) imgCacheBytes -= old.blob.size;
    imgCache.set(key, { blob: blob, at: Date.now() });
    imgCacheBytes += blob.size;
    while (imgCache.size > 60 || imgCacheBytes > 64 * 1024 * 1024) {
      var first = imgCache.keys().next().value;
      if (first === undefined) break;
      imgCacheBytes -= imgCache.get(first).blob.size;
      imgCache.delete(first);
    }
  }
  function imgCacheKey(u) {
    try {
      var x = new URL(u, location.href);
      return x.origin + x.pathname; // query dibuang, sama kayak diag
    } catch (e) { return ''; }
  }

  function b64(bytes) {
    var bin = '';
    for (var j = 0; j < bytes.length; j += 8192)
      bin += String.fromCharCode.apply(null, bytes.subarray(j, j + 8192));
    return btoa(bin);
  }

  // Kirim Blob yang sudah di tangan ke C++ per chunk.
  async function sendBlob(blob, name, forceKind, source) {
    var key = source + ':' + (name || '') + ':' + blob.size;
    if (inFlight.has(key)) return false;
    if (Date.now() - (sentAt.get(key) || 0) < 15000) return false;
    inFlight.add(key);
    sentAt.set(key, Date.now());
    var id = 'bv' + Date.now() + (++counter);
    try {
      var mime = (blob.type || '').split(';')[0];
      var kind = forceKind || classify(name, mime);
      if (kind === 'unknown') kind = 'file';
      if (!blob.size) throw new Error('blob kosong');
      diag('kirim-mulai', 'sumber=' + source + ' kind=' + kind +
        ' mime=' + (mime || '-') + ' ukuran=' + blob.size);
      status('Mengambil video…', true);
      console.log('WANNA_BLOB_START:' + id + ':' + kind + ':' +
        blob.size + ':' + mime + ':' +
        encodeURIComponent(name || (kind === 'video' ? 'video.mp4' : 'unduhan')));
      var seq = 0, lastShown = -1;
      for (var i = 0; i < blob.size; i += CHUNK) {
        var part = new Uint8Array(
          await blob.slice(i, i + CHUNK).arrayBuffer());
        console.log('WANNA_BLOB_CHUNK:' + id + ':' + (seq++) + ':' + b64(part));
        var pct = Math.floor((i + part.length) * 100 / blob.size);
        if (pct !== lastShown) {
          lastShown = pct;
          status((kind === 'video' ? 'Mengambil video ' : 'Mengunduh ') +
            pct + '%', true);
        }
        await new Promise(function (res) { setTimeout(res, 0); });
      }
      console.log('WANNA_BLOB_DONE:' + id);
      diag('kirim-selesai', 'sumber=' + source + ' ukuran=' + blob.size);
      status(kind === 'video' ? 'Video siap diputar' : 'Unduhan selesai');
      return true;
    } catch (e) {
      try { console.log('WANNA_BLOB_ERROR:' + id + ':' +
        encodeURIComponent(String(e && e.message || e))); } catch (_) {}
      diag('kirim-gagal', 'sumber=' + source + ' ' +
        String(e && e.message || e));
      status('Video gagal diambil: ' + String(e && e.message || e));
      sentAt.delete(key);
      return false;
    } finally {
      inFlight.delete(key);
    }
  }

  async function send(url, name, forceKind) {
    if (!url) return false;
    try {
      var info = blobMap.get(url) || {};
      if (info.mediaSource) return sendMediaSource(info.ms, 'blob-ms');
      var resp = await fetch(url);
      var blob = await resp.blob();
      return sendBlob(blob, name, forceKind, 'url');
    } catch (e) {
      diag('ambil-url-gagal', safeUrl(url) + ' ' +
        String(e && e.message || e));
      status('Video gagal diambil: ' + String(e && e.message || e));
      return false;
    }
  }

  // Simpan tangkapan; kirim langsung kalau pengguna baru saja
  // klik (niat masih segar), kalau tidak tunggu klik berikutnya.
  function capture(blob, name, source) {
    if (!blob || !blob.size) return;
    lastCapture = { blob: blob, name: name || 'video.mp4',
                    at: Date.now(), source: source };
    diag('tertangkap', 'sumber=' + source + ' mime=' +
      (blob.type || '-') + ' ukuran=' + blob.size);
    if (Date.now() < pendingIntentUntil ||
        Date.now() < pendingDownloadUntil) {
      sendBlob(blob, lastCapture.name, 'video', source);
    } else {
      status('Video tertangkap, klik videonya buat memutar');
    }
  }

  // --- MediaSource: tampung segmen appendBuffer ---
  function msTotal(ms) {
    var total = 0;
    (ms.__wannaBuffers || []).forEach(function (b) { total += b.bytes; });
    return total;
  }
  function sendMediaSource(ms, source) {
    if (!ms || !ms.__wannaBuffers || !ms.__wannaBuffers.length) {
      diag('mediasource-kosong', 'sumber=' + source);
      status('Video streaming, segmennya belum tertangkap');
      return false;
    }
    // Satu SourceBuffer = fMP4 utuh. Lebih dari satu (audio dan
    // video terpisah) tidak bisa digabung tanpa muxer: ambil
    // yang terbesar (video) dan jujur di log, suara bisa hilang.
    var bufs = ms.__wannaBuffers.slice()
      .sort(function (a, b) { return b.bytes - a.bytes; });
    var main = bufs[0];
    diag('mediasource-rakit', 'buffer=' + bufs.length +
      ' mime=' + (main.mime || '-') + ' ukuran=' + main.bytes +
      (bufs.length > 1 ? ' PERINGATAN audio/video terpisah' : ''));
    var blob = new Blob(main.chunks,
      { type: (main.mime || 'video/mp4').split(';')[0] });
    return sendBlob(blob, 'video.mp4', 'video', source);
  }
  function maybeFlushMediaSource(ms) {
    // Aliran berhenti tumbuh sesudah klik: rakit apa yang ada.
    clearTimeout(ms.__wannaFlushTimer);
    ms.__wannaFlushTimer = setTimeout(function () {
      if (Date.now() < pendingIntentUntil && msTotal(ms) > 200000)
        sendMediaSource(ms, 'mediasource-berhenti');
    }, 2500);
  }
  try {
    if (typeof MediaSource !== 'undefined') {
      var origAdd = MediaSource.prototype.addSourceBuffer;
      MediaSource.prototype.addSourceBuffer = function (mime) {
        var sb = origAdd.call(this, mime);
        try {
          var rec = { mime: mime || '', chunks: [], bytes: 0 };
          sb.__wannaRec = rec;
          if (!this.__wannaBuffers) this.__wannaBuffers = [];
          this.__wannaBuffers.push(rec);
          if (mediaSources.indexOf(this) < 0) mediaSources.push(this);
          diag('mediasource-buffer', 'mime=' + (mime || '-'));
          var origAppend = sb.appendBuffer.bind(sb);
          var ms = this;
          sb.appendBuffer = function (data) {
            var copy = null;
            try {
              var view = ArrayBuffer.isView(data)
                ? new Uint8Array(data.buffer, data.byteOffset, data.byteLength)
                : new Uint8Array(data);
              copy = view.slice(); // salin: buffer halaman bisa dipakai ulang
            } catch (e) { /* salin gagal, append asli tetap jalan */ }
            var out = origAppend(data);
            if (copy) {
              var first = rec.bytes === 0;
              rec.chunks.push(copy);
              rec.bytes += copy.length;
              if (first || rec.bytes % (1024 * 1024) < copy.length)
                diag('mediasource-segmen', 'mime=' + (rec.mime || '-') +
                  ' total=' + rec.bytes);
              if (Date.now() < pendingIntentUntil)
                maybeFlushMediaSource(ms);
            }
            return out;
          };
        } catch (e) { diag('mediasource-hook-gagal', String(e)); }
        return sb;
      };
      var origEnd = MediaSource.prototype.endOfStream;
      MediaSource.prototype.endOfStream = function () {
        diag('mediasource-selesai', 'total=' + msTotal(this));
        var out = origEnd.apply(this, arguments);
        if (Date.now() < pendingIntentUntil ||
            Date.now() < pendingDownloadUntil)
          sendMediaSource(this, 'mediasource-end');
        else if (msTotal(this) > 200000)
          status('Video streaming tertangkap, klik videonya buat memutar');
        return out;
      };
    }
  } catch (e) { diag('mediasource-hook-gagal', String(e)); }

  // --- hook createObjectURL ---
  try {
    var origCreate = URL.createObjectURL.bind(URL);
    var origRevoke = URL.revokeObjectURL.bind(URL);
    URL.createObjectURL = function (obj) {
      var url = origCreate(obj);
      try {
        var isMs = typeof MediaSource !== 'undefined' &&
          obj instanceof MediaSource;
        blobMap.set(url, {
          type: isMs ? '' : (obj && obj.type) || '',
          size: isMs ? 0 : (obj && obj.size) || 0,
          mediaSource: !!isMs,
          ms: isMs ? obj : null,
          // Referensi blob disimpan: img blob yang error bisa
          // disajikan ulang walau URL aslinya sudah di-revoke.
          obj: isMs ? null : obj
        });
        if (blobMap.size > 300) {
          var oldest = blobMap.keys().next().value;
          if (oldest !== url) blobMap.delete(oldest);
        }
        diag('blob-dibuat', isMs ? 'mediasource'
          : 'mime=' + ((obj && obj.type) || '-') +
            ' ukuran=' + ((obj && obj.size) || 0));
        if (!isMs && obj && obj.size && isImageMime(obj.type)) {
          diag('blob-gambar', 'mime=' + obj.type +
            ' ukuran=' + obj.size);
        } else if (!isMs && obj && obj.size && isVideoMime(obj.type)) {
          capture(obj, 'video.mp4', 'createObjectURL');
        } else if (!isMs && obj && obj.size > 100000 &&
                   (!obj.type || /octet-stream/i.test(obj.type))) {
          // Octet-stream besar bisa video, bisa GIF/gambar tanpa
          // label. Sniff dulu: gambar JANGAN masuk jalur video.
          sniffImageMime(obj).then(function (mime) {
            if (mime) {
              var rec = blobMap.get(url);
              if (rec) rec.sniffedMime = mime;
              diag('blob-gambar-tanpa-label', 'mime=' + mime +
                ' ukuran=' + obj.size);
            } else {
              capture(obj, 'video.mp4', 'createObjectURL');
            }
          });
        }
      } catch (e) { /* pemetaan gagal, URL tetap dikembalikan */ }
      return url;
    };
    URL.revokeObjectURL = function (url) {
      setTimeout(function () { blobMap.delete(url); }, 30000);
      return origRevoke(url);
    };
  } catch (e) { diag('createObjectURL-hook-gagal', String(e)); }

  // --- hook fetch ---
  function looksLikeVideo(url, mime, length) {
    var path = '';
    try { path = new URL(url, location.href).pathname.toLowerCase(); }
    catch (e) { path = String(url || '').toLowerCase(); }
    if (isImageMime(mime)) return false;
    if (/\.(js|css|png|jpe?g|svg|gif|webp|avif|bmp|woff2?|json|html?)$/.test(path))
      return false;
    if (isVideoMime(mime)) return true;
    if (/\.(mp4|mov|m4v|webm|mkv)$/.test(path)) return true;
    if (length > 100000 &&
        (!mime || /octet-stream/i.test(mime)) &&
        /(video|media|stream)/.test(path))
      return true;
    return false;
  }
  try {
    var origFetch = window.fetch.bind(window);
    window.fetch = function (input, init) {
      var url = '';
      try {
        url = typeof input === 'string' ? input
          : (input && input.url) || String(input || '');
      } catch (e) { url = ''; }
      var promise = origFetch(input, init);
      // Blob/data kita sendiri jangan ditangkap ulang.
      if (/^(blob:|data:)/.test(url)) return promise;
      promise.then(function (resp) {
        try {
          var mime = (resp.headers.get('content-type') || '')
            .split(';')[0].toLowerCase();
          var length = parseInt(
            resp.headers.get('content-length') || '0', 10) || 0;
          if (isImageMime(mime) || isImageName(resp.url || url)) {
            // Simpan blob gambar: kalau <img> https-nya gagal
            // (cookie/CORS/decoder), rescue menyajikan dari sini.
            if (resp.ok) resp.clone().blob().then(function (blob) {
              cacheImageBlob(imgCacheKey(resp.url || url), blob);
              if (mime === 'image/gif' || blob.size > 50000)
                diag('fetch-gambar', 'mime=' + (mime || '-') +
                  ' ukuran=' + blob.size + ' ' +
                  safeUrl(resp.url || url));
            }).catch(function () {});
            return;
          }
          if (!looksLikeVideo(resp.url || url, mime, length)) return;
          diag('fetch-video', 'status=' + resp.status + ' mime=' +
            (mime || '-') + ' panjang=' + length + ' ' +
            safeUrl(resp.url || url));
          if (resp.status === 206) {
            // Potongan range: bukan file utuh, jangan dirakit
            // jadi player rusak. Streaming range biasanya
            // berujung MediaSource, jalur itu yang menangkap.
            diag('fetch-video-range', 'dilewati, bukan file utuh');
            return;
          }
          resp.clone().blob().then(function (blob) {
            capture(blob, nameFromUrl(resp.url || url), 'fetch');
          }).catch(function (e) {
            diag('fetch-video-clone-gagal', String(e));
          });
        } catch (e) { diag('fetch-hook-gagal', String(e)); }
      }).catch(function () { /* fetch halaman gagal, bukan urusan kita */ });
      return promise;
    };
  } catch (e) { diag('fetch-hook-gagal', String(e)); }

  // --- hook XMLHttpRequest ---
  try {
    var origOpen = XMLHttpRequest.prototype.open;
    var origSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function (method, url) {
      this.__wannaUrl = url;
      return origOpen.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function () {
      var xhr = this;
      xhr.addEventListener('load', function () {
        try {
          var mime = (xhr.getResponseHeader('content-type') || '')
            .split(';')[0].toLowerCase();
          var length = parseInt(
            xhr.getResponseHeader('content-length') || '0', 10) || 0;
          if (!looksLikeVideo(xhr.responseURL || xhr.__wannaUrl,
                              mime, length))
            return;
          diag('xhr-video', 'status=' + xhr.status + ' mime=' +
            (mime || '-') + ' panjang=' + length + ' tipe-respons=' +
            (xhr.responseType || 'text') + ' ' +
            safeUrl(xhr.responseURL || xhr.__wannaUrl));
          if (xhr.status === 206) return;
          if (xhr.responseType === 'blob' && xhr.response) {
            capture(xhr.response,
              nameFromUrl(xhr.responseURL || xhr.__wannaUrl), 'xhr');
          } else if (xhr.responseType === 'arraybuffer' &&
                     xhr.response) {
            capture(new Blob([xhr.response],
                      { type: mime || 'video/mp4' }),
              nameFromUrl(xhr.responseURL || xhr.__wannaUrl), 'xhr');
          } else {
            diag('xhr-video-tidak-terbaca',
              'responseType=' + (xhr.responseType || 'text'));
          }
        } catch (e) { diag('xhr-hook-gagal', String(e)); }
      });
      return origSend.apply(this, arguments);
    };
  } catch (e) { diag('xhr-hook-gagal', String(e)); }

  // --- pantau elemen <video> ---
  var seenVideos = new WeakSet();
  function inspectVideo(v) {
    try {
      var src = v.currentSrc || v.src ||
        (v.querySelector('source') || {}).src || '';
      if (!src || v.__wannaSrc === src) return;
      v.__wannaSrc = src;
      var kind = /^blob:/.test(src) ? 'blob'
        : /^https?:/.test(src) ? 'https' : 'lain';
      diag('elemen-video', 'src=' + kind + ' ' + safeUrl(src));
      if (kind === 'https') lastVideoUrl = src;
      // Blob video DICATAT saja, jangan langsung dikirim: video
      // avatar di profil ikut ke-load di sini, dan kirim otomatis
      // tiap loadedmetadata inilah yang bikin jendela video nongol
      // tiap buka profil (2026-12-13). Kirim hanya pas pengguna
      // klik (actOnIntent pakai lastBlobUrl di bawah).
      if (kind === 'blob') lastBlobUrl = src;
    } catch (e) { /* elemen aneh, lewati */ }
  }
  function scanVideos(root) {
    try {
      var vids = (root.querySelectorAll
        ? root.querySelectorAll('video') : []);
      for (var i = 0; i < vids.length; i++) {
        if (!seenVideos.has(vids[i])) {
          seenVideos.add(vids[i]);
          vids[i].addEventListener('loadedmetadata', function () {
            inspectVideo(this);
          });
        }
        inspectVideo(vids[i]);
      }
      if (root.tagName === 'VIDEO') inspectVideo(root);
    } catch (e) { /* scan gagal, observer tetap jalan */ }
  }
  try {
    var observer = new MutationObserver(function (muts) {
      for (var i = 0; i < muts.length; i++) {
        var m = muts[i];
        if (m.type === 'attributes' && m.target.tagName === 'VIDEO')
          inspectVideo(m.target);
        if (m.type === 'attributes' && m.target.tagName === 'IMG')
          fixImgBlobMime(m.target);
        for (var j = 0; j < m.addedNodes.length; j++) {
          var n = m.addedNodes[j];
          if (n.nodeType === 1) { scanVideos(n); scanImgs(n); }
        }
      }
    });
    var startObserve = function () {
      if (!document.documentElement) return;
      observer.observe(document.documentElement, {
        childList: true, subtree: true,
        attributes: true, attributeFilter: ['src']
      });
      scanVideos(document);
      scanImgs(document);
    };
    if (document.documentElement) startObserve();
    else document.addEventListener('DOMContentLoaded', startObserve);
  } catch (e) { diag('observer-gagal', String(e)); }

  // --- gambar/GIF chat "Image not found" ---
  // img blob/data/https yang error disajikan ulang: blob dari
  // referensi createObjectURL (selamat dari revoke), cache
  // fetch gambar, atau fetch ulang dengan kredensial. Mime
  // dikoreksi dari magic bytes. Sekali per src, anti loop.
  // Regresi zoom (2026-12-11 07:55 WIB): rescue hanya
  // img beneran rusak, srcset dipertahankan, klik gambar
  // tidak dicegat. imgBroken dideklarasikan di bawah,
  // hoisted, jadi aman dipanggil rescueImg.
  async function rescueImg(img, reason) {
    var src = '';
    try { src = img.currentSrc || img.src || ''; } catch (e) {}
    if (!src || img.dataset.wannaRescue === src ||
        img.__wannaRescuedFrom === src) return false;
    // JANGAN sentuh img sehat / yang lagi loading src baru:
    // rescue img yang tampil normal merusak zoom/lightbox Muse
    // (src+srcset diganti di bawah React). Hanya yang beneran
    // rusak (complete, naturalWidth 0) yang disajikan ulang.
    // Error event pun lewat gerbang ini: kalau halaman sudah
    // ganti src sesudah error, src baru tidak ikut di-rescue.
    if (!imgBroken(img)) return false;
    img.dataset.wannaRescue = src;
    img.__wannaRescuedFrom = src;
    diag('img-gagal', 'alasan=' + reason + ' ' + safeUrl(src));
    try {
      var blob = null;
      if (/^blob:/.test(src)) {
        var info = blobMap.get(src);
        if (info && info.obj) blob = info.obj;
        else {
          var r0 = await fetch(src);
          if (!r0.ok) throw new Error('blob fetch ' + r0.status);
          blob = await r0.blob();
        }
      } else if (/^data:/.test(src)) {
        var r1 = await fetch(src);
        blob = await r1.blob();
      } else if (/^https?:/.test(src)) {
        var cached = imgCache.get(imgCacheKey(src));
        if (cached) blob = cached.blob;
        else {
          var r2 = await fetch(src, { credentials: 'include' });
          if (!r2.ok) throw new Error('fetch ' + r2.status);
          blob = await r2.blob();
          cacheImageBlob(imgCacheKey(src), blob);
        }
      } else {
        diag('img-rescue-dilewati', 'skema=' + src.split(':')[0]);
        return false;
      }
      if (!blob || !blob.size) throw new Error('blob gambar kosong');
      var mime = await sniffImageMime(blob);
      if (!mime && isImageMime(blob.type)) mime = blob.type;
      if (!mime) {
        diag('img-rescue-bukan-gambar', 'mime=' +
          (blob.type || '-') + ' ukuran=' + blob.size);
        return false;
      }
      var fixed = (blob.type === mime)
        ? blob : new Blob([blob], { type: mime });
      var newUrl = URL.createObjectURL(fixed);
      // srcset JANGAN dibuang: zoom/lightbox Muse membaca
      // kandidat+descriptor-nya. Kandidat ditulis ulang ke blob
      // rescue (descriptor 1x/2x/800w utuh), aslinya disimpan.
      // Tanpa ini browser memilih kandidat srcset rusak lagi
      // dan src rescue tidak pernah tampil.
      try {
        var origSrcset = img.getAttribute('srcset') || '';
        if (origSrcset && origSrcset.indexOf('data:') < 0) {
          img.dataset.wannaOrigSrcset = origSrcset;
          img.setAttribute('srcset', origSrcset
            .split(/,\s+(?=\S)/).map(function (cand) {
              var parts = cand.trim().split(/\s+/);
              var desc = parts.length > 1 &&
                /^\d+(\.\d+)?[wxh]$/.test(parts[parts.length - 1])
                ? ' ' + parts[parts.length - 1] : '';
              return newUrl + desc;
            }).join(', '));
        } else if (origSrcset) {
          img.dataset.wannaOrigSrcset = origSrcset;
          img.removeAttribute('srcset'); // data: tidak bisa di-parse aman
        }
      } catch (e) { /* srcset gagal ditulis, src tetap jalan */ }
      img.dataset.wannaRescue = newUrl; // src baru jangan di-rescue ulang
      img.src = newUrl;
      diag('img-rescue-ok', 'mime=' + mime + ' ukuran=' + blob.size +
        ' dari=' + (/^blob:/.test(src) ? 'blob'
          : /^data:/.test(src) ? 'data' : 'https'));
      return true;
    } catch (e) {
      diag('img-rescue-gagal', String(e && e.message || e) +
        ' ' + safeUrl(src));
      return false;
    }
  }
  function imgBroken(img) {
    try {
      return !!(img.currentSrc || img.src) && img.complete &&
        img.naturalWidth === 0;
    } catch (e) { return false; }
  }
  var brokenSince = new WeakMap(); // img -> pertama terlihat rusak
  function nearViewport(img) {
    try {
      var r = img.getBoundingClientRect();
      if (!r || (!r.width && !r.height)) return true;
      var m = 400; // margin: yang hampir masuk layar ikut dicek
      return r.bottom > -m && r.right > -m &&
        r.top < (window.innerHeight || 0) + m &&
        r.left < (window.innerWidth || 0) + m;
    } catch (e) { return true; }
  }
  function scanOneImg(img) {
    // img loading=lazy di luar viewport: complete=true,
    // naturalWidth=0 padahal BELUM dimuat. Dulu itu di-rescue
    // massal tiap 4 detik, src/srcset img sehat diganti blob
    // dan zoom Muse mati. Sekarang: hanya dekat viewport dan
    // rusak konsisten >1 detik (dua scan) baru di-rescue.
    // Yang beneran error tetap instan lewat listener error.
    if (!imgBroken(img) || !nearViewport(img)) {
      brokenSince.delete(img);
      return false;
    }
    var since = brokenSince.get(img);
    if (!since) { brokenSince.set(img, Date.now()); return false; }
    if (Date.now() - since < 1000) return false;
    brokenSince.delete(img);
    rescueImg(img, 'scan');
    return true;
  }
  function scanImgs(root) {
    try {
      var imgs = root.querySelectorAll
        ? root.querySelectorAll('img') : [];
      var n = 0;
      for (var i = 0; i < imgs.length && n < 20; i++)
        if (scanOneImg(imgs[i])) n++;
      if (root.tagName === 'IMG') scanOneImg(root);
    } catch (e) { /* scan gagal, listener error tetap jalan */ }
  }
  // img blob dengan mime salah label dikoreksi proaktif sebelum
  // decoder menolaknya; mime image/* yang benar tidak disentuh.
  function fixImgBlobMime(img) {
    try {
      var src = img.src || '';
      if (!/^blob:/.test(src)) return;
      var info = blobMap.get(src);
      if (!info || !info.obj || isImageMime(info.type)) return;
      if (img.dataset.wannaRescue === src) return;
      // Img sehat (sudah tampil) atau lagi loading: jangan
      // disentuh, mime octet-stream sering tetap ter-decode
      // Chromium. Kalau decoder menolak, error event yang
      // me-rescue. Koreksi proaktif img sehat = zoom rusak.
      if (!imgBroken(img)) return;
      sniffImageMime(info.obj).then(function (mime) {
        if (!mime || img.src !== src || !imgBroken(img)) return;
        diag('img-mime-salah', 'mime-blob=' + (info.type || '-') +
          ' mime-asli=' + mime);
        rescueImg(img, 'mime-salah');
      });
    } catch (e) { /* abaikan */ }
  }
  try {
    // Error img tidak bubble, tapi fase capture kena.
    document.addEventListener('error', function (e) {
      var t = e.target;
      if (t && t.tagName === 'IMG') rescueImg(t, 'error-event');
    }, true);
    // Chat virtualized: node dipakai ulang, src diganti diam-diam.
    // Scan berkala menangkap yang lolos dari observer/listener.
    setInterval(function () { scanImgs(document); }, 4000);
  } catch (e) { diag('img-rescue-hook-gagal', String(e)); }

  // Dipakai tombol "Putar video" suntikan di main.cpp.
  window.__wannaSendBlobVideo = function (url, name) {
    diag('tombol-putar', safeUrl(url));
    pendingIntentUntil = Date.now() + 20000;
    var info = blobMap.get(url);
    if (info && info.mediaSource)
      return sendMediaSource(info.ms, 'tombol-mediasource');
    if (lastCapture && Date.now() - lastCapture.at < 120000) {
      sendBlob(lastCapture.blob, lastCapture.name, 'video',
        lastCapture.source);
      return true;
    }
    send(url, name || 'video.mp4', 'video');
    return true;
  };
  window.__wannaBlobInfo = function (url) {
    return blobMap.get(url) || null;
  };
  window.__wannaMediaTest = {
    sniffImageMime: sniffImageMime,
    looksLikeVideo: looksLikeVideo,
    isImageMime: isImageMime,
    rescueImg: rescueImg
  };

  function blobAnchorIn(scope) {
    return scope.querySelector(
      'a[download][href^="blob:"], a[href^="blob:"], ' +
      'a[download][href^="data:video"], a[href^="data:video"]');
  }
  function blobVideoIn(scope) {
    var vids = scope.querySelectorAll('video');
    for (var i = 0; i < vids.length; i++) {
      var src = vids[i].currentSrc || vids[i].src ||
        (vids[i].querySelector('source') || {}).src || '';
      if (/^blob:/.test(src)) return src;
    }
    return '';
  }
  // Niat pengguna: kirim tangkapan segar / segmen MediaSource /
  // URL https yang diketahui. Kalau belum ada apa-apa, jendela
  // niat dibiarkan terbuka, fetch sesudah klik yang mengirim.
  function actOnIntent(reason) {
    pendingIntentUntil = Date.now() + 20000;
    diag('niat', reason);
    if (lastCapture && Date.now() - lastCapture.at < 120000) {
      sendBlob(lastCapture.blob, lastCapture.name, 'video',
        lastCapture.source);
      return true;
    }
    for (var i = mediaSources.length - 1; i >= 0; i--) {
      if (msTotal(mediaSources[i]) > 200000) {
        sendMediaSource(mediaSources[i], 'niat-mediasource');
        return true;
      }
    }
    if (lastVideoUrl) {
      diag('niat-url-https', safeUrl(lastVideoUrl));
      console.log('WANNA_PLAY_VIDEO:' + lastVideoUrl);
      return true;
    }
    if (lastBlobUrl) {
      diag('niat-url-blob', safeUrl(lastBlobUrl));
      send(lastBlobUrl, 'video.mp4', 'video');
      return true;
    }
    status('Menunggu file video dari halaman…', true);
    setTimeout(function () {
      if (pill && pill.textContent.indexOf('Menunggu') === 0) {
        diag('niat-tidak-ketemu', reason);
        status('File video tidak ketemu dari halaman');
      }
    }, 8000);
    return false;
  }

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    // Klik gambar = zoom/lightbox Muse, jangan dicegat handler
    // blob/video (anchor blob pembungkus img dulu kena
    // preventDefault+stopPropagation, zoom tidak pernah buka).
    // Pengecualian: tombol unduh berlabel jelas yang ikonnya img.
    if (t.closest('img, picture')) {
      var ib = t.closest('button, [role="button"]');
      var ilabel = ib ? ((ib.getAttribute('aria-label') || '') +
        ' ' + (ib.textContent || '')).toLowerCase() : '';
      if (ilabel.indexOf('download') < 0 &&
          ilabel.indexOf('unduh') < 0) return;
    }

    var a = t.closest('a[download], a[href^="blob:"], a[href^="data:"]');
    if (a && /^(blob:|data:)/.test(a.href || '')) {
      var name = a.getAttribute('download') || '';
      var info = blobMap.get(a.href) || {};
      var kind = classify(name, info.type);
      if (Date.now() < pendingDownloadUntil && kind === 'unknown')
        kind = 'video';
      diag('klik-anchor-blob', 'nama=' + (name || '-') +
        ' mime=' + (info.type || '-') + ' kind=' + kind);
      e.preventDefault();
      e.stopPropagation();
      send(a.href, name || (kind === 'video' ? 'video.mp4' : 'unduhan'),
        kind === 'unknown' ? null : kind);
      return;
    }

    var b = t.closest('button, [role="button"]');
    var label = b ? ((b.getAttribute('aria-label') || '') + ' ' +
      (b.textContent || '')).toLowerCase() : '';
    var isDownload = label.indexOf('download') >= 0 ||
      label.indexOf('unduh') >= 0;
    var isPlay = /\b(play|putar|tonton|watch)\b/.test(label);
    var vidEl = t.closest('video');
    var cardVid = !vidEl && t.closest
      ? (t.closest('div, section, article, li, a') || document)
          .querySelector('video')
      : null;

    if (isDownload && b.id !== 'wanna-video-fallback') {
      pendingDownloadUntil = Date.now() + 20000;
      diag('klik-unduh', 'label=' + label.trim().slice(0, 60));
      var scope = b.closest('div, section, article, li, main') || document;
      var link = blobAnchorIn(scope) || blobAnchorIn(document);
      if (link) {
        e.preventDefault();
        e.stopPropagation();
        send(link.href,
          link.getAttribute('download') || 'video.mp4', 'video');
        return;
      }
      var vsrc = blobVideoIn(scope) || blobVideoIn(document);
      if (vsrc) {
        var vinfo = blobMap.get(vsrc);
        if (vinfo && vinfo.mediaSource) {
          actOnIntent('unduh-mediasource');
          return; // klik dibiarkan: halaman mungkin buat blob file
        }
        e.preventDefault();
        e.stopPropagation();
        send(vsrc, 'video.mp4', 'video');
        return;
      }
      actOnIntent('unduh-tanpa-blob');
      return;
    }

    if (vidEl || isPlay || cardVid) {
      // Klik play/galeri/chat: jangan cegat kliknya, halaman
      // perlu jalan supaya fetch/MediaSource-nya terjadi dan
      // tertangkap hook. Kita kirim dari tangkapan yang ada,
      // atau fetch sesudah klik ini yang mengirim sendiri.
      actOnIntent(vidEl ? 'klik-video' : isPlay ? 'klik-play'
        : 'klik-kartu-video');
    }
  }, true);

  // Zoom gambar/PDF chat mati (2026-12-11 07:56 WIB):
  // host muse.ai selalu meneruskan Ctrl+scroll/pinch ke
  // halaman demi canvas Space, tapi preview gambar/PDF chat
  // tidak nge-zoom dari wheel itu dan zoomFactor app tidak
  // pernah jalan. Laporkan elemen di bawah kursor ke C++:
  // canvas/iframe (Space, panel PDF) = teruskan ke halaman,
  // selain itu app yang zoom. Hanya kirim saat berubah.
  try {
    var zoomTarget = '';
    var reportZoomTarget = function (kind) {
      if (kind === zoomTarget) return;
      zoomTarget = kind;
      try { console.log('WANNA_ZOOM_TARGET:' + kind); } catch (e) {}
    };
    if (window.top !== window) {
      // Di dalam iframe (Space/panel preview): zoom milik frame ini.
      document.addEventListener('mousemove', function () {
        reportZoomTarget('canvas');
      }, { passive: true, capture: true });
    } else {
      var zoomMoveAt = 0;
      document.addEventListener('mousemove', function (e) {
        var now = Date.now();
        if (now - zoomMoveAt < 80) return;
        zoomMoveAt = now;
        var t = e.target;
        var overCanvas = !!(t && t.closest &&
          t.closest('canvas, iframe'));
        reportZoomTarget(overCanvas ? 'canvas' : 'page');
      }, { passive: true, capture: true });
    }
  } catch (e) { diag('zoom-target-hook-gagal', String(e)); }

  diag('hook-terpasang', 'frame=' +
    (window.top === window ? 'atas' : 'sub') + ' ' +
    safeUrl(location.href));
})();
