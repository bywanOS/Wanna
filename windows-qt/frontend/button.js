'use strict';

// Tombol melayang ikon Wanna: klik membuka daftar agent, seret memindah
// posisinya (diingat app). Tanpa header, halaman memenuhi jendela.

const btn = document.getElementById('btn-float');
let drag = null;

btn.addEventListener('pointerdown', (event) => {
  drag = { x: event.screenX, y: event.screenY, moved: false };
  btn.setPointerCapture(event.pointerId);
});

btn.addEventListener('pointermove', (event) => {
  if (!drag) return;
  const dx = event.screenX - drag.x;
  const dy = event.screenY - drag.y;
  if (Math.abs(dx) + Math.abs(dy) < 4 && !drag.moved) return;
  drag.moved = true;
  drag.x = event.screenX;
  drag.y = event.screenY;
  window.wannaTalk.moveButton(dx, dy);
});

btn.addEventListener('pointerup', () => {
  const wasDrag = drag && drag.moved;
  drag = null;
  if (!wasDrag) window.wannaTalk.toggleOverlay('agents');
});

// Hanya avatar MANUAL agent aktif yang menggantikan ikon bawaan
// tombol. Avatar otomatis hanya untuk daftar/pop-out: deteksi
// halaman bisa salah ambil ikon generik (mis. jam) dan tombol
// melayang adalah identitas app.
const floatImg = document.getElementById('btn-float-img');
function renderAvatar(state) {
  const active = state && Array.isArray(state.accounts)
    ? state.accounts.find((a) => a.id === state.activeId) : null;
  // Huruf W saja (glyph transparan dari ikon app resmi), tanpa
  // kotak/wadah/background. Tint HANYA hitam/putih dari
  // luminansi latar halaman aktif: terang -> hitam,
  // gelap/merah/ungu -> putih.
  const manual = !!(active && active.manualAvatar);
  const src = (active && active.manualAvatar)
    || 'assets/brand/wanna-w-glyph.png';
  let lum = state && typeof state.pageBgLum === 'number'
    ? state.pageBgLum : null;
  if (lum === null) {
    // Latar halaman belum terbaca: ikut tema app, jangan default
    // putih (W hilang di tema terang).
    const bg = state && state.themeColors && state.themeColors.bg;
    const hex = /^#([0-9a-f]{6})$/i.exec(bg || '');
    lum = hex ? (0.2126 * (parseInt(hex[1], 16) >> 16 & 255)
      + 0.7152 * (parseInt(hex[1], 16) >> 8 & 255)
      + 0.0722 * (parseInt(hex[1], 16) & 255)) / 255 * 1000 : 0;
  }
  floatImg.classList.toggle('on-light', !manual && lum > 550);
  if (floatImg.dataset.src !== src) {
    floatImg.dataset.src = src;
    floatImg.src = src;
  }
  floatImg.classList.toggle('has-avatar', manual);
}

// Titik merah selama ada agent yang belum dikunjungi.
const dot = document.getElementById('unread-dot');
function renderDot(state) {
  window.applyWannaTheme(state);
  renderAvatar(state);
  const hasUnread = !!(state && state.hasUnread);
  dot.hidden = !hasUnread;
  btn.setAttribute('aria-label', hasUnread
    ? 'Daftar agent, ada notifikasi belum dibaca' : 'Daftar agent');
  btn.title = hasUnread ? 'Daftar agent, ada notifikasi belum dibaca' : 'Daftar agent';
}
window.wannaTalk.onState(renderDot);
window.wannaTalk.getState().then(renderDot);

btn.addEventListener('keydown', (event) => {
  if (event.key === 'Enter' || event.key === ' ') {
    event.preventDefault();
    window.wannaTalk.toggleOverlay('agents');
  }
});
