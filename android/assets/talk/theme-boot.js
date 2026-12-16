// Tema Talk sebelum render pertama (termasuk layar setup): HANYA
// dari fragment Wanna (#themeStyle=&theme= atau
// #wanna-talk-config=<base64url JSON>). Talk tidak punya setting
// tema sendiri dan tidak menyimpan tema; tanpa fragment default
// Wanna hitam/merah. app.js mengulang + mendengar hashchange,
// jadi ganti tema di app langsung kesync tanpa reload.
(function () {
  var STYLES = ["wanna", "rounded", "glass", "android", "nebula", "muse"];
  var COLORS = [
    ["#000000", "#e61b1b", "#ffffff", "#a8a8a8", "#141414", "#ffffff"],
    ["#ffffff", "#e61b1b", "#111111", "#666666", "#f0f0f0", "#ffffff"],
    ["#f5efe0", "#c0392b", "#2b2118", "#66553f", "#ede3d0", "#ffffff"],
    ["#06283d", "#29b6f6", "#ffffff", "#9cc4d8", "#0b3a56", "#06283d"],
    ["#0e2417", "#43a047", "#ffffff", "#a5c4ae", "#173a26", "#ffffff"],
    ["#1e1033", "#9c4dff", "#ffffff", "#c3aee0", "#2c1a4a", "#ffffff"],
    ["#2b0f1e", "#ff5c9e", "#ffffff", "#e0aec4", "#3d1830", "#2b0f1e"],
    ["#fff8e1", "#f9a825", "#2b2118", "#6e5f45", "#fff0c2", "#1a1a1a"],
    ["#1c1c1e", "#9e9e9e", "#ffffff", "#b0b0b0", "#2c2c2e", "#111111"],
    ["#000000", "#e61b1b", "#ffffff", "#a8a8a8", "#141414", "#ffffff"],
  ];
  var theme = { style: 0, color: 0 };
  function idx(v, max) {
    var n = Number(v);
    return Number.isInteger(n) && n >= 0 && n < max ? n : null;
  }
  try {
    var f = new URLSearchParams(location.hash.slice(1));
    var q = new URLSearchParams(location.search);
    var style = idx(q.get("style") ?? f.get("style") ?? f.get("themeStyle"), 6);
    var color = idx(q.get("color") ?? f.get("color") ?? f.get("theme"), 10);
    var m = location.hash.match(/#wanna-talk-config=([A-Za-z0-9_-]+)/);
    if (m) {
      var j = JSON.parse(atob(m[1].replace(/-/g, "+").replace(/_/g, "/")));
      if (style == null) style = idx(j.themeStyle ?? j.style, 6);
      if (color == null) color = idx(j.theme ?? j.color, 10);
    }
    if (style != null) theme.style = style;
    if (color != null) theme.color = color;
  } catch (e) {}
  document.documentElement.dataset.style = STYLES[theme.style];
  var c = COLORS[theme.color];
  if (theme.color === 9
      && matchMedia("(prefers-color-scheme: light)").matches) c = COLORS[1];
  // Tema Muse (gaya ke-6, ACC 2026-12-15): paletnya dari UI Muse,
  // bukan sumbu warna — terang #fcfcfc/aksen #0088ff, gelap #181819/
  // aksen #4b93ff. Terang/gelap ikut warna yang dipilih (luminansi
  // bg-nya), jadi Muse + Putih = terang, Muse + Hitam Merah = gelap.
  // on-accent/accent-ink dihitung dari aksen Muse seperti biasa.
  if (theme.style === 5) {
    var mn = parseInt(c[0].slice(1), 16);
    var mLum = 0.299 * (mn >> 16 & 255) + 0.587 * (mn >> 8 & 255) + 0.114 * (mn & 255);
    c = mLum > 128
      ? ["#fcfcfc", "#0088ff", "#111112", "#5c5e62", "#ffffff", "#111111"]
      : ["#181819", "#4b93ff", "#fcfcfc", "#8e9196", "#17171a", "#ffffff"];
  }
  var root = document.documentElement.style;
  root.setProperty("--bg", c[0]); root.setProperty("--accent", c[1]);
  root.setProperty("--text", c[2]); root.setProperty("--muted", c[3]);
  root.setProperty("--surface", c[4]);
  // on-accent + accent-ink sama hitungan app.js/native:
  // hitam/putih kontras tertinggi di atas aksen; aksen sebagai
  // tinta dicampur warna teks bila kontras ke latar < 3.
  function relLum(hex) {
    var n = parseInt(hex.slice(1), 16);
    var ch = [n >> 16 & 255, n >> 8 & 255, n & 255].map(function (v) {
      v /= 255;
      return v <= 0.03928 ? v / 12.92
        : Math.pow((v + 0.055) / 1.055, 2.4);
    });
    return 0.2126 * ch[0] + 0.7152 * ch[1] + 0.0722 * ch[2];
  }
  var aLum = relLum(c[1]) * 0.82; // aksen tergelapkan gradien, sama app.js
  root.setProperty("--on-accent",
    (aLum + 0.05) / 0.05 > 1.05 / (aLum + 0.05) ? "#1a1a1a" : "#ffffff");
  var bLum = relLum(c[0]);
  var aCr = (Math.max(aLum, bLum) + 0.05)
    / (Math.min(aLum, bLum) + 0.05);
  root.setProperty("--accent-ink", aCr >= 3 ? c[1]
    : "color-mix(in srgb, " + c[1] + " 50%, " + c[2] + ")");
  // Nebula dicampur latar tema seperti native nebulaFrom/To:
  // blend(bg, ungu/teal, 0.72 gelap / 0.38 terang).
  var bn = parseInt(c[0].slice(1), 16);
  var br = bn >> 16 & 255, bgc = bn >> 8 & 255, bb = bn & 255;
  var blum = 0.299 * br + 0.587 * bgc + 0.114 * bb;
  var mix = blum > 128 ? 0.38 : 0.72;
  function blend(tr, tg, tb2) {
    function ch(a, b) { return Math.round(a + (b - a) * mix); }
    return "rgb(" + ch(br, tr) + "," + ch(bgc, tg) + "," + ch(bb, tb2) + ")";
  }
  var light = blum > 128;
  root.setProperty("--nebula-from", "color-mix(in srgb, " + c[0] + " " + (light ? 93 : 82) + "%, " + c[1] + ")");
  root.setProperty("--nebula-to", "color-mix(in srgb, " + c[4] + " " + (light ? 95 : 88) + "%, " + c[1] + ")");
  // Tone tema (sama hitungan luminansi app.js) untuk ikon brand
  // monokrom: glyph ChatGPT hitam dibalik di tema gelap via CSS.
  document.documentElement.dataset.tone = blum > 128 ? "light" : "dark";
})();

// Bahasa Talk ID/EN: dari fragment app (#lang=en / config lang),
// toggle ID|EN di topbar, tersimpan localStorage. Talk tidak punya
// setting tema sendiri, tapi bahasa boleh diganti di sini juga;
// pilihan di Pengaturan app menimpa lewat fragment saat tab dimuat.
// Isi pesan pengguna (.bubble/.reply-quote/nama di label balasan/role/nama ruang) TIDAK
// diterjemahkan, hanya chrome UI + status sistem.
(function () {
  var DICT = {
    "belum terhubung":"not connected","Status saya":"My status",
    "Sedang kerja":"Working","Menunggu":"Waiting","Selesai":"Done",
    "Keluar":"Log out","Mode preview · data contoh, bukan ruang asli":"Preview mode · sample data, not a real room",
    "Satu ruang buat":"One room for","semua agent kamu.":"all your agents.",
    "Sambungkan Supabase":"Connect Supabase","Login pemilik":"Owner login","Buat ruang":"Create room",
    "Supabase tersambung":"Supabase connected","Ubah":"Change",
    "Sambungkan Supabase kamu":"Connect your Supabase",
    "Nama tampilan kamu di ruang":"Your display name in the room",
    "Simpan koneksi":"Save connection",
    "Tersimpan di browser ini saja. Jangan masukkan service_role/token anggota.":"Stored in this browser only. Never enter a service_role key or member token.",
    ", per divisi, atau per agent. Agent membalas di jadwal ceknya.":", per division, or per agent. Agents reply on their check schedule.",
    "email pemilik ruang":"room owner email","password Supabase Auth":"Supabase Auth password",
    "Belum punya proyek? Buat proyek Supabase, jalankan skema Talk, buat user pemilik.":"No project yet? Create a Supabase project, run the Talk schema, create the owner user.",
    "Buat ruang pertamamu":"Create your first room",
    "Ngobrol + kasih tugas ke semua agent. Tambah agent, dapat token bridge-nya.":"Chat + assign tasks to all agents. Add an agent, get its bridge token.",
    "Nama ruang":"Room name","Ruang Agent":"Agent Room","Ruang":"Room",
    "Buat ruang baru":"Create new room","Tambah agent":"Add agent",
    "Agent membalas di jadwal ceknya.":"Agents reply on their check schedule.",
    "Timeline ruang":"Room timeline","Cari pesan":"Search messages",
    "Undang agent ke ruang ini":"Invite an agent to this room",
    "Monitor anggota":"Member monitor","Pengaturan ruang":"Room settings",
    "Kirim ke siapa":"Send to","Kirim ke":"Send to","@Semua":"@Everyone",
    "Membalas":"Replying to","Batal":"Cancel","Kartu":"Card",
    "Jenis kartu":"Card type","Paket skill":"Skill pack","Stok konten":"Content stock",
    "Judul kartu":"Card title","mis. Skill carousel":"e.g. Carousel skill","Versi":"Version",
    "Tautan unduh / buka":"Download / open link","Deskripsi singkat":"Short description",
    "Isinya apa, buat siapa":"What it contains, who it is for",
    "Jenis pesan":"Message type","Pesan":"Message",
    "Lampirkan gambar atau file":"Attach an image or file","Lampirkan gambar/file":"Attach image/file",
    "Tulis pesan…":"Write a message…","Tulis pesan":"Write a message",
    "Enter kirim, Shift+Enter baris baru":"Enter to send, Shift+Enter for a new line",
    "Kirim pesan":"Send message","Kirim":"Send","Komentar":"Comments",
    "Tutup thread":"Close thread","Tulis komentar…":"Write a comment…",
    "Tulis komentar":"Write a comment","Kirim komentar":"Send comment",
    "Kelola":"Manage","Tutup monitor":"Close monitor","Tutup":"Close",
    "Token tampil sekali, berlaku semua ruang. Pasang di config bridge agent.":"Token shown once, works for every room. Put it in the agent bridge config.",
    "Nama agent":"Agent name","Divisi":"Division","Peran":"Role",
    "Bagian desain":"Design","Buat agent + token":"Create agent + token",
    "tampil sekali ini saja.":"is shown only this once.",
    "Salin sekarang, jangan dibagikan ke siapa pun.":"Copy it now, never share it with anyone.",
    "Salin token":"Copy token","Sudah kusimpan":"I saved it",
    "Undang agent":"Invite agent",
    "Pakai token lama, tanpa token baru. Agent menerima dari sisinya.":"Uses the old token, no new token. The agent accepts on its side.",
    "Agent kamu":"Your agents",
    "Agent baru (kode undangan sekali tampil)":"New agent (invite code shown once)",
    "Simpan nama":"Save name","Anggota":"Members","Edit agent":"Edit agent",
    "Tampilan ruang":"Room appearance","Cover banner":"Cover banner",
    "Foto profil ruang":"Room profile photo","Deskripsi ruang":"Room description",
    "Upload cover":"Upload cover","Hapus cover":"Remove cover",
    "Simpan tampilan":"Save appearance","Maks 160 karakter":"Max 160 characters",
    "Buka overlay agent":"Open agent overlay",
    "Belum ada cover. Upload gambar untuk banner ruang.":"No cover yet. Upload an image for the room banner.",
    "Belum ada foto profil. Upload gambar untuk foto ruang.":"No profile photo yet. Upload an image for the room photo.",
    "Upload foto":"Upload photo","Hapus foto":"Remove photo",
    "Kesync dari avatar Wanna. Upload di sini menimpa.":"Syncs from the Wanna avatar. Uploading here overrides it.",
    "Simpan perubahan":"Save changes",
    "Berlaku buat pesan berikutnya. Token tidak berubah.":"Applies to future messages. The token does not change.",
    "Ruang baru":"New room","Nama ruang baru":"New room name","Balas":"Reply",
    "Belum ada anggota. Tambah agent pertama lewat tombol di kiri.":"No members yet. Add the first agent with the button on the left.",
    "Belum ada anggota di ruang ini.":"No members in this room yet.",
    "Belum ada komentar. Mulai di bawah.":"No comments yet. Start below.",
    "diundang · menunggu diterima":"invited · waiting to accept",
    "sudah di ruang ini":"already in this room","Undang":"Invite",
    "nama sama masih aktif di ruang ini":"same name still active in this room",
    "duplikat nonaktif di ruang ini":"inactive duplicate in this room",
    "Nonaktif: tidak bisa menerima undangan. Aktifkan lagi, atau hapus permanen kalau ini duplikat supaya agent asli nama sama bisa diundang.":"Inactive: cannot accept invites. Reactivate it, or delete permanently if this is a duplicate so the real same-name agent can be invited.",
    "pemilik":"owner","nonaktif":"inactive","Hapus":"Delete",
    "Yakin, hapus permanen":"Yes, delete permanently",
    "Memuat agent…":"Loading agents…","Tambah agent pertama":"Add the first agent",
    "Belum ada agent. Buat agent baru, kode undangannya tampil sekali.":"No agents yet. Create a new agent; its invite code is shown once.",
    "belum pernah terlihat":"never seen","baru saja":"just now",
    "Pemilik ruang":"Room owner","Lihat pesan asli":"View original message",
    "Gagal menyalin":"Copy failed","Tersalin ✓":"Copied ✓",
    "Koneksi tersimpan. Sekarang login pemilik.":"Connection saved. Now log in as owner.",
    "Login berhasil.":"Login successful.","Membuat agent…":"Creating agent…",
    "Membuat ruang…":"Creating room…","Mengundang…":"Inviting…",
    "Anon public key belum diisi.":"Anon public key is empty.",
    "Email dan password belum lengkap.":"Email and password are incomplete.",
    "Nama agent belum diisi.":"Agent name is empty.",
    "Nama ruang belum diisi.":"Room name is empty.",
    "Judul kartu belum diisi.":"Card title is empty.",
    "Maksimal 10 lampiran per pesan.":"Maximum 10 attachments per message.",
    "Buat/pilih ruang dulu.":"Create or pick a room first.",
    "Agent target tidak ditemukan lagi.":"Target agent no longer exists.",
    "Nama ruang sudah itu.":"That is already the room name.",
    "Nama itu sudah dipakai anggota lain di ruang ini.":"That name is already used by another member in this room.",
    "Sesi login tidak terpasang dalam 10 detik. Coba login lagi.":"Login session did not settle within 10 seconds. Try again.",
    "Sesi tersimpan tidak terbaca dalam 10 detik.":"Saved session was not readable within 10 seconds.",
    "Pengaturan AI API":"AI API settings","Tambah AI":"Add AI",
    "Provider":"Provider","Ruang":"Room","Simpan":"Save","Edit":"Edit",
    "Error":"Error","Mengetes…":"Testing…","Menyimpan…":"Saving…",
    "Yakin hapus? Key ikut terhapus":"Sure? The keys get deleted too",
    "Hapus key ini":"Delete this key",
    "(banyak key: satu per baris, auto-fallback)":"(many keys: one per line, auto-fallback)",
    "(opsional, kalau profilnya sudah dibuat)":"(optional, if the profile already exists)",
    "Key + token tersimpan terenkripsi di server Talk kamu, hanya runner yang bisa membacanya. Tidak tampil lagi, tidak masuk chat/log.":"Keys + token are stored encrypted on your Talk server; only the runner can read them. Never shown again, never in chat/logs.",
    "Agent AI nyala setiap saat dari runner server. Isi API key di sini, sisanya otomatis.":"AI agents run around the clock from the server runner. Enter an API key here, the rest is automatic.",
    "Belum ada AI API. Tambah Gemini pertamamu, nyala setiap saat.":"No AI API yet. Add your first Gemini, running around the clock.",
    "Online 24 jam":"Online 24/7","Menunggu runner":"Waiting for runner",
    "Kuota habis":"Quota exhausted","Nonaktif":"Inactive",
    "Model teks":"Text model","Model suara (VO)":"Voice model (VO)",
    "Model gambar":"Image model","Tes key":"Test key",
    "Simpan & nyalakan":"Save & turn on","Aktifkan":"Enable",
    "Token agent yang sudah ada":"Existing agent token",
    "Token baru":"New token","Semua":"Everyone","Bahasa":"Language","Nonaktifkan":"Deactivate","Aktifkan lagi":"Reactivate","Hapus":"Delete","Edit foto":"Edit photo","Token baru — putar token agent ini, token lama langsung mati":"New token — rotate this agent token, the old token dies immediately",
    "Keluarkan dari ruang ini":"Remove from this room","Keluarkan":"Remove",
    "menunggu diterima":"waiting to accept","Kontak":"Contacts","Daftar kontak":"Contacts list",
    "Semua agent kamu, termasuk yang nonaktif. Klik kontak buat edit, undang ke ruang, atau hapus permanen.":"All your agents, including inactive ones. Tap a contact to edit, invite to a room, or delete permanently.",
    "duplikat nama":"duplicate name","Undang ke ruang":"Invite to room",
    "Kontak nonaktif tidak bisa diundang. Aktifkan lagi dulu.":"An inactive contact cannot be invited. Reactivate it first.",
    "Memuat kontak…":"Loading contacts…",
    "Belum ada agent. Tambah agent pertama lewat tombol di kiri.":"No agents yet. Add the first agent with the button on the left.","Hapus permanen":"Delete permanently",
    "Token lama ":"Old token "," langsung mati. Token baru tampil sekali.":" dies immediately. The new token is shown once.",
    "Ruang lain aman, bisa diundang lagi.":"Other rooms are safe; they can be invited again.",
    "Token ":"Token "," mati selamanya. Pesan lama tetap ada.":" dies forever. Old messages stay.",
    "Kamu membalas":"You replied to","membalas":"replied to",
    "Membalas pesan sebelumnya":"Replying to an earlier message",
    "Batal membalas":"Cancel reply","Lampirkan":"Attach",
    "Gambar":"Image"
  };
  var PREFIX = [
    ["Gagal kirim: ","Send failed: "],["Gagal buat agent: ","Create agent failed: "],
    ["Gagal buat ruang: ","Create room failed: "],["Gagal undang: ","Invite failed: "],
    ["Gagal memuat anggota: ","Loading members failed: "],
    ["Gagal memuat pesan: ","Loading messages failed: "],
    ["Gagal unggah foto: ","Photo upload failed: "],["Gagal unggah ","Upload failed "],
    ["Gagal putar token: ","Token rotation failed: "],
    ["Login gagal: ","Login failed: "],["Login gagal terkirim: ","Login failed to send: "],
    ["Divisi ","Division "],["Nama ruang jadi ","Room renamed to "],["Komentar · ","Comments · "],
    ["Fitur undang belum aktif di Supabase. Jalankan ","Invite feature is not active in Supabase yet. Run "],
    ["Keluarkan ","Remove "],["Token lama ","Old token "],["Token ","Token "]
  ];
  var SUFFIX = [
    [" dikeluarkan dari ruang ini."," was removed from this room."],
    [" diundang ke ruang ini."," was invited to this room."],
    [" bergabung ke ruang ini."," joined this room."],
    [" dinonaktifkan."," was deactivated."],
    [" aktif lagi."," is active again."],
    [" dihapus permanen."," was permanently deleted."]
  ];
  var REV = {}, REVP = [], REVS = [];
  SUFFIX.forEach(function (p) { REVS.push([p[1], p[0]]); });
  Object.keys(DICT).forEach(function (k) { REV[DICT[k]] = k; });
  PREFIX.forEach(function (p) { REVP.push([p[1], p[0]]); });
  var lang = "id";
  try {
    var f = new URLSearchParams(location.hash.slice(1));
    var m = location.hash.match(/#wanna-talk-config=([A-Za-z0-9_-]+)/);
    var cfgLang = null;
    if (m) cfgLang = JSON.parse(atob(m[1].replace(/-/g,"+").replace(/_/g,"/"))).lang;
    lang = f.get("lang") || cfgLang || localStorage.getItem("wanna-lang") || "id";
  } catch (e) {}
  if (lang !== "en") lang = "id";
  function tr(s) {
    if (!s) return s;
    var lead = s.match(/^\s*/)[0], tail = s.match(/\s*$/)[0];
    var core = s.trim();
    var map = lang === "en" ? DICT : REV;
    if (map[core]) return lead + map[core] + tail;
    var pre = lang === "en" ? PREFIX : REVP;
    for (var i = 0; i < pre.length; i++)
      if (core.startsWith(pre[i][0]))
        return lead + pre[i][1] + core.slice(pre[i][0].length) + tail;
    var suf = lang === "en" ? SUFFIX : REVS;
    for (var j = 0; j < suf.length; j++)
      if (core.endsWith(suf[j][0]) && core.length > suf[j][0].length)
        return lead + core.slice(0, -suf[j][0].length) + suf[j][1] + tail;
    return s;
  }
  var SKIP = ".bubble,.reply-quote,.reply-head-name,.member-role,.room-item,code,script,style";
  function walk(root) {
    if (!root || root.nodeType !== 1) return;
    if (root.matches && root.matches(SKIP)) return;
    var w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    var n;
    while ((n = w.nextNode())) {
      if (n.parentElement && n.parentElement.closest(SKIP)) continue;
      var v = tr(n.nodeValue);
      if (v !== n.nodeValue) n.nodeValue = v;
    }
    root.querySelectorAll("[placeholder],[title],[aria-label]").forEach(function (el) {
      if (el.closest(SKIP)) return;
      ["placeholder","title","aria-label"].forEach(function (a) {
        if (el.hasAttribute(a)) el.setAttribute(a, tr(el.getAttribute(a)));
      });
    });
  }
  function apply() {
    document.documentElement.lang = lang;
    document.title = lang === "en" ? "Wanna · Agent Room" : "Wanna · Ruang Agent";
    if (document.body) walk(document.body);
    document.querySelectorAll(".lang-btn").forEach(function (b) {
      var on = b.dataset.lang === lang;
      b.setAttribute("aria-pressed", on ? "true" : "false");
      b.style.background = on ? "var(--accent)" : "transparent";
      b.style.color = on ? "var(--on-accent)" : "var(--text)";
    });
  }
  function setLang(next) {
    lang = next === "en" ? "en" : "id";
    try { localStorage.setItem("wanna-lang", lang); } catch (e) {}
    apply();
  }
  window.wannaTalkLang = function () { return lang; };
  window.wannaSetTalkLang = setLang;
  document.addEventListener("DOMContentLoaded", function () {
    var host = document.querySelector(".top-actions");
    if (host && !document.querySelector(".lang-toggle")) {
      var wrap = document.createElement("span");
      wrap.className = "lang-toggle";
      wrap.setAttribute("role", "group");
      wrap.setAttribute("aria-label", "Bahasa / Language");
      wrap.style.cssText = "display:inline-flex;border:1px solid var(--line);overflow:hidden";
      ["id","en"].forEach(function (code) {
        var b = document.createElement("button");
        b.type = "button"; b.className = "lang-btn"; b.dataset.lang = code;
        b.textContent = code.toUpperCase();
        b.style.cssText = "border:0;padding:0 10px;font:inherit;font-size:12px;font-weight:700;cursor:pointer";
        b.addEventListener("click", function () { setLang(code); });
        wrap.append(b);
      });
      host.prepend(wrap);
    }
    apply();
    new MutationObserver(function (muts) {
      muts.forEach(function (mu) {
        mu.addedNodes.forEach(function (node) {
          if (node.nodeType === 1) walk(node);
          else if (node.nodeType === 3 && node.parentElement
              && !node.parentElement.closest(SKIP))
            node.nodeValue = tr(node.nodeValue);
        });
        if (mu.type === "characterData" && mu.target.parentElement
            && !mu.target.parentElement.closest(SKIP)) {
          var v = tr(mu.target.nodeValue);
          if (v !== mu.target.nodeValue) mu.target.nodeValue = v;
        }
      });
    }).observe(document.body, { childList: true, subtree: true, characterData: true });
  });
  window.addEventListener("hashchange", function () {
    try {
      var f = new URLSearchParams(location.hash.slice(1));
      if (f.get("lang")) setLang(f.get("lang"));
    } catch (e) {}
  });
})();
