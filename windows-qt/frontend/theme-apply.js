'use strict';

// Terapkan tema shell dua lapis dari state proses utama:
// gaya (data-style: bentuk/radius/blur/huruf) + warna (CSS variable).
// Keduanya independen; ganti gaya tidak mereset warna, sebaliknya juga.
// Dipakai semua jendela shell: overlay, tombol melayang, pop-out.
window.applyWannaTheme = function applyWannaTheme(state) {
  const styles = ['wanna', 'rounded', 'glass', 'android', 'nebula', 'muse'];
  const index = state && Number.isInteger(state.themeStyle)
    ? state.themeStyle : 0;
  document.documentElement.dataset.style = styles[index] || 'wanna';
  const c = state && state.themeColors;
  if (!c) return;
  const root = document.documentElement.style;
  root.setProperty('--bg', c.bg);
  root.setProperty('--accent', c.accent);
  root.setProperty('--text', c.text);
  root.setProperty('--muted', c.muted);
  root.setProperty('--surface', c.surface);
  root.setProperty('--on-accent', c.onAccent);
  // color-scheme shell mengikuti terang/gelap tema app (bukan OS):
  // scrollbar/kontrol bawaan dan aset resmi yang adaptif (favicon
  // ChatGPT memakai prefers-color-scheme) ikut tema yang dipilih.
  const hex = /^#([0-9a-f]{6})$/i.exec(c.bg || '');
  if (hex) {
    const n = parseInt(hex[1], 16);
    const lum = (0.2126 * (n >> 16 & 255) + 0.7152 * (n >> 8 & 255)
      + 0.0722 * (n & 255)) / 255;
    root.colorScheme = lum > 0.5 ? 'light' : 'dark';
    document.documentElement.dataset.scheme = lum > 0.5 ? 'light' : 'dark';
  }
};
