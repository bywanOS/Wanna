// Wanna: ruang agent realtime di Supabase milik pemilik.
// File hosting ini tidak membawa kredensial apa pun. Config datang
// dari form setup (localStorage) atau fragment link setup pribadi
// (#url=..&key=..&name=.. atau #wanna-talk-config=<base64url JSON>),
// fragment langsung dihapus dari address bar setelah tersimpan.
//
// Login: fetch langsung ke Auth API dengan timeout, bukan
// supabase-js signInWithPassword. Alasan: di WebView (Wanna)
// lock navigator.locks supabase-js bisa menggantung tanpa error,
// UI diam di "Login...". Fetch langsung selalu selesai atau gagal
// dengan pesan persis, lalu sesi dipasang ke supabase-js untuk
// query + realtime. Publishable key (sb_publishable_..) dan legacy
// anon JWT dua-duanya diterima Auth API sebagai header apikey.

const $ = (id) => document.getElementById(id);
const CFG_KEY = "wanna-talk-config";
const DIVISIONS = ["Umum", "Desain", "Konten", "Riset", "Teknis", "Dev"];
const STATUS_LABEL = {
  online: "Online", working: "Sedang kerja", waiting: "Menunggu",
  done: "Selesai", offline: "Offline",
};
const AVATAR_COLORS = ["#7c3aed", "#db2777", "#0d9488", "#d97706", "#2563eb", "#059669"];
const PREVIEW = new URLSearchParams(location.search).get("preview");

// Tema HANYA dari Wanna, Talk tidak punya setting tema
// sendiri. App mengirim gaya x warna aktifnya (themeStyle 0-5,
// theme 0-9, indeks sama persis) lewat fragment/query tiap load
// dan tiap ganti tema; tanpa fragment, default Wanna hitam/merah.
const THEME_STYLES = [
  ["wanna", "Wanna Talk"], ["rounded", "Rounded"], ["glass", "Glass"],
  ["android", "Modern"], ["nebula", "Nebula"], ["muse", "Muse"],
];
const THEME_COLORS = [
  ["Hitam Merah", "#000000", "#e61b1b", "#ffffff", "#a8a8a8", "#141414", "#ffffff"],
  ["Putih", "#ffffff", "#e61b1b", "#111111", "#666666", "#f0f0f0", "#ffffff"],
  ["Kertas krem", "#f5efe0", "#c0392b", "#2b2118", "#66553f", "#ede3d0", "#ffffff"],
  ["Samudra biru", "#06283d", "#29b6f6", "#ffffff", "#9cc4d8", "#0b3a56", "#06283d"],
  ["Hutan hijau", "#0e2417", "#43a047", "#ffffff", "#a5c4ae", "#173a26", "#ffffff"],
  ["Unggu", "#1e1033", "#9c4dff", "#ffffff", "#c3aee0", "#2c1a4a", "#ffffff"],
  ["Pink", "#2b0f1e", "#ff5c9e", "#ffffff", "#e0aec4", "#3d1830", "#2b0f1e"],
  ["Kuning", "#fff8e1", "#f9a825", "#2b2118", "#6e5f45", "#fff0c2", "#1a1a1a"],
  ["Abu", "#1c1c1e", "#9e9e9e", "#ffffff", "#b0b0b0", "#2c2c2e", "#111111"],
  ["Ikuti sistem", "#000000", "#e61b1b", "#ffffff", "#a8a8a8", "#141414", "#ffffff"],
];
let theme = { style: 0, color: 0 };
function themeIndex(value, list, names) {
  if (value == null || value === "") return null;
  const n = Number(value);
  if (Number.isInteger(n) && n >= 0 && n < list.length) return n;
  const v = String(value).toLowerCase().replace(/[\s_-]+/g, "");
  const i = names.findIndex((name) =>
    name.toLowerCase().replace(/[\s_-]+/g, "") === v);
  return i >= 0 ? i : null;
}
function applyTheme() {
  const [styleKey] = THEME_STYLES[theme.style] || THEME_STYLES[0];
  document.documentElement.dataset.style = styleKey;
  let c = THEME_COLORS[theme.color] || THEME_COLORS[0];
  if (theme.color === 9 && matchMedia("(prefers-color-scheme: light)").matches) {
    c = THEME_COLORS[1];
  }
  // Tema Muse (gaya ke-6, ACC 2026-12-15): paletnya dari UI Muse,
  // bukan sumbu warna — terang #fcfcfc/aksen #0088ff, gelap #181819/
  // aksen #4b93ff. Terang/gelap ikut warna yang dipilih (luminansi
  // bg efektifnya, sesudah penanganan "Ikuti sistem" di atas),
  // jadi Muse + Putih = terang, Muse + Hitam Merah = gelap.
  // on-accent/accent-ink dihitung dari aksen Muse seperti biasa.
  if (theme.style === 5) {
    const mn = parseInt(c[1].slice(1), 16);
    const mLum = 0.299 * (mn >> 16 & 255) + 0.587 * (mn >> 8 & 255) + 0.114 * (mn & 255);
    c = mLum > 128
      ? ["Muse", "#fcfcfc", "#0088ff", "#111112", "#5c5e62", "#ffffff", "#111111"]
      : ["Muse", "#181819", "#4b93ff", "#fcfcfc", "#8e9196", "#17171a", "#ffffff"];
  }
  const root = document.documentElement.style;
  const [, bg, accent, text, muted, surface, onAccent] = c;
  root.setProperty("--bg", bg); root.setProperty("--accent", accent);
  root.setProperty("--text", text); root.setProperty("--muted", muted);
  root.setProperty("--surface", surface);
  // on-accent sama native onAccent(): hitam/putih yang kontrasnya
  // lebih tinggi di atas aksen (bukan ambang luminansi lama).
  // accent-ink: aksen sebagai tinta di latar tema; aksen terang
  // di tema terang (Kuning) dicampur warna teks supaya terbaca.
  const relLum = (hex) => {
    const n = parseInt(hex.slice(1), 16);
    const ch = [n >> 16 & 255, n >> 8 & 255, n & 255]
      .map((v) => { v /= 255; return v <= 0.03928 ? v / 12.92
        : Math.pow((v + 0.055) / 1.055, 2.4); });
    return 0.2126 * ch[0] + 0.7152 * ch[1] + 0.0722 * ch[2];
  };
  // On-accent dihitung dari aksen yang digelapkan gradien (x0.92),
  // bukan aksen polos: Unggu polos cuma 4.08 buat teks di tombol.
  const aLum = relLum(accent) * 0.82;
  root.setProperty("--on-accent",
    (aLum + 0.05) / 0.05 > 1.05 / (aLum + 0.05) ? "#1a1a1a" : "#ffffff");
  const bLum = relLum(bg);
  const aCr = (Math.max(aLum, bLum) + 0.05)
    / (Math.min(aLum, bLum) + 0.05);
  root.setProperty("--accent-ink", aCr >= 3 ? accent
    : `color-mix(in srgb, ${accent} 50%, ${text})`);
  // Nebula satu palet: diturunkan dari bg+accent tema, bukan ungu/teal tetap.
  const bn2 = parseInt(bg.slice(1), 16);
  const br = bn2 >> 16 & 255, bgc = bn2 >> 8 & 255, bb = bn2 & 255;
  const blum = 0.299 * br + 0.587 * bgc + 0.114 * bb;
  const mix = blum > 128 ? 0.38 : 0.72;
  const blend = (tr, tg, tb) => {
    const ch = (a, b) => Math.round(a + (b - a) * mix);
    return `rgb(${ch(br, tr)},${ch(bgc, tg)},${ch(bb, tb)})`;
  };
  // Terang = pastel tipis, gelap = pekat. Campuran sama di tema
  // terang bikin Nebula Putih/Merah jadi pink jenuh sekujur layar.
  const light = blum > 128;
  root.setProperty("--nebula-from",
    `color-mix(in srgb, ${bg} ${light ? 93 : 82}%, ${accent})`);
  root.setProperty("--nebula-to",
    `color-mix(in srgb, ${surface} ${light ? 95 : 88}%, ${accent})`);
  const n = parseInt(bg.slice(1), 16);
  const lum = (0.2126 * (n >> 16 & 255) + 0.7152 * (n >> 8 & 255)
    + 0.0722 * (n & 255)) / 255;
  root.colorScheme = lum > 0.5 ? "light" : "dark";
  // Tone untuk ikon brand monokrom (glyph ChatGPT hitam dibalik
  // jadi putih di tema gelap lewat CSS, bukan file kedua).
  document.documentElement.dataset.tone = lum > 0.5 ? "light" : "dark";
}
function readFragmentTheme() {
  // Tema dari app: query ?style=&color= atau fragment #style=&color=
  // (juga menerima themeStyle/theme, termasuk di dalam fragment
  // config base64), menang atas simpanan lokal. Dipakai saat load
  // dan tiap hashchange: app mengganti tema dengan navigate ke URL
  // yang sama beda fragment, itu tidak reload halaman.
  const q = new URLSearchParams(location.search);
  const f = new URLSearchParams(location.hash.slice(1));
  let style = themeIndex(q.get("style") ?? f.get("style") ?? f.get("themeStyle"),
    THEME_STYLES, THEME_STYLES.map(([k, label]) => label));
  let color = themeIndex(q.get("color") ?? f.get("color") ?? f.get("theme"),
    THEME_COLORS, THEME_COLORS.map(([name]) => name));
  const b64 = location.hash.match(/#wanna-talk-config=([A-Za-z0-9_-]+)/);
  if (b64 && (style == null || color == null)) {
    try {
      const j = JSON.parse(atob(b64[1].replace(/-/g, "+").replace(/_/g, "/")));
      if (style == null) style = themeIndex(j.themeStyle ?? j.style,
        THEME_STYLES, THEME_STYLES.map(([, label]) => label));
      if (color == null) color = themeIndex(j.theme ?? j.color,
        THEME_COLORS, THEME_COLORS.map(([name]) => name));
    } catch {}
  }
  if (style != null) theme.style = style;
  if (color != null) theme.color = color;
  return style != null || color != null;
}
function initTheme() {
  // Bersihkan simpanan tema lama dari picker yang sudah dicabut,
  // supaya tidak ada sisa yang menimpa tema app.
  try { localStorage.removeItem("wanna-talk-theme"); } catch {}
  readFragmentTheme();
  matchMedia("(prefers-color-scheme: light)")
    .addEventListener("change", applyTheme);
  // Autosync live: ganti tema di Wanna menavigate tab Talk
  // ke fragment tema baru tanpa reload; tangkap dan terapkan.
  // Fragment config sekalian diproses supaya config baru masuk.
  window.addEventListener("hashchange", () => {
    if (readFragmentTheme()) applyTheme();
    applyFragmentConfig();
    // Avatar autosync dari app bisa datang kapan saja lewat fragment.
    if (room && members.length) {
      syncPendingAvatars().then(() => {
        renderMembers(); renderTimeline();
        if ($("settingsDialog").open) renderManageList();
      });
    }
  });
  applyTheme();
}

let cfg = loadCfg();
let supabase = null;
let user = null;
let rooms = [];
let dashOpen = false; // dashboard terbuka (bukan ruang)
let room = null;
let members = [];
let messages = [];
let channel = null;
let replyTo = null;
let pendingFiles = [];
let threadRoot = null;
let threadPendingFiles = [];
let unread = 0;
let targetValue = "all";
let kindValue = "message";
let agentDivision = "Umum";
let editingMember = null;
let contactMemberId = null; // member di popout kontak terbuka
let prevInviteStatus = {}; // deteksi undangan diterima -> notice tengah
let localNotices = []; // fallback notice lokal per ruang (SQL belum jalan)
let editDivision = "Umum";
// Avatar terdeteksi di Wanna, dikirim app lewat fragment
// (avatarFor + avatarUrl, atau avatars {Nama: url} di config).
// Diterapkan ke anggota yang cocok setelah ruang dimuat.
let pendingAvatarSync = {};

// Badge judul "(n)" supaya shell Wanna bisa memunculkan
// pop-out + dot notifikasi untuk tab Talk, sama seperti agent lain.
function setUnread(n) {
  unread = n;
  document.title = (n > 0 ? `(${n}) ` : "") + "Wanna · Ruang Agent";
}
window.addEventListener("focus", () => setUnread(0));
document.addEventListener("visibilitychange", () => {
  if (!document.hidden) setUnread(0);
});

function loadCfg() {
  try { return JSON.parse(localStorage.getItem(CFG_KEY)) || {}; }
  catch { return {}; }
}
function saveCfg() { localStorage.setItem(CFG_KEY, JSON.stringify(cfg)); }

function applyFragmentConfig() {
  if (!location.hash || location.hash.length < 2) return;
  const b64 = location.hash.match(/#wanna-talk-config=([A-Za-z0-9_-]+)/);
  if (b64) {
    history.replaceState(null, "", location.pathname + location.search);
    try {
      const j = JSON.parse(atob(b64[1].replace(/-/g, "+").replace(/_/g, "/")));
      const u = (j.url || "").trim().replace(/\/$/, "");
      if (u && !/^https:\/\/.+\.supabase\.co$/.test(u)) { setupMsg("Link setup tidak valid."); return; }
      cfg = { url: u || cfg.url || "", anonKey: (j.anonKey || j.key || "").trim() || cfg.anonKey || "", displayName: cfg.displayName || "Pemilik", lastRoomId: cfg.lastRoomId || "" };
      saveCfg();
      const ts = themeIndex(j.themeStyle ?? j.style, THEME_STYLES,
        THEME_STYLES.map(([, label]) => label));
      const tc = themeIndex(j.theme ?? j.color, THEME_COLORS,
        THEME_COLORS.map(([name]) => name));
      if (j.avatars && typeof j.avatars === "object") {
        for (const [n, u] of Object.entries(j.avatars)) {
          if (typeof u === "string" && (/^https:\/\//.test(u)
              || /^data:image\/(png|jpeg|webp);base64,/.test(u))) {
            pendingAvatarSync[n] = u;
          }
        }
      }
      if (j.avatarFor && j.avatarUrl && /^https:\/\//.test(j.avatarUrl)) {
        pendingAvatarSync[j.avatarFor] = j.avatarUrl;
      }
      if (ts != null) theme.style = ts;
      if (tc != null) theme.color = tc;
      if (ts != null || tc != null) applyTheme();
    } catch { setupMsg("Link setup tidak valid."); }
    return;
  }
  const params = new URLSearchParams(location.hash.slice(1));
  const url = (params.get("url") || "").trim().replace(/\/$/, "");
  const anonKey = (params.get("key") || params.get("anonKey") || "").trim();
  const displayName = (params.get("name") || params.get("displayName") || "").trim();
  const avatarForName = (params.get("avatarFor") || "").trim();
  const avatarUrl = (params.get("avatarUrl") || "").trim();
  if (avatarForName && /^https:\/\//.test(avatarUrl)) {
    pendingAvatarSync[avatarForName] = avatarUrl;
  }
  const avatarsB64 = params.get("avatars") || "";
  if (avatarsB64) {
    try {
      const map = JSON.parse(atob(
        avatarsB64.replace(/-/g, "+").replace(/_/g, "/")));
      for (const [n, u] of Object.entries(map)) {
        if (typeof u === "string" && (/^https:\/\//.test(u)
            || /^data:image\/(png|jpeg|webp);base64,/.test(u))) {
          pendingAvatarSync[n] = u;
        }
      }
    } catch { /* avatar rusak: abaikan, Talk tetap jalan */ }
  }
  if (!url && !anonKey && !displayName && !avatarsB64) return;
  history.replaceState(null, "", location.pathname + location.search);
  if (url && !/^https:\/\/.+\.supabase\.co$/.test(url)) {
    setupMsg("Link setup tidak valid: url harus https://xxxx.supabase.co");
    return;
  }
  cfg = {
    url: url || cfg.url || "",
    anonKey: anonKey || cfg.anonKey || "",
    displayName: displayName || cfg.displayName || "Pemilik",
    lastRoomId: cfg.lastRoomId || "",
  };
  saveCfg();
}

function setupMsg(t, ok = false) {
  const n = $("setupMsg"); n.textContent = t || ""; n.classList.toggle("ok", ok);
}
function roomMsg(t) { $("roomMsg").textContent = t || ""; }

// Notice sistem tengah timeline (ala grup WhatsApp): kejadian ruang
// tampil sebagai pill kecil di tengah chat, bukan teks di bawah
// composer. Persisten sebagai baris messages kind='system' sesudah
// patch-system-notices.sql jalan; sebelum itu insert ditolak
// constraint kind, jadi fallback catat lokal per ruang
// (localStorage) supaya tetap di posisi kronologis sesudah reload
// di perangkat ini. Error beneran tetap lewat roomMsg/settingsMsg.
function noticeKey() { return "wanna-talk-notices-" + (room ? room.id : ""); }
function loadLocalNotices() {
  try { localNotices = JSON.parse(localStorage.getItem(noticeKey())) || []; }
  catch { localNotices = []; }
  if (!Array.isArray(localNotices)) localNotices = [];
}
function mergeNotices() {
  const ids = new Set(messages.map((m) => String(m.id)));
  for (const n of localNotices) {
    if (!ids.has(String(n.id))) messages.push(normalizeMessage({ ...n }));
  }
  messages.sort((a, b) =>
    String(a.created_at).localeCompare(String(b.created_at)) ||
    (Number(a.id) || 0) - (Number(b.id) || 0));
}
async function systemNotice(body) {
  if (!room || !body) return;
  // Cegah dobel (mis. dua perangkat terbuka mendeteksi gabung sama).
  const recent = messages.slice(-30).some((m) => m.kind === "system" &&
    m.body === body &&
    Date.now() - new Date(m.created_at).getTime() < 5 * 60000);
  if (recent) return;
  if (PREVIEW) {
    messages.push(normalizeMessage({
      id: "notice-" + Date.now(), kind: "system", sender: "Sistem",
      body, created_at: new Date().toISOString(),
    }));
    renderTimeline(isNearBottom($("timeline"), 120));
    return;
  }
  const me = myMember();
  const { data, error } = await supabase.from("messages").insert({
    room_id: room.id, member_id: me ? me.id : null,
    sender: cfg.displayName || "Pemilik", kind: "system",
    division: "Umum", target: "semua", body,
  }).select().single();
  if (!error && data) {
    if (!messages.some((m) => m.id === data.id)) {
      messages.push(normalizeMessage(data));
    }
    renderTimeline(isNearBottom($("timeline"), 120));
    return;
  }
  const n = {
    id: "notice-" + Date.now(), kind: "system", sender: "Sistem",
    body, created_at: new Date().toISOString(),
  };
  localNotices.push(n);
  localNotices = localNotices.slice(-100);
  try { localStorage.setItem(noticeKey(), JSON.stringify(localNotices)); }
  catch { /* storage penuh: notice tetap tampil sesi ini */ }
  messages.push(normalizeMessage({ ...n }));
  renderTimeline(isNearBottom($("timeline"), 120));
}
function el(tag, cls, text) {
  const n = document.createElement(tag);
  if (cls) n.className = cls;
  if (text != null) n.textContent = text;
  return n;
}
// Aksi member ikon saja (permintaan Pemilik 2026-12-08): semua path
// Lucide asli set 24 (pencil, key-round, power, trash-2, user-minus),
// bobot sama dengan ikon tombol Talk lain.
// Label lengkap tetap di title + aria-label (diterjemahkan theme-boot).
const ACTION_ICONS = {
  pencil: '<path d="M17 3a2.85 2.83 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z"/><path d="m15 5 4 4"/>',
  key: '<path d="m21 2-2 2m-7.61 7.61a5.5 5.5 0 1 1-7.778 7.778 5.5 5.5 0 0 1 7.777-7.777zm0 0L15.5 7.5m0 0 3 3L22 7l-3-3m-3.5 3.5L19 4"/>',
  power: '<path d="M12 2v10"/><path d="M18.4 6.6a9 9 0 1 1-12.77.04"/>',
  trash: '<path d="M3 6h18"/><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6"/><path d="M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"/><line x1="10" x2="10" y1="11" y2="17"/><line x1="14" x2="14" y1="11" y2="17"/>',
  // Lucide user-minus (set yang sama dengan key-round di atas).
  kick: '<circle cx="9" cy="7" r="4"/><path d="M2 21v-2a4 4 0 0 1 4-4h4"/><path d="M16 11h6"/>',
  chevron: '<path d="m9 18 6-6-6-6"/>',
  invite: '<path d="M2 21a8 8 0 0 1 13.292-6"/><circle cx="10" cy="8" r="5"/><path d="M19 16v6"/><path d="M22 19h-6"/>',
};
function iconBtn(icon, label, cls) {
  const b = el("button", "action-icon-btn" + (cls ? " " + cls : ""));
  b.type = "button";
  b.title = label;
  b.setAttribute("aria-label", label);
  b.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true">'
    + ACTION_ICONS[icon] + "</svg>";
  return b;
}
function relTime(iso) {
  if (!iso) return "belum pernah terlihat";
  const s = Math.max(0, (Date.now() - new Date(iso).getTime()) / 1000);
  if (s < 90) return "baru saja";
  if (s < 3600) return `${Math.round(s / 60)} mnt lalu`;
  if (s < 86400) return `${Math.round(s / 3600)} jam lalu`;
  return new Date(iso).toLocaleDateString("id-ID", { day: "numeric", month: "short" });
}
function clock(iso) {
  return new Date(iso).toLocaleTimeString("id-ID", { hour: "2-digit", minute: "2-digit" });
}
function presenceOf(m) {
  const fresh = m.last_seen_at && (Date.now() - new Date(m.last_seen_at)) < 3 * 60 * 1000;
  if (!fresh) return "offline";
  return m.status === "offline" ? "online" : m.status;
}
function myMember() {
  return members.find((m) => m.kind === "human" && m.name === cfg.displayName)
      || members.find((m) => m.kind === "human");
}
// Nama dinormalisasi (huruf kecil, tanpa spasi/tanda) supaya
// "GPT Wan", "gptwan", "ChatGPT" ketemu peta yang sama.
function normName(name) {
  return String(name || "").toLowerCase().replace(/[^a-z0-9]+/g, "");
}
// Ikon brand resmi nempel di folder Talk (brand-*.svg,
// path library Lobe Icons / Simple Icons, warna brand dibakar). Dipakai HANYA kalau
// avatar_url kosong/gagal muat: foto asli member selalu menang.
// Agent yang pakai Muse tanpa brand sendiri = ikon Muse, fallback terakhir.
const BRAND_AVATARS = {
  gemini: "gemini",
  gptwan: "chatgpt", chatgpt: "chatgpt", gpt: "chatgpt",
  dexter: "claude", claude: "claude", claudecode: "claude",
  crosswalk: "crosswalk",
  whatsapp: "whatsapp", wa: "whatsapp",
  grok: "grok", groq: "groq", openrouter: "openrouter",
  perplexity: "perplexity",
  wanna: "muse", muse: "muse",
};
// Ikon garis Lucide asli (set 24 yang sama dengan tombol Talk):
// user untuk pemilik tanpa foto, sisanya ikon ruang per kata kunci.
const LINE_ICONS = {
  user: '<path d="M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/>',
  code: '<path d="m16 18 6-6-6-6"/><path d="m8 6-6 6 6 6"/>',
  landmark: '<line x1="3" x2="21" y1="22" y2="22"/><line x1="6" x2="6" y1="18" y2="11"/><line x1="10" x2="10" y1="18" y2="11"/><line x1="14" x2="14" y1="18" y2="11"/><line x1="18" x2="18" y1="18" y2="11"/><polygon points="12 2 20 7 4 7"/>',
  users: '<path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/>',
  penTool: '<path d="m12 19 7-7 3 3-7 7-3-3z"/><path d="m18 13-1.5-7.5L2 2l3.5 14.5L13 18l5-5z"/><path d="m2 2 7.586 7.586"/><circle cx="11" cy="11" r="2"/>',
  clapperboard: '<path d="M20.2 6 3 11l-.9-2.4c-.3-1.1.3-2.2 1.3-2.5l13.5-4c1.1-.3 2.2.3 2.5 1.3Z"/><path d="m6.2 5.3 3.1 3.9"/><path d="m12.4 3.4 3.1 4"/><path d="M3 11h18v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z"/>',
  hash: '<line x1="4" x2="20" y1="9" y2="9"/><line x1="4" x2="20" y1="15" y2="15"/><line x1="10" x2="8" y1="3" y2="21"/><line x1="16" x2="14" y1="3" y2="21"/>',
  // 1.0.54: disalin verbatim dari shell frontend/icons.js (bukan
  // gambar tangan). Tidak ada kalender di library mana pun, jadi
  // "Pesan 7 hari" pakai layers (tumpukan), bukan kalender.
  talk: '<path d="M4 5h16v11H9l-5 4z"/><path d="M8 10.5h.01M12 10.5h.01M16 10.5h.01"/>',
  layers: '<path d="M12 3l9 5-9 5-9-5z"/><path d="M3 13l9 5 9-5"/>',
  bolt: '<path d="M13 2L4.5 13.5H11L9.5 22 19 10h-6.5z"/>',
  download: '<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" x2="12" y1="15" y2="3"/>',
};
function lineIconSvg(key) {
  return '<svg viewBox="0 0 24 24" aria-hidden="true">'
    + LINE_ICONS[key] + "</svg>";
}
function avatarFor(name, cls, url, kind) {
  const a = el("div", cls);
  a.setAttribute("aria-hidden", "true");
  const safeUrl = url && (/^https:\/\//.test(url) || /^data:image\//.test(url)
    || /^blob:/.test(url)) ? url : null;
  // Fallback tanpa foto: brand dikenal -> ikon brand di tile
  // netral; pemilik (human) -> ikon user; sisanya huruf tile
  // warna hash seperti sebelumnya.
  const fallback = () => {
    const brand = kind === "human" ? null : BRAND_AVATARS[normName(name)];
    if (brand) {
      a.classList.add("brand-avatar","brand-avatar-"+brand);
      a.style.background = "";
      const img = document.createElement("img");
      img.className = "brand-img brand-" + brand;
      img.src = "brand-" + brand + ".svg";
      img.alt = ""; img.loading = "lazy"; img.draggable = false;
      img.onerror = () => {
        img.remove();
        a.classList.remove("brand-avatar","brand-avatar-"+brand);
        letterTile();
      };
      a.append(img);
    } else if (kind === "human"
        || (kind !== "agent"
          && ["pemilik", "wanna"].includes(normName(name)))) {
      a.classList.add("user-avatar");
      a.style.background = "";
      a.innerHTML = lineIconSvg("user");
    } else {
      letterTile();
    }
  };
  const letterTile = () => {
    let h = 0;
    for (const c of name || "") h = (h * 31 + c.charCodeAt(0)) >>> 0;
    a.style.background = AVATAR_COLORS[h % AVATAR_COLORS.length];
    a.textContent = (name || "?").slice(0, 1).toUpperCase();
  };
  if (safeUrl) {
    const img = document.createElement("img");
    img.src = safeUrl; img.alt = ""; img.loading = "lazy";
    img.onerror = () => { img.remove(); fallback(); };
    a.append(img);
  } else {
    fallback();
  }
  return a;
}
// Ikon ruang: kata kunci nama ruang -> ikon library, bukan huruf.
// Tanpa kata kunci tetap ikon hash default ukuran sama.
function roomIconFor(name) {
  const n = String(name || "").toLowerCase();
  let key = "hash";
  if (/program|code|koding|dev\b|teknis|software/.test(n)) key = "code";
  else if (/alfa|history|sejarah|arsip|archive/.test(n)) key = "landmark";
  else if (/corps|team|tim\b|grup|group|komunitas/.test(n)) key = "users";
  else if (/desain|design|brand|visual/.test(n)) key = "penTool";
  else if (/konten|content|media|video|film/.test(n)) key = "clapperboard";
  const a = el("div", "room-avatar");
  a.setAttribute("aria-hidden", "true");
  a.innerHTML = lineIconSvg(key);
  return a;
}
function memberAvatarUrl(name) {
  const m = members.find((x) => x.name === name);
  return m ? m.avatar_url : null;
}
function memberKind(name) {
  const m = members.find((x) => x.name === name);
  return m ? m.kind : null;
}
function withTimeout(promise, ms, label) {
  return Promise.race([
    promise,
    new Promise((_, reject) =>
      setTimeout(() => reject(new Error(label)), ms)),
  ]);
}

// ---------------------------------------------------------------- koneksi
async function loadSupabaseLib() {
  // supabase-js 2.120.0 (UMD) terbundel lokal sebagai supabase.js
  // di folder yang sama, dimuat index.html sebelum app.js. Tanpa
  // CDN: CSP app (script-src 'self') menolak script luar, dan
  // login lokal tidak boleh bergantung ke jsdelivr.
  if (window.supabase && window.supabase.createClient) return window.supabase;
  await withTimeout(new Promise((resolve, reject) => {
    const s = document.createElement("script");
    s.src = "supabase.js";
    s.onload = resolve;
    s.onerror = () => reject(new Error("supabase.js lokal gagal dimuat."));
    document.head.append(s);
  }), 15000, "Library Supabase lokal tidak termuat dalam 15 detik.");
  if (!window.supabase || !window.supabase.createClient) {
    throw new Error("Library Supabase lokal tidak menyediakan createClient.");
  }
  return window.supabase;
}

async function connect() {
  if (!cfg.url || !cfg.anonKey) return false;
  if (supabase) return true;
  const { createClient } = await loadSupabaseLib();
  supabase = createClient(cfg.url.replace(/\/$/, ""), cfg.anonKey, {
    auth: {
      persistSession: true,
      autoRefreshToken: true,
      detectSessionInUrl: false,
      // Matikan navigator.locks: di WebView lock ini bisa
      // menggantung selamanya dan login tidak pernah selesai.
      lock: async (_name, _timeout, fn) => fn(),
    },
  });
  $("connState").textContent = "terhubung ke Supabase kamu";
  return true;
}

// ---------------------------------------------------------------- sesi login
// Upload gagal RLS (2026-12-15): token akses kedaluwarsa (1 jam) +
// refresh token terotasi (akun sama dipakai Qt laptop + APK tablet)
// bikin sesi hilang diam-diam — upload jalan cuma dengan anon key
// lalu policy `for insert to authenticated` menolak. Guard ini
// mengecek sesi SEBELUM tiap upload storage, supaya gagalnya
// jelas ("login lagi") bukan pesan RLS yang menyesatkan. Alur
// login + policy tidak diubah; anon tidak dilonggarkan.
const SESSION_EXPIRED_MSG = "Sesi login habis — login lagi.";
const UPLOAD_BTNS = ["roomCoverUploadBtn", "roomAvatarUploadBtn", "editAvatarUploadBtn"];
function markSessionExpired() {
  const b = $("sessionBanner");
  if (b) b.hidden = false;
  for (const id of UPLOAD_BTNS) { const n = $(id); if (n) n.disabled = true; }
  $("connState").textContent = SESSION_EXPIRED_MSG;
}
function clearSessionExpired() {
  const b = $("sessionBanner");
  if (b) b.hidden = true;
  for (const id of UPLOAD_BTNS) { const n = $(id); if (n) n.disabled = false; }
  if (room) $("connState").textContent = "realtime aktif · " + room.name;
}
async function ensureSession() {
  // true = sesi valid (sudah di-refresh sekali kalau hampir habis).
  // false = tidak ada sesi / refresh gagal: penelepon JANGAN upload.
  if (PREVIEW || !supabase) return true;
  try {
    const { data } = await supabase.auth.getSession();
    if (!data.session) { markSessionExpired(); return false; }
    const expMs = (data.session.expires_at || 0) * 1000;
    if (expMs && expMs - Date.now() < 60000) {
      const { data: r, error } = await supabase.auth.refreshSession();
      if (error || !r.session) { markSessionExpired(); return false; }
    }
    clearSessionExpired();
    return true;
  } catch {
    markSessionExpired();
    return false;
  }
}

function renderSetupState() {
  const connected = Boolean(cfg.url && cfg.anonKey);
  $("connectDone").hidden = !connected;
  $("connectForm").hidden = connected;
  if (connected) $("connectDoneUrl").textContent = cfg.url;
  const steps = $("stepsBar").children;
  steps[0].className = connected ? "done" : "active";
  steps[0].querySelector(".step-num").textContent = connected ? "✓" : "1";
  steps[1].className = connected ? "active" : "";
  steps[2].className = "";
  if (connected) $("loginEmail").focus({ preventScroll: true });
}

$("cfgUrl").value = cfg.url || "";
$("cfgKey").value = cfg.anonKey || "";
$("cfgName").value = cfg.displayName || "";

$("connectForm").onsubmit = (e) => {
  e.preventDefault();
  cfg = {
    url: $("cfgUrl").value.trim().replace(/\/$/, ""),
    anonKey: $("cfgKey").value.trim(),
    displayName: $("cfgName").value.trim() || "Pemilik",
  };
  if (!/^https:\/\/.+\.supabase\.co$/.test(cfg.url)) {
    setupMsg("Project URL harus bentuk https://xxxx.supabase.co"); return;
  }
  if (!cfg.anonKey) { setupMsg("Anon public key belum diisi."); return; }
  if (/service_role|sb_secret_/.test(cfg.anonKey)) {
    setupMsg("Itu service_role/secret key. Pakai anon public / publishable key."); return;
  }
  saveCfg();
  supabase = null;
  renderSetupState();
  setupMsg("Koneksi tersimpan. Sekarang login pemilik.", true);
};
$("editCfgBtn").onclick = () => {
  $("connectDone").hidden = true;
  $("connectForm").hidden = false;
  $("cfgUrl").focus();
};

// Login fetch langsung + timeout: selalu selesai atau error persis.
$("loginForm").onsubmit = async (e) => {
  e.preventDefault();
  if (!cfg.url || !cfg.anonKey) {
    setupMsg("Sambungkan Supabase dulu (langkah 1)."); return;
  }
  const email = $("loginEmail").value.trim();
  const password = $("loginPassword").value;
  if (!email || !password) { setupMsg("Email dan password belum lengkap."); return; }
  const btn = $("loginBtn");
  btn.disabled = true;
  btn.textContent = "Login…";
  setupMsg("");
  try {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), 15000);
    let res;
    try {
      res = await fetch(cfg.url.replace(/\/$/, "") + "/auth/v1/token?grant_type=password", {
        method: "POST",
        headers: { "Content-Type": "application/json", apikey: cfg.anonKey },
        body: JSON.stringify({ email, password }),
        signal: ctrl.signal,
      });
    } catch (err) {
      throw new Error(err.name === "AbortError"
        ? "Login timeout 15 detik, server Supabase tidak menjawab. Cek Project URL dan koneksi, lalu coba lagi."
        : "Login gagal terkirim: " + err.message);
    } finally { clearTimeout(timer); }
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      const detail = data.error_description || data.msg || data.message ||
        data.error || ("HTTP " + res.status);
      throw new Error("Login gagal: " + detail);
    }
    if (!data.access_token || !data.refresh_token) {
      throw new Error("Login gagal: respons server tidak membawa sesi.");
    }
    await connect();
    const { error } = await withTimeout(
      supabase.auth.setSession({
        access_token: data.access_token,
        refresh_token: data.refresh_token,
      }),
      10000, "Sesi login tidak terpasang dalam 10 detik. Coba login lagi.");
    if (error) throw new Error("Login gagal: " + error.message);
    user = data.user;
    setupMsg("Login berhasil.", true);
    clearSessionExpired(); // login lagi = banner hilang, tombol upload hidup
    await enterRooms();
  } catch (err) {
    setupMsg(err.message || String(err));
  } finally {
    btn.disabled = false;
    btn.textContent = "Login";
  }
};

$("logoutBtn").onclick = async () => {
  if (channel && supabase) await supabase.removeChannel(channel);
  if (supabase) await supabase.auth.signOut().catch(() => {});
  location.reload();
};

// ---------------------------------------------------------------- ruang
function showView(name) {
  $("setupView").hidden = name !== "setup";
  $("emptyRoomView").hidden = name !== "empty";
  // Dashboard: roomView (rail) tetap kelihatan, kolom chat diganti
  // dashboard. "room" = chat biasa, "dashboard" = view dashboard.
  $("roomView").hidden = name !== "room" && name !== "dashboard";
  $("dashboardView").hidden = name !== "dashboard";
  $("chatView").hidden = name !== "room";
  $("logoutBtn").hidden = name === "setup";
  $("ownStatusWrap").hidden = name !== "room";
}

async function enterRooms() {
  const { data, error } = await supabase.from("rooms")
    .select("*").order("created_at", { ascending: true });
  if (error) { setupMsg("Login berhasil, tapi ruang gagal dimuat: " + error.message); return; }
  rooms = data;
  if (!rooms.length) { showView("empty"); $("firstRoomName").focus(); return; }
  showView("room");
  renderRoomList();
  // Ruang yang dibuka: terakhir dipakai; kalau belum ada / sudah
  // hilang, ruang dengan agent terbanyak. JANGAN rooms[0]: ruang
  // kosong lama (sisa percobaan) bisa jadi yang tertua, lalu Talk
  // kelihatan seperti agent-nya tidak tersimpan padahal agent ada
  // di ruang lain.
  let pick = rooms.find((r) => r.id === cfg.lastRoomId);
  if (!pick) {
    const { data: ms } = await supabase.from("members")
      .select("room_id,kind").eq("kind", "agent");
    const count = {};
    for (const m of ms || []) count[m.room_id] = (count[m.room_id] || 0) + 1;
    pick = [...rooms].sort((a, b) =>
      (count[b.id] || 0) - (count[a.id] || 0))[0];
  }
  await openRoom(pick.id);
}

// ---------------------------------------------------------------- Dev room (§§1–6, spek dev-room-spec.md)
// Ruang Dev = ruang biasa + kind='dev' + project {name, repo_url, local_path?, team?}.
// Satu ruang Dev = satu proyek. Proyek awal: Oasis (diputuskan 2026-12-17).
// Peran: Reviewer + Developer + Tester; lineup JAY = Developer,
// ALLFAA = Tester, GPT Wan + Dexter = Reviewer, Wanna = tuan rumah + runner.
// (Generik 2026-12-17 18:49 WIB: tim dibaca dari anggota room berdivisi
// Dev — devTeamMembers() di bawah — bukan konstanta hardcode.)
// Pembeda diff/terminal/task adalah card.dev — BUKAN messages.kind
// (kind live = jenis pengirim; talk_post v2 meng-hardcode 'agent').
const DEV_TASK_TEMPLATES = [
  { label: "Review kode", text: "Tolong tinjau fungsi di " },
  { label: "Perbaiki bug", text: "Perbaiki bug: " },
  { label: "Jalankan test", text: "Jalankan test lalu laporkan hasilnya." },
];
function isDevRoom(r) { return !!r && r.kind === "dev"; }
function devProject(r) {
  if (!r || !r.project) return null;
  if (typeof r.project === "string") {
    try { return JSON.parse(r.project); } catch { return null; }
  }
  return r.project;
}
// Anggota tim Dev di ruang ini (divisi Dev, aktif, belum di-kick).
function devTeamMembers() {
  return members.filter((m) => m.is_active && m.division === "Dev" && m.invite_status !== "kicked");
}
// Ruang yang pesannya sedang dimuat — badge tugas aktif hanya dihitung
// kalau pesan itu memang milik ruang terbuka (lihat devTaskCount).
let messagesRoomId = null;
// Tugas aktif di ruang terbuka, dihitung dari pesan yang SUDAH dimuat
// (tanpa query baru — hemat egress; badge ruang lain tidak dihitung,
// karena pesannya tidak dimuat — butuh RPC baru, di luar §5).
function devTaskCount() {
  if (!room || !isDevRoom(room) || messagesRoomId !== room.id) return 0;
  let n = 0;
  for (const m of messages) {
    if (m.card && m.card.dev === "task" && m.card.state !== "done") n++;
  }
  return n;
}
// Perbarui badge tugas aktif ruang terbuka tanpa membangun ulang
// daftar ruang (dipanggil tiap pesan task masuk / renderTimeline).
function updateDevBadge() {
  if (!room || !isDevRoom(room)) return;
  const btn = document.querySelector(`#roomList [data-room-id="${room.id}"]`);
  if (!btn) return;
  btn.querySelector(".dev-task-badge")?.remove();
  const n = devTaskCount();
  if (n > 0) btn.append(el("span", "dev-task-badge", String(n)));
}

async function createRoom(name, opts = {}) {
  // Nama sama = ruang yang sama, pakai lagi. Tanpa ini tiap
  // "buat ruang" melahirkan ruang kosong baru dan agent di ruang
  // lama kelihatan hilang.
  const existing = rooms.find((r) =>
    r.name.trim().toLowerCase() === name.trim().toLowerCase());
  if (existing) { showView("room"); renderRoomList(); await openRoom(existing.id); return existing; }
  // Ruang Dev wajib punya proyek (§2): nama + repo_url, local_path opsional.
  // Baris insert hanya membawa kind/project untuk ruang Dev — ruang chat
  // tetap insert {name} seperti dulu, supaya buat ruang tetap jalan
  // sebelum patch-dev-room.sql dijalankan (kolom belum ada = insert gagal).
  const kind = opts.kind === "dev" ? "dev" : "chat";
  const row = { name };
  if (kind === "dev") {
    const p = opts.project || {};
    const pname = String(p.name || "").trim();
    const repo = String(p.repo_url || "").trim();
    if (!pname || !repo) throw new Error("Ruang Dev butuh nama proyek + URL repo.");
    row.kind = "dev";
    row.project = { name: pname, repo_url: repo };
    if (String(p.local_path || "").trim()) row.project.local_path = String(p.local_path).trim();
  }
  const { data, error } = await supabase.from("rooms")
    .insert(row).select().single();
  if (error) throw new Error("Gagal buat ruang: " + error.message);
  const { error: mErr } = await supabase.from("members").insert({
    room_id: data.id, name: cfg.displayName || "Pemilik", kind: "human",
    division: "Umum", role: "Pemilik ruang", status: "online",
    last_seen_at: new Date().toISOString(),
  });
  if (mErr) roomMsg("Ruang jadi, anggota pemilik gagal: " + mErr.message);
  rooms.push(data);
  showView("room");
  renderRoomList();
  await openRoom(data.id);
  return data;
}

$("firstRoomForm").onsubmit = async (e) => {
  e.preventDefault();
  const name = $("firstRoomName").value.trim();
  if (!name) { $("emptyRoomMsg").textContent = "Nama ruang belum diisi."; return; }
  const btn = $("createFirstRoomBtn");
  btn.disabled = true; btn.textContent = "Membuat ruang…";
  try { await createRoom(name); }
  catch (err) { $("emptyRoomMsg").textContent = err.message; }
  finally { btn.disabled = false; btn.textContent = "Buat ruang"; }
};

function renderRoomList() {
  const wrap = $("roomList");
  $("dashBtn")?.classList.toggle("active", dashOpen);
  const makeItem = (r) => {
    const b = el("button", "room-item" + (room && !dashOpen && r.id === room.id ? " active" : ""));
    b.type = "button";
    b.dataset.roomId = r.id;
    // 1.0.51: ruang yang punya foto profil menampilkan fotonya,
    // bukan ikon huruf.
    if (r.avatar_url) {
      const im = document.createElement("img");
      im.className = "room-avatar"; im.src = r.avatar_url; im.alt = "";
      b.append(im, el("span", null, r.name));
    } else {
      b.append(roomIconFor(r.name), el("span", null, r.name));
    }
    // Badge tugas aktif — hanya ruang yang sedang dibuka: pesannya
    // sudah dimuat, tanpa query baru (lihat devTaskCount).
    if (isDevRoom(r) && room && r.id === room.id) {
      const n = devTaskCount();
      if (n > 0) b.append(el("span", "dev-task-badge", String(n)));
    }
    b.onclick = () => openRoom(r.id);
    return b;
  };
  // Ruang Dev dikelompokkan di bawah label "Dev" (§1); sisanya datar
  // seperti dulu, masing-masing urut created_at.
  const kids = [];
  const devs = rooms.filter((r) => isDevRoom(r));
  if (devs.length) {
    kids.push(el("div", "dev-section-label", "Dev"));
    for (const r of devs) kids.push(makeItem(r));
  }
  for (const r of rooms.filter((r) => !isDevRoom(r))) kids.push(makeItem(r));
  wrap.replaceChildren(...kids);
}

// Tampilan ruang (1.0.51): cover banner + foto profil ruang +
// deskripsi di header. Kosong = hidden, jadi ruang lama tampil
// seperti biasa. Kolom baru (description/avatar_url/cover_url)
// dibaca dari rooms.* — enterRooms pakai select("*"), jadi begitu
// migrasinya jalan, nilainya langsung ada; sebelum itu undefined
// dan header tetap seperti lama (tidak crash).
function renderRoomHeader(src) {
  const r = src || room;
  if (!r) return;
  const cover = $("roomCover");
  if (cover) {
    if (r.cover_url) {
      cover.style.backgroundImage = "url(" + JSON.stringify(r.cover_url) + ")";
      cover.hidden = false;
    } else {
      cover.style.backgroundImage = "";
      cover.hidden = true;
    }
  }
  const av = $("roomAvatar");
  if (av) {
    if (r.avatar_url) { av.src = r.avatar_url; av.hidden = false; }
    else { av.removeAttribute("src"); av.hidden = true; }
  }
  const desc = $("roomDesc");
  if (desc) {
    desc.textContent = r.description || "";
    desc.hidden = !r.description;
  }
}

function syncDevFields() {
  const kind = $("newRoomKind") ? $("newRoomKind").value : "chat";
  if ($("devProjectFields")) $("devProjectFields").hidden = kind !== "dev";
}
if ($("newRoomKind")) $("newRoomKind").onchange = syncDevFields;
$("newRoomBtn").onclick = () => { $("roomDialogMsg").textContent = ""; $("roomDialog").showModal(); syncDevFields(); $("newRoomName").focus(); };
$("createRoomBtn").onclick = async () => {
  const name = $("newRoomName").value.trim();
  if (!name) { $("roomDialogMsg").textContent = "Nama ruang belum diisi."; return; }
  const kind = $("newRoomKind") ? $("newRoomKind").value : "chat";
  const opts = { kind };
  if (kind === "dev") {
    opts.project = {
      name: $("newProjectName") ? $("newProjectName").value.trim() : "",
      repo_url: $("newProjectRepo") ? $("newProjectRepo").value.trim() : "",
      local_path: $("newProjectPath") ? $("newProjectPath").value.trim() : "",
    };
  }
  try {
    await createRoom(name, opts);
    $("newRoomName").value = "";
    if ($("newProjectName")) $("newProjectName").value = "";
    if ($("newProjectRepo")) $("newProjectRepo").value = "";
    if ($("newProjectPath")) $("newProjectPath").value = "";
    $("roomDialog").close();
  } catch (err) { $("roomDialogMsg").textContent = err.message; }
};

async function openRoom(roomId) {
  room = rooms.find((r) => r.id === roomId);
  if (!room) return;
  dashOpen = false;
  // 1.0.54: balik ke view chat — tanpa ini klik ruangan sesudah
  // dashboard tidak mengembalikan chatView (showView "dashboard"
  // menyembunyikannya, openRoom tidak pernah memanggil showView).
  showView("room");
  cfg.lastRoomId = room.id; saveCfg();
  renderRoomList();
  $("roomTitle").textContent = room.name;
  renderRoomHeader();
  devTab = "chat";
  artifacts = []; activeArtifact = null; activeArtifactId = null;
  artifactDirty = false; artifactEditBase = 0;
  renderDevHeader();
  replyTo = null; $("replyBar").hidden = true;
  pendingFiles = []; renderPending(); closeThread();
  // Agent itu global: pastikan ruang ini berisi agent yang sudah
  // ada (ruang kosong lama diisi aktif, yang belum masuk diundang).
  // Token sama, tidak pernah bikin agent/token baru per ruang.
  // Gagal diam-diam kalau patch-global-agents.sql belum dijalankan.
  if (!PREVIEW) {
    try { await supabase.rpc("talk_ensure_room_agents", { p_room_id: room.id }); }
    catch { /* patch belum jalan */ }
  }
  await Promise.all([loadMembers(), loadMessages()]);
  subscribe();
}

// ---------------------------------------------------------------- dashboard
// Satu view Dashboard: aktivitas Talk (live dari Supabase, tanpa RPC
// baru) + status project (tabel project_status; migrasi
// patch-project-status.sql). Semua query tahan gagal per bagian:
// satu bagian gagal -> tampil "-" / pesan kecil, dashboard tetap
// tampil. Buka lewat entri Dashboard di rail (bukan ruang).
let dashLoading = false;

async function openDashboard() {
  dashOpen = true;
  closeThread();
  showView("dashboard");
  renderRoomList();
  await renderDashboard();
}

async function renderDashboard() {
  if (dashLoading) return;
  dashLoading = true;
  const msg = $("dashMsg");
  if (msg) msg.textContent = "";
  try { await dashLoadActivity(); }
  catch (e) { if (msg) msg.textContent = "Aktivitas gagal dimuat: " + (e && e.message ? e.message : e); }
  try { await dashLoadProjects(); }
  catch (e) { /* dashLoadProjects menampilkan pesannya sendiri */ }
  dashLoading = false;
}

function dashDayStartISO() {
  const d = new Date();
  d.setHours(0, 0, 0, 0);
  return d.toISOString();
}

function dashWeekStartISO() {
  return new Date(Date.now() - 7 * 24 * 3600 * 1000).toISOString();
}

function dashNum(v) {
  return v == null ? "–" : String(v);
}

async function dashLoadActivity() {
  const cards = $("dashCards");
  const leader = $("dashLeader");
  const recent = $("dashRecent");
  if (!supabase || PREVIEW) {
    if (cards) cards.replaceChildren(el("p", "muted", "Mode preview — aktivitas tidak dimuat."));
    return;
  }
  if (!rooms.length) {
    if (cards) cards.replaceChildren(el("p", "muted", "Belum ada ruang."));
    return;
  }
  const dayISO = dashDayStartISO();
  const weekISO = dashWeekStartISO();
  const perRoom = rooms.map((r) => ({ room: r, today: null, week: null, online: 0, total: 0, last: null }));
  const byId = Object.fromEntries(perRoom.map((x) => [x.room.id, x]));
  for (const x of perRoom) {
    try {
      const t = await supabase.from("messages").select("id", { count: "exact", head: true })
        .eq("room_id", x.room.id).gte("created_at", dayISO);
      if (!t.error && typeof t.count === "number") x.today = t.count;
    } catch { /* hitung gagal -> tetap "-" */ }
    try {
      const w = await supabase.from("messages").select("id", { count: "exact", head: true })
        .eq("room_id", x.room.id).gte("created_at", weekISO);
      if (!w.error && typeof w.count === "number") x.week = w.count;
    } catch { /* hitung gagal -> tetap "-" */ }
    try {
      const l = await supabase.from("messages").select("*")
        .eq("room_id", x.room.id).order("created_at", { ascending: false }).limit(1).maybeSingle();
      if (!l.error && l.data) x.last = normalizeMessage(l.data);
    } catch { /* pesan terakhir gagal -> tetap "-" */ }
  }
  try {
    const { data, error } = await supabase.from("members")
      .select("room_id,last_seen_at,is_active").in("room_id", rooms.map((r) => r.id));
    if (!error) {
      for (const m of data || []) {
        const x = byId[m.room_id];
        if (!x) continue;
        x.total++;
        if (m.is_active !== false && m.last_seen_at &&
            Date.now() - new Date(m.last_seen_at).getTime() < 3 * 60 * 1000) x.online++;
      }
    }
  } catch { /* online/total tetap 0 */ }
  // Kartu stat.
  const sum = (k) => perRoom.reduce((a, x) => a + (typeof x[k] === "number" ? x[k] : 0), 0);
  const anyToday = perRoom.some((x) => typeof x.today === "number");
  const anyWeek = perRoom.some((x) => typeof x.week === "number");
  const onlineNow = perRoom.reduce((a, x) => a + x.online, 0);
  const totalMembers = perRoom.reduce((a, x) => a + x.total, 0);
  const top = [...perRoom].sort((a, b) => (b.week || 0) - (a.week || 0))[0];
  // 1.0.55 (rombak ala dashboard Multi Account): 5 kartu stat —
  // tile ikon kiri-atas + pill kanan-atas, label kecil kapital,
  // angka besar, sub kecil. Ikon dari LINE_ICONS (disalin verbatim
  // dari library, bukan gambar tangan). "Ruang paling aktif" tidak
  // lagi jadi kartu — kelihatan dari bar sebaran di bawah.
  const activeRooms = perRoom.filter((x) => (x.week || 0) > 0).length;
  const card = (icon, label, value, sub, pill) => {
    const d = el("div", "dash-card");
    const top = el("div", "dash-card-top");
    const ico = el("span", "dash-card-ico");
    ico.setAttribute("aria-hidden", "true");
    ico.innerHTML = lineIconSvg(icon);
    top.append(ico);
    if (pill) top.append(el("span", "dash-pill", pill));
    const body = el("div", "dash-card-body");
    body.append(el("span", "dash-card-label", label), el("b", null, value));
    if (sub) body.append(el("small", null, sub));
    d.append(top, body);
    return d;
  };
  $("dashMeta").textContent = perRoom.length + " ruang · " + totalMembers +
    " anggota · " + (anyWeek ? sum("week") : "–") + " pesan 7 hari" +
    (top && (top.week || 0) > 0 ? " · teraktif: " + top.room.name : "");
  cards.replaceChildren(
    card("talk", "Pesan hari ini", anyToday ? String(sum("today")) : "–", "semua ruang", "hari ini"),
    card("layers", "Pesan 7 hari", anyWeek ? String(sum("week")) : "–", "semua ruang", "7 hari"),
    card("users", "Anggota online", String(onlineNow), "dari " + totalMembers + " anggota", onlineNow + "/" + totalMembers),
    card("user", "Total anggota", String(totalMembers), "di " + perRoom.length + " ruang", "anggota"),
    card("hash", "Ruang aktif", String(activeRooms), "dari " + perRoom.length + " ruang", activeRooms + "/" + perRoom.length),
  );
  // Sebaran pesan per ruang (1.0.55): bar distribusi menggantikan
  // tabel per-room — label kiri, bar tengah (lebar relatif ke room
  // tersibuk), jumlah kanan + sub "N hari ini". Urut tersibuk dulu.
  // Query data sama seperti tabel lama; cuma tampilannya yang ganti.
  const dist = $("dashDist");
  const maxWeek = Math.max(1, ...perRoom.map((x) => x.week || 0));
  dist.replaceChildren(...[...perRoom].sort((a, b) => (b.week || 0) - (a.week || 0)).map((x) => {
    const row = el("div", "dash-dist-row");
    row.append(el("span", "dash-dist-label", x.room.name));
    const bar = el("div", "dash-bar");
    const fill = document.createElement("i");
    fill.style.width = Math.max(4, Math.round(((x.week || 0) / maxWeek) * 100)) + "%";
    bar.append(fill);
    row.append(bar);
    const cnt = el("div", "dash-dist-count");
    cnt.append(el("b", null, dashNum(x.week)), el("small", null, dashNum(x.today) + " hari ini"));
    row.append(cnt);
    return row;
  }));
  // Leaderboard pengirim 7 hari (top 8).
  leader.replaceChildren();
  try {
    const { data, error } = await supabase.from("messages")
      .select("sender_name,created_at").gte("created_at", weekISO)
      .order("created_at", { ascending: false }).limit(1000);
    if (error) throw error;
    const counts = {};
    for (const m of data || []) {
      const name = (m.sender_name || m.sender || "?").trim() || "?";
      counts[name] = (counts[name] || 0) + 1;
    }
    const top8 = Object.entries(counts).sort((a, b) => b[1] - a[1]).slice(0, 8);
    if (!top8.length) {
      leader.append(el("li", "muted", "Belum ada pesan 7 hari terakhir."));
    } else {
      const max = top8[0][1];
      top8.forEach(([name, n], i) => {
        const li = document.createElement("li");
        li.append(el("span", "dash-rank", String(i + 1)), el("span", "dash-name", name), el("b", "dash-count", String(n)));
        const bar = el("div", "dash-bar");
        const fill = document.createElement("i");
        fill.style.width = Math.max(4, Math.round((n / max) * 100)) + "%";
        bar.append(fill);
        li.append(bar);
        leader.append(li);
      });
    }
  } catch (e) {
    leader.append(el("li", "muted", "Leaderboard gagal dimuat."));
  }
  // Aktivitas terakhir: 10 pesan lintas ruang.
  recent.replaceChildren();
  try {
    const { data, error } = await supabase.from("messages").select("*")
      .order("created_at", { ascending: false }).limit(10);
    if (error) throw error;
    if (!data || !data.length) {
      recent.append(el("p", "muted", "Belum ada pesan."));
    } else {
      const roomName = (id) => (rooms.find((r) => r.id === id) || {}).name || "Ruang";
      for (const raw of data) {
        const m = normalizeMessage(raw);
        const row = el("div", "dash-recent-row");
        row.append(el("span", "dash-room-chip", roomName(m.room_id)));
        const snip = el("span", "dash-snip");
        snip.append(el("b", null, m.sender_name + " "), document.createTextNode((m.body || "").replace(/\s+/g, " ").slice(0, 80)));
        const t = document.createElement("time");
        t.textContent = relTime(m.created_at);
        row.append(snip, t);
        recent.append(row);
      }
    }
  } catch (e) {
    recent.append(el("p", "muted", "Aktivitas terakhir gagal dimuat."));
  }
}

function dashBadgeClass(status) {
  switch (String(status || "").toLowerCase()) {
    case "live": return "dash-badge-ok";
    case "dalam pengerjaan": return "dash-badge-work";
    case "menunggu": return "dash-badge-wait";
    case "jeda": return "dash-badge-pause";
    case "sandbox": return "dash-badge-sandbox";
    default: return "dash-badge-pause";
  }
}

// Status project: data + chip filter + search (1.0.55, ala chip
// filter dashboard Multi Account: "Semua 13", "Live 4", ...).
// Query sama seperti 1.0.53; chip + search cuma menyaring di client
// (tanpa query ulang) — data disimpan di dashProjectsData, catatan
// muat/gagal disimpan di dashProjNote supaya klik chip tidak
// menghapus pesan error-nya.
let dashProjectsData = [];
let dashProjFilter = "Semua";
let dashProjQuery = "";
let dashProjNote = "";
const DASH_PROJ_STATUSES = ["Semua", "Live", "Dalam pengerjaan", "Menunggu", "Jeda", "Sandbox"];
function dashRenderProjects() {
  const wrap = $("dashProjects");
  const chips = $("dashProjChips");
  if (!wrap || !chips) return;
  const norm = (s) => String(s || "").trim().toLowerCase();
  const countFor = (s) => s === "Semua" ? dashProjectsData.length
    : dashProjectsData.filter((p) => norm(p.status) === norm(s)).length;
  chips.replaceChildren(...DASH_PROJ_STATUSES.map((s) => {
    const b = el("button", "chip" + (s === dashProjFilter ? " active" : ""));
    b.type = "button";
    b.append(el("span", null, s), document.createTextNode(" "), el("b", "dash-chip-n", String(countFor(s))));
    b.onclick = () => { dashProjFilter = s; dashRenderProjects(); };
    return b;
  }));
  wrap.replaceChildren();
  if (dashProjNote) { wrap.append(el("p", "muted", dashProjNote)); return; }
  if (!dashProjectsData.length) { wrap.append(el("p", "muted", "Belum ada status project.")); return; }
  const shown = dashProjectsData.filter((p) => {
    if (dashProjFilter !== "Semua" && norm(p.status) !== norm(dashProjFilter)) return false;
    if (dashProjQuery) {
      const hay = ((p.project || "") + " " + (p.note || "") + " " + (p.version || "")).toLowerCase();
      if (!hay.includes(dashProjQuery)) return false;
    }
    return true;
  });
  if (!shown.length) {
    wrap.append(el("p", "muted", "Tidak ada project yang cocok dengan filter/pencarian."));
    return;
  }
  const table = el("table", "dash-table");
  const head = document.createElement("thead");
  const hr = document.createElement("tr");
  for (const h of ["Project", "Status", "Versi", "Catatan", "Terakhir update"]) {
    const th = document.createElement("th");
    th.textContent = h;
    hr.append(th);
  }
  head.append(hr);
  const body = document.createElement("tbody");
  for (const p of shown) {
    const tr = document.createElement("tr");
    const tdP = document.createElement("td");
    tdP.append(el("b", null, p.project || "?"));
    const tdS = document.createElement("td");
    tdS.append(el("span", "dash-badge " + dashBadgeClass(p.status), p.status || "–"));
    const tdV = document.createElement("td");
    if (p.version) tdV.append(el("span", "dash-ver", p.version));
    else tdV.textContent = "–";
    const tdN = document.createElement("td"); tdN.textContent = p.note || "–";
    const tdU = document.createElement("td"); tdU.textContent = p.updated_at ? relTime(p.updated_at) : "–";
    tr.append(tdP, tdS, tdV, tdN, tdU);
    body.append(tr);
  }
  table.append(head, body);
  const w = el("div", "dash-table-wrap");
  w.append(table);
  wrap.append(w);
}

async function dashLoadProjects() {
  const wrap = $("dashProjects");
  wrap.replaceChildren();
  if (!supabase || PREVIEW) {
    dashProjectsData = [];
    dashProjNote = "Mode preview — status project tidak dimuat.";
    dashRenderProjects();
    return;
  }
  let data = null, error = null;
  try {
    ({ data, error } = await supabase.from("project_status").select("*").order("updated_at", { ascending: false }));
  } catch (e) { error = e; }
  if (error) {
    const m = String((error && error.message) || error);
    dashProjectsData = [];
    if (/42P01|PGRST205|Could not find the table/i.test(m)) {
      dashProjNote = "Status project belum aktif di server — jalankan patch-project-status.sql.";
    } else {
      dashProjNote = "Status project gagal dimuat: " + m;
    }
    dashRenderProjects();
    return;
  }
  dashProjectsData = data || [];
  dashProjNote = "";
  dashRenderProjects();
}

$("dashBtn").onclick = () => { openDashboard(); };
$("dashRefreshBtn").onclick = () => { renderDashboard(); };
$("dashProjSearch").addEventListener("input", (e) => {
  dashProjQuery = e.target.value.trim().toLowerCase();
  dashRenderProjects();
});

async function loadMembers() {
  let { data, error } = await supabase.from("members")
    .select("id,room_id,name,kind,division,role,status,status_note,last_seen_at,is_active,avatar_url,invite_status,last_read_message_id,typing_at")
    .eq("room_id", room.id).order("division").order("name");
  if (error && /last_read_message_id|typing_at/.test(error.message || "")) {
    // patch-read-typing.sql belum dijalankan.
    ({ data, error } = await supabase.from("members")
      .select("id,room_id,name,kind,division,role,status,status_note,last_seen_at,is_active,avatar_url,invite_status")
      .eq("room_id", room.id).order("division").order("name"));
  }
  if (error && /invite_status/.test(error.message || "")) {
    ({ data, error } = await supabase.from("members")
      .select("id,room_id,name,kind,division,role,status,status_note,last_seen_at,is_active,avatar_url")
      .eq("room_id", room.id).order("division").order("name"));
  }
  if (error && /avatar_url/.test(error.message || "")) {
    // patch-management.sql belum dijalankan: muat tanpa avatar.
    ({ data, error } = await supabase.from("members")
      .select("id,room_id,name,kind,division,role,status,status_note,last_seen_at,is_active")
      .eq("room_id", room.id).order("division").order("name"));
  }
  if (error) { roomMsg("Gagal memuat anggota: " + error.message); return; }
  const joined = data.filter((m) => m.kind === "agent" &&
    prevInviteStatus[m.id] === "invited" && m.invite_status === "active");
  prevInviteStatus = Object.fromEntries(
    data.map((m) => [m.id, m.invite_status || "active"]));
  members = data;
  for (const m of joined) systemNotice(m.name + " bergabung ke ruang ini.");
  await syncPendingAvatars();
  renderMembers();
  renderTyping();
  refreshReadReceipts();
  renderTargets();
  renderRoomMeta();
}

// Pesan bisa datang dalam dua bentuk: bentuk UI/schema lokal
// (sender_name, target_type/target_name/target_division) dan bentuk
// RPC live (sender, target, division, task_id). Normalkan ke bentuk
// UI supaya timeline/avatar/search tidak bergantung sumbernya.
function normalizeMessage(m) {
  if (!m || typeof m !== "object") return m;
  m.sender_name = m.sender_name || m.sender || "?";
  m.body = m.body || "";
  if (typeof m.attachments === "string") {
    try { m.attachments = JSON.parse(m.attachments); } catch { m.attachments = []; }
  }
  if (!Array.isArray(m.attachments)) m.attachments = [];
  if (typeof m.card === "string") {
    try { m.card = JSON.parse(m.card); } catch { m.card = null; }
  }
  const rawTarget = typeof m.target === "string" ? m.target.trim() : "";
  if (!m.target_type) {
    if (!rawTarget || /^(semua|all|@semua)$/i.test(rawTarget)) {
      m.target_type = "all";
    } else if (/^divisi[:\s]/i.test(rawTarget)) {
      m.target_type = "division";
      m.target_division = rawTarget.replace(/^divisi[:\s]+/i, "") || m.division || null;
    } else {
      m.target_type = "member";
      m.target_name = rawTarget.replace(/^@/, "");
    }
  }
  if (m.target_type === "member" && !m.target_name && rawTarget) {
    m.target_name = rawTarget.replace(/^@/, "");
  }
  if (m.target_type === "division" && !m.target_division) {
    m.target_division = m.division || null;
  }
  return m;
}

async function loadMessages() {
  const { data, error } = await supabase.from("messages")
    .select("*").eq("room_id", room.id)
    .order("id", { ascending: false }).limit(200);
  if (error) { roomMsg("Gagal memuat pesan: " + error.message); return; }
  messages = data.reverse().map(normalizeMessage);
  messagesRoomId = room.id;
  loadLocalNotices();
  mergeNotices();
  renderTimeline(true);
  markOwnRead();
}

function renderRoomMeta() {
  const meta = $("roomMeta");
  const agents = members.filter((m) => m.is_active && m.kind === "agent" && m.invite_status !== "kicked");
  const online = agents.filter((m) => presenceOf(m) !== "offline").length;
  const invited = agents.filter((m) => m.invite_status === "invited").length;
  const counts = agents.length
    ? `${agents.length} agent · ${online} online` +
      (invited ? ` · ${invited} diundang` : "")
    : "belum ada agent";
  // Ruang Dev: subtitle proyek + peran tim + tautan repo (§4).
  // roomMeta dibangun ulang (bukan textContent) supaya tautan bisa diklik.
  meta.replaceChildren();
  if (isDevRoom(room)) {
    const p = devProject(room);
    const team = devTeamMembers();
    const roles = team.length
      ? team.map((m) => m.role || m.name).join(", ")
      : "Reviewer, Developer, Tester";
    meta.append(el("span", null, (p ? p.name + " · " : "") + roles + " · " + counts));
    if (p && p.repo_url && /^https:\/\//.test(p.repo_url)) {
      const a = el("a", "dev-project-link", "Repo");
      a.href = p.repo_url; a.target = "_blank"; a.rel = "noopener noreferrer";
      meta.append(document.createTextNode(" · "), a);
    }
    if (p && p.local_path) meta.append(el("span", "muted", " · " + p.local_path));
  } else {
    meta.textContent = counts;
  }
  renderDevHeader();
}

// Header ruang Dev: tab Chat/Timeline + avatar tim Dev (§4).
// Idempotent — dipanggil dari openRoom + renderRoomMeta (anggota baru
// dimuat), jadi avatar selalu mengikuti anggota terakhir.
let devTab = "chat";
function renderDevHeader() {
  const tabs = $("devTabs");
  const avs = $("devAvatars");
  const dev = isDevRoom(room);
  if (tabs) tabs.hidden = !dev;
  if (avs) {
    avs.replaceChildren();
    if (dev) {
      for (const m of devTeamMembers()) {
        const a = avatarFor(m.name, "dev-avatar", m.avatar_url, m.kind);
        a.title = m.name + (m.role ? " — " + m.role : "");
        avs.append(a);
      }
    }
  }
  setDevTab(dev ? devTab : "chat", true);
  applyDevComposer();
}
function setDevTab(tab, silent = false) {
  const prev = devTab;
  devTab = tab;
  const chat = $("timeline"), tl = $("devTimeline"), ap = $("artifactPanel");
  const chatBtn = $("devTabChat"), tlBtn = $("devTabTimeline"),
    artBtn = $("devTabArtifact");
  if (chatBtn) chatBtn.classList.toggle("active", tab === "chat");
  if (tlBtn) tlBtn.classList.toggle("active", tab === "timeline");
  if (artBtn) artBtn.classList.toggle("active", tab === "artifact");
  if (chat) chat.hidden = tab !== "chat";
  if (tl) tl.hidden = tab !== "timeline";
  if (ap) ap.hidden = tab !== "artifact";
  if (prev === "artifact" && tab !== "artifact") setArtifactEditingNote("");
  if (tab === "timeline" && !silent) renderDevTimeline();
  if (tab === "artifact" && !silent) loadArtifacts();
}
// Satu baris event di tab Timeline (§4): jam + ikon + satu baris.
function devEventLabel(m) {
  const d = m.card && m.card.dev;
  if (m.kind === "system") return m.body || "";
  if (d === "task") {
    const st = m.card.state === "done" ? "✓ Selesai"
      : m.card.state === "failed" ? "✗ Gagal" : "… Berjalan";
    return st + " · " + (m.body || m.sender_name || "");
  }
  if (d === "diff") return "Diff · " + (m.card.file || "(tanpa file)");
  if (d === "terminal") return "Terminal · " + (m.card.command || "(perintah)");
  if (d === "artifact") {
    return "Artifact · v" + (m.card.version ?? "?") +
      (m.card.summary ? " — " + m.card.summary : "");
  }
  return m.body || "";
}
// Tab Timeline: daftar event ringkas di atas pesan yang sama —
// pesan kind 'system' ATAU card.dev task/diff/terminal (§4).
// Klik event → loncat ke pesan aslinya di tab Chat (pola yang sama
// dengan replyHead: scrollIntoView + flash).
function renderDevTimeline() {
  const wrap = $("devTimeline");
  if (!wrap) return;
  const events = messages.filter((m) =>
    m.kind === "system" || (m.card && ["task", "diff", "terminal", "artifact"].includes(m.card.dev)));
  wrap.replaceChildren();
  if (!events.length) {
    wrap.append(el("p", "muted", "Belum ada event — tugas, diff, terminal, dan artifact akan tampil di sini."));
    return;
  }
  for (const m of events) {
    const row = el("button", "dev-event");
    row.type = "button";
    row.dataset.msgId = m.id;
    row.append(el("span", "dev-event-time", clock(m.created_at)));
    row.append(el("span", "dev-event-icon",
      m.kind === "system" ? "→" : m.card.dev === "task" ? "✓" : m.card.dev === "diff" ? "±" : m.card.dev === "artifact" ? "▣" : "$"));
    row.append(el("span", "dev-event-text", devEventLabel(m)));
    row.onclick = () => {
      setDevTab("chat");
      requestAnimationFrame(() => {
        const t = document.querySelector(`[data-msg-id="${m.id}"]`);
        if (t) { t.scrollIntoView({ behavior: "smooth", block: "center" });
          t.classList.add("flash"); setTimeout(() => t.classList.remove("flash"), 1600); }
      });
    };
    wrap.append(row);
  }
}

// ---------------------------------------------------------------- Artifact (§8)
// Panel artifact di Dev room: daftar artifact, isi + versi, preview,
// rollback jadi versi baru. Isi TIDAK pernah lewat realtime — panel
// hanya mendengar pesan pointer (card.dev='artifact', lihat
// subscribe()) lalu fetch isi sekali via RPC (§8.5).
// Pemilik memanggil RPC tanpa p_token (jalur auth.uid() di SQL);
// agent memanggil dengan tokennya lewat Dev runner.
let artifacts = [];
let activeArtifact = null;   // hasil talk_artifact_get (isi + versions)
let activeArtifactId = null;
let artifactEditBase = 0;    // versi yang dibaca saat mulai mengedit
let artifactDirty = false;   // ada ketikan yang belum disimpan
let artifactNoteSent = "";
const ARTIFACT_MAX_BYTES = 102400; // 100 KB per versi (§8.8 no 4)

async function artifactRpc(name, params) {
  if (!supabase || PREVIEW || !room) throw new Error("Talk belum siap.");
  const { data, error } = await supabase.rpc(name, params || {});
  if (error) throw new Error(error.message);
  if (data && data.ok === false) throw new Error(data.error || "RPC gagal.");
  return data;
}
// Presence saat mengedit (§8.3): Monitor menunjukkan siapa sedang
// mengedit ("sedang mengedit vX"). Best-effort, jangan gagalkan edit.
async function setArtifactEditingNote(note) {
  if (PREVIEW || !supabase || !room || artifactNoteSent === note) return;
  artifactNoteSent = note;
  try {
    const me = members.find((m) => m.kind === "human");
    if (!me) return;
    await supabase.from("members").update({ status_note: note }).eq("id", me.id);
  } catch { /* presence tidak boleh menggagalkan edit */ }
}
async function loadArtifacts() {
  const panel = $("artifactPanel");
  if (!panel || !isDevRoom(room)) return;
  try {
    const data = await artifactRpc("talk_artifact_list",
      { p_token: null, p_room_id: room.id });
    artifacts = (data && data.artifacts) || [];
  } catch (e) {
    artifacts = [];
    renderArtifactPanel("Daftar artifact gagal dimuat: " + e.message +
      " — jalankan patch-artifact.sql di Supabase.");
    return;
  }
  renderArtifactPanel();
}
async function openArtifact(id, version) {
  if (!id) return;
  activeArtifactId = id;
  try {
    const data = await artifactRpc("talk_artifact_get", {
      p_token: null, p_artifact_id: id,
      p_version: version == null ? null : version,
    });
    activeArtifact = data;
    artifactEditBase = data.current_version;
    artifactDirty = false;
    renderArtifactPanel();
  } catch (e) {
    renderArtifactPanel("Artifact gagal dimuat: " + e.message);
  }
}
// Pesan pointer (§8.2): chat hanya membawa card kecil, bukan isi.
// Dikirim pemilik sesudah save/rollback berhasil; agent mengirimnya
// sendiri dari Dev runner (card yang sama).
async function postArtifactPointer(artifactId, version, summary) {
  if (!supabase || PREVIEW || !room) return;
  const me = members.find((m) => m.kind === "human");
  const row = {
    room_id: room.id,
    member_id: me ? me.id : null,
    sender: cfg.displayName || "Pemilik",
    kind: "human",
    division: (me && me.division) || "Umum",
    target: "semua",
    body: "Menyimpan artifact v" + version + (summary ? " — " + summary : ""),
    card: { dev: "artifact", artifact_id: artifactId, version, summary: summary || "" },
    client_request_id: (window.crypto && crypto.randomUUID)
      ? crypto.randomUUID()
      : ("req-" + Date.now() + "-" + Math.random().toString(36).slice(2)),
  };
  const { data, error } = await supabase.from("messages").insert(row).select().single();
  if (error) { roomMsg("Artifact tersimpan, tapi pointer chat gagal: " + error.message); return; }
  normalizeMessage(data);
  if (!messages.some((m) => m.id === data.id)) messages.push(data);
  renderTimeline(true);
}
async function saveArtifact() {
  const ta = $("artifactEditText"), sum = $("artifactEditSummary");
  if (!ta || !activeArtifact) return;
  const content = ta.value;
  if (new TextEncoder().encode(content).length > ARTIFACT_MAX_BYTES) {
    roomMsg("Artifact terlalu besar — maks 100 KB per versi."); return;
  }
  const summary = (sum ? sum.value : "").trim();
  try {
    const data = await artifactRpc("talk_artifact_save", {
      p_token: null, p_artifact_id: activeArtifact.artifact_id,
      p_base_version: artifactEditBase, p_content: content,
      p_summary: summary,
    });
    artifactDirty = false;
    setArtifactEditingNote("");
    await postArtifactPointer(data.artifact_id, data.version,
      summary || ("v" + data.version));
    await loadArtifacts();
    await openArtifact(data.artifact_id, data.version);
  } catch (e) {
    if (/versi sudah berubah/.test(e.message)) {
      roomMsg("Versi sudah berubah — baca ulang dulu, lalu gabung manual.");
      await openArtifact(activeArtifact.artifact_id, null);
    } else {
      roomMsg("Gagal simpan artifact: " + e.message);
    }
  }
}
async function createArtifact() {
  const nameEl = $("artifactNewName"), typeEl = $("artifactNewType"),
    textEl = $("artifactNewText");
  if (!nameEl || !textEl) return;
  const name = nameEl.value.trim();
  const type = typeEl ? typeEl.value : "code";
  const content = textEl.value;
  if (!name) { roomMsg("Nama artifact wajib diisi."); return; }
  if (new TextEncoder().encode(content).length > ARTIFACT_MAX_BYTES) {
    roomMsg("Artifact terlalu besar — maks 100 KB per versi."); return;
  }
  try {
    const data = await artifactRpc("talk_artifact_save", {
      p_token: null, p_artifact_id: null, p_base_version: 0,
      p_content: content, p_summary: "v1 · dibuat",
      p_name: name, p_type: type, p_room_id: room.id,
    });
    await postArtifactPointer(data.artifact_id, data.version, "v1 · dibuat");
    await loadArtifacts();
    await openArtifact(data.artifact_id, data.version);
  } catch (e) {
    roomMsg("Gagal buat artifact: " + e.message);
  }
}
// Rollback = simpan versi baru yang isinya salinan versi lama (§8.3).
// Jejak tetap utuh — tidak ada versi yang ditimpa atau dihapus.
async function rollbackArtifact(version) {
  if (!activeArtifact) return;
  try {
    const old = await artifactRpc("talk_artifact_get", {
      p_token: null, p_artifact_id: activeArtifact.artifact_id,
      p_version: version,
    });
    const data = await artifactRpc("talk_artifact_save", {
      p_token: null, p_artifact_id: activeArtifact.artifact_id,
      p_base_version: activeArtifact.current_version,
      p_content: old.content || "",
      p_summary: "Kembalikan ke v" + version,
    });
    artifactDirty = false;
    setArtifactEditingNote("");
    await postArtifactPointer(data.artifact_id, data.version,
      "Kembalikan ke v" + version);
    await loadArtifacts();
    await openArtifact(data.artifact_id, data.version);
  } catch (e) {
    if (/versi sudah berubah/.test(e.message)) {
      roomMsg("Versi sudah berubah — baca ulang dulu.");
      await openArtifact(activeArtifact.artifact_id, null);
    } else {
      roomMsg("Gagal rollback: " + e.message);
    }
  }
}
function renderArtifactPanel(errMsg) {
  const panel = $("artifactPanel");
  if (!panel) return;
  panel.replaceChildren();
  panel.append(el("h3", "dev-artifact-title", "Artifact"));
  if (errMsg) panel.append(el("p", "muted", errMsg));
  const list = el("div", "dev-artifact-list");
  if (!artifacts.length) {
    list.append(el("p", "muted", "Belum ada artifact di ruang ini."));
  }
  for (const a of artifacts) {
    const b = el("button",
      "dev-artifact-item" + (a.id === activeArtifactId ? " active" : ""), "");
    b.type = "button";
    b.append(el("span", "dev-artifact-name", a.name));
    b.append(el("span", "muted", " · " + a.type + " · v" + a.current_version));
    b.onclick = () => openArtifact(a.id, null);
    list.append(b);
  }
  panel.append(list);
  if (activeArtifact) {
    const a = activeArtifact;
    const viewingOld = a.version < a.current_version;
    const head = el("div", "dev-artifact-head");
    head.append(el("b", null, a.name + " "));
    head.append(el("span", "muted",
      a.type + " · v" + a.version + " dari v" + a.current_version));
    panel.append(head);
    // Preview HTML (§8.3 + §9.7): iframe sandbox TANPA
    // allow-same-origin, isi via srcdoc; tab baru dulu (§9.7 no 2).
    if (a.type === "html") {
      const row = el("div", "dev-artifact-preview-row");
      const frameWrap = el("div", "dev-artifact-frame-wrap");
      const pvBtn = el("button", "dev-artifact-mini", "Pratinjau");
      pvBtn.type = "button";
      pvBtn.onclick = () => {
        if (frameWrap.querySelector("iframe")) {
          frameWrap.replaceChildren(); pvBtn.textContent = "Pratinjau"; return;
        }
        const f = document.createElement("iframe");
        f.className = "dev-artifact-frame";
        f.setAttribute("sandbox", "allow-scripts");
        f.srcdoc = a.content || "";
        f.title = "Pratinjau " + a.name;
        frameWrap.replaceChildren(f);
        pvBtn.textContent = "Tutup pratinjau";
      };
      const newTabBtn = el("button", "dev-artifact-mini", "Buka di tab baru");
      newTabBtn.type = "button";
      newTabBtn.onclick = () => {
        const blob = new Blob([a.content || ""], { type: "text/html" });
        const url = URL.createObjectURL(blob);
        window.open(url, "_blank", "noopener");
        setTimeout(() => URL.revokeObjectURL(url), 60000);
      };
      row.append(pvBtn, newTabBtn);
      panel.append(row, frameWrap);
    }
    // Renderer v1: teks polos (pre-wrap), tanpa syntax highlight,
    // tanpa Monaco — Monaco menyusul sebagai peningkatan (§8.7).
    panel.append(el("pre", "dev-artifact-content", a.content || ""));
    const vers = el("div", "dev-artifact-versions");
    for (const v of (a.versions || [])) {
      const vrow = el("div", "dev-artifact-ver-row");
      vrow.append(el("span", null,
        "v" + v.version + " · " + (v.author_name || "?") +
        " · " + clock(v.created_at)));
      if (v.summary) vrow.append(el("span", "muted", " — " + v.summary));
      const viewBtn = el("button", "dev-artifact-mini", "Lihat");
      viewBtn.type = "button";
      viewBtn.onclick = () => openArtifact(a.artifact_id, v.version);
      vrow.append(viewBtn);
      if (v.version < a.current_version) {
        const rb = el("button", "dev-artifact-mini", "Kembalikan jadi versi baru");
        rb.type = "button";
        rb.onclick = () => rollbackArtifact(v.version);
        vrow.append(rb);
      }
      vers.append(vrow);
    }
    panel.append(vers);
    if (!viewingOld) {
      const ta = el("textarea", "dev-artifact-edit");
      ta.id = "artifactEditText";
      ta.value = a.content || "";
      ta.rows = 10;
      ta.placeholder = "Isi artifact…";
      ta.oninput = () => {
        artifactDirty = true;
        setArtifactEditingNote("sedang mengedit v" + (artifactEditBase + 1));
      };
      panel.append(ta);
      const sum = el("input", "dev-artifact-summary-input");
      sum.id = "artifactEditSummary";
      sum.type = "text"; sum.maxLength = 200;
      sum.placeholder = "Ringkasan perubahan (maks 200 karakter)";
      panel.append(sum);
      const saveBtn = el("button", "dev-artifact-save",
        "Simpan jadi v" + (a.current_version + 1));
      saveBtn.type = "button";
      saveBtn.onclick = saveArtifact;
      panel.append(saveBtn);
      const cancelBtn = el("button", "dev-artifact-mini", "Batal");
      cancelBtn.type = "button";
      cancelBtn.onclick = () => {
        artifactDirty = false;
        setArtifactEditingNote("");
        openArtifact(a.artifact_id, null);
      };
      panel.append(cancelBtn);
    } else {
      panel.append(el("p", "muted",
        "Melihat v" + a.version + " (read-only) — pakai " +
        "\"Kembalikan jadi versi baru\" untuk mengembalikannya."));
    }
  }
  const form = el("div", "dev-artifact-new");
  form.append(el("b", null, "Artifact baru"));
  const nameIn = el("input", "dev-artifact-name-input");
  nameIn.id = "artifactNewName";
  nameIn.type = "text"; nameIn.maxLength = 120;
  nameIn.placeholder = "Nama, mis. player.html";
  const typeSel = document.createElement("select");
  typeSel.id = "artifactNewType";
  typeSel.className = "dev-artifact-type";
  for (const t of ["code", "doc", "html"]) {
    const o = document.createElement("option");
    o.value = t; o.textContent = t; typeSel.append(o);
  }
  const textIn = el("textarea", "dev-artifact-new-text");
  textIn.id = "artifactNewText";
  textIn.rows = 6;
  textIn.placeholder = "Isi awal artifact…";
  const createBtn = el("button", "dev-artifact-save", "Buat artifact");
  createBtn.type = "button";
  createBtn.onclick = createArtifact;
  form.append(nameIn, typeSel, textIn, createBtn);
  panel.append(form);
}

function subscribe() {
  if (!supabase || PREVIEW) return;
  if (channel) supabase.removeChannel(channel);
  channel = supabase.channel("wanna-talk-" + room.id)
    .on("postgres_changes",
      { event: "INSERT", schema: "public", table: "messages", filter: `room_id=eq.${room.id}` },
      (payload) => {
        const incoming = normalizeMessage(payload.new);
        if (!messages.some((m) => m.id === incoming.id)) {
          // Hanya ikut ke bawah bila sudah dekat bawah / pesan
          // sendiri; kalau user sedang membaca di atas, posisi
          // dipertahankan dan pill "pesan baru ↓" yang muncul.
          const nearBottom = isNearBottom($("timeline"));
          const mine = isOwnName(incoming.sender_name);
          messages.push(incoming);
          renderTimeline(nearBottom || mine);
          // Pointer artifact masuk (§8.5): panel yang sedang terbuka
          // fetch isi segar sekali via RPC — isi tidak pernah lewat
          // realtime. Jangan ganggu ketikan yang belum disimpan.
          if (incoming.card && incoming.card.dev === "artifact" &&
              devTab === "artifact" && !artifactDirty) {
            (async () => {
              await loadArtifacts();
              if (activeArtifactId &&
                  incoming.card.artifact_id === activeArtifactId) {
                await openArtifact(incoming.card.artifact_id, null);
              }
            })();
          }
          if (!nearBottom && !mine) {
            pendingNewCount++;
            showNewMsgPill(pendingNewCount);
          }
          markOwnRead();
          if (threadRoot) renderThread(isNearBottom($("threadList")) || mine);
          // Shell Qt/Tauri menandai tab aktif lewat __wannaActive:
          // document.hasFocus() di view yang ditumpuk bisa tetap
          // true walau Talk tidak kelihatan, dot unread tidak
          // pernah nyala (laporan Pemilik 2026-12-09 16:29).
          if (incoming.sender_name !== cfg.displayName &&
              (window.__wannaActive === false || document.hidden ||
               !document.hasFocus())) {
            setUnread(unread + 1);
          }
        }
      })
    .on("postgres_changes",
      { event: "*", schema: "public", table: "members", filter: `room_id=eq.${room.id}` },
      () => loadMembers())
    .subscribe((status) => {
      $("connState").textContent = status === "SUBSCRIBED"
        ? "realtime aktif · " + room.name : "menyambung realtime…";
    });
}


// ---------------------------------------------------------------- member minimalis + kontak
// Daftar member (Monitor + Kelola) minimalis ala kontak Telegram/WA
// (Pemilik 2026-12-08 19:58): avatar, nama, status ringkas, chevron.
// TANPA ikon aksi di baris — Edit/Token/Nonaktifkan/Kick/Hapus semua
// pindah ke popout kontak yang terbuka saat baris diklik.
function memberSub(m, withDivision = true) {
  const presence = presenceOf(m);
  const div = withDivision ? " · Divisi " + m.division : "";
  if (m.kind === "human") return "Pemilik ruang";
  if (!m.is_active) return "nonaktif" + div;
  if (m.invite_status === "invited") return "diundang · menunggu diterima";
  if (presence !== "offline") return STATUS_LABEL[presence] + div;
  return "terakhir " + relTime(m.last_seen_at) + div;
}
function memberRow(m, opts = {}) {
  const row = el("button", "member member-row" + (m.is_active ? "" : " inactive"));
  row.type = "button";
  row.setAttribute("aria-label", m.name);
  const avatar = avatarFor(m.name, "avatar", m.avatar_url, m.kind);
  avatar.append(el("span", "dot " + presenceOf(m)));
  const main = el("div", "member-main");
  const nameEl = el("b", null, m.name + (m.kind === "human" ? " · kamu" : ""));
  if (m.duplicate_name) {
    nameEl.append(el("span", "contact-badge", "duplikat nama"));
  }
  main.append(nameEl);
  const sub = el("small", "member-meta",
    memberSub(m, opts.withDivision !== false));
  sub.title = sub.textContent;
  main.append(sub);
  const chev = el("span", "member-chevron");
  chev.setAttribute("aria-hidden", "true");
  chev.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true">'
    + ACTION_ICONS.chevron + "</svg>";
  row.append(avatar, main, chev);
  row.onclick = () => openContact(m);
  return row;
}

// Aksi popout kontak ikon saja (Pemilik 2026-12-09, RP-57): ikon
// universal (pensil/kunci/user-plus/power/user-minus/trash) tanpa
// label terlihat; label lengkap tetap di title + aria-label
// (diterjemahkan theme-boot). Konfirmasi berisiko tetap berlabel.
function contactAction(icon, label, cls) {
  const b = el("button", "contact-action" + (cls ? " " + cls : ""));
  b.type = "button";
  b.title = label;
  b.setAttribute("aria-label", label);
  b.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true">'
    + ACTION_ICONS[icon] + "</svg>";
  return b;
}
function contactMsg(t) {
  const n = $("contactMsg");
  if (n) n.textContent = t || "";
}
// Konfirmasi inline dua langkah di dalam popout (confirm() tidak
// andal di WebView): strip muncul di bawah daftar aksi.
function contactConfirm(text, sureLabel, onSure) {
  const body = $("contactBody");
  body.querySelector(".contact-confirm")?.remove();
  const strip = el("div", "contact-confirm");
  strip.append(el("span", "muted", text));
  const sure = el("button", "danger", sureLabel);
  sure.type = "button";
  sure.onclick = async () => { sure.disabled = true; await onSure(); };
  const cancel = el("button", null, "Batal");
  cancel.type = "button"; cancel.onclick = () => strip.remove();
  strip.append(sure, cancel);
  body.append(strip);
  sure.focus();
}
async function contactRooms(m) {
  // Kontak global membawa daftar ruangnya sendiri (per identitas
  // token dari talk_contacts) — itu yang paling jujur buat
  // duplikat nama. Tanpa itu: baris members bernama sama.
  if (Array.isArray(m.rooms) && m.rooms.length) {
    return m.rooms.map((r) => ({ name: r.name, status: r.invite_status }));
  }
  if (PREVIEW) {
    return rooms.map((r) => ({
      name: r.name,
      status: r.id === room.id ? (m.invite_status || "active") : "active",
    }));
  }
  const { data, error } = await supabase.from("members")
    .select("room_id,invite_status").eq("name", m.name).eq("kind", m.kind);
  if (error || !data) return [{ name: room.name, status: m.invite_status || "active" }];
  const byId = new Map(rooms.map((r) => [r.id, r.name]));
  const out = data.filter((x) => byId.has(x.room_id))
    .map((x) => ({ name: byId.get(x.room_id), status: x.invite_status || "active" }));
  return out.length ? out : [{ name: room.name, status: m.invite_status || "active" }];
}
function openContact(m) {
  contactMemberId = m.id;
  renderContact(m);
  const dlg = $("contactDialog");
  if (!dlg.open) dlg.showModal();
}
function closeContact() {
  contactMemberId = null;
  const dlg = $("contactDialog");
  if (dlg.open) dlg.close();
}
function renderContact(m) {
  const body = $("contactBody");
  body.replaceChildren();
  const presence = presenceOf(m);
  const head = el("div", "contact-head");
  const avatar = avatarFor(m.name, "contact-avatar", m.avatar_url, m.kind);
  avatar.append(el("span", "dot " + presence));
  head.append(avatar);
  head.append(el("b", "contact-name",
    m.name + (m.kind === "human" ? " · kamu" : "")));
  head.append(el("small", "contact-div",
    m.kind === "human" ? "Pemilik ruang" : "Divisi " + m.division));
  if (m.duplicate_name) {
    head.append(el("span", "contact-badge", "duplikat nama"));
  }
  if (m.role && m.kind !== "human") {
    const r = el("p", "member-role contact-role", m.role);
    r.title = m.role;
    head.append(r);
  }
  const status = el("small", "contact-status",
    (!m.is_active ? "nonaktif"
      : m.invite_status === "invited" ? "diundang · menunggu diterima"
      : STATUS_LABEL[presence])
    + " · terakhir " + relTime(m.last_seen_at)
    + (m.status_note ? " · “" + m.status_note + "”" : ""));
  head.append(status);
  if (m.kind === "agent" && !m.is_active) {
    head.append(el("small", "contact-status",
      "Nonaktif: tidak bisa menerima undangan. Aktifkan lagi, " +
      "atau hapus permanen kalau ini duplikat supaya agent asli " +
      "nama sama bisa diundang."));
  }
  body.append(head);

  const roomsBox = el("div", "contact-rooms");
  roomsBox.append(el("span", "field-label", "Ruang"));
  const chips = el("div", "chips");
  chips.append(el("span", "chip", "…"));
  roomsBox.append(chips);
  body.append(roomsBox);
  contactRooms(m).then((list) => {
    if (contactMemberId !== m.id) return;
    chips.replaceChildren(...list.map((r) => el("span", "chip",
      r.name + (r.status === "invited" ? " · diundang"
        : r.status === "kicked" ? " · dikeluarkan" : ""))));
  });

  const actions = el("div", "contact-actions");
  if (m.kind === "human") {
    const edit = contactAction("pencil", "Edit foto");
    edit.onclick = () => { closeContact(); openEditAgent(m); };
    actions.append(edit);
  } else {
    const edit = contactAction("pencil", "Edit");
    edit.onclick = () => { closeContact(); openEditAgent(m); };
    const rotate = contactAction("key", "Token baru");
    rotate.title = "Token baru — putar token agent ini, token lama langsung mati";
    rotate.setAttribute("aria-label", rotate.title);
    if (PREVIEW) rotate.disabled = true;
    rotate.onclick = () => contactConfirm(
      "Token lama " + m.name + " langsung mati. Token baru tampil sekali.",
      "Token baru", async () => {
        const ok = await rotateToken(m);
        if (ok) closeContact();
      });
    const toggle = contactAction("power",
      m.is_active ? "Nonaktifkan" : "Aktifkan lagi",
      m.is_active ? "is-on" : "");
    toggle.setAttribute("aria-pressed", String(!!m.is_active));
    toggle.onclick = async () => {
      toggle.disabled = true;
      const ok = await setAgentActive(m, !m.is_active, contactMsg);
      if (!ok) toggle.disabled = false;
      // Sukses: refreshAfterManage menggambar ulang popout ini.
    };
    const invite = contactAction("invite", "Undang ke ruang");
    invite.onclick = () => renderContactInvite(m);
    const del = contactAction("trash", "Hapus permanen", "danger");
    del.onclick = () => contactConfirm(
      "Token " + m.name + " mati selamanya. Pesan lama tetap ada.",
      "Yakin, hapus permanen", async () => {
        if (await deleteAgent(m, contactMsg)) closeContact();
      });
    actions.append(edit, rotate, invite, toggle);
    // Kick hanya kalau kontak ini memang anggota ruang aktif;
    // kontak global di luar ruang tidak punya yang dikeluarkan.
    const here = members.find((x) => x.id === m.id);
    if (here && here.invite_status !== "kicked") {
      const kick = contactAction("kick", "Keluarkan dari ruang ini", "danger");
      kick.onclick = () => contactConfirm(
        "Keluarkan " + m.name + " dari ruang ini? Ruang lain aman, bisa diundang lagi.",
        "Keluarkan", async () => {
          if (await kickMember(m, contactMsg)) closeContact();
        });
      actions.append(kick);
    }
    actions.append(del);
  }
  body.append(actions);
  const msg = el("p", "msg");
  msg.id = "contactMsg"; msg.setAttribute("role", "alert");
  body.append(msg);
}
// Auto-hide semua dialog sheet (Pemilik 2026-12-10 23:03: dropdown/
// popout/panel melayang nutup pas klik di luar + Esc, jangan stay).
// Esc bawaan <dialog> (Back Android = Esc di WebView). Klik backdrop
// di pointerdown; kalau dropdown custom lagi kebuka, klik itu cuma
// nutup dropdown-nya (handler dd di bawah), dialog tetap.
for (const dlg of document.querySelectorAll("dialog.sheet")) {
  dlg.addEventListener("pointerdown", (e) => {
    if (e.target !== dlg) return;
    if (typeof ddOpen !== "undefined" && ddOpen.size) return;
    if (dlg.id === "contactDialog") closeContact();
    else dlg.close();
  });
}
$("contactDialog").addEventListener("close", () => { contactMemberId = null; });

// ---------------------------------------------------------------- kontak global
// Daftar Kontak (Pemilik 2026-12-08 23:39): SEMUA agent termasuk
// nonaktif dan duplikat nama token beda, satu tempat, tidak per
// ruang. talk_global_agents memilih satu kanonis per nama, jadi
// duplikat nonaktif tidak pernah kelihatan di sana — kontak per
// identitas token lewat talk_contacts (patch-contacts.sql).
// Patch belum jalan: jatuh ke tabel members semua ruang pemilik,
// digrup nama+divisi (duplikat beda divisi tetap kelihatan dan
// bisa dihapus sendiri; identitas persis terjamin sesudah patch).
let contacts = [];
let contactsExact = false;
function contactsMsg(t, ok = false) {
  const n = $("contactsMsg");
  if (!n) return;
  n.textContent = t || ""; n.classList.toggle("ok", ok);
}
async function loadContacts() {
  if (PREVIEW) { renderContacts(); return; }
  const { data, error } = await supabase.rpc("talk_contacts");
  if (!error && Array.isArray(data)) {
    contacts = data; contactsExact = true;
    contactsMsg("");
    renderContacts();
    return;
  }
  contactsExact = false;
  const roomIds = rooms.map((r) => r.id);
  const { data: rows, error: qErr } = await supabase.from("members")
    .select("id,room_id,name,kind,division,role,status,status_note,last_seen_at,is_active,avatar_url,invite_status")
    .in("room_id", roomIds).eq("kind", "agent");
  if (qErr) {
    contacts = [];
    renderContacts();
    contactsMsg("Gagal memuat kontak: " + qErr.message);
    return;
  }
  const byKey = new Map();
  for (const m of rows || []) {
    const key = m.name.trim().toLowerCase() + "|" + m.division;
    let c = byKey.get(key);
    if (!c) { c = { ...m, rooms: [] }; byKey.set(key, c); }
    const rName = (rooms.find((r) => r.id === m.room_id) || {}).name || "";
    c.rooms.push({ room_id: m.room_id, name: rName,
      invite_status: m.invite_status || "active" });
    // Wakil grup: yang aktif / terakhir terlihat menang.
    if ((m.is_active && !c.is_active) ||
        (m.last_seen_at || "") > (c.last_seen_at || "")) {
      Object.assign(c, m, { rooms: c.rooms });
    }
  }
  contacts = [...byKey.values()];
  const nameCount = {};
  for (const c of contacts) {
    const k = c.name.trim().toLowerCase();
    nameCount[k] = (nameCount[k] || 0) + 1;
  }
  for (const c of contacts) {
    c.duplicate_name = nameCount[c.name.trim().toLowerCase()] > 1;
  }
  contacts.sort((a, b) => (b.is_active - a.is_active) ||
    a.division.localeCompare(b.division) || a.name.localeCompare(b.name));
  contactsMsg("Daftar dari tabel members. Jalankan patch-contacts.sql " +
    "sekali di SQL Editor supaya identitas kontak persis per token.", true);
  renderContacts();
}
function renderContacts() {
  const wrap = $("contactsList");
  if (!wrap) return;
  wrap.replaceChildren();
  if (!contacts.length) {
    wrap.append(el("p", "muted",
      "Belum ada agent. Tambah agent pertama lewat tombol di kiri."));
    return;
  }
  const sorted = [...contacts].sort((a, b) =>
    a.division.localeCompare(b.division) ||
    (b.is_active - a.is_active) || a.name.localeCompare(b.name));
  let lastDivision = null;
  for (const c of sorted) {
    if (c.division !== lastDivision) {
      lastDivision = c.division;
      wrap.append(el("div", "division-label", "Divisi " + c.division));
    }
    wrap.append(memberRow(c, { withDivision: false }));
  }
}
async function openContacts() {
  contactsMsg("");
  $("contactsList").replaceChildren(el("p", "muted", "Memuat kontak…"));
  $("contactsDialog").showModal();
  await loadContacts();
}
$("contactsOpenBtn").onclick = openContacts;

// Undang kontak ini ke ruang pilihan (identitas token persis).
async function inviteContact(m, targetRoom) {
  if (PREVIEW) {
    m.rooms = m.rooms || [];
    const ex = m.rooms.find((r) => r.room_id === targetRoom.id);
    if (ex) ex.invite_status = "invited";
    else m.rooms.push({ room_id: targetRoom.id, name: targetRoom.name,
      invite_status: "invited" });
    if (targetRoom.id === room.id &&
        !members.some((x) => x.id === m.id)) {
      members.push({ ...m, invite_status: "invited" });
      renderMembers(); renderTargets(); renderRoomMeta();
    }
    systemNotice(m.name + " diundang ke ruang ini.");
    return true;
  }
  let res = await supabase.rpc("talk_invite_contact", {
    p_room_id: targetRoom.id, p_member_id: m.id,
  });
  if (res.error && /talk_invite_contact|PGRST202|42883|Could not find/i
      .test(res.error.message || "")) {
    if (m.duplicate_name) {
      contactMsg("Undang duplikat nama butuh patch-contacts.sql " +
        "supaya identitasnya tidak ketukar. Jalankan sekali di " +
        "SQL Editor, lalu coba lagi.");
      return false;
    }
    res = await supabase.rpc("talk_invite_agent", {
      p_room_id: targetRoom.id, p_name: m.name,
    });
  }
  if (res.error) { contactMsg(mgmtError(res.error)); return false; }
  if (targetRoom.id === room.id) {
    systemNotice(m.name + " diundang ke ruang ini.");
    await loadMembers();
  }
  await loadContacts();
  return true;
}
// Pemilih ruang di popout kontak: satu baris per ruang, status
// jujur (sudah di ruang / diundang / tombol Undang berlabel —
// ikon user-plus ambigu tanpa kata, RP-57).
function renderContactInvite(m) {
  const body = $("contactBody");
  body.querySelector(".contact-invite")?.remove();
  const box = el("div", "contact-invite");
  box.append(el("span", "field-label", "Undang ke ruang"));
  if (!m.is_active) {
    box.append(el("p", "muted",
      "Kontak nonaktif tidak bisa diundang. Aktifkan lagi dulu."));
  }
  const statusOf = (r) => {
    const hit = (m.rooms || []).find((x) => x.room_id === r.id);
    if (hit) return hit.invite_status;
    const here = members.find((x) => x.id === m.id);
    return r.id === room.id && here ? (here.invite_status || "active") : null;
  };
  for (const r of rooms) {
    const row = el("div", "contact-invite-row");
    row.append(el("b", null, r.name));
    const st = statusOf(r);
    if (st === "active" || st === "invited") {
      row.append(el("span",
        "status-pill " + (st === "active" ? "online" : "waiting"),
        st === "active" ? "sudah di ruang ini"
          : "menunggu diterima"));
    } else {
      const btn = el("button", "primary small", "Undang");
      btn.type = "button";
      btn.disabled = !m.is_active;
      btn.onclick = async () => {
        btn.disabled = true; btn.textContent = "Mengundang…";
        const ok = await inviteContact(m, r);
        if (ok) renderContact(m);
        else { btn.disabled = false; btn.textContent = "Undang"; }
      };
      row.append(btn);
    }
    box.append(row);
  }
  body.append(box);
  box.scrollIntoView({ block: "nearest" });
}


// ---------------------------------------------------------------- monitor
function renderMembers() {
  const wrap = $("memberList");
  wrap.replaceChildren();
  const active = members.filter((m) => m.is_active && m.invite_status !== "kicked");
  if (!active.length) {
    wrap.append(el("p", "muted", "Belum ada anggota. Tambah agent pertama lewat tombol di kiri."));
    return;
  }
  let lastDivision = null;
  for (const m of active) {
    if (m.division !== lastDivision) {
      lastDivision = m.division;
      wrap.append(el("div", "division-label", "Divisi " + m.division));
    }
    wrap.append(memberRow(m, { withDivision: false }));
  }
}

$("ownStatus").onchange = async (e) => {
  const me = myMember();
  if (!me || PREVIEW) return;
  const { error } = await supabase.from("members").update({
    status: e.target.value, last_seen_at: new Date().toISOString(),
  }).eq("id", me.id);
  if (error) roomMsg(error.message);
};

// Toggle hide/show panel Member Monitor (Pemilik 2026-12-13): di layar
// lebar panel menempel sebagai kolom kanan - toggle menyembunyikan
// kolomnya dan preferensi tersimpan di localStorage; di layar sempit
// panel jadi overlay seperti sebelumnya (buka/tutup .open).
const MONITOR_HIDDEN_KEY = "wanna-talk-monitor-hidden";
const monitorIsNarrow = () => window.matchMedia("(max-width: 1180px)").matches;
function setMonitorVisible(v) {
  const layout = document.querySelector(".layout");
  if (layout) layout.classList.toggle("monitor-hidden", !v);
  $("monitorPanel").classList.remove("open");
  $("membersToggleBtn").setAttribute("aria-expanded", String(v));
  try { localStorage.setItem(MONITOR_HIDDEN_KEY, v ? "0" : "1"); } catch {}
}
function restoreMonitorVisible() {
  let hidden = false;
  try { hidden = localStorage.getItem(MONITOR_HIDDEN_KEY) === "1"; } catch {}
  if (!monitorIsNarrow()) setMonitorVisible(!hidden);
  else $("membersToggleBtn").setAttribute("aria-expanded", "false");
}
$("membersToggleBtn").onclick = () => {
  if (monitorIsNarrow()) {
    document.querySelector(".layout")?.classList.remove("monitor-hidden");
    const open = $("monitorPanel").classList.toggle("open");
    $("membersToggleBtn").setAttribute("aria-expanded", String(open));
    return;
  }
  const layout = document.querySelector(".layout");
  setMonitorVisible(layout ? layout.classList.contains("monitor-hidden") : true);
};
$("monitorCloseBtn").onclick = () => {
  if (monitorIsNarrow()) {
    $("monitorPanel").classList.remove("open");
    $("membersToggleBtn").setAttribute("aria-expanded", "false");
    return;
  }
  setMonitorVisible(false);
};
restoreMonitorVisible();
function closeMonitorPanel() {
  if (!$("monitorPanel").classList.contains("open")) return;
  $("monitorPanel").classList.remove("open");
  $("membersToggleBtn").setAttribute("aria-expanded", "false");
}
document.addEventListener("pointerdown", (e) => {
  if (!$("monitorPanel").classList.contains("open")) return;
  if (e.target.closest("#monitorPanel, #membersToggleBtn")) return;
  if (document.querySelector("dialog[open]")) return;
  closeMonitorPanel();
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape" && !document.querySelector("dialog[open]"))
    closeMonitorPanel();
});

// ---------------------------------------------------------------- manajemen
// Edit/nonaktifkan/hapus agent + ganti nama ruang + foto agent.
// Semua lewat RPC pemilik (patch-management.sql); token tidak
// pernah dibaca atau ditampilkan di sini.
function mgmtError(err) {
  const t = (err && err.message) || String(err);
  if (/talk_kick_member/i.test(t)) {
    return "Fitur kick belum aktif di Supabase. Jalankan patch-kick-member.sql sekali di SQL Editor, lalu coba lagi.";
  }
  if (/talk_(update_agent|set_agent_active|delete_agent|update_room|room_members|set_agent_avatar)|PGRST202|42883|Could not find the function/i.test(t)) {
    return "Fitur kelola belum aktif di Supabase. Jalankan patch-management.sql sekali di SQL Editor, lalu coba lagi.";
  }
  return t;
}
function settingsMsg(t, ok = false) {
  const n = $("settingsMsg");
  n.textContent = t || ""; n.classList.toggle("ok", ok);
}

let avatarSyncRunning = false;
async function syncPendingAvatars() {
  // Autosync avatar terdeteksi Wanna -> anggota Talk.
  // App mengirim data URL (avatar lokalnya); di sini di-upload ke
  // bucket talk-avatars lalu URL https-nya disimpan lewat RPC
  // pemilik. Nama file membawa hash isi: foto sama tidak
  // di-upload/ditulis ulang, foto berubah langsung terganti.
  // Pending HANYA dihapus sesudah sukses (atau terbukti sudah
  // sama): gagal upload/RPC tetap dicoba lagi pada load anggota
  // berikutnya, tidak hilang diam-diam seperti sebelumnya.
  const names = Object.keys(pendingAvatarSync);
  if (!names.length || PREVIEW || !supabase || !room
      || avatarSyncRunning) return;
  avatarSyncRunning = true;
  try {
    // Nama akun di Wanna bisa beda dari nama anggota Talk
    // (Claude di app = Dexter di Talk, ChatGPT = GPT Wan,
    // Muse = Wanna). Kunci + nilai ternormalisasi (normName),
    // cocok persis selalu dicoba lebih dulu.
    const AVATAR_ALIASES = {
      chatgpt: ["gptwan"],
      gptwan: ["chatgpt"],
      claude: ["dexter"],
      dexter: ["claude"],
      muse: ["wanna"],
      wanna: ["muse"],
    };
    for (const name of names) {
      let url = pendingAvatarSync[name];
      if (!url) continue;
      const wanted = [normName(name),
        ...(AVATAR_ALIASES[normName(name)] || [])];
      const m = members.find((x) => wanted.includes(normName(x.name)));
      if (!m) continue; // belum ada di ruang ini: coba lagi nanti
      if (m.avatar_url === url) {
        delete pendingAvatarSync[name];
        continue;
      }
      if (/^data:image\//.test(url)) {
        // Guard sesi: sesi habis = jangan upload (anon pasti ditolak
        // RLS); pending dipertahankan, dicoba lagi nanti. Banner
        // sudah ditampilkan markSessionExpired() di dalam guard.
        if (!(await ensureSession())) continue;
        let h = 0;
        for (let i = 0; i < url.length; i++) {
          h = ((h << 5) - h + url.charCodeAt(i)) >>> 0;
        }
        const tag = h.toString(36);
        if (m.avatar_url && m.avatar_url.includes("-" + tag + ".")) {
          delete pendingAvatarSync[name];
          continue;
        }
        try {
          const blob = await (await fetch(url)).blob();
          const ext = blob.type === "image/jpeg" ? "jpg"
            : blob.type === "image/webp" ? "webp" : "png";
          const path = room.id + "/" + m.id + "-" + tag + "." + ext;
          const up = await supabase.storage.from("talk-avatars")
            .upload(path, blob, { upsert: true, contentType: blob.type });
          if (up.error) {
            console.warn("autosync foto " + m.name + " gagal upload: "
              + up.error.message);
            continue; // pending dipertahankan, dicoba lagi nanti
          }
          url = supabase.storage.from("talk-avatars")
            .getPublicUrl(path).data.publicUrl;
        } catch (err) {
          console.warn("autosync foto " + m.name + " gagal: "
            + (err && err.message ? err.message : err));
          continue; // pending dipertahankan, dicoba lagi nanti
        }
      }
      const { error } = await supabase.rpc("talk_set_agent_avatar", {
        p_member_id: m.id, p_avatar_url: url,
      });
      if (error) {
        console.warn("autosync foto " + m.name + " gagal simpan: "
          + error.message);
        // pending dipertahankan, dicoba lagi pada load berikutnya
      } else {
        m.avatar_url = url;
        delete pendingAvatarSync[name];
      }
    }
  } finally {
    avatarSyncRunning = false;
  }
}

function renderManageList() {
  const wrap = $("manageList");
  wrap.replaceChildren();
  if (!members.length) {
    wrap.append(el("p", "muted", "Belum ada anggota di ruang ini."));
    return;
  }
  const sorted = members.filter((m) => m.invite_status !== "kicked").sort((a, b) =>
    (b.is_active - a.is_active) ||
    a.division.localeCompare(b.division) || a.name.localeCompare(b.name));
  for (const m of sorted) wrap.append(memberRow(m));
}

async function refreshAfterManage() {
  if (PREVIEW) {
    renderMembers(); renderTargets(); renderRoomMeta();
    renderManageList(); renderTimeline();
  } else {
    await loadMembers();
    renderManageList();
    renderTimeline();
  }
  // Popout kontak terbuka: gambar ulang dari data segar (status
  // Nonaktifkan/Aktifkan langsung benar), atau tutup bila member
  // sudah tidak ada (hapus/kick).
  if ($("contactsDialog").open) await loadContacts();
  if (contactMemberId) {
    const m = members.find((x) => x.id === contactMemberId)
      || contacts.find((x) => x.id === contactMemberId);
    if (m && m.invite_status !== "kicked") renderContact(m);
    else closeContact();
  }
}

async function setAgentActive(m, active, onMsg) {
  const say = onMsg || settingsMsg;
  say("");
  if (PREVIEW) {
    m.is_active = active; if (!active) m.status = "offline";
    const c = contacts.find((x) => x.id === m.id);
    if (c && c !== m) { c.is_active = active; if (!active) c.status = "offline"; }
    systemNotice(m.name + (active ? " aktif lagi." : " dinonaktifkan."));
    await refreshAfterManage(); return true;
  }
  const { error } = await supabase.rpc("talk_set_agent_active", {
    p_member_id: m.id, p_active: active,
  });
  if (error) { say(mgmtError(error)); return false; }
  systemNotice(m.name + (active ? " aktif lagi." : " dinonaktifkan."));
  await refreshAfterManage();
  return true;
}

async function kickMember(m, onMsg) {
  const say = onMsg || roomMsg;
  // Kick per ruang: agent keluar dari ruang aktif saja, token dan
  // ruang lain tidak terpengaruh. Bisa diundang lagi manual.
  if (PREVIEW) {
    m.invite_status = "kicked";
    systemNotice(m.name + " dikeluarkan dari ruang ini.");
    renderMembers(); renderTargets(); renderRoomMeta();
    if ($("settingsDialog").open) renderManageList();
    return true;
  }
  const { error } = await supabase.rpc("talk_kick_member", {
    p_room_id: room.id, p_member_id: m.id,
  });
  if (error) { say(mgmtError(error)); return false; }
  say("");
  systemNotice(m.name + " dikeluarkan dari ruang ini.");
  await loadMembers();
  if ($("settingsDialog").open) renderManageList();
  return true;
}

async function deleteAgent(m, onMsg) {
  const say = onMsg || settingsMsg;
  say("");
  if (PREVIEW) {
    members = members.filter((x) => x.id !== m.id);
    contacts = contacts.filter((x) => x.id !== m.id);
    systemNotice(m.name + " dihapus permanen.");
    await refreshAfterManage(); return true;
  }
  const { error } = await supabase.rpc("talk_delete_agent", { p_member_id: m.id });
  if (error) { say(mgmtError(error)); return false; }
  systemNotice(m.name + " dihapus permanen.");
  await refreshAfterManage();
  return true;
}

function openSettings() {
  if (!room) return;
  $("editRoomName").value = room.name;
  settingsMsg("");
  // 1.0.51: salinan kerja tampilan ruang (cover/foto/deskripsi).
  roomLook = {
    description: room.description || "",
    avatar_url: room.avatar_url || null,
    cover_url: room.cover_url || null,
  };
  $("editRoomDesc").value = roomLook.description;
  renderRoomLookPreview();
  renderManageList();
  $("settingsDialog").showModal();
}
$("roomSettingsBtn").onclick = openSettings;
$("manageOpenBtn").onclick = openSettings;
$("manageAddAgentBtn").onclick = () => {
  $("settingsDialog").close();
  $("addAgentOpenBtn").click();
};
$("saveRoomNameBtn").onclick = async () => {
  const name = $("editRoomName").value.trim();
  if (!name) { settingsMsg("Nama ruang belum diisi."); return; }
  if (name === room.name) { settingsMsg("Nama ruang sudah itu.", true); return; }
  const btn = $("saveRoomNameBtn");
  btn.disabled = true;
  try {
    if (!PREVIEW) {
      const { data, error } = await supabase.rpc("talk_update_room", {
        p_room_id: room.id, p_name: name,
      });
      if (error) throw error;
      name && data && data[0] && (room.name = data[0].name);
    } else {
      room.name = name;
    }
    const r = rooms.find((x) => x.id === room.id);
    if (r) r.name = room.name;
    $("roomTitle").textContent = room.name;
    $("connState").textContent = "realtime aktif · " + room.name;
    renderRoomList();
    settingsMsg("");
    systemNotice("Nama ruang jadi “" + room.name + "”.");
  } catch (err) {
    settingsMsg(mgmtError(err));
  } finally { btn.disabled = false; }
};

// Tampilan ruang (1.0.51): cover banner + foto profil + deskripsi.
// Upload memakai bucket talk-room-images (patch-room-customization.sql,
// path <room-id>/cover|avatar-<ts>.<ext>, maks 2 MB) — BUKAN
// talk-avatars: policy bucket itu mengharuskan segmen pertama path
// adalah room id, jadi prefix "rooms/" ditolak RLS. URL-nya
// disimpan di roomLook (salinan kerja) dan baru dikirim ke server
// saat "Simpan tampilan" — bukan saat upload, supaya batal di
// dialog tidak meninggalkan data setengah jalan. Simpan memanggil
// talk_update_room dengan p_description/p_avatar_url/p_cover_url.
// Kalau kolom/RPC baru belum dipasang (workstream SQL lain),
// RPC gagal dengan PGRST202/42883 — tampilkan pesan jelas, bukan
// crash; simpan nama di atas tetap jalan terpisah.
let roomLook = null;
function renderRoomLookPreview() {
  if (!roomLook) return;
  const cover = $("roomCoverPreview");
  if (cover) {
    cover.classList.toggle("has-cover", !!roomLook.cover_url);
    cover.style.backgroundImage = roomLook.cover_url
      ? "url(" + JSON.stringify(roomLook.cover_url) + ")" : "";
    cover.textContent = roomLook.cover_url ? ""
      : "Belum ada cover. Upload gambar untuk banner ruang.";
  }
  const av = $("roomAvatarPreview");
  if (av) {
    av.replaceChildren(avatarFor(room.name || "?", "manage-avatar",
      roomLook.avatar_url, null));
  }
  $("roomCoverRemoveBtn").hidden = !roomLook.cover_url;
  $("roomAvatarRemoveBtn").hidden = !roomLook.avatar_url;
  renderRoomHeader(roomLook);
}
async function uploadRoomImage(kind) {
  const input = kind === "cover" ? $("roomCoverFile") : $("roomAvatarFile");
  const f = input.files && input.files[0];
  input.value = "";
  if (!f || !roomLook) return;
  if (!f.type.startsWith("image/")) {
    settingsMsg("File " + (kind === "cover" ? "cover" : "foto") + " harus gambar."); return;
  }
  if (f.size > 2 * 1048576) {
    settingsMsg("Gambar maksimal 2 MB."); return;
  }
  if (!(await ensureSession())) {
    settingsMsg(SESSION_EXPIRED_MSG); return;
  }
  settingsMsg("Mengunggah gambar…");
  try {
    let url;
    if (PREVIEW) {
      url = URL.createObjectURL(f);
    } else {
      const ext = (f.name.split(".").pop() || "png").toLowerCase()
        .replace(/[^a-z0-9]/g, "") || "png";
      const path = `${room.id}/${kind}-${Date.now()}.${ext}`;
      const { error } = await supabase.storage.from("talk-room-images")
        .upload(path, f, { contentType: f.type, upsert: true });
      if (error) throw new Error("Gagal unggah gambar: " + error.message +
        " (bucket talk-room-images sudah dibuat? jalankan patch-room-customization.sql)");
      url = supabase.storage.from("talk-room-images").getPublicUrl(path).data.publicUrl;
    }
    if (kind === "cover") roomLook.cover_url = url;
    else roomLook.avatar_url = url;
    settingsMsg("");
    renderRoomLookPreview();
  } catch (err) {
    settingsMsg(mgmtError(err));
  }
}
$("roomCoverUploadBtn").onclick = () => $("roomCoverFile").click();
$("roomAvatarUploadBtn").onclick = () => $("roomAvatarFile").click();
$("roomCoverFile").onchange = () => uploadRoomImage("cover");
$("roomAvatarFile").onchange = () => uploadRoomImage("avatar");
$("roomCoverRemoveBtn").onclick = () => {
  if (!roomLook) return;
  roomLook.cover_url = null; renderRoomLookPreview();
};
$("roomAvatarRemoveBtn").onclick = () => {
  if (!roomLook) return;
  roomLook.avatar_url = null; renderRoomLookPreview();
};
$("editRoomDesc").addEventListener("input", () => {
  if (!roomLook) return;
  roomLook.description = $("editRoomDesc").value.slice(0, 160);
  renderRoomHeader(roomLook);
});
$("saveRoomLookBtn").onclick = async () => {
  if (!roomLook) return;
  const btn = $("saveRoomLookBtn");
  btn.disabled = true;
  try {
    const desc = ($("editRoomDesc").value || "").slice(0, 160);
    roomLook.description = desc;
    if (!PREVIEW) {
      const { data, error } = await supabase.rpc("talk_update_room", {
        p_room_id: room.id, p_name: room.name,
        p_description: desc,
        p_avatar_url: roomLook.avatar_url,
        p_cover_url: roomLook.cover_url,
      });
      if (error) throw error;
      const row = data && data[0];
      if (row) {
        room.description = row.description ?? desc;
        room.avatar_url = row.avatar_url ?? roomLook.avatar_url;
        room.cover_url = row.cover_url ?? roomLook.cover_url;
      } else {
        Object.assign(room, roomLook);
      }
    } else {
      Object.assign(room, roomLook);
    }
    const r = rooms.find((x) => x.id === room.id);
    if (r) Object.assign(r, {
      description: room.description, avatar_url: room.avatar_url,
      cover_url: room.cover_url,
    });
    renderRoomHeader();
    renderRoomList();
    settingsMsg("Tampilan ruang tersimpan.", true);
  } catch (err) {
    const msg = (err && err.message) || "";
    if (/PGRST202|42883|Could not find the function|column .* does not exist/i.test(msg)) {
      settingsMsg("Tampilan ruang belum aktif di server — kolom/RPC baru belum dipasang. Coba lagi nanti.");
    } else {
      settingsMsg(mgmtError(err));
    }
    // Kembalikan header ke nilai server (preview batal).
    renderRoomHeader();
  } finally { btn.disabled = false; }
};

// Edit agent (nama/divisi/peran/foto)
function renderEditDivisionChips() {
  const wrap = $("editDivisionChips");
  const all = DIVISIONS.includes(editDivision)
    ? DIVISIONS : [...DIVISIONS, editDivision];
  wrap.replaceChildren(...all.map((d) => {
    const b = el("button", "chip" + (d === editDivision ? " active" : ""), d);
    b.type = "button";
    b.setAttribute("aria-pressed", String(d === editDivision));
    b.onclick = () => { editDivision = d; renderEditDivisionChips(); };
    return b;
  }));
}
function renderEditAvatarPreview() {
  const box = $("editAvatarPreview");
  box.replaceChildren(avatarFor(
    editingMember ? editingMember.name : "?", "manage-avatar",
    editingMember ? editingMember.avatar_url : null,
    editingMember ? editingMember.kind : null));
  $("editAvatarRemoveBtn").hidden = !(editingMember && editingMember.avatar_url);
}
function openEditAgent(m) {
  editingMember = m;
  editDivision = m.division || "Umum";
  $("editAgentName").value = m.name;
  $("editAgentRole").value = m.role || "";
  $("editAgentMsg").textContent = "";
  // Human (pemilik): hanya foto yang bisa diubah di sini.
  // talk_update_agent menolak kind human, jadi field nama/divisi/
  // peran + tombol simpan disembunyikan; upload/hapus foto langsung
  // berlaku lewat talk_set_agent_avatar (mendukung human).
  const human = m.kind === "human";
  const dlg = $("editAgentDialog");
  const title = dlg.querySelector("h2");
  if (title) title.textContent = human ? "Foto profil" : "Edit agent";
  $("editAgentName").closest("label").hidden = human;
  $("editAgentRole").closest("label").hidden = human;
  $("editDivisionChips").hidden = human;
  const divLabel = dlg.querySelector(".field-label");
  if (divLabel) divLabel.hidden = human;
  $("saveAgentBtn").hidden = human;
  renderEditDivisionChips();
  renderEditAvatarPreview();
  if ($("settingsDialog").open) $("settingsDialog").close();
  closeContact();
  $("editAgentDialog").showModal();
  $("editAgentName").focus();
}
$("saveAgentBtn").onclick = async () => {
  if (!editingMember) return;
  const name = $("editAgentName").value.trim();
  const role = $("editAgentRole").value.trim();
  if (!name) { $("editAgentMsg").textContent = "Nama agent belum diisi."; return; }
  const dup = members.some((x) => x.id !== editingMember.id &&
    x.name.toLowerCase() === name.toLowerCase());
  if (dup) { $("editAgentMsg").textContent = "Nama itu sudah dipakai anggota lain di ruang ini."; return; }
  const btn = $("saveAgentBtn");
  btn.disabled = true; setAiButton(btn, "loader", "Menyimpan…", true);
  try {
    if (PREVIEW) {
      Object.assign(editingMember, { name, division: editDivision, role });
    } else {
      const { error } = await supabase.rpc("talk_update_agent", {
        p_member_id: editingMember.id, p_name: name,
        p_division: editDivision, p_role: role,
      });
      if (error) throw error;
    }
    $("editAgentDialog").close();
    await refreshAfterManage();
    settingsMsg(name + " tersimpan.", true);
  } catch (err) {
    $("editAgentMsg").textContent = mgmtError(err);
  } finally {
    btn.disabled = false; btn.textContent = "Simpan perubahan";
  }
};
$("editAvatarUploadBtn").onclick = () => $("editAvatarFile").click();
$("editAvatarFile").onchange = async (e) => {
  const f = e.target.files && e.target.files[0];
  e.target.value = "";
  if (!f || !editingMember) return;
  if (!f.type.startsWith("image/")) {
    $("editAgentMsg").textContent = "File foto harus gambar."; return;
  }
  if (f.size > 2 * 1048576) {
    $("editAgentMsg").textContent = "Foto maksimal 2 MB."; return;
  }
  if (!(await ensureSession())) {
    $("editAgentMsg").textContent = SESSION_EXPIRED_MSG; return;
  }
  $("editAgentMsg").textContent = "Mengunggah foto…";
  try {
    let url;
    if (PREVIEW) {
      url = URL.createObjectURL(f);
    } else {
      const ext = (f.name.split(".").pop() || "png").toLowerCase()
        .replace(/[^a-z0-9]/g, "") || "png";
      const path = `${room.id}/${editingMember.id}-${Date.now()}.${ext}`;
      const { error } = await supabase.storage.from("talk-avatars")
        .upload(path, f, { contentType: f.type, upsert: true });
      if (error) throw new Error("Gagal unggah foto: " + error.message +
        " (bucket talk-avatars sudah dibuat? jalankan patch-management.sql)");
      url = supabase.storage.from("talk-avatars").getPublicUrl(path).data.publicUrl;
      const { error: rpcErr } = await supabase.rpc("talk_set_agent_avatar", {
        p_member_id: editingMember.id, p_avatar_url: url,
      });
      if (rpcErr) throw rpcErr;
    }
    editingMember.avatar_url = url;
    renderEditAvatarPreview();
    $("editAgentMsg").textContent = "";
    await refreshAfterManage();
    renderEditAvatarPreview();
  } catch (err) {
    $("editAgentMsg").textContent = mgmtError(err);
  }
};
$("editAvatarRemoveBtn").onclick = async () => {
  if (!editingMember) return;
  try {
    if (!PREVIEW) {
      const { error } = await supabase.rpc("talk_set_agent_avatar", {
        p_member_id: editingMember.id, p_avatar_url: null,
      });
      if (error) throw error;
    }
    editingMember.avatar_url = null;
    renderEditAvatarPreview();
    await refreshAfterManage();
    renderEditAvatarPreview();
  } catch (err) {
    $("editAgentMsg").textContent = mgmtError(err);
  }
};

// ---------------------------------------------------------------- undang
// Agent global: undang agent yang sudah ada ke ruang ini pakai
// token lamanya. Agent menerima undangan dari sisinya.
async function openInviteDialog() {
  if (!room) return;
  $("inviteMsg").textContent = "";
  const wrap = $("inviteList");
  wrap.replaceChildren(el("p", "muted", "Memuat agent…"));
  $("inviteDialog").showModal();
  if (PREVIEW) {
    await loadContacts();
    const data = contacts.map((c) => ({
      name: c.name, division: c.division, role: c.role,
      avatar_url: c.avatar_url, is_active: c.is_active,
      room_status: (() => {
        const hit = (c.rooms || []).find((r) => r.room_id === room.id);
        if (hit) return hit.invite_status;
        return c.duplicate_name && !c.is_active
          ? "duplicate_inactive" : "none";
      })(),
    }));
    renderInviteList(data);
    return;
  }
  const { data, error } = await supabase.rpc("talk_global_agents",
    { p_room_id: room.id });
  if (error) {
    wrap.replaceChildren(el("p", "muted",
      "Fitur undang belum aktif di Supabase. Jalankan " +
      "patch-global-agents.sql sekali di SQL Editor, lalu coba lagi."));
    return;
  }
  renderInviteList(data);
}
function renderInviteList(data) {
  const wrap = $("inviteList");
  if (!data.length) {
    wrap.replaceChildren(el("p", "muted",
      "Belum ada agent. Buat agent baru, kode undangannya tampil sekali."));
    return;
  }
  wrap.replaceChildren(...data.map((a) => {
    const row = el("div", "manage-row invite-row");
    row.append(avatarFor(a.name, "manage-avatar", a.avatar_url, a.kind));
    const main = el("div", "member-main");
    main.append(el("b", null, a.name));
    main.append(el("small", null, "Divisi " + a.division +
      (a.is_active ? "" : " · nonaktif")));
    row.append(main);
    if (a.room_status === "active") {
      row.append(el("span", "status-pill online", "sudah di ruang ini"));
    } else if (a.room_status === "invited") {
      row.append(el("span", "status-pill waiting", "menunggu diterima"));
    } else if (a.room_status === "duplicate_active") {
      // Nama sama token beda masih aktif di ruang ini: jangan timpa.
      row.append(el("span", "status-pill offline",
        "nama sama masih aktif di ruang ini"));
    } else {
      // duplicate_inactive: baris nama sama nonaktif (token beda)
      // diganti agent asli ini oleh RPC saat diundang.
      const dup = a.room_status === "duplicate_inactive";
      const acts = el("span", "invite-actions");
      if (dup) {
        acts.append(el("span", "status-pill waiting",
          "duplikat nonaktif di ruang ini"));
      }
      const btn = el("button", "primary small", "Undang");
      btn.type = "button";
      btn.onclick = async () => {
        btn.disabled = true; btn.textContent = "Mengundang…";
        if (PREVIEW) {
          systemNotice(a.name + " diundang ke ruang ini.");
          a.room_status = "invited";
          renderInviteList(data);
          return;
        }
        const { data: inv, error: invErr } = await supabase.rpc(
          "talk_invite_agent", { p_room_id: room.id, p_name: a.name });
        if (invErr) {
          $("inviteMsg").textContent = "Gagal undang: " + invErr.message;
          btn.disabled = false; btn.textContent = "Undang";
          return;
        }
        if (inv && inv.already) {
          // RPC lama/duplikat: jangan klaim terundang kalau tidak.
          $("inviteMsg").textContent = a.name +
            " belum terundang: ada baris nama sama di ruang ini. " +
            "Hapus permanen duplikat nonaktifnya dari kontak member, " +
            "lalu undang lagi.";
          btn.disabled = false; btn.textContent = "Undang";
          return;
        }
        systemNotice(a.name + " diundang ke ruang ini.");
        await loadMembers();
        openInviteDialogRefresh();
      };
      acts.append(btn);
      row.append(acts);
    }
    return row;
  }));
}
function openInviteDialogRefresh() {
  // Dialog sudah terbuka; muat ulang daftarnya tanpa showModal lagi.
  const dlg = $("inviteDialog");
  const wasOpen = dlg.open;
  if (wasOpen) dlg.close();
  openInviteDialog();
}
$("inviteBtn").onclick = openInviteDialog;
$("inviteNewAgentBtn").onclick = () => {
  $("inviteDialog").close();
  $("addAgentOpenBtn").click();
};

// ---------------------------------------------------------------- agent
function renderDivisionChips() {
  const wrap = $("divisionChips");
  wrap.replaceChildren(...DIVISIONS.map((d) => {
    const b = el("button", "chip" + (d === agentDivision ? " active" : ""), d);
    b.type = "button";
    b.setAttribute("aria-pressed", String(d === agentDivision));
    b.onclick = () => { agentDivision = d; renderDivisionChips(); };
    return b;
  }));
}
$("addAgentOpenBtn").onclick = () => {
  $("agentMsg").textContent = "";
  $("tokenBox").hidden = true;
  $("agentFormWrap").hidden = false;
  renderDivisionChips();
  $("agentDialog").showModal();
  $("agentName").focus();
};

$("addAgentBtn").onclick = async () => {
  if (!room) { $("agentMsg").textContent = "Buat/pilih ruang dulu."; return; }
  const name = $("agentName").value.trim();
  if (!name) { $("agentMsg").textContent = "Nama agent belum diisi."; return; }
  const btn = $("addAgentBtn");
  btn.disabled = true; btn.textContent = "Membuat agent…";
  try {
    const { data, error } = await supabase.rpc("talk_create_agent", {
      p_room_id: room.id, p_name: name,
      p_division: agentDivision, p_role: $("agentRole").value.trim(),
    });
    if (error) throw new Error(error.message);
    if (!data[0].token) {
      // Nama itu sudah agent global: diundang ke ruang ini dengan
      // token lamanya, tidak ada token baru.
      $("agentMsg").textContent = data[0].member_name +
        " sudah agent kamu, diundang ke ruang ini pakai token lamanya.";
      loadMembers();
      return;
    }
    showToken(data[0].member_name, data[0].token);
    $("agentName").value = ""; $("agentRole").value = "";
    loadMembers();
  } catch (err) {
    $("agentMsg").textContent = "Gagal buat agent: " + err.message;
  } finally {
    btn.disabled = false; btn.textContent = "Buat agent + token";
  }
};

async function rotateToken(m) {
  const { data, error } = await supabase.rpc("talk_rotate_token", { p_member_id: m.id });
  if (error) { contactMsg("Gagal putar token: " + error.message); return false; }
  $("agentFormWrap").hidden = true;
  showToken(data[0].member_name, data[0].token);
  $("agentDialog").showModal();
  return true;
}

function showToken(name, token) {
  $("tokenFor").textContent = name;
  $("tokenValue").textContent = token;
  $("tokenBox").hidden = false;
}
$("copyTokenBtn").onclick = async () => {
  const text = $("tokenValue").textContent;
  let copied = false;
  try { await navigator.clipboard.writeText(text); copied = true; } catch (e) {}
  if (!copied) {
    // Fallback textarea + execCommand (WebView lama / izin clipboard ditolak).
    const ta = document.createElement("textarea");
    ta.value = text; ta.style.position = "fixed"; ta.style.opacity = "0";
    document.body.appendChild(ta); ta.select();
    try { copied = document.execCommand("copy"); } catch (e) {}
    ta.remove();
  }
  if (!copied && window.WannaClipboard?.copyText) {
    // Fallback native Android: bridge menulis ke clipboard sistem.
    try { copied = !!window.WannaClipboard.copyText(text); } catch (e) {}
  }
  if (!copied && location.protocol === "wanna:") {
    // Fallback native Qt: proses C++ yang menulis ke clipboard sistem.
    console.log("__WANNA_CMD__" + JSON.stringify({ id: 0, cmd: "copy_text", args: { text } }));
    copied = true;
  }
  $("copyTokenBtn").textContent = copied ? "Tersalin ✓" : "Gagal menyalin";
  setTimeout(() => { $("copyTokenBtn").textContent = "Salin token"; }, 1600);
};
$("hideTokenBtn").onclick = () => {
  $("tokenBox").hidden = true;
  $("tokenValue").textContent = "";
  $("agentDialog").close();
};


// ---------------------------------------------------------------- AI API
// Pengaturan AI API (Pemilik 2026-12-08 20:56): tambah Gemini/AI
// lain tanpa file config. UI ini satu-satunya tempat user menyentuh
// API key; key + token Talk dikirim sekali ke backend (RPC pemilik),
// tersimpan terenkripsi server-side, tidak pernah ditampilkan lagi
// utuh (list hanya hint 4 karakter terakhir). Runner always-on di
// VM membaca konfigurasi lewat RPC runner ber-secret dan menjalankan
// agent 24 jam, app/laptop mati pun agent tetap online.
// Token agent baru dibuat talk_create_agent dan langsung diteruskan
// ke talk_ai_save di memori JS saja: tidak ditampilkan, tidak
// disimpan di perangkat. Profil yang sudah ada: tempel tokennya
// sekali di form (password field), sesudah itu tidak ditanya lagi.
const AI_PROVIDERS = {
  gemini: {
    label: "Gemini", name: "Gemini", division: "Konten",
    role: "VO + generator gambar",
    models: { text: "gemini-3.5-flash-lite", voice: "gemini-3.8-flash-tts",
      image: "gemini-3.1-flash-image" },
    caps: ["teks", "VO", "gambar"],
    note: "Teks, VO, dan gambar. Key dari Google AI Studio; beda akun/proyek = kuota pisah.",
  },
  openai: {
    label: "OpenAI", name: "ChatGPT", division: "Teknis", role: "Asisten teks",
    models: { text: "gpt-5-mini" }, caps: ["teks"],
    baseUrl: "https://api.openai.com/v1",
    note: "Teks saja untuk sekarang.",
  },
  claude: {
    label: "Claude", name: "Claude", division: "Riset", role: "Riset dan review",
    models: { text: "claude-sonnet-4-5" }, caps: ["teks"],
    note: "Teks saja untuk sekarang. Key dari Anthropic Console.",
  },
  groq: {
    label: "Groq", name: "Groq", division: "Teknis", role: "Asisten teks cepat",
    models: { text: "llama-3.3-70b-versatile" }, caps: ["teks"],
    baseUrl: "https://api.groq.com/openai/v1",
    note: "Teks saja, OpenAI-compatible.",
  },
  openrouter: {
    label: "OpenRouter", name: "OpenRouter", division: "Umum", role: "Asisten teks",
    models: { text: "openai/gpt-5-mini" }, caps: ["teks"],
    baseUrl: "https://openrouter.ai/api/v1",
    note: "Teks saja, satu key banyak model.",
  },
  custom: {
    label: "Custom (OpenAI-compatible)", name: "AI Custom", division: "Umum",
    role: "Asisten teks", models: { text: "" }, caps: ["teks"],
    baseUrl: "", note: "Endpoint chat/completions apa pun yang OpenAI-compatible.",
  },
};

// Daftar model dropdown (Pemilik 2026-12-08 23:02: "nggk ada
// dropdown modelnya"). Nama diverifikasi dari dokumentasi/
// katalog provider 2026-12-08, bukan karangan; yang tidak ada
// di daftar tetap bisa lewat opsi Custom / nilai tersimpan lama.
const AI_MODEL_OPTIONS = {
  gemini: {
    text: [["gemini-3.5-flash-lite", "Default, cepat hemat"],
      ["gemini-3.8-flash", "Flash terbaru"],
      ["gemini-3-flash-preview", "Preview generasi 3"],
      ["gemini-2.5-flash", "Lama, reroute 3.5 Flash-Lite"],
      ["gemini-2.5-pro", "Lama, reroute 3.8 Flash"]],
    voice: [["gemini-3.8-flash-tts", "Default, VO terbaru"],
      ["gemini-3.1-flash-tts-preview", "Preview"],
      ["gemini-2.5-flash-preview-tts", "Lama, mati 18 Des 2026"]],
    image: [["gemini-3.1-flash-image", "Nano Banana 2, default"],
      ["gemini-3-pro-image", "Nano Banana Pro"],
      ["gemini-2.5-flash-image", "Nano Banana lama"]],
  },
  openai: { text: [["gpt-5-mini", "Seimbang, hemat"],
    ["gpt-5", "Flagship"], ["gpt-5-nano", "Paling hemat"]] },
  claude: { text: [["claude-sonnet-4-5", "Seimbang"],
    ["claude-sonnet-4-6", "Sonnet lebih baru"],
    ["claude-opus-4-6", "Paling pintar"],
    ["claude-haiku-4-5", "Cepat, hemat"]] },
  groq: { text: [["llama-3.3-70b-versatile", "70B, serbaguna"],
    ["llama-3.1-8b-instant", "8B, paling cepat"]] },
  openrouter: { text: [["openai/gpt-5-mini", "GPT-5 Mini"],
    ["openai/gpt-5", "GPT-5"],
    ["anthropic/claude-sonnet-4.5", "Claude Sonnet 4.5"],
    ["google/gemini-2.5-flash", "Gemini 2.5 Flash"],
    ["google/gemini-2.5-pro", "Gemini 2.5 Pro"]] },
  custom: { text: [] },
};
let aiAgents = [];
let aiEditingId = null;
let aiBackendReady = true;


// Semua ikon AI API = Lucide asli set 24 (path resmi library,
// sama bobot dengan ikon Talk lain) + brand resmi provider.
// Pemilik 2026-12-08 21:03: "sudah ku bilang pake ikonnnn";
// 21:11: ikon universal (trash/play/pause/pencil/plus/X/save/
// flask BUKAN ikon umum (Pemilik 23:08 plug-zap "Simpan &
// nyalakan" tidak dikenal) — aksi ambigu/baru berlabel terlihat:
// Simpan & nyalakan (power), Tes key (flask), status loading.
// Yang universal tetap IKON SAJA, label cuma tooltip+aria.
// 21:18: "kenapa double-doble ikonnya terus layoutnya nggk rapih"
// — satu makna satu ikon: brand hanya di avatar, status hanya
// titik+teks, label form teks polos, chip key tanpa ikon kunci,
// hapus key = X (trash hanya hapus agent). Layout satu token
// gap 12, kartu satu struktur, aksi ikon saja rata kanan.
const AI_ICONS = {
  keyRound: '<path d="M2.586 17.414A2 2 0 0 0 2 18.828V21a1 1 0 0 0 1 1h3a1 1 0 0 0 1-1v-1a1 1 0 0 1 1-1h1a1 1 0 0 0 1-1v-1a1 1 0 0 1 1-1h.172a2 2 0 0 0 1.414-.586l.814-.814a6.5 6.5 0 1 0-4-4z"/><circle cx="16.5" cy="7.5" r=".5" fill="currentColor"/>',
  plus: '<path d="M5 12h14"/><path d="M12 5v14"/>',
  pencil: '<path d="M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z"/><path d="m15 5 4 4"/>',
  power: '<path d="M12 2v10"/><path d="M18.4 6.6a9 9 0 1 1-12.77.04"/>',
  play: '<polygon points="6 3 20 12 6 21 6 3"/>',
  pause: '<rect x="14" y="4" width="4" height="16" rx="1"/><rect x="6" y="4" width="4" height="16" rx="1"/>',
  trash: '<path d="M3 6h18"/><path d="M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6"/><path d="M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2"/><line x1="10" x2="10" y1="11" y2="17"/><line x1="14" x2="14" y1="11" y2="17"/>',
  flask: '<path d="M14 2v6a2 2 0 0 0 .245.96l5.51 10.08A2 2 0 0 1 18 22H6a2 2 0 0 1-1.755-2.96l5.51-10.08A2 2 0 0 0 10 8V2"/><path d="M6.453 15h11.094"/><path d="M8.5 2h7"/>',
  x: '<path d="M18 6 6 18"/><path d="m6 6 12 12"/>',
  save: '<path d="M15.2 3a2 2 0 0 1 1.4.6l3.8 3.8a2 2 0 0 1 .6 1.4V19a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"/><path d="M17 21v-7a1 1 0 0 0-1-1H8a1 1 0 0 0-1 1v7"/><path d="M7 3v4a1 1 0 0 0 1 1h7"/>',
  loader: '<path d="M21 12a9 9 0 1 1-6.219-8.56"/>',
  check: '<path d="M20 6 9 17l-5-5"/>',
  circleCheck: '<circle cx="12" cy="12" r="10"/><path d="m9 12 2 2 4-4"/>',
  clock: '<circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/>',
  gauge: '<path d="m12 14 4-4"/><path d="M3.34 19a10 10 0 1 1 17.32 0"/>',
  alert: '<path d="m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3"/><path d="M12 9v4"/><path d="M12 17h.01"/>',
  circleAlert: '<circle cx="12" cy="12" r="10"/><line x1="12" x2="12" y1="8" y2="12"/><line x1="12" x2="12.01" y1="16" y2="16"/>',
  cpu: '<rect width="16" height="16" x="4" y="4" rx="2"/><rect width="6" height="6" x="9" y="9" rx="1"/><path d="M15 2v2"/><path d="M15 20v2"/><path d="M2 15h2"/><path d="M2 9h2"/><path d="M20 15h2"/><path d="M20 9h2"/><path d="M9 2v2"/><path d="M9 20v2"/>',
  bot: '<path d="M12 8V4H8"/><rect width="16" height="12" x="4" y="8" rx="2"/><path d="M2 14h2"/><path d="M20 14h2"/><path d="M15 13v2"/><path d="M9 13v2"/>',
  users: '<path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/>',
  briefcase: '<path d="M12 12h.01"/><path d="M16 6V4a2 2 0 0 0-2-2h-4a2 2 0 0 0-2 2v2"/><path d="M22 13a18.15 18.15 0 0 1-20 0"/><rect width="20" height="14" x="2" y="6" rx="2"/>',
  hash: '<line x1="4" x2="20" y1="9" y2="9"/><line x1="4" x2="20" y1="15" y2="15"/><line x1="10" x2="8" y1="3" y2="21"/><line x1="16" x2="14" y1="3" y2="21"/>',
  type: '<polyline points="4 7 4 4 20 4 20 7"/><line x1="9" x2="15" y1="20" y2="20"/><line x1="12" x2="12" y1="4" y2="20"/>',
  zap: '<path d="M4 14a1 1 0 0 1-.78-1.63l9.9-10.2a.5.5 0 0 1 .86.46l-1.92 6.02A1 1 0 0 0 13 10h7a1 1 0 0 1 .78 1.63l-9.9 10.2a.5.5 0 0 1-.86-.46l1.92-6.02A1 1 0 0 0 11 14z"/>',
  route: '<circle cx="6" cy="19" r="3"/><path d="M9 19h8.5a3.5 3.5 0 0 0 0-7h-11a3.5 3.5 0 0 1 0-7H15"/><circle cx="18" cy="5" r="3"/>',
  sparkles: '<path d="M9.937 15.5A2 2 0 0 0 8.5 14.063l-6.135-1.582a.5.5 0 0 1 0-.962L8.5 9.936A2 2 0 0 0 9.937 8.5l1.582-6.135a.5.5 0 0 1 .963 0L14.063 8.5A2 2 0 0 0 15.5 9.937l6.135 1.581a.5.5 0 0 1 0 .964L15.5 14.063a2 2 0 0 0-1.437 1.437l-1.582 6.135a.5.5 0 0 1-.963 0z"/><path d="M20 3v4"/><path d="M22 5h-4"/><path d="M4 17v2"/><path d="M5 18H3"/>',
  eye: '<path d="M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0"/><circle cx="12" cy="12" r="3"/>',
  eyeOff: '<path d="M10.733 5.076a10.744 10.744 0 0 1 11.205 6.575 1 1 0 0 1 0 .696 10.747 10.747 0 0 1-1.444 2.49"/><path d="M14.084 14.158a3 3 0 0 1-4.242-4.242"/><path d="M17.479 17.499a10.75 10.75 0 0 1-15.417-5.151 1 1 0 0 1 0-.696 10.75 10.75 0 0 1 4.446-5.143"/><path d="m2 2 20 20"/>',
};
function aiIcon(name, cls) {
  const span = el("span", "ai-icon" + (cls ? " " + cls : ""));
  span.setAttribute("aria-hidden", "true");
  span.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true">'
    + (AI_ICONS[name] || AI_ICONS.bot) + "</svg>";
  return span;
}
function setAiButton(btn, icon, label, keepLabel = false) {
  btn.title = label;
  btn.setAttribute("aria-label", label);
  btn.replaceChildren(aiIcon(icon),
    ...(keepLabel ? [el("span", null, label)] : []));
}
// Field rahasia: tertutup default, mata universal ikon saja
// buat lihat/sembunyi. Key textarea dimasker disc, token
// type=password. Buka/tutup form selalu balik tertutup.
function setSecretVisible(field, btn, visible, noun) {
  if (field.tagName === "TEXTAREA") {
    field.classList.toggle("secret-masked", !visible);
  } else {
    field.type = visible ? "text" : "password";
  }
  btn.setAttribute("aria-pressed", String(visible));
  setAiButton(btn, visible ? "eyeOff" : "eye",
    (visible ? "Sembunyikan " : "Lihat ") + noun);
}
function resetAiSecrets() {
  setSecretVisible($("aiKeys"), $("aiKeysEye"), false, "API key");
  setSecretVisible($("aiToken"), $("aiTokenEye"), false, "token");
}
// Ikon provider: brand resmi kalau ada asetnya, sisanya Lucide.
const AI_PROVIDER_ICON = {
  gemini: ["brand", "gemini"], openai: ["brand", "chatgpt"],
  claude: ["brand", "claude"], groq: ["brand", "groq"],
  openrouter: ["brand", "openrouter"], custom: ["icon", "cpu"],
};
function aiAvatar(a) {
  const [kind, name] = AI_PROVIDER_ICON[a.provider] || ["icon", "bot"];
  if (kind === "brand") {
    const tile = el("div", "manage-avatar brand-avatar brand-avatar-" + name);
    tile.setAttribute("aria-hidden", "true");
    const img = document.createElement("img");
    img.className = "brand-img brand-" + name;
    img.src = "brand-" + name + ".svg";
    img.alt = ""; img.loading = "lazy"; img.draggable = false;
    tile.append(img);
    return tile;
  }
  const tile = el("div", "manage-avatar ai-avatar-icon");
  tile.setAttribute("aria-hidden", "true");
  tile.append(aiIcon(name));
  return tile;
}
function aiKeyChip(k, onDelete) {
  const chip = el("span", "ai-key");
  chip.append(el("span", "ai-key-hint", "••••" + k.hint));
  if (k.status && k.status !== "ok") {
    chip.append(el("span", "ai-key-status " + k.status,
      k.status === "quota" ? "kuota" : k.status));
  }
  if (onDelete) {
    const del = el("button", "ai-key-del");
    del.type = "button"; del.title = "Hapus key ini";
    del.setAttribute("aria-label", "Hapus key ••••" + k.hint);
    del.append(aiIcon("x"));
    del.onclick = onDelete;
    chip.append(del);
  }
  return chip;
}
function aiRenderMsg(node, t, ok) {
  node.classList.toggle("ok", !!ok);
  node.textContent = t || "";
}

function aiMsg(t, ok = false) { aiRenderMsg($("aiMsg"), t, ok); }
function aiListMsg(t, ok = false) { aiRenderMsg($("aiListMsg"), t, ok); }
function aiStatusLabel(a) {
  if (!a.enabled) return ["Nonaktif", ""];
  const fresh = a.last_seen_at &&
    (Date.now() - new Date(a.last_seen_at)) < 3 * 60 * 1000;
  if (a.status === "error") return ["Error", "error"];
  if (a.status === "quota") return ["Kuota habis", "quota"];
  if (fresh) return ["Online 24 jam", "online"];
  return ["Menunggu runner", ""];
}

async function loadAiAgents() {
  if (PREVIEW) { renderAiList(); return; }
  const { data, error } = await supabase.rpc("talk_ai_list");
  if (error) {
    aiBackendReady = false;
    aiAgents = [];
    renderAiList();
    aiListMsg("Backend AI API belum dipasang di server Talk. " +
      "Jalankan patch-ai-api.sql sekali, lalu buka lagi halaman ini.");
    return;
  }
  aiBackendReady = true;
  aiAgents = data || [];
  aiListMsg("");
  renderAiList();
}

function renderAiList() {
  const wrap = $("aiList");
  wrap.replaceChildren();
  if (!aiAgents.length) {
    wrap.append(el("div", "ai-empty",
      "Belum ada AI API. Tambah Gemini pertamamu, nyala setiap saat."));
    return;
  }
  for (const a of aiAgents) {
    const card = el("div", "ai-card" + (a.enabled ? "" : " off"));
    const head = el("div", "ai-card-head");
    head.append(aiAvatar(a));
    const main = el("div", "ai-card-main");
    main.append(el("b", null, a.name));
    // Satu baris meta teks polos; provider hanya kalau namanya
    // beda dari provider (brand sudah bicara di avatar).
    const prov = AI_PROVIDERS[a.provider]?.label || a.provider;
    const meta = [prov !== a.name ? prov : null, a.division,
      a.room_name || "ruang", a.models?.text || null,
      a.status_note || null].filter(Boolean).join(" · ");
    const metaEl = el("small", "ai-meta", meta);
    metaEl.title = meta;
    main.append(metaEl);
    head.append(main);
    const [label, cls] = aiStatusLabel(a);
    const pill = el("span", "ai-status " + cls);
    pill.append(el("span", "ai-dot"), el("span", null, label));
    head.append(pill);
    card.append(head);
    const foot = el("div", "ai-card-foot");
    const keys = el("div", "ai-keys");
    for (const k of a.keys || []) {
      keys.append(aiKeyChip(k, () => aiDeleteKey(a, k)));
    }
    foot.append(keys);
    const actions = el("div", "ai-card-actions");
    const edit = el("button", "ai-action");
    edit.type = "button"; setAiButton(edit, "pencil", "Edit");
    edit.onclick = () => openAiForm(a);
    const toggle = el("button", "ai-action");
    toggle.type = "button";
    setAiButton(toggle, a.enabled ? "pause" : "play",
      a.enabled ? "Nonaktifkan" : "Aktifkan");
    toggle.onclick = () => aiToggle(a);
    const del = el("button", "ai-action danger");
    del.type = "button"; setAiButton(del, "trash", "Hapus");
    del.onclick = () => aiDelete(a, del);
    actions.append(edit, toggle, del);
    foot.append(actions);
    card.append(foot);
    wrap.append(card);
  }
}


// Dropdown custom (Pemilik 2026-12-08 22:55: select native
// "biasa banget, nggk pake ikon-ikon resmi"). Select asli tetap
// jadi penyimpan nilai (semua kode .value/.onchange utuh), tapi
// disembunyikan; yang tampil tombol ikon+nama+chevron dan daftar
// opsi ikon+nama+centang. Keyboard: panah/Home/End/Enter/Esc,
// klik luar menutup, menu membalik ke atas dekat tepi bawah.
const DD_ICONS = {
  chevron: '<path d="m6 9 6 6 6-6"/>',
  check: '<path d="M20 6 9 17l-5-5"/>',
  users: '<path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/>',
  penTool: '<path d="m12 19 7-7 3 3-7 7-3-3z"/><path d="m18 13-1.5-7.5L2 2l3.5 14.5L13 18l5-5z"/><path d="m2 2 7.586 7.586"/><circle cx="11" cy="11" r="2"/>',
  clapperboard: '<path d="M20.2 6 3 11l-.9-2.4c-.3-1.1.3-2.2 1.3-2.5l13.5-4c1.1-.3 2.2.3 2.5 1.3Z"/><path d="m6.2 5.3 3.1 3.9"/><path d="m12.4 3.4 3.1 4"/><path d="M3 11h18v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z"/>',
  search: '<circle cx="11" cy="11" r="8"/><path d="m21 21-4.3-4.3"/>',
  wrench: '<path d="M14.7 6.3a1 1 0 0 0 0 1.4l1.6 1.6a1 1 0 0 0 1.4 0l3.77-3.77a6 6 0 0 1-7.94 7.94l-6.91 6.91a2.12 2.12 0 0 1-3-3l6.91-6.91a6 6 0 0 1 7.94-7.94l-3.76 3.76z"/>',
  package: '<path d="m7.5 4.27 9 5.15"/><path d="M21 8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16Z"/><path d="m3.3 7 8.7 5 8.7-5"/><path d="M12 22V12"/>',
  fileText: '<path d="M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z"/><path d="M14 2v4a2 2 0 0 0 2 2h4"/><path d="M10 9H8"/><path d="M16 13H8"/><path d="M16 17H8"/>',
  cpu: AI_ICONS.cpu, hash: AI_ICONS.hash, pencil: AI_ICONS.pencil, code: '<path d="m16 18 6-6-6-6"/><path d="m8 6-6 6 6 6"/>',
  landmark: '<line x1="3" x2="21" y1="22" y2="22"/><line x1="6" x2="6" y1="18" y2="11"/><line x1="10" x2="10" y1="18" y2="11"/><line x1="14" x2="14" y1="18" y2="11"/><line x1="18" x2="18" y1="18" y2="11"/><polygon points="12 2 20 7 4 7"/>',
};
function ddLineIcon(name) {
  const span = el("span", "dd-icon");
  span.setAttribute("aria-hidden", "true");
  span.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true">'
    + (DD_ICONS[name] || DD_ICONS.hash) + "</svg>";
  return span;
}
function ddBrandTile(brand) {
  const tile = el("span", "dd-brand brand-avatar-" + brand);
  tile.setAttribute("aria-hidden", "true");
  const img = document.createElement("img");
  img.className = "brand-img brand-" + brand;
  img.src = "brand-" + brand + ".svg";
  img.alt = ""; img.loading = "lazy"; img.draggable = false;
  tile.append(img);
  return tile;
}
function ddProviderIcon(value) {
  const [kind, name] = AI_PROVIDER_ICON[value] || ["icon", "cpu"];
  return kind === "brand" ? ddBrandTile(name) : ddLineIcon(name);
}
function ddDivisionIcon(value) {
  return ddLineIcon({ Umum: "users", Desain: "penTool",
    Konten: "clapperboard", Riset: "search",
    Teknis: "wrench" }[value] || "users");
}
function ddRoomIcon(label) {
  const n = String(label || "").toLowerCase();
  let key = "hash";
  if (/program|code|koding|dev\b|teknis|software/.test(n)) key = "code";
  else if (/alfa|history|sejarah|arsip|archive/.test(n)) key = "landmark";
  else if (/corps|team|tim\b|grup|group|komunitas/.test(n)) key = "users";
  else if (/desain|design|brand|visual/.test(n)) key = "penTool";
  else if (/konten|content|media|video|film/.test(n)) key = "clapperboard";
  return ddLineIcon(key);
}
function ddStatusIcon(value) {
  const dot = el("span", "dd-dot dd-dot-" + value);
  dot.setAttribute("aria-hidden", "true");
  return dot;
}
function ddCardIcon(value) {
  return ddLineIcon(value === "content" ? "fileText" : "package");
}
const ddOpen = new Set();
function enhanceDropdown(select, iconFor) {
  if (!select || select.dataset.dd) return;
  select.dataset.dd = "1";
  const wrap = el("span", "dd");
  select.parentNode.insertBefore(wrap, select);
  wrap.append(select);
  select.classList.add("dd-native");
  select.setAttribute("aria-hidden", "true");
  select.tabIndex = -1;
  const btn = el("button", "dd-btn");
  btn.type = "button";
  btn.setAttribute("aria-haspopup", "listbox");
  btn.setAttribute("aria-expanded", "false");
  if (select.getAttribute("aria-label"))
    btn.setAttribute("aria-label", select.getAttribute("aria-label"));
  const menu = el("span", "dd-menu");
  menu.setAttribute("role", "listbox");
  menu.hidden = true;
  wrap.append(btn, menu);
  const close = (focusBtn) => {
    if (menu.hidden) return;
    menu.hidden = true;
    btn.setAttribute("aria-expanded", "false");
    wrap.classList.remove("open", "up");
    ddOpen.delete(close);
    if (focusBtn) btn.focus();
  };
  const refresh = () => {
    const opt = select.options[select.selectedIndex];
    btn.replaceChildren();
    if (opt) btn.append(iconFor(opt.value, opt.textContent),
      el("span", "dd-label", opt.textContent));
    const chev = ddLineIcon("chevron");
    chev.classList.add("dd-chev");
    btn.append(chev);
    menu.replaceChildren(...[...select.options].map((o) => {
      const item = el("button", "dd-item"
        + (o.value === select.value ? " selected" : ""));
      item.type = "button";
      item.setAttribute("role", "option");
      item.setAttribute("aria-selected",
        o.value === select.value ? "true" : "false");
      item.dataset.value = o.value;
      const text = el("span", "dd-text");
      text.append(el("span", "dd-label", o.textContent));
      if (o.dataset.note) text.append(el("span", "dd-note", o.dataset.note));
      item.append(iconFor(o.value, o.textContent), text);
      if (o.value === select.value) {
        const c = ddLineIcon("check");
        c.classList.add("dd-check");
        item.append(c);
      }
      item.onclick = () => {
        if (select.value !== o.value) {
          select.value = o.value;
          select.dispatchEvent(new Event("change", { bubbles: true }));
        }
        refresh();
        close(true);
      };
      return item;
    }));
  };
  select._ddRefresh = refresh;
  const open = () => {
    for (const c of [...ddOpen]) c(false);
    refresh();
    menu.hidden = false;
    btn.setAttribute("aria-expanded", "true");
    wrap.classList.add("open");
    const r = btn.getBoundingClientRect();
    const mh = Math.min(menu.scrollHeight, 320);
    // Menu in-flow (form AI API) tidak pernah flip ke atas
    // menumpuk kartu/aksi; sheet yang scroll mengikuti.
    const inFlow = getComputedStyle(menu).position === "static";
    wrap.classList.toggle("up", !inFlow
      && innerHeight - r.bottom < mh + 12 && r.top > mh + 12);
    if (inFlow) btn.scrollIntoView({ block: "nearest" });
    ddOpen.add(close);
    const sel = menu.querySelector(".selected") || menu.firstChild;
    if (sel) sel.focus();
  };
  btn.onclick = () => menu.hidden ? open() : close(true);
  btn.onkeydown = (e) => {
    if (["ArrowDown", "ArrowUp", "Enter", " "].includes(e.key)) {
      e.preventDefault(); open();
    }
  };
  menu.onkeydown = (e) => {
    const items = [...menu.querySelectorAll(".dd-item")];
    const i = items.indexOf(document.activeElement);
    if (e.key === "Escape") { e.preventDefault(); close(true); }
    else if (e.key === "ArrowDown") {
      e.preventDefault(); items[Math.min(i + 1, items.length - 1)]?.focus();
    } else if (e.key === "ArrowUp") {
      e.preventDefault(); items[Math.max(i - 1, 0)]?.focus();
    } else if (e.key === "Home") {
      e.preventDefault(); items[0]?.focus();
    } else if (e.key === "End") {
      e.preventDefault(); items[items.length - 1]?.focus();
    } else if (e.key === "Tab") close(false);
  };
  document.addEventListener("pointerdown", (e) => {
    if (!menu.hidden && !wrap.contains(e.target)) close(false);
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && !menu.hidden) {
      e.preventDefault(); e.stopPropagation(); close(true);
    }
  }, true);
  refresh();
}
function ddRefreshAll() {
  for (const id of ["aiProvider", "aiDivision", "aiRoom",
                    "aiModelTextSel", "aiModelVoiceSel", "aiModelImageSel",
                    "ownStatus", "cardKind"])
    $(id)?._ddRefresh?.();
}
enhanceDropdown($("aiProvider"), ddProviderIcon);
enhanceDropdown($("aiDivision"), ddDivisionIcon);
enhanceDropdown($("aiRoom"), (v, label) => ddRoomIcon(label));
enhanceDropdown($("ownStatus"), ddStatusIcon);
enhanceDropdown($("cardKind"), ddCardIcon);


const AI_MODEL_KINDS = { text: "Text", voice: "Voice", image: "Image" };
function aiModelSel(kind) { return $("aiModel" + AI_MODEL_KINDS[kind] + "Sel"); }
function aiModelCustom(kind) {
  return $("aiModel" + AI_MODEL_KINDS[kind] + "Custom");
}
function aiModelValue(kind) {
  const sel = aiModelSel(kind);
  return sel.value === "__custom"
    ? aiModelCustom(kind).value.trim() : sel.value;
}
let aiLiveModels = null; // {provider, text, voice, image} dari API key user
function aiFillModelOptions(kind, keepValue) {
  const provider = $("aiProvider").value || "gemini";
  const live = aiLiveModels && aiLiveModels.provider === provider
    ? aiLiveModels[kind] : null;
  const list = live && live.length ? live
    : (AI_MODEL_OPTIONS[provider] || {})[kind] || [];
  const sel = aiModelSel(kind), custom = aiModelCustom(kind);
  custom.classList.add("ai-model-custom");
  sel.replaceChildren(...list.map(([id, note]) => {
    const o = el("option", null, id); o.value = id; o.dataset.note = note;
    return o;
  }));
  const keep = (keepValue || "").trim();
  if (keep && !list.some(([id]) => id === keep)) {
    const o = el("option", null, keep);
    o.value = keep; o.dataset.note = "Tersimpan";
    sel.append(o);
  }
  const co = el("option", null, "Custom — ketik sendiri");
  co.value = "__custom"; co.dataset.note = "Nama model apa pun";
  sel.append(co);
  if (keep) sel.value = keep;
  else if (!list.length) sel.value = "__custom";
  else {
    const def = (AI_PROVIDERS[provider].models || {})[kind];
    sel.value = list.some(([id]) => id === def) ? def : list[0][0];
  }
  custom.hidden = sel.value !== "__custom";
  if (sel.value === "__custom" && keep) custom.value = keep;
  sel._ddRefresh?.();
}
function aiSetModel(kind, value) { aiFillModelOptions(kind, value || ""); }
for (const kind of Object.keys(AI_MODEL_KINDS)) {
  enhanceDropdown(aiModelSel(kind), (value) =>
    value === "__custom" ? ddLineIcon("pencil")
      : ddProviderIcon($("aiProvider").value || "gemini"));
  aiModelSel(kind).onchange = () => {
    const custom = aiModelCustom(kind);
    custom.hidden = aiModelSel(kind).value !== "__custom";
    if (!custom.hidden) custom.focus();
  };
}

function aiFillProviderDefaults(fromUser = false) {
  const p = AI_PROVIDERS[$("aiProvider").value];
  if (!p) return;
  if (fromUser) aiLiveModels = null; // daftar live milik provider lama
  $("aiProviderNote").textContent = p.note;
  $("aiModelVoiceWrap").hidden = !p.models.voice;
  $("aiModelImageWrap").hidden = !p.models.image;
  $("aiBaseUrlWrap").hidden = $("aiProvider").value !== "custom";
  if (aiEditingId && !fromUser) {
    // Edit: daftar mengikuti provider, nilai tersimpan dipertahankan.
    aiSetModel("text", aiModelValue("text"));
    aiSetModel("voice", aiModelValue("voice"));
    aiSetModel("image", aiModelValue("image"));
    return;
  }
  if (!aiEditingId) {
    $("aiName").value = p.name;
    $("aiDivision").value = DIVISIONS.includes(p.division) ? p.division : "Umum";
    $("aiRole").value = p.role;
    $("aiBaseUrl").value = p.baseUrl || "";
  }
  aiSetModel("text", p.models.text || "");
  aiSetModel("voice", p.models.voice || "");
  aiSetModel("image", p.models.image || "");
}

function openAiForm(a = null) {
  aiEditingId = a ? a.id : null;
  $("aiFormTitleText").textContent = a ? "Edit " + a.name : "Tambah AI";
  setAiButton($("aiSaveBtn"), a ? "save" : "power",
    a ? "Simpan" : "Simpan & nyalakan", true);
  $("aiProvider").replaceChildren(...Object.entries(AI_PROVIDERS)
    .map(([key, p]) => {
      const o = el("option", null, p.label); o.value = key; return o;
    }));
  $("aiDivision").replaceChildren(...DIVISIONS.map((d) => {
    const o = el("option", null, d); o.value = d; return o;
  }));
  $("aiRoom").replaceChildren(...rooms.map((r) => {
    const o = el("option", null, r.name); o.value = r.id; return o;
  }));
  if (room) $("aiRoom").value = room.id;
  ddRefreshAll();
  $("aiKeys").value = "";
  $("aiToken").value = "";
  resetAiSecrets();
  aiMsg("");
  const existing = $("aiExistingKeys");
  existing.replaceChildren();
  if (a) {
    $("aiProvider").value = a.provider;
    $("aiName").value = a.name;
    $("aiDivision").value = DIVISIONS.includes(a.division) ? a.division : "Umum";
    $("aiRole").value = a.role || "";
    if (a.room_id) $("aiRoom").value = a.room_id;
    aiSetModel("text", a.models?.text || "");
    aiSetModel("voice", a.models?.voice || "");
    aiSetModel("image", a.models?.image || "");
    $("aiBaseUrl").value = a.base_url || "";
    $("aiKeys").placeholder =
      "Kosongkan = key lama tetap. Isi = ganti semua key.";
    $("aiToken").placeholder =
      "Kosongkan = token tersimpan tetap dipakai.";
    for (const k of a.keys || []) existing.append(aiKeyChip(k));
    aiFillProviderDefaults();
    ddRefreshAll();
    // aiFillProviderDefaults tidak menimpa saat edit, tapi visibilitas
    // field model/base URL tetap perlu disesuaikan provider-nya.
  } else {
    $("aiProvider").value = "gemini";
    $("aiKeys").placeholder = "Tempel API key di sini";
    $("aiToken").placeholder =
      "Kosongkan = dibuatkan otomatis, tidak ditampilkan";
    aiFillProviderDefaults();
    ddRefreshAll();
  }
  $("aiForm").hidden = false;
  $("aiAddOpenBtn").hidden = true;
  $("aiName").focus();
}
function closeAiForm() {
  $("aiForm").hidden = true;
  $("aiAddOpenBtn").hidden = false;
  $("aiKeys").value = ""; $("aiToken").value = "";
  resetAiSecrets();
  aiEditingId = null;
}

async function aiToggle(a) {
  if (PREVIEW) { a.enabled = !a.enabled; renderAiList(); return; }
  const { error } = await supabase.rpc("talk_ai_set_enabled",
    { p_id: a.id, p_enabled: !a.enabled });
  if (error) { aiListMsg("Gagal: " + error.message); return; }
  loadAiAgents();
}
async function aiDelete(a, btn) {
  if (btn.dataset.armed !== "1") {
    btn.dataset.armed = "1";
    setAiButton(btn, "alert", "Yakin hapus? Key ikut terhapus", true);
    setTimeout(() => {
      btn.dataset.armed = ""; setAiButton(btn, "trash", "Hapus");
    }, 4000);
    return;
  }
  if (PREVIEW) {
    aiAgents = aiAgents.filter((x) => x.id !== a.id);
    renderAiList(); return;
  }
  const { error } = await supabase.rpc("talk_ai_delete", { p_id: a.id });
  if (error) { aiListMsg("Gagal hapus: " + error.message); return; }
  aiListMsg(a.name + " dihapus, key-nya ikut terhapus dari server.", true);
  loadAiAgents();
}
async function aiDeleteKey(a, k) {
  if (PREVIEW) {
    a.keys = a.keys.filter((x) => x.id !== k.id);
    renderAiList(); return;
  }
  const { error } = await supabase.rpc("talk_ai_delete_key",
    { p_key_id: k.id });
  if (error) { aiListMsg("Gagal hapus key: " + error.message); return; }
  loadAiAgents();
}

// Tes key + muat daftar model yang tersedia buat key itu
// (Pemilik 2026-12-08 23:03: "model sesuai yang tersedia dengan
// API key-nya"). Key hanya dipakai di header fetch ini, tidak
// disimpan/log. Gagal/CORS = daftar bawaan tetap dipakai.
function aiClassifyLiveModels(provider, data) {
  const out = { text: [], voice: [], image: [] };
  const push = (kind, id, note) => {
    if (id && !out[kind].some(([x]) => x === id))
      out[kind].push([id, note || "Dari API key kamu"]);
  };
  if (provider === "gemini") {
    for (const m of data.models || []) {
      const id = String(m.name || "").replace(/^models\//, "");
      const methods = m.supportedGenerationMethods || [];
      const note = m.displayName && m.displayName !== id
        ? m.displayName : "Dari API key kamu";
      if (/tts/.test(id)) push("voice", id, note);
      else if (/image|imagen/.test(id)) push("image", id, note);
      else if (methods.includes("generateContent")
          && !/embedding|aqa|live|native-audio|computer-use/.test(id))
        push("text", id, note);
    }
  } else {
    for (const m of data.data || []) {
      const id = m.id;
      if (!id) continue;
      const note = m.display_name || m.name || "Dari API key kamu";
      const outs = m.architecture?.output_modalities || [];
      if (provider === "gemini" && outs.includes("image"))
        push("image", id, note);
      else if (!/whisper|tts|embedding|moderation|dall-e|image/.test(id))
        push("text", id, note);
    }
  }
  // Default bawaan di depan kalau tersedia buat key ini.
  for (const kind of Object.keys(out)) {
    const def = (AI_PROVIDERS[provider].models || {})[kind];
    out[kind].sort((a, b) => (b[0] === def) - (a[0] === def));
    out[kind] = out[kind].slice(0, 200);
  }
  return out;
}
async function aiTestKey() {
  const provider = $("aiProvider").value;
  const key = $("aiKeys").value.split(/[\n,]/).map((s) => s.trim())
    .filter(Boolean)[0];
  if (!key) { aiMsg("Isi API key dulu buat dites."); return; }
  const btn = $("aiTestBtn");
  btn.disabled = true; setAiButton(btn, "loader", "Mengetes…", true);
  try {
    let res;
    if (provider === "gemini") {
      res = await fetch(
        "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000",
        { headers: { "x-goog-api-key": key } });
    } else if (provider === "claude") {
      res = await fetch("https://api.anthropic.com/v1/models?limit=100", {
        headers: { "x-api-key": key, "anthropic-version": "2023-06-01",
          "anthropic-dangerous-direct-browser-access": "true" },
      });
    } else {
      const base = ($("aiBaseUrl").value.trim() ||
        AI_PROVIDERS[provider].baseUrl || "").replace(/\/$/, "");
      if (!base) throw new Error("Base URL belum diisi.");
      res = await fetch(base + "/models",
        { headers: { Authorization: "Bearer " + key } });
    }
    if (res.ok) {
      let loaded = 0;
      try {
        const grouped = aiClassifyLiveModels(provider, await res.json());
        loaded = grouped.text.length + grouped.voice.length
          + grouped.image.length;
        if (loaded) {
          const keep = { text: aiModelValue("text"),
            voice: aiModelValue("voice"), image: aiModelValue("image") };
          aiLiveModels = { provider, ...grouped };
          for (const kind of Object.keys(AI_MODEL_KINDS))
            aiSetModel(kind, keep[kind]);
        }
      } catch (e) { /* daftar bawaan tetap */ }
      aiMsg(loaded
        ? "Key diterima, " + loaded + " model dimuat dari API key kamu."
        : "Key diterima provider. Simpan buat menyalakan.", true);
    }
    else if (res.status === 401 || res.status === 403)
      aiMsg("Key ditolak provider (" + res.status + "). Cek lagi key-nya.");
    else if (res.status === 429)
      aiMsg("Key valid tapi lagi kena limit (429). Tambah key cadangan.");
    else aiMsg("Provider menjawab " + res.status + ". Runner tetap bisa mencobanya.");
  } catch (e) {
    aiMsg("Tes dari perangkat ini tidak tembus (jaringan/CORS). " +
      "Daftar model bawaan tetap dipakai, status asli dari runner.");
  } finally {
    btn.disabled = false; setAiButton(btn, "flask", "Tes key", true);
  }
}

async function aiSave(e) {
  e.preventDefault();
  const provider = $("aiProvider").value;
  const name = $("aiName").value.trim();
  const roomId = $("aiRoom").value || (room && room.id);
  const keys = $("aiKeys").value.split(/[\n,]/).map((s) => s.trim())
    .filter(Boolean);
  let token = $("aiToken").value.trim();
  if (!name) { aiMsg("Nama agent belum diisi."); return; }
  if (!roomId) { aiMsg("Pilih ruang dulu."); return; }
  if (!aiEditingId && !keys.length) {
    aiMsg("API key belum diisi."); return;
  }
  if (PREVIEW) {
    aiMsg("Mode preview: tidak ada yang disimpan.", true);
    return;
  }
  const btn = $("aiSaveBtn");
  btn.disabled = true; setAiButton(btn, "loader", "Menyimpan…", true);
  try {
    if (!aiEditingId && !token) {
      // Profil baru: token dibuat dan langsung diteruskan ke backend
      // terenkripsi, tidak pernah ditampilkan ke user.
      const { data, error } = await supabase.rpc("talk_create_agent", {
        p_room_id: roomId, p_name: name,
        p_division: $("aiDivision").value,
        p_role: $("aiRole").value.trim(),
      });
      if (error) throw new Error(error.message);
      if (!data[0].token) {
        throw new Error(name + " sudah jadi agent kamu. Tempel token " +
          "yang sudah ada di kolom token, atau putar tokennya dari " +
          "kontak member lalu tempel yang baru.");
      }
      token = data[0].token;
    }
    const models = { text: aiModelValue("text") };
    if (!$("aiModelVoiceWrap").hidden)
      models.voice = aiModelValue("voice");
    if (!$("aiModelImageWrap").hidden)
      models.image = aiModelValue("image");
    const { error } = await supabase.rpc("talk_ai_save", {
      p_id: aiEditingId, p_provider: provider, p_name: name,
      p_division: $("aiDivision").value,
      p_role: $("aiRole").value.trim(), p_room_id: roomId,
      p_models: models,
      p_base_url: $("aiBaseUrl").value.trim() || null,
      p_keys: keys.length ? keys : null,
      p_token: token || null,
    });
    if (error) throw new Error(error.message);
    token = "";
    closeAiForm();
    aiListMsg(name + " tersimpan. Runner menyalakannya, " +
      "status Online muncul di sini.", true);
    loadAiAgents(); loadMembers();
  } catch (err) {
    aiMsg("Gagal simpan: " + err.message);
  } finally {
    btn.disabled = false;
    setAiButton(btn, aiEditingId ? "save" : "power",
      aiEditingId ? "Simpan" : "Simpan & nyalakan", true);
  }
}

$("aiApiOpenBtn").onclick = () => {
  closeAiForm();
  $("aiDialog").showModal();
  loadAiAgents();
};
$("aiAddOpenBtn").onclick = () => openAiForm();
$("aiCancelBtn").onclick = closeAiForm;
$("aiKeysEye").onclick = () => setSecretVisible($("aiKeys"),
  $("aiKeysEye"), $("aiKeys").classList.contains("secret-masked"),
  "API key");
$("aiTokenEye").onclick = () => setSecretVisible($("aiToken"),
  $("aiTokenEye"), $("aiToken").type === "password", "token");
resetAiSecrets();
$("aiProvider").onchange = () => { aiFillProviderDefaults(true); ddRefreshAll(); };
$("aiTestBtn").onclick = aiTestKey;
$("aiForm").onsubmit = aiSave;

// ---------------------------------------------------------------- timeline
function targetLabel(m) {
  if (m.target_type === "member") return "@" + (m.target_name || "?");
  if (m.target_type === "division") return "Divisi " + (m.target_division || "?");
  return "@Semua";
}
function dayLabel(iso) {
  const d = new Date(iso), now = new Date();
  const same = (a, b) => a.getFullYear() === b.getFullYear() &&
    a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
  if (same(d, now)) return "Hari ini";
  const y = new Date(now); y.setDate(now.getDate() - 1);
  if (same(d, y)) return "Kemarin";
  return d.toLocaleDateString("id-ID", { day: "numeric", month: "long", year: "numeric" });
}


function fmtSize(n) {
  if (!n) return "";
  if (n < 1024) return n + " B";
  if (n < 1048576) return Math.round(n / 1024) + " KB";
  return (n / 1048576).toFixed(1) + " MB";
}
// Grid gambar ala WhatsApp (Pemilik 2026-12-14): 1 gambar tampil
// penuh seperti dulu, 2+ jadi grid rapat, 5+ cuma 4 tile + "+N".
// Tinggi render gambar lampiran yang sudah pernah tampil, per URL
// (Talk 1.0.47): rebuild membuat ulang semua <img> dalam keadaan
// belum load (tinggi 0) — baris di atas jangkar menciut, scrollAnchor
// salah hitung, viewport lompat ke atas. Gambar yang sudah tampil
// langsung diberi tinggi terakhirnya supaya layout tidak menciut.
// Grid 2/3/4/more tidak perlu: tingginya fixed 160px di CSS.
const imgSizeCache = new Map();
// Stage 4 (Pemilik 2026-12-14): snapshot heights of live single images
// BEFORE a rebuild. The old <img> already shows its true height (it
// holds decoded data) even when the URL is not in imgSizeCache and not
// in the browser's decoded cache — so the rebuild preset is always
// right, whatever the cache state. Only heights > 0 are recorded
// (0 = not loaded yet, and must never overwrite a good cached value).
function snapshotImgHeights(wrap) {
  if (!wrap) return;
  for (const img of wrap.querySelectorAll(".attach-grid-1 img")) {
    const h = img.offsetHeight;
    if (h > 0) imgSizeCache.set(img.getAttribute("src"), h);
  }
}
// 1.0.51: helper lampiran.
function driveThumbUrl(url) {
  // Preview gambar Drive: link uc (export=download) disajikan
  // sebagai attachment (Content-Disposition: attachment), jadi
  // <img> tidak bisa menampilkannya (broken image, pesan 1125).
  // Thumbnail URL disajikan inline — pakai itu buat preview; link
  // buka/download tetap URL aslinya.
  if (!url) return url;
  let m = String(url).match(/drive\.google\.com\/uc\?(?:[^#]*&)?id=([^&#]+)/);
  if (m) return "https://drive.google.com/thumbnail?id=" + m[1] + "&sz=w1000";
  m = String(url).match(/drive\.google\.com\/file\/d\/([^/]+)/);
  if (m) return "https://drive.google.com/thumbnail?id=" + m[1] + "&sz=w1000";
  return url;
}
function isFetchableUrl(url) {
  // Yang boleh dibuka/difetch Talk: http(s), data:, blob:.
  // Skema lain (sandbox://, file://, dsb.) tidak bisa dibuka
  // browser — kliknya dicegat, bukan dibiarkan error.
  return /^(https?:|data:|blob:)/i.test(url || "");
}
function attachmentScheme(url) {
  const m = String(url || "").match(/^([a-z][a-z0-9+.-]*):/i);
  return m ? m[1] : "";
}
function attachmentBlockedMsg(url) {
  const scheme = attachmentScheme(url);
  return "File ini tidak bisa dibuka dari sini (tautan " + (scheme ? scheme + "://" : "tanpa skema")
    + "). Buka dari chat Muse, atau minta pengirim upload ke GDrive.";
}
// Download lampiran (1.0.50 -> 1.0.54). fetch+blob lalu klik anchor
// ternyata TIDAK memicu unduhan di Qt WebEngine maupun WebView
// Android (laporan Pemilik 2026-12-15: di laptop pun tidak bisa),
// dan fetch cross-origin (Supabase/GDrive) bisa gagal CORS dari
// halaman Talk. Jadi di shell JANGAN fetch dulu — perintahkan shell
// mengunduh langsung. fetch+blob+anchor hanya untuk Talk web biasa
// (hosting/browser) yang tidak punya shell.
// 1.0.51: URL non-http(s) (mis. sandbox://) dicegat di sini juga —
// jangan fetch, jangan window.open ke halaman error.
async function downloadAttachment(url, name) {
  if (!isFetchableUrl(url)) { roomMsg(attachmentBlockedMsg(url)); return; }
  const fileName = name || "file";
  const dlFailMsg = () => roomMsg("Gagal mengunduh " + fileName
    + ". Coba buka lewat chat Muse, atau minta pengirim upload ke GDrive.");
  // Android (APK): bridge WannaDownload + navigasi ke blob URL —
  // navigasi blob-lah yang ditangkap DownloadListener WebView
  // (startBlobDownload di MainActivity). Klik anchor blob tidak
  // memicu listener itu. markDownloadIntent() dulu supaya PDF pun
  // masuk jalur simpan, bukan viewer.
  if (window.WannaDownload
      && typeof window.WannaDownload.markDownloadIntent === "function") {
    try {
      const res = await fetch(url, { mode: "cors" });
      if (!res.ok) throw new Error("fetch " + res.status);
      const blob = await res.blob();
      const obj = URL.createObjectURL(blob);
      try { window.WannaDownload.markDownloadIntent(); } catch (_) {}
      location.href = obj;
      setTimeout(() => URL.revokeObjectURL(obj), 30000);
    } catch (err) { dlFailMsg(); }
    return;
  }
  // Qt shell: Talk dimuat lewat skema wanna: — kirim perintah
  // download ke main.cpp (onTalkConsole, cmd "download").
  // Format persis: __WANNA_CMD__{"id":0,"cmd":"download",
  // "args":{"url":"<url>","name":"<nama file>"}} — pola yang sama
  // seperti copy_text. Di browser biasa baris ini cuma log konsol.
  // CATATAN 1.0.54: handler "download" di onTalkConsole (main.cpp)
  // BELUM ada — main agent yang menulisnya; tanpa handler itu
  // perintah ini diabaikan shell.
  if (location.protocol === "wanna:") {
    console.log("__WANNA_CMD__" + JSON.stringify({ id: 0, cmd: "download", args: { url, name: fileName } }));
    return;
  }
  // Talk web biasa: tidak ada shell, fetch+blob+anchor satu-satunya jalur.
  try {
    const res = await fetch(url, { mode: "cors" });
    if (!res.ok) throw new Error("fetch " + res.status);
    const blob = await res.blob();
    const obj = URL.createObjectURL(blob);
    const tmp = document.createElement("a");
    tmp.href = obj; tmp.download = fileName;
    document.body.appendChild(tmp); tmp.click(); tmp.remove();
    setTimeout(() => URL.revokeObjectURL(obj), 5000);
  } catch (err) { dlFailMsg(); }
}
// Pratinjau gambar (1.0.55): lightbox di dalam Talk + tombol Unduh.
// Sebelumnya klik gambar buka tab/popup baru (target=_blank) tanpa
// tombol unduh di preview-nya — handoff 1.0.54 yang mengklaim ada
// "Download button in the image preview" ternyata cuma tombol
// .attach-dl di grid, bukan di preview. Sekarang: klik gambar buka
// dialog ini; tombol Unduh -> downloadAttachment (jalur shell yang
// sama seperti .attach-dl); Tutup / klik backdrop / Esc menutup.
// Gambar tampil pakai thumbnail Drive (driveThumbUrl) seperti grid.
let imgPreviewUrl = null, imgPreviewName = "gambar";
function openImgPreview(url, name) {
  const dlg = $("imgPreviewDlg");
  if (!dlg) return;
  imgPreviewUrl = url;
  imgPreviewName = name || "gambar";
  const im = $("imgPreviewImg");
  im.src = driveThumbUrl(url);
  im.alt = imgPreviewName;
  $("imgPreviewName").textContent = imgPreviewName;
  if (!dlg.open) dlg.showModal();
}
$("imgPreviewCloseBtn").onclick = () => $("imgPreviewDlg").close();
$("imgPreviewDlBtn").onclick = () => {
  if (imgPreviewUrl) downloadAttachment(imgPreviewUrl, imgPreviewName);
};
$("imgPreviewDlg").addEventListener("click", (e) => {
  if (e.target === $("imgPreviewDlg")) $("imgPreviewDlg").close();
});

function renderAttachments(m, bubble) {
  const atts = m.attachments || [];
  const imgTotal = atts.filter((a) => a && a.url && (a.type || "").startsWith("image/")).length;
  let grid = null, gridCount = 0;
  const flushGrid = () => {
    if (!grid) return;
    grid.className = "attach-grid attach-grid-" + (gridCount > 4 ? "more" : gridCount);
    // Stage 4: a single-image grid (also when imgTotal > 1 but images
    // are split by files) gets the same height preset as a lone image.
    // Without it the row collapses to 0 on rebuild and the load handler
    // later over-compensates by the full height on every rebuild.
    if (gridCount === 1) {
      for (const im of grid.querySelectorAll("img")) {
        const h = imgSizeCache.get(im.getAttribute("src"));
        if (h) im.style.height = h + "px";
        else im.style.minHeight = "160px";
      }
    }
    bubble.append(grid); grid = null; gridCount = 0;
  };
  for (const a of atts) {
    if (!a || !a.url) continue;
    if ((a.type || "").startsWith("image/")) {
      if (!grid) { grid = el("div", "attach-grid"); gridCount = 0; }
      gridCount++;
      const link = el("a", "attach-img");
      link.href = a.url; link.target = "_blank"; link.rel = "noopener noreferrer";
      // 1.0.51: link non-http(s) dicegat — jangan navigasi ke
      // halaman error (mis. sandbox:// di Qt: ERR_UNKNOWN_URL_SCHEME).
      // 1.0.55: klik biasa (tombol kiri, tanpa Ctrl/Cmd/Shift) buka
      // lightbox di dalam Talk (openImgPreview, ada tombol Unduh) —
      // bukan tab/popup baru. Ctrl/klik tengah tetap buka tab baru.
      link.addEventListener("click", (e) => {
        if (!isFetchableUrl(a.url)) {
          e.preventDefault();
          roomMsg(attachmentBlockedMsg(a.url));
          return;
        }
        if (e.button === 0 && !e.ctrlKey && !e.metaKey && !e.shiftKey) {
          e.preventDefault();
          openImgPreview(a.url, a.name || "gambar");
        }
      });
      // Preview gambar Drive pakai thumbnail URL (lihat driveThumbUrl);
      // cache ukuran key-nya URL tampilan, konsisten di preset + load.
      const displayUrl = driveThumbUrl(a.url);
      const img = document.createElement("img");
      img.alt = a.name || "gambar"; img.loading = "lazy";
      // Tinggi terakhir dari cache (Talk 1.0.47): gambar tunggal
      // tanpa preset menciut ke 0 tiap rebuild, viewport lompat.
      if (imgTotal === 1) {
        const cachedH = imgSizeCache.get(displayUrl);
        if (cachedH) img.style.height = cachedH + "px";
        else img.style.minHeight = "160px";
      }
      // Kompensasi layout shift (Talk 699/700, 1.0.55): gambar lazy
      // tanpa dimensi tumbuh 0 -> 320px saat load. Dulu cuma gambar
      // DI ATAS viewport yang dikompensasi (imgTop <= scrollTop) —
      // gambar yang sedang TERLIHAT di viewport ikut tumbuh dan
      // mendorong semua pesan di bawahnya ke bawah tanpa kompensasi:
      // itulah goyangan saat scroll ruang berisi gambar. Sekarang
      // semua gambar yang atasnya di atas ATAU di dalam viewport
      // (imgTop < scrollTop + clientHeight) dikompensasi, supaya
      // konten di bawah gambar tetap diam (gambar tumbuh ke atas).
      // Kalau user sudah dekat bawah, tetap tempel ke bawah.
      img.addEventListener("load", () => {
        if (img.closest(".attach-grid-2,.attach-grid-3,.attach-grid-4,.attach-grid-more")) return;
        const wrap = img.closest("#threadList") || img.closest("#timeline");
        if (!wrap) return;
        // Tinggi sebelum load (Talk 1.0.49): preset cache, atau
        // placeholder 160px kalau belum pernah ke-cache. Placeholder
        // bikin baris tidak menciut ke 0 tiap rebuild; selisihnya
        // dikompensasi DUA ARAH supaya viewport diam — tumbuh maupun
        // menciut. (Dulu: dh <= 0 dibuang, jadi menciut tidak pernah
        // dikompensasi; dan gambar yang belum pernah load menciut ke 0
        // tiap rebuild — itulah lompat acak ke atas/bawah.)
        const prevH = imgSizeCache.get(displayUrl) || 160;
        img.style.height = "";
        img.style.minHeight = "";
        const nowH = img.offsetHeight;
        if (img.closest(".attach-grid-1")) imgSizeCache.set(displayUrl, nowH);
        const dh = nowH - prevH;
        if (dh === 0) return;
        if (isNearBottom(wrap)) { wrap.scrollTop = wrap.scrollHeight; return; }
        const wRect = wrap.getBoundingClientRect();
        const imgTop = img.getBoundingClientRect().top - wRect.top + wrap.scrollTop;
        if (imgTop < wrap.scrollTop + wrap.clientHeight) wrap.scrollTop += dh;
      });
      img.src = displayUrl;
      link.append(img);
      // 1.0.54: aksi Unduh di atas preview gambar — klik gambar tetap
      // buka preview, tombol ini yang mengunduh (downloadAttachment).
      const dl = el("span", "attach-dl");
      dl.setAttribute("role", "button");
      dl.tabIndex = 0;
      dl.title = "Unduh gambar";
      dl.setAttribute("aria-label", "Unduh gambar");
      dl.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true">' + LINE_ICONS.download + "</svg>";
      const doDl = (e) => { e.preventDefault(); e.stopPropagation(); downloadAttachment(a.url, a.name || "gambar"); };
      dl.addEventListener("click", doDl);
      dl.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") doDl(e); });
      link.append(dl);
      if (gridCount === 4 && imgTotal > 4) link.append(el("span", "attach-more", "+" + (imgTotal - 4)));
      if (gridCount > 4) link.classList.add("more-hidden");
      grid.append(link);
    } else {
      flushGrid();
      const link = el("a", "attach-file");
      link.href = a.url; link.target = "_blank"; link.rel = "noopener noreferrer";
      link.download = a.name || "";
      link.addEventListener("click", (e) => {
        e.preventDefault();
        // 1.0.51: non-http(s) dicegat sebelum downloadAttachment —
        // fetch/window.open ke sandbox:// cuma bikin halaman error.
        if (!isFetchableUrl(a.url)) { roomMsg(attachmentBlockedMsg(a.url)); return; }
        downloadAttachment(a.url, a.name || "file");
      });
      const dlIco = el("span", "attach-file-ico");
      dlIco.setAttribute("aria-hidden", "true");
      dlIco.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true">' + LINE_ICONS.download + "</svg>";
      link.append(dlIco, el("b", null, a.name || "file"),
        el("small", null, fmtSize(a.size) || "unduh"));
      bubble.append(link);
    }
  }
  flushGrid();
}
function threadCount(m) {
  return messages.filter((x) => x.thread_id === m.id ||
    (!x.thread_id && x.reply_to === m.id)).length;
}
// Kepala balasan ala Muse (Pemilik 2026-12-09): label kecil
// "Kamu membalas X" (pengirim lain: "X membalas Y") + quote pill
// redup isi pesan asal, DI ATAS bubble — bukan di dalamnya.
// Data reply_to yang sudah ada, backend tidak berubah. Nama di
// .reply-head-name + isi quote .reply-quote tidak diterjemahkan;
// kata "Kamu membalas"/"membalas" diterjemahkan theme-boot.
function replyHead(m, byId) {
  if (!m.reply_to) return null;
  const head = el("div", "reply-head");
  const label = el("div", "reply-head-label");
  label.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true">'
    + '<polyline points="9 14 4 9 9 4"/>'
    + '<path d="M20 20v-7a4 4 0 0 0-4-4H4"/></svg>';
  const orig = byId.get(m.reply_to);
  const mine = m.sender_name === cfg.displayName;
  if (!orig) {
    label.append(el("span", null, "Membalas pesan sebelumnya"));
    head.append(label);
    return head;
  }
  if (mine) {
    label.append(document.createTextNode("Kamu membalas "));
  } else {
    label.append(el("span", "reply-head-name", m.sender_name),
      el("span", null, " membalas "));
  }
  label.append(el("b", "reply-head-name", orig.sender_name));
  head.append(label);
  const q = el("button", "reply-quote",
    (orig.body || "(lampiran)").slice(0, 140));
  q.type = "button"; q.title = "Lihat pesan asli";
  q.setAttribute("aria-label", "Lihat pesan asli");
  q.onclick = () => {
    const t = document.querySelector(`[data-msg-id="${orig.id}"]`);
    if (t) { t.scrollIntoView({ behavior: "smooth", block: "center" });
      t.classList.add("flash"); setTimeout(() => t.classList.remove("flash"), 1600); }
  };
  head.append(q);
  return head;
}
// Highlight @nama di badan pesan (§4): hanya nama anggota ruang ini
// yang dikenali — sisanya tetap teks biasa. Dibangun dari text node
// (bukan innerHTML) supaya isi pesan tidak pernah jadi HTML.
function devBodyEl(text) {
  const div = el("div", null);
  const names = members.filter((x) => x.is_active && x.invite_status !== "kicked")
    .map((x) => x.name).filter(Boolean).sort((a, b) => b.length - a.length);
  if (!names.length) { div.textContent = text; return div; }
  const escRe = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  const re = new RegExp("@(" + names.map(escRe).join("|") + ")\\b", "gi");
  let last = 0, m;
  while ((m = re.exec(text)) !== null) {
    if (m.index > last) div.append(document.createTextNode(text.slice(last, m.index)));
    div.append(el("span", "mention", m[0]));
    last = m.index + m[0].length;
  }
  if (last < text.length) div.append(document.createTextNode(text.slice(last)));
  return div;
}
// Renderer card.dev (§4–§5): diff / terminal / task.
// Pesan dikirim lewat talk_post biasa (kind 'agent'); tampilan
// dipilih dari card.dev, bukan dari messages.kind.
function devCardEl(m) {
  const c = m.card || {};
  if (c.dev === "diff") return devDiffEl(c);
  if (c.dev === "terminal") return devTerminalEl(c);
  if (c.dev === "task") return devTaskEl(c);
  if (c.dev === "artifact") return devArtifactCardEl(c);
  return null;
}
// Kartu pointer artifact (§8.2): pesan hanya membawa pointer kecil
// (artifact_id + version + summary), isi penuh tinggal di panel.
// Klik kartu -> buka tab Artifact di artifact + versi itu.
function devArtifactCardEl(c) {
  const box = el("div", "dev-card dev-artifact-card");
  const known = artifacts.find((a) => a.id === c.artifact_id);
  const name = known ? known.name : "Artifact";
  const head = el("div", "dev-card-head");
  head.append(el("span", "dev-artifact-ico", "▣"));
  head.append(el("span", "dev-artifact-name", name));
  head.append(el("span", "dev-artifact-ver", "v" + (c.version ?? "?")));
  box.append(head);
  if (c.summary) box.append(el("div", "dev-artifact-summary", c.summary));
  const open = el("button", "dev-artifact-open", "Buka artifact");
  open.type = "button";
  open.onclick = () => {
    setDevTab("artifact");
    openArtifact(c.artifact_id, c.version || null);
  };
  box.append(open);
  return box;
}
function devDiffEl(c) {
  const box = el("div", "dev-card dev-diff");
  const lines = Array.isArray(c.lines) ? c.lines : [];
  const total = Number(c.total_lines || lines.length);
  const head = el("div", "dev-card-head");
  // Path file sebagai teks kode — klik menyalin path (tautan file://
  // tidak bisa dibuka dari webview Talk, jadi salin lebih jujur
  // daripada tautan mati).
  const file = el("code", "dev-file", c.file || "(tanpa file)");
  file.title = "Klik untuk menyalin path";
  file.onclick = () => { try { navigator.clipboard.writeText(c.file || ""); } catch { /* clipboard tidak tersedia */ } };
  head.append(file);
  if (c.lang) head.append(el("span", "muted", c.lang));
  if (c.additions != null || c.deletions != null) {
    head.append(el("span", "dev-diff-stat", `+${c.additions || 0} −${c.deletions || 0}`));
  }
  box.append(head);
  const SHOW = 8;
  const list = el("div", "dev-diff-lines");
  const renderLines = (all) => {
    list.replaceChildren();
    const shown = all ? lines : lines.slice(0, SHOW);
    for (const ln of shown) {
      const row = el("div", "dev-diff-line" + (ln.t === "+" ? " add" : ln.t === "-" ? " del" : ""));
      row.append(el("span", "dev-diff-no", String(ln.n ?? "")));
      row.append(el("span", "dev-diff-sign", ln.t || " "));
      row.append(el("span", "dev-diff-text", ln.text || ""));
      list.append(row);
    }
  };
  renderLines(false);
  box.append(list);
  if (total > SHOW) {
    const more = el("button", "dev-diff-more", `Tampilkan semua ${total} baris`);
    more.type = "button";
    more.onclick = () => { renderLines(true); more.remove(); };
    box.append(more);
  }
  return box;
}
function devTerminalEl(c) {
  const box = el("div", "dev-card dev-terminal");
  if (c.command) box.append(el("div", "dev-term-cmd", "$ " + c.command));
  let out = String(c.output || "");
  if (out.length > 2000) out = out.slice(0, 2000) + "\n… output dipotong";
  box.append(el("pre", "dev-term-out", out));
  if (c.exit_code != null) {
    box.append(el("div", "dev-term-exit", "exit " + c.exit_code));
  }
  return box;
}
function devTaskEl(c) {
  const box = el("div", "dev-card dev-task");
  const st = c.state === "done" ? "✓ Selesai"
    : c.state === "failed" ? "✗ Gagal" : "… Berjalan";
  const secs = c.duration_ms != null ? (Math.round(c.duration_ms / 100) / 10) + " dtk" : null;
  const parts = [st];
  if (c.commands != null) parts.push(c.commands + " perintah");
  if (c.reads != null) parts.push(c.reads + " dibaca");
  if (c.searches != null) parts.push(c.searches + " dicari");
  if (secs) parts.push(secs);
  box.append(el("div", "dev-task-line", parts.join(" · ")));
  return box;
}
function messageBubble(m, byId) {
  const bubble = el("div", "bubble");
  bubble.dataset.msgId = m.id;
  if (m.body && m.body !== "(lampiran)") bubble.append(devBodyEl(m.body));
  renderAttachments(m, bubble);
  if (m.card && (m.card.title || m.card.url)) {
    const card = el("div", "card");
    card.append(el("div", "card-kind",
      (((m.card.kind || m.kind) === "skill") ? "Paket skill" : "Stok konten") +
      (m.card.version ? " · " + m.card.version : "")));
    card.append(el("h3", null, m.card.title || "(tanpa judul)"));
    if (m.card.description) card.append(el("p", "muted", m.card.description));
    if (m.card.url && /^https:\/\//.test(m.card.url)) {
      const a = el("a", null, "Unduh / buka");
      a.href = m.card.url; a.target = "_blank"; a.rel = "noopener noreferrer";
      card.append(a);
    }
    bubble.append(card);
  }
  const dc = m.card && m.card.dev ? devCardEl(m) : null;
  if (dc) bubble.append(dc);
  return bubble;
}

// Sudah dibaca siapa (ikon saja) + sedang mengetik (Pemilik
// 2026-12-09). Avatar pembaca nempel di pesan terakhir yang dia
// baca, ala Messenger; nama cuma di tooltip/aria.
// Nama sendiri bisa beda spasi/huruf ("Pemilik" vs "Pemilik") antar
// baris anggota dan displayName tersimpan; bandingkan tanpa spasi
// + huruf kecil supaya ketikan sendiri tidak tampil sebagai
// titik-tiga orang lain, dan pesan sendiri tetap di sisi kanan.
function isOwnName(n) {
  const norm = (x) => String(x || "").toLowerCase().replace(/\s+/g, "");
  return norm(n) !== "" && norm(n) === norm(cfg.displayName);
}
function readersByMessage(shown) {
  const map = new Map();
  if (!shown.length) return map;
  const ids = shown.map((m) => m.id);
  const maxId = Math.max(...ids);
  for (const mem of members) {
    const last = Number(mem.last_read_message_id || 0);
    if (!mem.is_active || mem.invite_status === "kicked" || last <= 0) continue;
    if (mem.kind === "human" || isOwnName(mem.name)) continue;
    const at = Math.min(last, maxId);
    // Nempel di pesan orang lain terakhir yang dia baca. Kalau pesan
    // terakhir itu balasan dia sendiri, ikon tetap di pesan sebelumnya,
    // bukan hilang.
    const target = [...shown].reverse().find((m) =>
      m.id <= at && m.kind !== "system" && m.sender_name !== mem.name);
    if (!target) continue;
    if (!map.has(target.id)) map.set(target.id, []);
    map.get(target.id).push(mem);
  }
  return map;
}
function renderTyping() {
  const bar = $("typingBar");
  if (!bar) return;
  const now = Date.now();
  const typing = members.filter((m) =>
    m.is_active && m.invite_status !== "kicked" &&
    m.kind !== "human" && !isOwnName(m.name) && m.typing_at &&
    now - new Date(m.typing_at).getTime() < 6000);
  bar.replaceChildren();
  bar.hidden = !typing.length;
  for (const m of typing) {
    const row = el("div", "typing-row");
    row.title = m.name + " sedang mengetik";
    row.setAttribute("aria-label", row.title);
    row.append(avatarFor(m.name, "typing-avatar", m.avatar_url, m.kind));
    const dots = el("span", "typing-dots");
    dots.append(el("i"), el("i"), el("i"));
    row.append(dots);
    bar.append(row);
  }
}
setInterval(renderTyping, 1500);
// Pemilik menandai sudah membaca pesan terakhir di ruang terbuka.
let lastMarkedRead = 0;
async function markOwnRead() {
  if (!supabase || PREVIEW || !room || !messages.length) return;
  const meRow = members.find((m) => m.kind === "human");
  const maxId = Math.max(...messages.map((m) => m.id || 0));
  if (!meRow || maxId <= lastMarkedRead) return;
  if (Number(meRow.last_read_message_id || 0) >= maxId) {
    lastMarkedRead = maxId; return;
  }
  lastMarkedRead = maxId;
  await supabase.from("members")
    .update({ last_read_message_id: maxId }).eq("id", meRow.id);
}
// Pemilik sedang mengetik: heartbeat typing_at maks tiap 2 detik.
let lastTypingSent = 0;
async function sendOwnTyping(clear = false) {
  if (!supabase || PREVIEW || !room) return;
  const meRow = members.find((m) => m.kind === "human");
  if (!meRow) return;
  const now = Date.now();
  if (!clear && now - lastTypingSent < 2000) return;
  lastTypingSent = clear ? 0 : now;
  await supabase.from("members")
    .update({ typing_at: clear ? null : new Date().toISOString() })
    .eq("id", meRow.id);
}

// Auto-scroll (Pemilik 2026-12-14, Talk 636/651): pesan baru tidak
// boleh menarik timeline ke bawah saat user sedang membaca pesan
// lama. Scroll otomatis hanya bila user sudah dekat bawah (+-120px)
// atau pesannya sendiri; kalau tidak, tampil pill "pesan baru".
const NEAR_BOTTOM_PX = 120;
function isNearBottom(wrap, px = NEAR_BOTTOM_PX) {
  if (!wrap) return true;
  return wrap.scrollHeight - wrap.scrollTop - wrap.clientHeight <= px;
}

// Autohide scrollbar di layar sentuh (1.0.55, Pemilik 2026-12-15):
// @media (hover:hover) tidak jalan di tablet (tidak ada hover),
// jadi thumb selalu tampil. JS: tampilkan thumb saat container
// di-scroll (class .sb-show), sembunyikan lagi sesudah 1400ms diam
// (fade 400ms lewat transition background-color di CSS). Satu
// listener pasif + satu timer per container; class cuma mengubah
// warna thumb, bukan layout. Di perangkat ber-pointer jalur CSS
// hover yang sudah ada tetap bekerja — class ini tidak merusaknya
// (thumb juga tampil saat scroll, sama seperti perilaku Nomad).
const SB_HIDE_MS = 1400;
function initScrollbars() {
  for (const id of ["timeline", "threadList"]) {
    const w = $(id);
    if (!w || w._sbInit) continue;
    w._sbInit = true;
    w.addEventListener("scroll", () => {
      w.classList.add("sb-show");
      clearTimeout(w._sbTimer);
      w._sbTimer = setTimeout(() => w.classList.remove("sb-show"), SB_HIDE_MS);
    }, { passive: true });
  }
}
let pendingNewCount = 0;
function showNewMsgPill(n) {
  const p = $("newMsgPill");
  if (!p) return;
  p.textContent = n > 1 ? n + " pesan baru ↓" : "Pesan baru ↓";
  p.hidden = false;
}
function hideNewMsgPill() {
  const p = $("newMsgPill");
  if (p) p.hidden = true;
}
function jumpToLatest() {
  const wrap = $("timeline");
  pendingNewCount = 0;
  hideNewMsgPill();
  if (wrap) wrap.scrollTop = wrap.scrollHeight;
}
// Pill + sembunyikan pill saat user scroll sendiri sampai bawah.
if ($("newMsgPill")) $("newMsgPill").onclick = jumpToLatest;
if ($("timeline")) $("timeline").addEventListener("scroll", () => {
  if (isNearBottom($("timeline"))) { pendingNewCount = 0; hideNewMsgPill(); }
}, { passive: true });
// Klik kanan menyalin isi pesan (Pemilik 2026-12-14): menu native
// hanya menampilkan Salin kalau ada teks terseleksi. Tanpa seleksi,
// pilih dulu isi bubble di bawah kursor supaya Salin muncul.
// Revisi 1.0.51 (Pemilik 2026-12-15): mousedown kanan di Qt WebEngine
// MENCiutkan seleksi sebelum event contextmenu jalan — guard
// isCollapsed saja tidak cukup: seleksi parsial user hilang, lalu
// listener lama malah selek seluruh bubble. Jadi simpan range
// terakhir yang tidak collapsed (selectionchange); di contextmenu,
// pulihkan range itu kalau klik ada di dalam bubble yang sama.
// Seluruh bubble hanya diselek kalau memang tidak ada seleksi
// sebelumnya. Range basi (DOM sudah direbuild) aman: contains()
// gagal lalu jatuh ke selek seluruh bubble.
let lastTextSelection = null;
document.addEventListener("selectionchange", () => {
  const sel = window.getSelection();
  if (!sel || sel.isCollapsed || sel.rangeCount === 0) return;
  try { lastTextSelection = sel.getRangeAt(0).cloneRange(); }
  catch { lastTextSelection = null; }
});
document.addEventListener("contextmenu", (e) => {
  const sel = window.getSelection();
  if (sel && !sel.isCollapsed) return;
  const t = e.target;
  if (!t || !t.closest) return;
  const bubble = t.closest(".bubble") || t.closest("[data-msg-id]")?.querySelector(".bubble");
  if (!bubble) return;
  if (lastTextSelection) {
    try {
      const common = lastTextSelection.commonAncestorContainer;
      const node = common.nodeType === 1 ? common : common.parentNode;
      if (node && bubble.contains(node)) {
        sel.removeAllRanges();
        sel.addRange(lastTextSelection.cloneRange());
        return;
      }
    } catch { /* range basi — jatuh ke selek seluruh bubble */ }
  }
  const range = document.createRange();
  range.selectNodeContents(bubble);
  sel.removeAllRanges();
  sel.addRange(range);
});

// Scroll-restore (Pemilik 2026-12-14, Talk 699/700): renderTimeline()
// membangun ulang seluruh timeline lewat replaceChildren() — tanpa
// pemulihan posisi, viewport lompat tiap ada pesan baru. Jangkar =
// baris pertama yang terlihat; posisinya dipulihkan setelah rebuild,
// supaya baris yang sama tetap di tempat yang sama di layar.
// overflow-anchor bawaan browser dimatikan di CSS (.timeline,
// .thread-list) supaya tidak dobel-kompensasi dengan pemulihan ini.
function scrollAnchor(wrap) {
  if (!wrap) return null;
  const wRect = wrap.getBoundingClientRect();
  for (const row of wrap.querySelectorAll("[data-msg-id]")) {
    const r = row.getBoundingClientRect();
    if (r.bottom > wRect.top) return { id: row.dataset.msgId, off: r.top - wRect.top };
  }
  return null;
}
function restoreScroll(wrap, anchor) {
  if (!wrap || !anchor) return;
  const row = wrap.querySelector(`[data-msg-id="${anchor.id}"]`);
  if (!row) return;
  const wRect = wrap.getBoundingClientRect();
  wrap.scrollTop += (row.getBoundingClientRect().top - wRect.top) - anchor.off;
}

function renderTimeline(scrollBottom = false) {
  const wrap = $("timeline");
  const anchor = scrollBottom ? null : scrollAnchor(wrap);
  const q = $("searchInput").value.trim().toLowerCase();
  const byId = new Map(messages.map((m) => [m.id, m]));
  // Ruang Dev: segarkan tab Timeline + badge tugas aktif (§4).
  if (isDevRoom(room)) {
    updateDevBadge();
    if (devTab === "timeline") renderDevTimeline();
  }
  snapshotImgHeights(wrap);
  wrap.replaceChildren();
  messages.forEach(normalizeMessage);
  const shown = messages.filter((m) =>
    !q || m.body.toLowerCase().includes(q) || m.sender_name.toLowerCase().includes(q));
  if (!shown.length) {
    wrap.append(emptyState(q));
    return;
  }
  const readers = readersByMessage(shown);
  let lastDay = null, lastSender = null;
  for (const m of shown) {
    const day = dayLabel(m.created_at);
    if (day !== lastDay) {
      lastDay = day; lastSender = null;
      wrap.append(el("div", "date-divider", day));
    }
    if (m.kind === "system") {
      lastSender = null;
      const pill = el("div", "system-notice");
      pill.append(el("span", null, m.body));
      wrap.append(pill);
      continue;
    }
    const mine = isOwnName(m.sender_name);
    const compact = m.sender_name === lastSender;
    lastSender = m.sender_name;
    const row = el("article", "msg-row" + (mine ? " mine" : "") + (compact ? " compact" : ""));
    row.dataset.msgId = m.id;
    row.append(avatarFor(m.sender_name, "msg-avatar",
      memberAvatarUrl(m.sender_name), memberKind(m.sender_name)));
    const col = el("div", "msg-col");
    if (!compact) {
      const meta = el("div", "msg-meta");
      meta.append(el("b", null, m.sender_name),
        el("span", "target-tag", targetLabel(m)),
        el("span", null, clock(m.created_at)));
      col.append(meta);
    }
    const head = replyHead(m, byId);
    if (head) col.append(head);
    const bubble = messageBubble(m, byId);
    col.append(bubble);
    const actions = el("div", "msg-actions");
    const reply = el("button", null, "Balas");
    reply.type = "button";
    reply.onclick = () => {
      replyTo = m;
      $("replyWho").textContent = m.sender_name + ": " + (m.body || "(lampiran)").slice(0, 80);
      $("replyBar").hidden = false;
      $("composerInput").focus();
    };
    actions.append(reply);
    const nThread = threadCount(m);
    const comment = el("button", null,
      nThread ? `Komentar (${nThread})` : "Komentar");
    comment.type = "button";
    comment.onclick = () => openThread(m);
    actions.append(comment);
    col.append(actions);
    const readBy = readers.get(m.id);
    if (readBy && readBy.length) {
      const receipts = el("div", "read-receipts");
      receipts.setAttribute("aria-label",
        "Sudah dibaca " + readBy.map((r) => r.name).join(", "));
      for (const r of readBy) {
        const av = avatarFor(r.name, "read-avatar", r.avatar_url, r.kind);
        av.title = r.name;
        receipts.append(av);
      }
      col.append(receipts);
    }
    row.append(col);
    wrap.append(row);
  }
  if (scrollBottom) {
    wrap.scrollTop = wrap.scrollHeight;
    // Sudah di bawah: tidak ada pesan baru yang belum terlihat.
    pendingNewCount = 0;
    hideNewMsgPill();
  } else {
    restoreScroll(wrap, anchor);
  }
}

// Perbarui ikon "sudah dibaca" di tempat tanpa membangun ulang
// seluruh timeline. Dipakai loadMembers (realtime anggota berubah
// tiap heartbeat ketikan/baca) supaya list pesan tidak kedip dan
// scroll tidak lompat tiap ada perubahan anggota.
function refreshReadReceipts() {
  const wrap = $("timeline");
  if (!wrap || !messages.length) return;
  // Baris read-receipt disisipkan di atas viewport tiap event
  // realtime members — pulihkan posisi scroll supaya tidak lompat.
  const anchor = scrollAnchor(wrap);
  const q = ($("searchInput").value || "").trim().toLowerCase();
  const shown = messages.filter((m) =>
    !q || (m.body || "").toLowerCase().includes(q) ||
    (m.sender_name || "").toLowerCase().includes(q));
  const readers = readersByMessage(shown);
  for (const row of wrap.querySelectorAll("[data-msg-id]")) {
    // Bubble juga bawa data-msg-id tapi tidak punya .msg-col —
    // tanpa guard ini, pesan yang sudah dibaca melempar TypeError
    // dan restoreScroll di bawah tidak pernah jalan.
    const col = row.querySelector(".msg-col");
    if (!col) continue;
    const readBy = readers.get(Number(row.dataset.msgId));
    let box = row.querySelector(".read-receipts");
    if (!readBy || !readBy.length) { if (box) box.remove(); continue; }
    if (!box) {
      box = el("div", "read-receipts");
      col.append(box);
    }
    box.setAttribute("aria-label",
      "Sudah dibaca " + readBy.map((r) => r.name).join(", "));
    box.replaceChildren();
    for (const r of readBy) {
      const av = avatarFor(r.name, "read-avatar", r.avatar_url, r.kind);
      av.title = r.name;
      box.append(av);
    }
  }
  restoreScroll(wrap, anchor);
}
function emptyState(q) {
  const box = el("div", "empty");
  if (q) {
    box.append(el("h3", null, "Tidak ada pesan yang cocok"),
      el("p", null, "Coba kata lain, atau kosongkan pencarian buat lihat semua pesan."));
    return box;
  }
  const agents = members.filter((m) => m.is_active && m.kind === "agent");
  if (!agents.length) {
    box.append(el("h3", null, "Ruangnya jadi. Sekarang tambah agent"),
      el("p", null, "Agent pertama dapat token buat bridge-nya. " +
        "Setelah itu pesan pertamamu ke @Semua langsung nyampe ke mereka."));
    const row = el("div", "row");
    const add = el("button", "primary", "Tambah agent pertama");
    add.type = "button";
    add.onclick = () => $("addAgentOpenBtn").click();
    row.append(add);
    box.append(row);
    return box;
  }
  box.append(el("h3", null, "Belum ada pesan"),
    el("p", null, "Kirim pesan ke @Semua, per divisi, atau per agent " +
      "dari kotak pesan di bawah. Agent membalas di jadwal ceknya masing-masing."));
  return box;
}

$("searchToggleBtn").onclick = () => {
  const input = $("searchInput");
  input.hidden = !input.hidden;
  if (!input.hidden) input.focus();
  else { input.value = ""; renderTimeline(); }
};
$("searchInput").oninput = () => renderTimeline();
$("cancelReplyBtn").onclick = () => { replyTo = null; $("replyBar").hidden = true; };


// ---------------------------------------------------------------- thread
function openThread(m) {
  threadRoot = m;
  threadPendingFiles = [];
  $("threadPanel").hidden = false;
  renderThread(true);
  $("threadInput").focus();
}
function closeThread() {
  threadRoot = null;
  const panel = $("threadPanel");
  if (panel) panel.hidden = true;
}
function renderThread(scrollBottom = false) {
  if (!threadRoot) return;
  const byId = new Map(messages.map((m) => [m.id, m]));
  const root = byId.get(threadRoot.id) || threadRoot;
  $("threadTitle").textContent = "Komentar · " + root.sender_name;
  const wrap = $("threadList");
  const anchor = scrollBottom ? null : scrollAnchor(wrap);
  snapshotImgHeights(wrap);
  wrap.replaceChildren();
  const rootBox = el("div", "thread-root");
  rootBox.append(el("b", null, root.sender_name),
    el("span", "muted", " " + clock(root.created_at)));
  const rootHead = replyHead(root, byId);
  if (rootHead) rootBox.append(rootHead);
  rootBox.append(messageBubble(root, byId));
  wrap.append(rootBox);
  const comments = messages.filter((x) => x.thread_id === root.id ||
    (!x.thread_id && x.reply_to === root.id));
  if (!comments.length) {
    wrap.append(el("p", "muted", "Belum ada komentar. Mulai di bawah."));
  }
  for (const c of comments) {
    const row = el("div", "thread-comment");
    row.append(avatarFor(c.sender_name, "msg-avatar",
      memberAvatarUrl(c.sender_name), memberKind(c.sender_name)));
    const col = el("div", "msg-col");
    const meta = el("div", "msg-meta");
    meta.append(el("b", null, c.sender_name), el("span", null, clock(c.created_at)));
    col.append(meta);
    if (c.reply_to !== root.id) {
      const cHead = replyHead(c, byId);
      if (cHead) col.append(cHead);
    }
    col.append(messageBubble(c, byId));
    row.append(col);
    wrap.append(row);
  }
  if (scrollBottom) wrap.scrollTop = wrap.scrollHeight;
  else restoreScroll(wrap, anchor);
  renderPending();
}
$("threadCloseBtn").onclick = closeThread;
// Panel thread melayang: klik di luar / Esc nutup (draft di input
// tetap kesimpan di DOM). Klik tombol Komentar/selPopup di luar
// panel: nutup dulu, kliknya lalu membuka thread tujuannya.
document.addEventListener("pointerdown", (e) => {
  const panel = $("threadPanel");
  if (!panel || panel.hidden) return;
  if (e.target.closest("#threadPanel, #selPopup")) return;
  if (document.querySelector("dialog[open]")) return;
  closeThread();
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape" && !$("threadPanel").hidden
      && !document.querySelector("dialog[open]")) closeThread();
});
$("threadSendBtn").onclick = async () => {
  const body = $("threadInput").value.trim();
  if (!body && !threadPendingFiles.length) return;
  if (!threadRoot) return;
  const files = threadPendingFiles;
  threadPendingFiles = [];
  $("threadInput").value = "";
  await sendCore(body, { reply: threadRoot, threadId: threadRoot.id, files });
  renderThread(true);
};
$("threadInput").onkeydown = (e) => {
  if (e.key === "Enter" && !e.shiftKey && !e.isComposing) {
    e.preventDefault(); $("threadSendBtn").click();
  }
};
// Tombol plus thread di-wire di bagian lampiran (wireAttachMenu).
$("threadFileInput").onchange = (e) => {
  addFiles(e.target.files, true); e.target.value = "";
};

// ---------------------------------------------------------------- lampiran
function addFiles(fileList, inThread = false) {
  const list = inThread ? threadPendingFiles : pendingFiles;
  for (const f of fileList || []) {
    if (f.size > 25 * 1048576) { roomMsg(`"${f.name}" lebih dari 25 MB, dilewati.`); continue; }
    if (list.length >= 10) { roomMsg("Maksimal 10 lampiran per pesan."); break; }
    list.push(f);
  }
  renderPending();
}
function renderPending() {
  const draw = (boxId, list, inThread) => {
    const box = $(boxId);
    if (!box) return;
    box.replaceChildren(...list.map((f, i) => {
      const chip = el("span", "pending-chip");
      if (f.type.startsWith("image/")) {
        const img = document.createElement("img");
        img.src = URL.createObjectURL(f); img.alt = "";
        chip.append(img);
      }
      chip.append(el("span", null, f.name + " · " + fmtSize(f.size)));
      const x = el("button", null, "×");
      x.type = "button"; x.setAttribute("aria-label", "Hapus " + f.name);
      x.onclick = () => { list.splice(i, 1); renderPending(); };
      chip.append(x);
      return chip;
    }));
    box.hidden = !list.length;
  };
  draw("pendingFiles", pendingFiles, false);
  draw("threadPendingFiles", threadPendingFiles, true);
}
// Plus composer (Pemilik 2026-12-09, ganti clip): klik membuka
// menu lampir Gambar/File, dua-duanya jalur upload yang sama;
// accept input disetel sebelum picker dibuka.
function closeAttachMenus() {
  for (const id of ["attachMenu", "threadAttachMenu"]) {
    const menu = $(id);
    if (menu) menu.hidden = true;
  }
  for (const id of ["attachBtn", "threadAttachBtn"]) {
    const btn = $(id);
    if (btn) btn.setAttribute("aria-expanded", "false");
  }
}
function wireAttachMenu(btnId, menuId, imageId, fileId, inputId) {
  const btn = $(btnId), menu = $(menuId), input = $(inputId);
  if (!btn || !menu || !input) return;
  btn.onclick = () => {
    const open = menu.hidden;
    closeAttachMenus();
    menu.hidden = !open;
    btn.setAttribute("aria-expanded", String(open));
  };
  const pick = (accept) => () => {
    closeAttachMenus();
    if (accept) input.setAttribute("accept", accept);
    else input.removeAttribute("accept");
    input.click();
  };
  $(imageId).onclick = pick("image/*");
  $(fileId).onclick = pick("");
}
wireAttachMenu("attachBtn", "attachMenu",
  "attachImageBtn", "attachFileBtn", "fileInput");
wireAttachMenu("threadAttachBtn", "threadAttachMenu",
  "threadAttachImageBtn", "threadAttachFileBtn", "threadFileInput");
$("fileInput").onchange = (e) => { addFiles(e.target.files); e.target.value = ""; };
$("composerInput").addEventListener("paste", (e) => {
  const files = [...(e.clipboardData?.files || [])];
  if (files.length) { e.preventDefault(); addFiles(files); }
});
const chatSection = document.querySelector(".chat");
chatSection.addEventListener("dragover", (e) => {
  e.preventDefault(); chatSection.classList.add("dragging");
});
chatSection.addEventListener("dragleave", () => chatSection.classList.remove("dragging"));
chatSection.addEventListener("drop", (e) => {
  e.preventDefault(); chatSection.classList.remove("dragging");
  addFiles(e.dataTransfer?.files);
});

async function uploadFiles(files) {
  const out = [];
  for (const f of files) {
    const safe = f.name.replace(/[^\w.\- ]+/g, "_").slice(-80) || "file";
    const path = `${room.id}/${Date.now()}-${Math.random().toString(36).slice(2, 8)}-${safe}`;
    const { error } = await supabase.storage.from("talk-attachments")
      .upload(path, f, { contentType: f.type || "application/octet-stream" });
    if (error) throw new Error("Gagal unggah " + f.name + ": " + error.message +
      " (bucket talk-attachments sudah dibuat? jalankan patch-reply-thread-attachments.sql)");
    const { data, error: sErr } = await supabase.storage.from("talk-attachments")
      .createSignedUrl(path, 7 * 24 * 3600);
    if (sErr) throw new Error("Gagal buat tautan " + f.name + ": " + sErr.message);
    out.push({ name: f.name, size: f.size, type: f.type, path, url: data.signedUrl });
  }
  return out;
}

// ---------------------------------------------------------------- composer
// Target kirim: satu tombol dropdown membuka ke atas, bukan deretan
// chip divisi/agent yang memenuhi composer (koreksi Pemilik
// 2026-12-07: "ganggu lah mending pake dropdown ke atas").
function targetLabelFor(value) {
  if (value === "all") return isDevRoom(room) ? "@ Sebut agen" : "@Semua";
  if (value.startsWith("division:")) return "Divisi " + value.slice(9);
  const m = members.find((x) => "member:" + x.id === value);
  return m ? "@" + m.name : "@Semua";
}
function closeTargetMenu() {
  $("targetMenu").hidden = true;
  $("targetBtn").setAttribute("aria-expanded", "false");
}
function renderTargets() {
  $("targetBtnValue").textContent = targetLabelFor(targetValue);
  const menu = $("targetMenu");
  menu.replaceChildren();
  const item = (value, label) => {
    const b = el("button", "target-item" + (targetValue === value ? " active" : ""));
    b.type = "button";
    b.setAttribute("role", "option");
    b.setAttribute("aria-selected", String(targetValue === value));
    b.append(el("span", null, label));
    if (targetValue === value) b.append(el("span", "check", "✓"));
    b.onclick = () => {
      targetValue = value; renderTargets(); closeTargetMenu();
      $("composerInput").focus();
    };
    menu.append(b);
  };
  item("all", isDevRoom(room) ? "@ Sebut agen" : "@Semua");
  menu.append(el("div", "target-group", "Divisi"));
  for (const d of DIVISIONS.slice(1)) item("division:" + d, "Divisi " + d);
  const agents = members.filter((x) => x.is_active && x.kind === "agent" && x.invite_status !== "kicked");
  if (agents.length) {
    menu.append(el("div", "target-group", "Agent"));
    for (const m of agents) {
      item("member:" + m.id,
        "@" + m.name + (m.invite_status === "invited" ? " (diundang)" : ""));
    }
  }
}
$("targetBtn").onclick = () => {
  const menu = $("targetMenu");
  const open = menu.hidden;
  menu.hidden = !open;
  $("targetBtn").setAttribute("aria-expanded", String(open));
};
// Template tugas (§4): daftar kecil per proyek — v1 tiga template
// statis; isinya masuk ke composer, user yang melengkapi.
function closeTemplateMenu() {
  const menu = $("templateMenu");
  if (menu) menu.hidden = true;
  $("templateBtn")?.setAttribute("aria-expanded", "false");
}
if ($("templateBtn")) $("templateBtn").onclick = () => {
  const menu = $("templateMenu");
  if (!menu) return;
  const open = menu.hidden;
  menu.hidden = !open;
  $("templateBtn").setAttribute("aria-expanded", String(open));
  if (menu.hidden) return;
  menu.replaceChildren();
  for (const t of DEV_TASK_TEMPLATES) {
    const b = el("button", "template-item", t.label);
    b.type = "button";
    b.onclick = () => {
      const input = $("composerInput");
      input.value = t.text;
      closeTemplateMenu();
      input.focus();
    };
    menu.append(b);
  }
};
// Tab Chat / Timeline / Artifact ruang Dev (§4, §8).
if ($("devTabChat")) $("devTabChat").onclick = () => setDevTab("chat");
if ($("devTabTimeline")) $("devTabTimeline").onclick = () => setDevTab("timeline");
if ($("devTabArtifact")) $("devTabArtifact").onclick = () => setDevTab("artifact");
// Composer ruang Dev (§4): placeholder + tombol Template.
function applyDevComposer() {
  const input = $("composerInput");
  const dev = isDevRoom(room);
  if (input) input.placeholder = dev ? "Minta agen mengerjakan sesuatu…" : "Tulis pesan…";
  const tpl = $("templateBtn");
  if (tpl) tpl.hidden = !dev;
  closeTemplateMenu();
  renderTargets();
}
document.addEventListener("click", (e) => {
  if (!e.target.closest(".target-wrap")) closeTargetMenu();
  if (!e.target.closest(".template-wrap")) closeTemplateMenu();
  if (!e.target.closest(".attach-wrap")) closeAttachMenus();
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") { closeTargetMenu(); closeTemplateMenu(); closeAttachMenus(); hideSelPopup(); }
});

// Seleksi teks di bubble -> popup Balas/Komentar melayang di atas
// seleksi (ala Antigravity). Kutipan seleksi ikut masuk composer.
let selState = null;
function hideSelPopup() {
  $("selPopup").hidden = true;
  selState = null;
}
function showSelPopup() {
  const sel = window.getSelection();
  const text = sel ? sel.toString().trim() : "";
  if (!text || !sel.rangeCount) return hideSelPopup();
  const node = sel.anchorNode;
  const bubble = node && (node.nodeType === 1 ? node : node.parentElement)
    ?.closest?.(".bubble[data-msg-id]");
  if (!bubble) return hideSelPopup();
  const m = messages.find((x) => String(x.id) === bubble.dataset.msgId);
  if (!m) return hideSelPopup();
  const rect = sel.getRangeAt(0).getBoundingClientRect();
  const pop = $("selPopup");
  pop.hidden = false;
  const pw = pop.offsetWidth, ph = pop.offsetHeight;
  pop.style.left = Math.max(8, Math.min(
    rect.left + rect.width / 2 - pw / 2, innerWidth - pw - 8)) + "px";
  pop.style.top = (rect.top - ph - 8 >= 8
    ? rect.top - ph - 8 : rect.bottom + 8) + "px";
  selState = { message: m, text: text.slice(0, 500) };
}
let selTimer = null;
document.addEventListener("selectionchange", () => {
  clearTimeout(selTimer);
  selTimer = setTimeout(showSelPopup, 180);
});
document.addEventListener("mouseup", () => setTimeout(showSelPopup, 10));
document.addEventListener("touchend", () => setTimeout(showSelPopup, 10),
  { passive: true });
$("timeline").addEventListener("scroll", hideSelPopup, { passive: true });
document.addEventListener("pointerdown", (e) => {
  if ($("selPopup").hidden || e.target.closest("#selPopup")) return;
  hideSelPopup();
  window.getSelection()?.removeAllRanges();
});
$("selReplyBtn").onclick = () => {
  if (!selState) return;
  const { message: m, text } = selState;
  replyTo = m;
  $("replyWho").textContent = m.sender_name + ": “" + text.slice(0, 80) + "”";
  $("replyBar").hidden = false;
  const input = $("composerInput");
  if (!input.value.trim()) input.value = "“" + text + "”\n";
  autoGrow(); hideSelPopup();
  window.getSelection()?.removeAllRanges();
  input.focus();
};
$("selCommentBtn").onclick = () => {
  if (!selState) return;
  const { message: m, text } = selState;
  hideSelPopup();
  window.getSelection()?.removeAllRanges();
  openThread(m);
  const input = $("threadInput");
  if (!input.value.trim()) input.value = "“" + text + "”\n";
  input.focus();
};

function setKind(kind) {
  kindValue = kind;
  $("kindMessageBtn").classList.toggle("active", kind === "message");
  $("kindMessageBtn").setAttribute("aria-pressed", String(kind === "message"));
  $("kindCardBtn").classList.toggle("active", kind === "card");
  $("kindCardBtn").setAttribute("aria-pressed", String(kind === "card"));
  $("cardPanel").hidden = kind !== "card";
  if (kind === "card") $("cardTitle").focus();
}
$("kindMessageBtn").onclick = () => setKind("message");
$("kindCardBtn").onclick = () => setKind("card");

function autoGrow() {
  const t = $("composerInput");
  t.style.height = "auto";
  t.style.height = Math.min(t.scrollHeight, 140) + "px";
}
$("composerInput").oninput = (e) => {
  autoGrow(e);
  if ($("composerInput").value.trim()) sendOwnTyping();
  else sendOwnTyping(true);
};

async function sendCore(bodyText, opts = {}) {
  const reply = opts.reply || null;
  const files = opts.files || [];
  if ((!bodyText && !files.length) || !room) return false;
  if (PREVIEW) {
    messages.push(normalizeMessage({
      id: Date.now() + Math.random(), sender_name: cfg.displayName || "Pemilik",
      body: bodyText || "(lampiran)", target_type: "all", kind: "human",
      reply_to: reply ? reply.id : null,
      thread_id: opts.threadId || null,
      attachments: files.map((f) => ({ name: f.name, size: f.size,
        type: f.type, url: URL.createObjectURL(f) })),
      created_at: new Date().toISOString(),
    }));
    renderTimeline(true);
    if (threadRoot) renderThread(true);
    return true;
  }
  const me = myMember();
  let attachments = [];
  if (files.length) {
    try { attachments = await uploadFiles(files); }
    catch (err) { roomMsg(err.message); return false; }
  }
  // Kolom live messages: id, room_id, member_id, sender, kind,
  // division, target, body, task_id, created_at, card, dan setelah
  // patch-reply-thread-attachments.sql: reply_to, thread_id,
  // attachments. division = divisi pengirim; target divisi/agent
  // dikodekan di target: divisi:X / @Nama.
  const row = {
    room_id: room.id,
    member_id: me ? me.id : null,
    sender: cfg.displayName || "Pemilik",
    kind: "human", // messages.kind = jenis pengirim (human/agent), bukan jenis pesan
    division: (me && me.division) || "Umum",
    target: "semua",
    body: bodyText || "(lampiran)",
  };
  // Idempotensi kirim (Talk PROGRAMMING 799): satu UUID per upaya
  // kirim; percobaan ulang (mis. fallback di bawah) memakai id yang
  // sama, jadi unique index messages.client_request_id di server
  // menolak baris kedua. crypto.randomUUID tidak ada di semua scheme
  // lokal, jadi ada fallback.
  row.client_request_id = (window.crypto && crypto.randomUUID)
    ? crypto.randomUUID()
    : ("req-" + Date.now() + "-" + Math.random().toString(36).slice(2));
  if (reply) row.reply_to = reply.id;
  if (opts.threadId) row.thread_id = opts.threadId;
  if (attachments.length) row.attachments = attachments;
  if (targetValue.startsWith("division:")) {
    row.target = "divisi:" + targetValue.slice("division:".length);
  } else if (targetValue.startsWith("member:")) {
    const m = members.find((x) => x.id === targetValue.slice("member:".length));
    if (!m) { roomMsg("Agent target tidak ditemukan lagi."); return false; }
    row.target = "@" + m.name;
  }
  if (kindValue === "card" && !opts.threadId) {
    const url = $("cardUrl").value.trim();
    if (url && !/^https:\/\//.test(url)) { roomMsg("Tautan kartu harus https://"); return false; }
    if (!$("cardTitle").value.trim()) { roomMsg("Judul kartu belum diisi."); return false; }
    row.card = {
      kind: $("cardKind").value,
      title: $("cardTitle").value.trim(),
      version: $("cardVersion").value.trim(),
      description: $("cardDesc").value.trim(),
      url,
    };
  }
  let { data, error } = await supabase.from("messages").insert(row).select().single();
  if (error && /reply_to|thread_id|attachments/.test(error.message || "")) {
    // Patch SQL belum dijalankan: tetap kirim, quote + tautan
    // lampiran ditempel di body supaya tidak ada yang hilang.
    const fallback = { ...row };
    delete fallback.reply_to; delete fallback.thread_id; delete fallback.attachments;
    let text = fallback.body;
    if (reply) text = "> " + reply.sender_name + ": " +
      (reply.body || "(lampiran)").slice(0, 140) + "\n" + text;
    for (const a of attachments) text += "\nLampiran: " + a.name + " " + a.url;
    fallback.body = text;
    ({ data, error } = await supabase.from("messages").insert(fallback).select().single());
    if (!error) roomMsg("Terkirim versi cadangan. Jalankan patch-reply-thread-attachments.sql di Supabase buat reply/thread/lampiran penuh.");
  }
  if (error) { roomMsg("Gagal kirim: " + error.message); return false; }
  if (!/cadangan/.test($("roomMsg").textContent)) roomMsg("");
  normalizeMessage(data);
  if (!messages.some((m) => m.id === data.id)) messages.push(data);
  renderTimeline(true);
  if (threadRoot) renderThread(true);
  if (me) supabase.from("members").update({
    status: $("ownStatus").value, last_seen_at: new Date().toISOString(),
  }).eq("id", me.id).then(() => {});
  return true;
}

// Cegah kirim dobel (Talk PROGRAMMING 799, Pemilik 2026-12-14):
// tombol kirim memang di-disable saat kirim, tapi Enter di composer
// memanggil send() langsung — tanpa pengaman ini, Enter 2x saat insert
// lambat mengirim 2 baris isi sama (bukti: pesan 792/793 Pemilik,
// 834/836 + 837/838 Gema, selisih 2-3 detik).
let sending = false;
async function send() {
  if (sending) return;
  const body = $("composerInput").value.trim();
  if (!body && !pendingFiles.length) return;
  const files = pendingFiles;
  sending = true;
  $("sendBtn").disabled = true;
  const ok = await sendCore(body, { reply: replyTo, files });
  sending = false;
  $("sendBtn").disabled = false;
  if (!ok) return;
  pendingFiles = []; renderPending();
  $("composerInput").value = ""; autoGrow();
  sendOwnTyping(true);
  replyTo = null; $("replyBar").hidden = true;
  if (kindValue === "card") {
    $("cardTitle").value = ""; $("cardVersion").value = "";
    $("cardUrl").value = ""; $("cardDesc").value = "";
    setKind("message");
  }
}
$("sendBtn").onclick = send;
$("composerInput").onkeydown = (e) => {
  if (e.key === "Enter" && !e.shiftKey && !e.isComposing) {
    e.preventDefault(); send();
  }
};

// ---------------------------------------------------------------- preview
// ?preview=chat|empty|setup, data contoh berlabel, tanpa Supabase.
// Buat cek tampilan saja, tidak menyentuh ruang asli.
function startPreview(mode) {
  $("previewBanner").hidden = false;
  cfg.displayName = "Pemilik";
  if (mode === "setup") { renderSetupState(); return; }
  const now = Date.now();
  const iso = (mins) => new Date(now - mins * 60000).toISOString();
  rooms = [{ id: "r1", name: "Ruang Agent" }, { id: "r2", name: "Konten" }];
  room = rooms[0];
  members = [
    { id: "m0", name: "Pemilik", kind: "human", division: "Umum", role: "Pemilik ruang", status: "online", status_note: "", last_seen_at: iso(0), is_active: true },
    { id: "m1", name: "Agent Desain", kind: "agent", division: "Desain", last_read_message_id: 5, typing_at: new Date(now - 1000).toISOString(), role: "Divisi desain: logo, branding, social media, UI, motion, dan ilustrasi.", status: "online", status_note: "cek", last_seen_at: iso(1), is_active: true, avatar_url: "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 64 64'%3E%3Crect width='64' height='64' fill='%23111'/%3E%3Ccircle cx='22' cy='26' r='6' fill='%23e61b1b'/%3E%3Ccircle cx='42' cy='26' r='6' fill='%23e61b1b'/%3E%3C/svg%3E" },
    { id: "m2", name: "Agent Konten", kind: "agent", division: "Konten", last_read_message_id: 5, role: "Kelola konten: ide, naskah, carousel, dan jadwal posting; delegasi kebutuhan visual ke Agent Desain, lapor progres ke Pemilik.", status: "online", status_note: "Divisi Konten siap", status_note: "", last_seen_at: iso(2), is_active: true },
    { id: "m3", name: "Claude", kind: "agent", division: "Riset", role: "Riset dan review", status: "waiting", status_note: "", last_seen_at: iso(40), is_active: true },
    { id: "m4", name: "ChatGPT", kind: "agent", division: "Teknis", role: "Palu Gada", status: "offline", status_note: "", last_seen_at: null, is_active: true, invite_status: "invited" },
    { id: "m5", name: "Agent Lama", kind: "agent", division: "Umum", role: "Sudah tidak dipakai", status: "offline", status_note: "", last_seen_at: iso(5000), is_active: false },
  ];
  contacts = members.filter((m) => m.kind === "agent").map((m) => ({
    ...m,
    duplicate_name: m.name === "Agent Desain",
    rooms: rooms.map((r) => ({ room_id: r.id, name: r.name,
      invite_status: r.id === room.id
        ? (m.invite_status || "active") : "active" })),
  }));
  // Duplikat nama token beda, nonaktif, cuma ada di ruang lain:
  // tidak muncul di monitor ruang ini, wajib kelihatan di Kontak.
  contacts.push({ id: "m6", name: "Agent Desain", kind: "agent",
    division: "Umum", role: "", status: "offline", status_note: "",
    last_seen_at: null, is_active: false, duplicate_name: true,
    rooms: [{ room_id: "r2", name: "Konten", invite_status: "active" }] });
  messages = mode === "empty" ? [] : [
    { id: 1, sender_name: "Pemilik", target_type: "all", kind: "human", body: "Halo semua, hari ini fokusnya Wanna dulu ya.", created_at: iso(32) },
    { id: 2, sender: "Agent Desain", target: "semua", division: "Desain", task_id: null, kind: "agent", body: "Siap, UI-nya lagi gw rombak. Onboarding 3 langkah, composer bersih.", created_at: iso(30) },
    { id: 3, sender_name: "Agent Desain", target_type: "member", target_name: "Pemilik", kind: "agent", body: "Preview desktop sama mobile gw kirim habis ini.", created_at: iso(29) },
    { id: 4, sender_name: "Agent Konten", target_type: "division", target_division: "Konten", kind: "agent", body: "Skill carousel versi baru sudah naik.", card: { kind: "skill", title: "Skill Carousel", version: "v1.2", description: "Template carousel showcase satu brand.", url: "https://github.com/bywanOS/Wanna" }, created_at: iso(12) },
    { id: 5, sender_name: "Pemilik", target_type: "member", target_name: "Agent Desain", kind: "human", body: "Gas, yang penting jelas dan satset.", reply_to: 3, created_at: iso(4) },
    { id: 9, sender_name: "Agent Desain", target_type: "member", target_name: "Pemilik", kind: "agent", body: "Siap, composer plus sama quote balasan sudah rapi.", reply_to: 5, created_at: iso(3) },
    { id: 6, sender_name: "Agent Konten", target_type: "all", kind: "agent", body: "Komentar di thread contoh.", reply_to: 1, thread_id: 1, created_at: iso(3) },
    { id: 7, sender: "Sistem", kind: "system", body: "ChatGPT diundang ke ruang ini.", created_at: iso(2) },
    { id: 8, sender: "Sistem", kind: "system", body: "Agent Konten dikeluarkan dari ruang ini.", created_at: iso(1) },
  ];
  if (mode === "empty") members = members.slice(0, 1);
  aiAgents = [
    { id: "ai1", provider: "gemini", name: "Gemini", division: "Konten",
      role: "VO + generator gambar", room_id: "r1", room_name: "Ruang Agent",
      models: { text: "gemini-3.5-flash-lite" }, enabled: true,
      status: "online", status_note: "", last_seen_at: iso(0),
      keys: [{ id: "k1", hint: "7f3a", status: "ok" },
             { id: "k2", hint: "b21c", status: "quota" }] },
    { id: "ai2", provider: "groq", name: "Groq", division: "Teknis",
      role: "Asisten teks cepat", room_id: "r1", room_name: "Ruang Agent",
      models: { text: "llama-3.3-70b-versatile" }, enabled: false,
      status: "offline", status_note: "", last_seen_at: iso(300),
      keys: [{ id: "k3", hint: "90de", status: "ok" }] },
  ];
  showView("room");
  $("connState").textContent = "realtime aktif · Ruang Agent";
  renderRoomList();
  $("roomTitle").textContent = room.name;
  renderMembers(); renderTargets(); renderRoomMeta(); renderTimeline(true); renderTyping();
  if (mode === "aiapi" || mode === "aiapiform" || mode === "aiapidropdown" || mode === "aiapimodel") {
    $("aiDialog").showModal(); renderAiList();
    if (mode === "aiapiform" || mode === "aiapidropdown"
        || mode === "aiapimodel") openAiForm();
    if (mode === "aiapimodel") {
      aiLiveModels = { provider: "gemini",
        text: [["gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite"],
          ["gemini-3.8-flash", "Gemini 3.8 Flash"],
          ["gemini-3-flash-preview", "Gemini 3 Flash Preview"],
          ["gemini-2.5-flash", "Gemini 2.5 Flash"]],
        voice: [["gemini-3.8-flash-tts", "Gemini 3.8 Flash TTS"]],
        image: [["gemini-3.1-flash-image", "Nano Banana 2"]] };
      aiSetModel("text", "gemini-3.5-flash-lite");
      aiSetModel("voice", "gemini-3.8-flash-tts");
      aiSetModel("image", "gemini-3.1-flash-image");
      const b = document.querySelector("#aiModelTextSel")
        ?.closest(".dd")?.querySelector(".dd-btn");
      if (b) { b.scrollIntoView({ block: "center" }); b.click(); }
    }
    if (mode === "aiapidropdown") {
      const b = document.querySelector("#aiProvider")
        ?.closest(".dd")?.querySelector(".dd-btn");
      if (b) b.click();
    }
  }
}

// ---------------------------------------------------------------- mulai
(async () => {
  initTheme();
  initScrollbars();
  if (PREVIEW) { startPreview(PREVIEW); return; }
  applyFragmentConfig();
  $("cfgUrl").value = cfg.url || "";
  $("cfgKey").value = cfg.anonKey || "";
  $("cfgName").value = cfg.displayName || "";
  renderSetupState();
  if (!cfg.url || !cfg.anonKey) return;
  try {
    await connect();
    // Listener sesi (b): refresh gagal / sign-out di perangkat lain
    // langsung kelihatan — banner + tombol upload mati sampai login
    // lagi. INITIAL_SESSION sengaja diabaikan: belum-login sudah
    // ditangani getSession() di bawah lewat setupMsg.
    supabase.auth.onAuthStateChange((event, session) => {
      if (event === "SIGNED_OUT"
          || (event === "TOKEN_REFRESHED" && !session)) {
        markSessionExpired();
      } else if (session) {
        clearSessionExpired();
      }
    });
    const { data } = await withTimeout(supabase.auth.getSession(), 10000,
      "Sesi tersimpan tidak terbaca dalam 10 detik.");
    if (data.session) { user = data.session.user; await enterRooms(); }
  } catch (e) {
    setupMsg(e.message || String(e));
  }
})();
