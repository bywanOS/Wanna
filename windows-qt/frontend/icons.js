'use strict';

// Sistem ikon shell: satu set 24px. Ikon UI garis mengikuti ketebalan
// per gaya tema (--icon-stroke/--icon-cap/--icon-join) dan warna tema.
// Ikon merek agent adalah aset RESMI layanannya, disalin apa adanya
// (byte-per-byte, hash sama dengan index.json pustaka ikon) ke
// src/assets/brand/ dan ditampilkan sebagai <img> tanpa gambar
// ulang, tanpa tint, tanpa filter: Claude, ChatGPT, Gemini,
// WhatsApp, Crosswalk, Perplexity, Grok, Muse (m gelombang biru
// di tile putih, kandidat 400px ACC 2026-12-07; muse.ai
// sendiri masih terblokir dari VM, ganti aset resmi kalau bisa). Avatar agent (manual menimpa otomatis) tetap menimpa
// ikon merek di daftar, preview form, pop-out, dan tombol melayang;
// ikon merek hanya tampil kalau tidak ada avatar. Tanpa hotlink,
// tanpa emoji/font ikon. Tombol melayang tetap memakai
// button-icon.png (atau avatar agent aktif).
(function () {
  const PATHS = {
    // Talk: gelembung chat grup (bukan merek layanan luar).
    talk: '<path d="M4 5h16v11H9l-5 4z"/><path d="M8 10.5h.01M12 10.5h.01M16 10.5h.01"/>',
    users: '<path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/>',
    // Grip titik penuh, sama persis APK ic_action_grip (Lucide
    // grip-vertical): titik r1.6 di x9/15, y4/12/20.
    grip: '<circle cx="9" cy="4" r="1.6" fill="currentColor" stroke="none"/><circle cx="15" cy="4" r="1.6" fill="currentColor" stroke="none"/><circle cx="9" cy="12" r="1.6" fill="currentColor" stroke="none"/><circle cx="15" cy="12" r="1.6" fill="currentColor" stroke="none"/><circle cx="9" cy="20" r="1.6" fill="currentColor" stroke="none"/><circle cx="15" cy="20" r="1.6" fill="currentColor" stroke="none"/>',
    // Lucide circle-arrow-up, sama persis APK ic_action_update.
    circleArrowUp: '<circle cx="12" cy="12" r="10"/><path d="m16 12-4-4-4 4"/><path d="M12 16V8"/>',
    // Muse/Claude/ChatGPT/Gemini/WhatsApp/Crosswalk/Perplexity/Grok
    // tidak digambar di sini lagi: aset resminya di BRAND_ASSETS.
    userPlus: '<circle cx="10" cy="8" r="3.5"/><path d="M4 20c.7-3.4 3-5 6-5 1.5 0 2.8.5 3.8 1.4"/><path d="M18 14v6M15 17h6"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    pencil: '<path d="M4 20l1-4L16.5 4.5a2.1 2.1 0 0 1 3 3L8 19z"/><path d="M14.5 6.5l3 3"/>',
    back: '<path d="M14.5 5L8 12l6.5 7"/>',
    forward: '<path d="M9.5 5L16 12l-6.5 7"/>',
    // Lucide chevron-down (lipat/buka seksi).
    chevronDown: '<path d="m6 9 6 6 6-6"/>',
    reload: '<path d="M20 12a8 8 0 1 1-2.3-5.6"/><path d="M20 3v5h-5"/>',
    update: '<path d="M21 12a9 9 0 1 1-2.6-6.4"/><path d="M21 3v6h-6"/>',
    // Phosphor Gear (regular, MIT, phosphoricons.com) — path asli
    // 256, bukan gambar tangan; dirender fill di icon().
    gear: '<path fill="currentColor" stroke="none" d="M128,80a48,48,0,1,0,48,48A48.05,48.05,0,0,0,128,80Zm0,80a32,32,0,1,1,32-32A32,32,0,0,1,128,160Zm88-29.84q.06-2.16,0-4.32l14.92-18.64a8,8,0,0,0,1.48-7.06,107.21,107.21,0,0,0-10.88-26.25,8,8,0,0,0-6-3.93l-23.72-2.64q-1.48-1.56-3-3L186,40.54a8,8,0,0,0-3.94-6,107.71,107.71,0,0,0-26.25-10.87,8,8,0,0,0-7.06,1.49L130.16,40Q128,40,125.84,40L107.2,25.11a8,8,0,0,0-7.06-1.48A107.6,107.6,0,0,0,73.89,34.51a8,8,0,0,0-3.93,6L67.32,64.27q-1.56,1.49-3,3L40.54,70a8,8,0,0,0-6,3.94,107.71,107.71,0,0,0-10.87,26.25,8,8,0,0,0,1.49,7.06L40,125.84Q40,128,40,130.16L25.11,148.8a8,8,0,0,0-1.48,7.06,107.6,107.6,0,0,0,10.88,26.25,8,8,0,0,0,6,3.93l23.72,2.64q1.49,1.56,3,3L70,215.46a8,8,0,0,0,3.94,6,107.71,107.71,0,0,0,26.25,10.87,8,8,0,0,0,7.06-1.49L125.84,216q2.16.06,4.32,0l18.64,14.92a8,8,0,0,0,7.06,1.48,107.21,107.21,0,0,0,26.25-10.88,8,8,0,0,0,3.93-6l2.64-23.72q1.56-1.48,3-3L215.46,186a8,8,0,0,0,6-3.94,107.71,107.71,0,0,0,10.87-26.25,8,8,0,0,0-1.49-7.06Zm-16.1-6.5a73.93,73.93,0,0,1,0,8.68,8,8,0,0,0,1.74,5.48l14.19,17.73a91.57,91.57,0,0,1-6.23,15L187,173.11a8,8,0,0,0-5.1,2.64,74.11,74.11,0,0,1-6.14,6.14,8,8,0,0,0-2.64,5.1l-2.51,22.58a91.32,91.32,0,0,1-15,6.23l-17.74-14.19a8,8,0,0,0-5-1.75h-.48a73.93,73.93,0,0,1-8.68,0,8,8,0,0,0-5.48,1.74L100.45,215.8a91.57,91.57,0,0,1-15-6.23L82.89,187a8,8,0,0,0-2.64-5.1,74.11,74.11,0,0,1-6.14-6.14,8,8,0,0,0-5.1-2.64L46.43,170.6a91.32,91.32,0,0,1-6.23-15l14.19-17.74a8,8,0,0,0,1.74-5.48,73.93,73.93,0,0,1,0-8.68,8,8,0,0,0-1.74-5.48L40.2,100.45a91.57,91.57,0,0,1,6.23-15L69,82.89a8,8,0,0,0,5.1-2.64,74.11,74.11,0,0,1,6.14-6.14A8,8,0,0,0,82.89,69L85.4,46.43a91.32,91.32,0,0,1,15-6.23l17.74,14.19a8,8,0,0,0,5.48,1.74,73.93,73.93,0,0,1,8.68,0,8,8,0,0,0,5.48-1.74L155.55,40.2a91.57,91.57,0,0,1,15,6.23L173.11,69a8,8,0,0,0,2.64,5.1,74.11,74.11,0,0,1,6.14,6.14,8,8,0,0,0,5.1,2.64l22.58,2.51a91.32,91.32,0,0,1,6.23,15l-14.19,17.74A8,8,0,0,0,199.87,123.66Z"/>',
    globe: '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c2.5 2.6 3.8 5.7 3.8 9S14.5 18.4 12 21c-2.5-2.6-3.8-5.7-3.8-9S9.5 5.6 12 3z"/>',
    bell: '<path d="M6 16v-5a6 6 0 1 1 12 0v5l1.5 3h-15z"/><path d="M10 21a2.2 2.2 0 0 0 4 0"/>',
    // Lucide download resmi (sama persis APK ic_action_download).
    download: '<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" x2="12" y1="15" y2="3"/>',
    // Lucide save resmi (Simpan halaman, beda makna dari download).
    save: '<path d="M15.2 3a2 2 0 0 1 1.4.6l3.8 3.8a2 2 0 0 1 .6 1.4V19a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"/><path d="M17 21v-7a1 1 0 0 0-1-1H8a1 1 0 0 0-1 1v7"/><path d="M7 3v4a1 1 0 0 0 1 1h7"/>',
    // Lucide copy + clipboard (menu klik kanan desktop).
    copy: '<rect x="9" y="9" width="13" height="13" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/>',
    clipboard: '<rect x="8" y="2" width="8" height="4" rx="1"/><path d="M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2"/>',
    check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
    close: '<path d="M6 6l12 12M18 6L6 18"/>',
    // Lucide lock resmi, sama persis APK ic_action_lock (Panduan AI API).
    lock: '<rect width="18" height="11" x="3" y="11" rx="2" ry="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/>',
    palette: '<path d="M12 3a9 9 0 1 0 0 18c1.4 0 2-1 1.6-2.2-.3-1 .5-1.8 1.6-1.8H17a4.5 4.5 0 0 0 4.5-4.5C21.5 7.6 17.2 3 12 3z"/><circle cx="7.5" cy="10.5" r="1"/><circle cx="12" cy="7.5" r="1"/><circle cx="16.5" cy="10.5" r="1"/>',
    gauge: '<path d="M4 14a8 8 0 1 1 16 0"/><path d="M12 14l4-4"/><path d="M2 18h20"/>',
    power: '<path d="M12 3v8"/><path d="M6.3 6.5a8 8 0 1 0 11.4 0"/>',
    layers: '<path d="M12 3l9 5-9 5-9-5z"/><path d="M3 13l9 5 9-5"/>',
    trash: '<path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v6M14 11v6"/>',
    compass: '<circle cx="12" cy="12" r="9"/><path d="M15.5 8.5l-2 5-5 2 2-5z"/>',
    bolt: '<path d="M13 2L4.5 13.5H11L9.5 22 19 10h-6.5z"/>',
    book: '<path d="M2 3h6a4 4 0 0 1 4 4v14a3 3 0 0 0-3-3H2z"/><path d="M22 3h-6a4 4 0 0 0-4 4v14a3 3 0 0 1 3-3h7z"/>',
    info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 8h.01"/>',
    // Lucide folder resmi (sama persis APK ic_action_folder).
    folder: '<path d="M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z"/>',
    tag: '<path d="M3 3h8l10 10-8 8L3 11z"/><path d="M7.5 7.5h.01"/>',
    external: '<path d="M14 4h6v6"/><path d="M20 4L11 13"/><path d="M19 13v6a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1h6"/>',
    server: '<rect x="3" y="4" width="18" height="7"/><rect x="3" y="13" width="18" height="7"/><path d="M7 7.5h.01M7 16.5h.01"/>',
  };

  // Ikon per layanan (field service dari proses utama, bebas dari
  // nama tampil jadi rename tidak mengganti ikon). Grup = panel semua
  // agent; custom tanpa layanan dikenal = user-plus.
  const SERVICE_ICONS = {
    muse: 'muse',
    claude: 'claude',
    chatgpt: 'chatgpt',
    gemini: 'gemini',
    whatsapp: 'whatsapp',
    crosswalk: 'crosswalk',
    perplexity: 'perplexity',
    grok: 'grok',
    grup: 'users',
    talk: 'talk',
  };

  // Ikon chip preset form tambah agent: merek layanannya.
  const PRESET_ICONS = Object.assign({}, SERVICE_ICONS, { custom: 'plus' });

  const BRAND_ICONS = ['talk', 'muse', 'claude', 'chatgpt', 'gemini', 'whatsapp',
    'crosswalk', 'perplexity', 'grok'];

  // Aset merek resmi, disalin verbatim dari pustaka ikon
  // (icon-library/index.json) ke src/assets/brand/. Sumber resmi:
  // Claude claude.ai/favicon.svg; ChatGPT
  // chatgpt.com/unauth-mweb/images/favicon.svg (menyesuaikan
  // prefers-color-scheme sendiri; color-scheme shell disetel
  // theme-apply.js mengikuti terang/gelap tema); Gemini ikon
  // manifest 512 dari gstatic; WhatsApp maskable 512 dari
  // static.whatsapp.net; Crosswalk crosswalk.to/logo.svg;
  // Perplexity perplexity.ai/favicon.svg; Grok
  // grok.com/icon-512x512.png; Muse muse-icon-400x400.png
  // (ACC 2026-12-07). Path relatif ke dokumen shell --
  // semua halaman shell (overlay/popout/button/index) ada di
  // src/, jadi assets/brand/... selalu ketemu, termasuk di
  // frontendDist Tauri.
  const BRAND_ASSETS = {
    // Talk memakai ikon app Wanna sendiri (W resmi, sama
    // dengan ikon installer/APK), bukan gelembung chat gambar.
    talk: 'assets/brand/wanna-w.png',
    muse: 'assets/brand/muse-icon-400x400.png',
    claude: 'assets/brand/claude-favicon.svg',
    chatgpt: 'assets/brand/chatgpt-favicon.svg',
    gemini: 'assets/brand/gemini-icon-512x512.png',
    whatsapp: 'assets/brand/whatsapp-maskable-512x512.svg',
    crosswalk: 'assets/brand/crosswalk-logo.svg',
    perplexity: 'assets/brand/perplexity-favicon.svg',
    grok: 'assets/brand/grok-icon-512x512.png',
  };

  let gradSeq = 0;
  function icon(name, className) {
    const asset = BRAND_ASSETS[name];
    if (asset) {
      return '<img class="icon brand-icon brand-img brand-' + name
        + (className ? ' ' + className : '') + '" src="' + asset
        + '" alt="" aria-hidden="true" draggable="false">';
    }
    // Id gradasi unik per salinan ikon: defs selalu di svg yang sama
    // dengan pemakainya, jadi tidak pernah menunjuk subtree hidden.
    const body = (PATHS[name] || PATHS.plus)
      .split('__GRAD__').join('wanna-grad-' + (++gradSeq));
    const brand = BRAND_ICONS.includes(name) ? ' brand-icon' : '';
    // Gear Phosphor path-nya koordinat 256, ikon lain 24. Tanpa
    // viewBox sendiri gear jatuh di luar kanvas dan tombol
    // Pengaturan tampil kosong (glitch 2026-12-08).
    const viewBox = name === 'gear' ? '0 0 256 256' : '0 0 24 24';
    return '<svg class="icon' + brand + (className ? ' ' + className : '')
      + '" viewBox="' + viewBox + '" aria-hidden="true" focusable="false">'
      + body + '</svg>';
  }

  window.wannaIcon = icon;
  window.wannaAgentIcon = function (account) {
    if (!account) return 'userPlus';
    return SERVICE_ICONS[account.service] || 'userPlus';
  };
  window.wannaPresetIcon = function (presetId) {
    return PRESET_ICONS[presetId] || 'plus';
  };

  // Ikon statis di HTML: <span data-icon="gear"></span> diisi di sini,
  // script dimuat di akhir body jadi elemennya sudah ada.
  document.querySelectorAll('[data-icon]').forEach((el) => {
    el.innerHTML = icon(el.getAttribute('data-icon'));
  });
})();
