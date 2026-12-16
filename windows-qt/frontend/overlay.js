'use strict';

// Jendela overlay: daftar agent dan Pengaturan melayang di atas halaman.
// Halaman agent di jendela utama tidak digeser dan tidak dipersempit.
// Tombol + di daftar membuka form tambah agent. Edit/Hapus dari
// menu tahan-klik/klik kanan baris (pensil baris dihapus 19:55,
// dobel): custom bisa ganti nama/URL atau dihapus, bawaan bisa
// diganti namanya (URL terkunci, sesi tidak berubah).

const els = {
  dialog: document.getElementById('agent-dialog'),
  listView: document.getElementById('agent-list-view'),
  agentList: document.getElementById('agent-list'),
  addBtn: document.getElementById('btn-add-agent'),
  formView: document.getElementById('custom-form-view'),
  form: document.getElementById('custom-form'),
  formTitle: document.getElementById('custom-form-title'),
  formSubtitle: document.getElementById('custom-form-subtitle'),
  preset: document.getElementById('custom-preset'),
  presetField: document.getElementById('preset-field'),
  presetChips: document.getElementById('preset-chips'),
  name: document.getElementById('custom-name'),
  noteInput: document.getElementById('custom-note-input'),
  emailInput: document.getElementById('custom-email-input'),
  avatarInput: document.getElementById('custom-avatar'),
  avatarPreview: document.getElementById('avatar-preview'),
  avatarRemoveBtn: document.getElementById('btn-avatar-remove'),
  avatarSource: document.getElementById('avatar-source'),
  url: document.getElementById('custom-url'),
  error: document.getElementById('custom-error'),
  note: document.getElementById('custom-note'),
  saveBtn: document.getElementById('btn-custom-save'),
  cancelBtn: document.getElementById('btn-custom-cancel'),
  deleteZone: document.getElementById('custom-delete-zone'),
  deleteBtn: document.getElementById('btn-custom-delete'),
  deleteConfirm: document.getElementById('custom-delete-confirm'),
  deleteText: document.getElementById('custom-delete-text'),
  deleteSession: document.getElementById('custom-delete-session'),
  deleteYesBtn: document.getElementById('btn-custom-delete-yes'),
  deleteNoBtn: document.getElementById('btn-custom-delete-no'),
  settings: document.getElementById('settings'),
  guide: document.getElementById('guide'),
  openGuideBtn: document.getElementById('btn-open-guide'),
  guideBackBtn: document.getElementById('btn-guide-back'),
  settingsClose: document.getElementById('btn-settings-close'),
  backBtn: document.getElementById('btn-back'),
  forwardBtn: document.getElementById('btn-forward'),
  reloadBtn: document.getElementById('btn-reload'),
  openSettingsBtn: document.getElementById('btn-open-settings'),
  downloads: document.getElementById('downloads'),
  downloadList: document.getElementById('download-list'),
  downloadEmpty: document.getElementById('download-empty'),
  openDownloadsBtn: document.getElementById('btn-open-downloads'),
  downloadsBackBtn: document.getElementById('btn-downloads-back'),
  downloadDirPath: document.getElementById('download-dir-path'),
  chooseDownloadDirBtn: document.getElementById('btn-choose-download-dir'),
  checkUpdateBtn: document.getElementById('btn-check-update'),
  applyUpdateBtn: document.getElementById('btn-apply-update'),
  notificationsToggle: document.getElementById('set-notifications'),
  memorySaverToggle: document.getElementById('set-memory-saver'),
  openLinksToggle: document.getElementById('set-open-links-external'),
  talkForm: document.getElementById('talk-form'),
  talkUrl: document.getElementById('talk-url'),
  talkKey: document.getElementById('talk-key'),
  talkStatus: document.getElementById('talk-status'),
  talkOpenBtn: document.getElementById('btn-talk-open'),
  talkClearBtn: document.getElementById('btn-talk-clear'),
  themeGrid: document.getElementById('theme-grid'),
  styleGrid: document.getElementById('style-grid'),
  updateStatus: document.getElementById('update-status'),
  updateNotes: document.getElementById('update-notes'),
};

let currentState = null;
const kindParam = new URLSearchParams(location.search).get('kind');
let kind = kindParam === 'settings' || kindParam === 'downloads' ? kindParam : 'agents';
// null = form tambah baru; id = form edit agent itu.
let editingId = null;
let editingCustom = false;
// Avatar di form: formAvatar = unggahan manual (data URL hasil
// kecilkan canvas) atau null. formAutoAvatar = hasil deteksi otomatis
// dari halaman agent, hanya untuk preview: manual selalu menang,
// hapus manual kembali menampilkan otomatis. formAvatarOriginal =
// manual tersimpan saat form dibuka, untuk tahu berubah atau tidak
// saat Simpan.
let formAvatar = null;
let formAvatarOriginal = null;
let formAutoAvatar = null;
let formOpen = false;
let presetsReady = false;

// Subjudul pendek datang dari proses utama (account.shortRole);
// peran penuh tetap di aria-label. Tidak ada nama/roster hardcode
// di sini: instalasi baru generik, pengguna lama roster lamanya.
// Label pendek swatch warna sesuai preview; nama penuh di aria-label.
const THEME_SHORT = ['Wanna Talk', 'Putih', 'Kertas', 'Samudra', 'Hutan',
  'Unggu', 'Pink', 'Kuning', 'Abu', 'Sistem'];
// Kunci gaya untuk data-preview kartu; nama resmi datang dari state.
const STYLE_KEYS = ['wanna', 'rounded', 'glass', 'android', 'nebula', 'muse'];
const STYLE_FALLBACK = ['Wanna Talk', 'Rounded', 'Glass', 'Modern', 'Nebula', 'Muse'];


// Bahasa ID/EN: kamus teks UI shell. Pilihan tersimpan di proses
// utama (state.language) dan diteruskan ke Talk lewat fragment;
// tanpa bridge (preview) jatuh ke localStorage.
const I18N = {
  'Pilih ruang kerja':'Pick a workspace','Tambah agent':'Add agent',
  'Kembali':'Back','Maju':'Forward','Muat ulang':'Reload',
  'Pengaturan':'Settings','Tambah akun':'Add account',
  'Sesi login terpisah untuk tiap agent':'Separate login session per agent',
  'Jenis':'Type','Avatar':'Avatar','Pilih gambar':'Choose image',
  'Hapus avatar manual':'Remove manual avatar',
  'Tampil di daftar, pop-out, dan tombol melayang':'Shown in the list, pop-out, and floating button',
  'saat agent ini aktif. Tanpa avatar, ikon merek yang tampil.':'while this agent is active. Without an avatar, the brand icon shows.',
  'Nama agent':'Agent name','Contoh: Muse kedua':'Example: Second Muse',
  'Keterangan (opsional)':'Note (optional)','Kosongkan kalau tidak perlu':'Leave empty if not needed',
  'Hapus':'Remove','Manual':'Manual','Otomatis':'Automatic',
  'Edit':'Edit','Agent bawaan':'Built-in agents','Tambah lagi':'Add back',
  'Panduan':'Guide','Buka Panduan':'Open guide','Cara pakai Wanna':'How to use Wanna',
  'Kembali ke Pengaturan':'Back to Settings','Menu agent':'Agent menu',
  'Tahan klik atau klik kanan baris agent: Edit / Hapus.':'Hold-click or right-click an agent row: Edit / Delete.',
  'Urutan agent':'Agent order',
  'Tahan baris lalu seret naik/turun. Urutan tersimpan.':'Hold a row and drag it up/down. The order is saved.',
  'Tambah / hapus agent':'Add / remove agents',
  'Tombol + buat agent baru. Bawaan dihapus = disembunyikan, sesi aman, balik lewat +. Kustom dihapus permanen.':'The + button adds an agent. Removing a built-in hides it, session safe, bring it back via +. Custom agents are deleted permanently.',
  'Unduhan':'Downloads','Belum ada unduhan.':'No downloads yet.',
  'Selesai':'Done','Gagal':'Failed','Mengunduh':'Downloading',
  'Buka':'Open','Kembali ke daftar agent':'Back to agent list',
  'File tidak ada lagi':'File no longer exists',
  'Folder tujuan':'Download folder','Ubah':'Change',
  'File tersimpan di folder Downloads. Progres muncul sebagai pop-out.':'Files save to the Downloads folder. Progress shows as a pop-out.',
  'Klik member = kontak: edit, token, nonaktifkan, keluarkan dari satu ruang. Undang pakai token lama.':'Click a member for their contact: edit, token, deactivate, remove from one room. Invites reuse the old token.',
  'Tema':'Theme','Gaya + warna di Pengaturan. Talk mengikuti.':'Style + color in Settings. Talk follows.',
  'Pengaturan > Update > Periksa.':'Settings > Update > Check.',
  'Unduh paket integrasi (.zip)':'Download the integration pack (.zip)',
  'Nyambungin Talk':'Connecting Talk',
  '1. Buat proyek gratis di supabase.com. 2. SQL Editor: jalankan skema Talk dari paket integrasi. 3. Authentication > Users: buat akun pemilik, centang Auto Confirm. 4. Project Settings > API: salin Project URL + anon key (jangan service_role). 5. Di app ini Pengaturan > Talk: tempel URL + anon key, Simpan Talk, buka tab Talk, login akun pemilik, buat ruang pertama.':'1. Create a free project at supabase.com. 2. SQL Editor: run the Talk schema from the integration pack. 3. Authentication > Users: create the owner account, tick Auto Confirm. 4. Project Settings > API: copy the Project URL + anon key (never service_role). 5. In this app, Settings > Talk: paste the URL + anon key, Save Talk, open the Talk tab, log in as the owner, create your first room.',
  'Agent biar bisa ngobrol sampai live':'Getting agents chatting, live',
  '1. Di Talk tambah agent: nama, divisi, peran. Tokennya tampil sekali. 2. Agent AI API: tombol AI API di Talk, isi key, Tes key, Simpan & nyalakan, langsung online 24 jam. 3. Agent Muse: token dipasang di bridge-nya (talk.sh) plus jadwal cek berkala, dia baca pesan dan balas sendiri. 4. Bukti live: kirim pesan di Talk, agent membalas di ruang yang sama. Cara paling simpel: unduh paket Wanna-Integrasi-untuk-Muse.zip, kasih ke Muse kamu, bilang jalanin sampai live. Muse kamu yang setting semuanya pakai browser-nya, kamu cuma login dan buat password.':'1. In Talk, add an agent: name, division, role. Its token shows once. 2. AI API agents: the AI API button in Talk, enter the key, Test key, Save & turn on, online 24 hours right away. 3. Muse agents: the token goes into their bridge (talk.sh) plus a regular check schedule, and they read and reply on their own. 4. Live proof: send a message in Talk and the agent replies in the same room. The simplest way: download the Wanna-Integrasi-untuk-Muse.zip pack, give it to your Muse, and say run it until live. Your Muse sets everything up with its browser; you only log in and create passwords.',
  'Mulai':'Getting started',
  '1. Klik tombol W melayang buat buka daftar agent. 2. Klik agent buat buka tab-nya, sesi login tersimpan per agent. 3. Gear di daftar agent = Pengaturan. Tombol W bisa diseret ke posisi mana pun.':'1. Click the floating W button to open the agent list. 2. Click an agent to open its tab; the login session is saved per agent. 3. The gear in the agent list is Settings. The W button can be dragged anywhere.',
  'Tahan klik atau klik kanan baris agent: Edit (nama, email akun, keterangan, foto) / Hapus. Klik biasa = pindah agent.':'Hold-click or right-click an agent row: Edit (name, account email, note, photo) / Delete. A normal click switches agents.',
  'Tahan baris sampai terangkat, lalu seret naik/turun, lepas. Urutan tersimpan dan tetap sesudah restart.':'Hold a row until it lifts, drag it up/down, then release. The order is saved and survives restarts.',
  '1. Tombol + di daftar agent. 2. Pilih agent bawaan yang disembunyikan, atau buat kustom: nama + alamat web. Agent bawaan dihapus = disembunyikan, sesi aman, balik lewat +. Kustom dihapus permanen.':'1. The + button in the agent list. 2. Pick a hidden built-in agent, or create a custom one: name + web address. Removing a built-in hides it, session safe, bring it back via +. Custom agents are deleted permanently.',
  'Titik belum dibaca':'Unread dot',
  'Titik di tile agent = ada pesan baru yang belum dibuka. Talk selalu dipantau walau penghemat memori nyala. Agent lain yang tab-nya ditutup penghemat memori titiknya baru update sesudah dibuka lagi. Matikan penghemat memori di Pengaturan kalau mau semua titik selalu hidup, RAM lebih boros.':'A dot on an agent tile means a new message you have not opened. Talk is always watched even with the memory saver on. For other agents whose tab the memory saver closed, the dot only updates after you open them again. Turn the memory saver off in Settings if you want every dot always live; it uses more RAM.',
  '1. Tab Talk = ruang chat semua agent. 2. Composer: tombol + buat lampir gambar/file, @Semua buat pilih tujuan, Pesan/Kartu buat mode. 3. Balas = kutip pesan, Komentar = thread. 4. Klik member = kontak: edit, token, undang, keluarkan dari satu ruang, nonaktifkan, hapus. 5. Ikon kecil di bawah pesan = sudah dibaca siapa. Gelembung tiga titik = sedang mengetik.':'1. The Talk tab is the chat room for all agents. 2. Composer: the + button attaches images/files, @Semua picks the target, Message/Card picks the mode. 3. Reply quotes a message, Comments opens a thread. 4. Click a member for their contact: edit, token, invite, remove from one room, deactivate, delete. 5. Small icons under a message show who read it. The three-dot bubble means someone is typing.',
  'AI API (agent nyala 24 jam)':'AI API (agent on 24 hours)',
  '1. Di Talk klik tombol AI API. 2. Tambah profil: nama, divisi, provider (Gemini/OpenAI/Claude/Groq/OpenRouter/Custom). 3. Tempel API key, boleh banyak baris, otomatis ganti kalau kuota habis. 4. Tes key buat muat daftar model dari key itu, pilih model teks/VO/gambar. 5. Simpan & nyalakan. Agent balas di Talk walau laptop mati. Key terenkripsi di server, tidak bisa ditampilkan lagi, cuma 4 huruf terakhir.':'1. In Talk, click the AI API button. 2. Add a profile: name, division, provider (Gemini/OpenAI/Claude/Groq/OpenRouter/Custom). 3. Paste API keys, one per line; it switches automatically when quota runs out. 4. Test key loads the model list for that key; pick text/VO/image models. 5. Save & turn on. The agent replies in Talk even when your laptop is off. Keys are encrypted on the server and can never be shown again, only the last 4 characters.',
  'Buka PDF dari link atau lampiran. Scroll biasa buat geser halaman. Ctrl+scroll atau Ctrl + / - / 0 buat zoom dokumennya saja. Keluar PDF, zoom web balik seperti semula.':'Open a PDF from a link or attachment. Scroll normally to move through pages. Ctrl+scroll or Ctrl + / - / 0 zooms the document only. Leaving the PDF restores your web zoom.',
  'Video MP4':'MP4 video',
  'Video MP4 di halaman agent tidak bisa diputar mesin browser dalam app. Kalau ada video, tombol Putar video muncul di pojok kanan bawah. Klik, tunggu unduhan, video muter di pemutar bawaan app: play/pause, slider, X buat tutup.':'MP4 video on agent pages cannot play in the in-app browser engine. When a video is present, a Play video button appears at the bottom right. Click it, wait for the download, and the video plays in the built-in player: play/pause, slider, X to close.',
  'Zoom halaman & Space':'Page & Space zoom',
  'Halaman biasa: Ctrl+scroll zoom ke arah kursor, Ctrl + / - / 0 juga bisa, zoom tersimpan per agent. Space desain: Ctrl+scroll diteruskan ke canvas, jadi yang zoom canvas-nya.':'Normal pages: Ctrl+scroll zooms toward the cursor, Ctrl + / - / 0 works too, and zoom is saved per agent. Design Spaces: Ctrl+scroll goes to the canvas, so the canvas zooms.',
  'Pengaturan > Tampilan: pilih gaya (Wanna Talk, Rounded, Glass, Modern, Nebula, Muse) lalu warna. Nama gaya di tengah kartu, centang = aktif. Nebula dan Muse mengikuti warna yang dipilih. Talk mengikuti tema app. Seksi Talk di Pengaturan bisa dilipat pakai panah di kanan judulnya.':'Settings > Appearance: pick a style (Wanna Talk, Rounded, Glass, Modern, Nebula, Muse), then a color. The style name sits centered on the card; the check marks the active one. Nebula and Muse follow your chosen color. Talk follows the app theme. The Talk section in Settings folds with the arrow at the right of its title.',
  'File tersimpan di folder Downloads, progres muncul sebagai pop-out. Ikon unduhan di daftar agent membuka riwayatnya: buka file atau foldernya dari sana. Video dari tombol Putar video tidak masuk Downloads, langsung diputar.':'Files save to the Downloads folder and progress shows as a pop-out. The download icon in the agent list opens the history: open the file or its folder from there. Videos from the Play video button skip Downloads and play right away.',
  'Penghemat memori':'Memory saver',
  'Tab agent yang nganggur lebih dari 90 detik ditutup, sesi tetap aman, dibuka lagi pas diklik. Talk dikecualikan supaya titik belum dibaca tetap jalan. Matikan di Pengaturan kalau RAM cukup dan mau semua tab selalu hidup.':'Agent tabs idle for over 90 seconds close; sessions stay safe and reopen on click. Talk is exempt so its unread dot keeps working. Turn it off in Settings if you have RAM to spare and want every tab always alive.',
  'Pengaturan > Update > Periksa. Kalau ada versi baru, unduh lalu pasang dari app. Windows mungkin menampilkan SmartScreen: More info > Run anyway.':'Settings > Update > Check. If a new version exists, download and install it from the app. Windows may show SmartScreen: More info > Run anyway.',
  'Kalau ada yang aneh':'If something looks off',
  'Video tidak muter: pakai tombol Putar video, bukan klik videonya. Titik tidak nyala: cek penghemat memori. PDF ikut ke-zoom semua: update app dulu. Masih aneh, screenshot dan kirim ke kami.':'Video will not play: use the Play video button, not the video itself. Dot not showing: check the memory saver. PDF zooming everything: update the app first. Still off? Screenshot it and send it to us.',
  'Sembunyikan':'Hide','Minimal satu agent harus tetap di daftar.':'At least one agent must stay in the list.',
  'Sesi login tidak berubah.':'Login session stays the same.',
  'Sesi login terpisah per agent.':'Separate login session per agent.',
  'Login sekali di tab barunya. Sesi tidak bercampur dengan agent lain.':'Log in once in its new tab. Sessions never mix between agents.',
  'Batal':'Cancel','Hapus agent ini':'Delete this agent',
  'Hapus agent ini dari daftar?':'Delete this agent from the list?',
  'Hapus juga data sesi/login agent ini':'Also delete this agent\'s session/login data',
  'Tanpa centang, sesi tetap tersimpan.':'Unchecked, the session is kept.',
  'Batal hapus':'Keep agent','Ya, hapus':'Yes, delete',
  'Pengaturan dan tentang':'Settings and about','Tutup Pengaturan':'Close Settings',
  'Tutup':'Close','Gaya tema':'Theme style','Warna tema':'Theme color',
  'Bahasa':'Language','Bahasa aplikasi + Talk':'App + Talk language',
  'Project URL + anon key Supabase. Jangan pakai service_role.':'Supabase Project URL + anon key. Never use service_role.',
  'Simpan Talk':'Save Talk','Buka tab Talk':'Open Talk tab','Hapus key':'Remove key',
  'Notifikasi':'Notifications','Notifikasi agent':'Agent notifications',
  'Pop-out + notifikasi Windows.':'Pop-out + Windows notifications.',
  'Memori':'Memory','Hemat memori':'Memory saver',
  'Agent lain ditutup sesudah 90 detik.':'Other agents close after 90 seconds.',
  'Buka link di browser eksternal':'Open links in external browser',
  'Situs lain dibuka di Chrome. Login tetap di app.':'Other sites open in Chrome. Login stays in the app.',
  'Update aplikasi':'App update','Periksa':'Check','Update sekarang':'Update now',
  'Tentang':'About','Versi app':'App version','Folder sesi':'Session folder',
  'Server update':'Update server',
  'Login Google bisa ditolak. Pakai email/kode.':'Google login may be rejected. Use email/code.',
  'Daftar agent':'Agent list','Putih':'White','Kertas':'Paper',
  'Samudra':'Ocean','Hutan':'Forest','Unggu':'Purple','Kuning':'Yellow',
  'Abu':'Grey','Sistem':'System','Edit agent':'Edit agent','Simpan':'Save',
  'Tambah':'Add','Ganti nama agent ini':'Rename this agent',
  'Nama dan URL agent custom ini':'Name and URL of this custom agent',
  'Hanya nama tampil dan avatar yang berubah. URL dan sesi login agent ini tetap.':'Only the display name and avatar change. URL and login session stay.',
  'Ganti nama atau URL tidak mengganti sesi login agent ini. URL baru langsung dimuat di tabnya.':'Renaming or changing the URL keeps the login session. The new URL loads in its tab right away.',
  'Avatar manual, menimpa avatar otomatis dari halaman agent.':'Manual avatar, overrides the auto-detected one.',
  'Avatar otomatis dari halaman agent. Unggah gambar untuk menimpanya.':'Auto avatar from the agent page. Upload an image to override it.',
  'Avatar terdeteksi otomatis dari halaman agent sesudah login, atau unggah gambar sendiri.':'Avatar is auto-detected after login, or upload your own image.',
  'Gambar avatar tidak terbaca. Coba file gambar lain.':'Avatar image could not be read. Try another image file.',
  'Agent tidak bisa disimpan.':'Agent could not be saved.',
  'Avatar tidak bisa disimpan.':'Avatar could not be saved.',
  'Agent tidak bisa dihapus.':'Agent could not be deleted.',
  'Memeriksa update':'Checking for updates','Sudah versi terbaru.':'Already up to date.',
  'Mengunduh dan memeriksa file update':'Downloading and verifying the update',
  'Terhubung: config tersimpan, tab Talk memakainya.':'Connected: config saved, the Talk tab uses it.',
  'Belum lengkap: isi anon/publishable key lalu Simpan Talk.':'Incomplete: enter the anon/publishable key, then Save Talk.',
  'Tersimpan. Tab Talk dimuat ulang dengan config baru.':'Saved. The Talk tab reloads with the new config.',
  'Config Talk tidak bisa disimpan.':'Talk config could not be saved.',
  'Key dihapus dari laptop ini.':'Key removed from this device.',
  'Key tidak bisa dihapus.':'Key could not be removed.'
};
const I18N_REV = {};
Object.keys(I18N).forEach((k) => { I18N_REV[I18N[k]] = k; });
let uiLang = 'id';
try { uiLang = localStorage.getItem('wanna-lang') === 'en' ? 'en' : 'id'; } catch (e) {}
function trUi(s) {
  if (!s) return s;
  const lead = s.match(/^\s*/)[0], tail = s.match(/\s*$/)[0], core = s.trim();
  const map = uiLang === 'en' ? I18N : I18N_REV;
  if (map[core]) return lead + map[core] + tail;
  if (uiLang === 'en') {
    if (core.startsWith('Buka ')) return lead + 'Open ' + core.slice(5) + tail;
    if (core.startsWith('Edit agent ')) return lead + core + tail;
    if (core.startsWith('Warna tema ')) return lead + 'Theme color ' + core.slice(11) + tail;
    if (core.startsWith('Gaya tema ')) return lead + 'Theme style ' + core.slice(10) + tail;
    if (core.startsWith('Tekan profil untuk tidurkan '))
      return lead + 'Press profile to sleep ' + core.slice(28) + tail;
    if (core.startsWith('Tekan profil untuk bangunkan '))
      return lead + 'Press profile to wake ' + core.slice(29) + tail;
    if (core.startsWith('Update v') && core.endsWith(' tersedia.'))
      return lead + 'Update v' + core.slice(8, -10) + ' available.' + tail;
    if (core.startsWith('Update ke v')) return lead + 'Update to v' + core.slice(11) + tail;
    if (core.startsWith('Hapus ') && core.endsWith(' dari daftar?'))
      return lead + 'Delete ' + core.slice(6, -14) + ' from the list?' + tail;
  }
  return s;
}
function applyUiLang() {
  document.documentElement.lang = uiLang;
  const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  let n;
  while ((n = w.nextNode())) {
    if (n.parentElement && n.parentElement.closest('script,style,.agent-name,.agent-role,.download-name,.download-dir-path')) continue;
    const v = trUi(n.nodeValue);
    if (v !== n.nodeValue) n.nodeValue = v;
  }
  document.querySelectorAll('[placeholder],[title],[aria-label]').forEach((el) => {
    ['placeholder','title','aria-label'].forEach((a) => {
      if (el.hasAttribute(a)) el.setAttribute(a, trUi(el.getAttribute(a)));
    });
  });
  document.querySelectorAll('.lang-btn').forEach((b) => {
    const on = b.dataset.lang === uiLang;
    b.setAttribute('aria-pressed', on ? 'true' : 'false');
    b.classList.toggle('active', on);
  });
}
document.querySelectorAll('.lang-btn').forEach((b) => {
  b.addEventListener('click', async () => {
    uiLang = b.dataset.lang === 'en' ? 'en' : 'id';
    try { localStorage.setItem('wanna-lang', uiLang); } catch (e) {}
    applyUiLang();
    if (window.wannaTalk.setLanguage) {
      try { await window.wannaTalk.setLanguage(uiLang); } catch (e) {}
    }
    if (currentState) render(currentState);
  });
});

// Panduan: sub-halaman Pengaturan, kembali ke Pengaturan.
function showGuide(open) {
  if (!els.guide) return;
  els.guide.hidden = !open;
  els.settings.hidden = open;
  if (open) els.guideBackBtn.focus();
  else if (els.openGuideBtn) els.openGuideBtn.focus();
}
if (els.openGuideBtn) els.openGuideBtn.addEventListener('click', () => showGuide(true));
if (els.guideBackBtn) els.guideBackBtn.addEventListener('click', () => showGuide(false));

function showKind(next) {
  if (els.guide) els.guide.hidden = true;
  kind = next === 'settings' || next === 'downloads' ? next : 'agents';
  els.dialog.hidden = kind !== 'agents';
  els.settings.hidden = kind !== 'settings';
  if (els.downloads) els.downloads.hidden = kind !== 'downloads';
  if (kind === 'agents') {
    if (formOpen) {
      els.name.focus();
    } else {
      const active = els.agentList.querySelector('.agent-item.active');
      if (active) active.focus();
    }
  } else if (kind === 'downloads') {
    if (els.downloadsBackBtn) els.downloadsBackBtn.focus();
  } else {
    els.settingsClose.focus();
  }
}

// Panel Unduhan: riwayat dari state.downloads (proses utama yang
// menyimpan, maks 50). Buka file/folder lewat bridge open_download
// yang sama dengan pop-out.
function formatBytes(n) {
  if (!n || n < 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB'];
  let i = 0;
  while (n >= 1024 && i < units.length - 1) { n /= 1024; i++; }
  return (i === 0 ? String(Math.round(n)) : n.toFixed(1)) + ' ' + units[i];
}
function renderDownloads(state) {
  if (els.downloadDirPath && state.downloadDir)
    els.downloadDirPath.textContent = state.downloadDir;
  if (!els.downloadList) return;
  const items = Array.isArray(state.downloads) ? state.downloads : [];
  els.downloadEmpty.hidden = items.length > 0;
  els.downloadList.innerHTML = '';
  items.forEach((d) => {
    const li = document.createElement('li');
    li.className = 'download-row';
    const main = document.createElement('div');
    const name = document.createElement('div');
    name.className = 'download-name';
    name.textContent = d.filename || '';
    const meta = document.createElement('div');
    meta.className = 'download-meta';
    const pct = d.total > 0 ? Math.min(100, Math.round(d.received / d.total * 100)) : null;
    let status = d.state === 'done' ? 'Selesai'
      : d.state === 'failed' ? 'Gagal' : 'Mengunduh';
    if (d.state === 'done' && !d.exists) status = 'File tidak ada lagi';
    meta.textContent = status
      + (d.state === 'progress' && pct !== null ? ' ' + pct + '%' : '')
      + (d.total > 0 ? ' \u00b7 ' + formatBytes(d.state === 'done' ? d.total : d.received)
          + (d.state === 'progress' ? ' / ' + formatBytes(d.total) : '') : '');
    main.append(name, meta);
    if (d.state === 'progress') {
      const bar = document.createElement('div');
      bar.className = 'download-bar';
      const fill = document.createElement('span');
      fill.style.width = (pct === null ? 0 : pct) + '%';
      bar.append(fill);
      main.append(bar);
    }
    const actions = document.createElement('div');
    actions.className = 'download-actions';
    const openBtn = document.createElement('button');
    openBtn.type = 'button'; openBtn.className = 'ghost';
    openBtn.textContent = 'Buka';
    openBtn.disabled = !(d.state === 'done' && d.exists);
    openBtn.addEventListener('click', () => window.wannaTalk.openDownload(d.id, 'file'));
    const folderBtn = document.createElement('button');
    folderBtn.type = 'button'; folderBtn.className = 'ghost';
    folderBtn.textContent = 'Folder';
    folderBtn.disabled = !d.exists && d.state !== 'done';
    folderBtn.addEventListener('click', () => window.wannaTalk.openDownload(d.id, 'folder'));
    actions.append(openBtn, folderBtn);
    li.append(main, actions);
    els.downloadList.append(li);
  });
}

// Menu tahan-klik / klik kanan baris agent (paritas APK):
// Edit + Hapus. Bawaan = sembunyikan (sesi aman, balik lewat +),
// kustom = form edit dengan konfirmasi hapus beneran yang sudah ada.
let rowMenu = null;
function closeRowMenu() {
  if (rowMenu) { rowMenu.remove(); rowMenu = null; }
}
document.addEventListener('pointerdown', (e) => {
  if (rowMenu && !rowMenu.contains(e.target)) closeRowMenu();
}, true);
function openRowMenu(account, li) {
  closeRowMenu();
  const menu = document.createElement('div');
  menu.className = 'agent-menu';
  menu.setAttribute('role', 'menu');
  const edit = document.createElement('button');
  edit.type = 'button'; edit.className = 'agent-menu-item';
  edit.innerHTML = window.wannaIcon('pencil') + '<span>Edit</span>';
  edit.addEventListener('click', () => { closeRowMenu(); openForm(account); });
  const del = document.createElement('button');
  del.type = 'button'; del.className = 'agent-menu-item danger';
  del.innerHTML = window.wannaIcon('trash') + '<span>Hapus</span>';
  const lastOne = currentState && currentState.accounts.length <= 1;
  if (lastOne) {
    del.disabled = true;
    del.title = 'Minimal satu agent harus tetap di daftar.';
  }
  del.addEventListener('click', () => {
    if (account.custom) {
      closeRowMenu();
      openForm(account);
      els.deleteConfirm.hidden = false;
      els.deleteNoBtn.focus();
      return;
    }
    menu.replaceChildren();
    const text = document.createElement('p');
    text.className = 'agent-menu-text';
    text.textContent = 'Sembunyikan ' + account.name
      + '? Sesi login aman, bisa ditambah lagi lewat tombol +.';
    const yes = document.createElement('button');
    yes.type = 'button'; yes.className = 'agent-menu-item danger';
    yes.innerHTML = window.wannaIcon('trash') + '<span>Sembunyikan</span>';
    yes.addEventListener('click', async () => {
      closeRowMenu();
      await window.wannaTalk.hideBuiltinAccount(account.id);
    });
    const no = document.createElement('button');
    no.type = 'button'; no.className = 'agent-menu-item';
    no.innerHTML = window.wannaIcon('close') + '<span>Batal</span>';
    no.addEventListener('click', closeRowMenu);
    menu.append(text, yes, no);
    applyUiLang();
  });
  menu.append(edit, del);
  li.append(menu);
  // Baris bawah: menu membuka ke atas, tidak kepotong footer.
  const listRect = els.agentList.getBoundingClientRect();
  if (menu.getBoundingClientRect().bottom > listRect.bottom) {
    menu.classList.add('menu-up');
  }
  rowMenu = menu;
  applyUiLang();
  edit.focus();
}

// Tahan klik (450ms) lalu lepas = menu; tahan lalu seret = urutkan
// (baris terangkat, yang lain bergeser, lepas tersimpan). Geser
// sebelum tahan terpicu = bukan gestur, klik biasa tetap jalan.
// Klik kanan = menu yang sama.
function attachRowGestures(li, account) {
  li.dataset.accountId = account.id;
  let timer = null, armed = false, dragging = false;
  let startX = 0, startY = 0, suppressClick = false;
  li.addEventListener('contextmenu', (e) => {
    e.preventDefault();
    openRowMenu(account, li);
  });
  li.addEventListener('click', (e) => {
    if (suppressClick) {
      suppressClick = false;
      e.preventDefault(); e.stopPropagation();
    }
  }, true);
  li.addEventListener('pointerdown', (e) => {
    if (e.button !== 0 || e.target.closest('.agent-menu')) return;
    startX = e.clientX; startY = e.clientY;
    armed = false; dragging = false;
    // JANGAN capture sejak tekan: capture di li me-retarget klik
    // dari tombol baris ke li, klik biasa mati (bug 1.0.13,
    // tidak bisa masuk profile lain). Capture baru
    // dipasang sesudah tahan terpicu, supaya drag tetap dapat
    // pointermove/up walau kursor keluar baris/overlay.
    const pointerId = e.pointerId;
    timer = setTimeout(() => {
      armed = true;
      li.classList.add('longpress');
      try { li.setPointerCapture(pointerId); } catch (_) {}
    }, 450);
  });
  li.addEventListener('pointermove', (e) => {
    if (!timer && !armed) return;
    const dy = e.clientY - startY;
    if (!armed) {
      if (Math.abs(dy) > 6 || Math.abs(e.clientX - startX) > 6) {
        clearTimeout(timer); timer = null;
      }
      return;
    }
    if (!dragging && Math.abs(dy) > 6) {
      dragging = true;
      li.classList.add('dragging');
    }
    if (dragging) {
      e.preventDefault();
      li.style.transform = 'translateY(' + dy + 'px)';
      // Tukar posisi dengan tetangga yang titik tengahnya sudah
      // dilewati kursor, dua arah (bug lama: seret ke bawah
      // tidak pernah menukar karena hanya mengecek tetangga atas).
      const next = li.nextElementSibling;
      const prev = li.previousElementSibling;
      if (next) {
        const r = next.getBoundingClientRect();
        if (e.clientY > r.top + r.height / 2) {
          els.agentList.insertBefore(next, li);
          startY = e.clientY; li.style.transform = '';
        }
      } else if (prev) {
        const r = prev.getBoundingClientRect();
        if (e.clientY < r.top + r.height / 2) {
          els.agentList.insertBefore(li, prev);
          startY = e.clientY; li.style.transform = '';
        }
      }
      if (prev && li.previousElementSibling === prev) {
        const r = prev.getBoundingClientRect();
        if (e.clientY < r.top + r.height / 2) {
          els.agentList.insertBefore(li, prev);
          startY = e.clientY; li.style.transform = '';
        }
      }
      [...els.agentList.querySelectorAll('.agent-key')]
        .forEach((k, i) => { k.textContent = String(i + 1); });
    }
  });
  const finish = async (e) => {
    if (timer) { clearTimeout(timer); timer = null; }
    li.classList.remove('longpress');
    if (dragging) {
      dragging = false; armed = false; suppressClick = true;
      li.classList.remove('dragging');
      li.style.transform = '';
      const ids = [...els.agentList.querySelectorAll('.agent-row')]
        .map((r) => r.dataset.accountId);
      await window.wannaTalk.reorderAccounts(ids);
    } else if (armed) {
      armed = false; suppressClick = true;
      openRowMenu(account, li);
    }
  };
  li.addEventListener('pointerup', finish);
  li.addEventListener('pointercancel', () => {
    if (timer) clearTimeout(timer);
    timer = null; armed = false; dragging = false;
    li.classList.remove('longpress', 'dragging');
    li.style.transform = '';
    if (currentState) renderAgentList(currentState);
  });
}

// Cache node <img> avatar per agent: renderAgentList membangun ulang
// seluruh daftar tiap state push (innerHTML=''), dan <img> baru dengan
// src remote (mis. avatar agent) di-fetch ulang tiap kali — avatar
// kedip abu-abu/biru/blank ~1x/detik (laporan 2026-12-15).
// Node <img> yang sudah termuat dipakai ulang (append memindahkan node
// yang sama, gambarnya tidak di-fetch ulang); kalau src berubah, node
// baru dibuat sekali dan dicache. Entri agent yang sudah tidak ada
// dibersihkan di akhir render.
const avatarImgCache = new Map();
function avatarImgFor(account) {
  const cached = avatarImgCache.get(account.id);
  if (cached && cached.src === account.avatar) return cached.img;
  const img = document.createElement('img');
  img.className = 'avatar-img';
  img.alt = '';
  img.draggable = false;
  img.src = account.avatar;
  avatarImgCache.set(account.id, { src: account.avatar, img });
  return img;
}

function renderAgentList(state) {
  els.agentList.innerHTML = '';
  state.accounts.forEach((account, index) => {
    const active = account.id === state.activeId;
    const li = document.createElement('li');
    li.className = 'agent-row' + (active ? ' active' : '');
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'agent-item' + (active ? ' active' : '');
    if (active) btn.setAttribute('aria-current', 'page');
    const noteText = (account.email || account.shortRole || account.role || '').trim();
    btn.setAttribute('aria-label', 'Buka ' + account.name
      + (noteText ? ', ' + noteText : '')
      + (account.unread ? ', ada notifikasi belum dibaca' : ''));

    const tile = document.createElement('span');
    const sleeping = !active && !account.created;
    tile.className = 'agent-tile' + (account.avatar ? ' has-avatar' : '')
      + (sleeping ? ' sleeping' : '');
    tile.setAttribute('aria-hidden', 'true');
    if (account.avatar) {
      tile.append(avatarImgFor(account));
    } else {
      avatarImgCache.delete(account.id);
      tile.innerHTML = window.wannaIcon(window.wannaAgentIcon(account));
    }
    if (account.unread) {
      const dot = document.createElement('span');
      dot.className = 'agent-dot';
      btn.append(dot);
    }

    const text = document.createElement('span');
    text.className = 'agent-text';
    const name = document.createElement('span');
    name.className = 'agent-name';
    name.textContent = account.name;
    text.append(name);
    if (noteText) {
      const role = document.createElement('span');
      role.className = 'agent-role';
      role.textContent = noteText;
      text.append(role);
    }

    const key = document.createElement('span');
    key.className = 'agent-key';
    key.textContent = String(index + 1);
    key.setAttribute('aria-hidden', 'true');

    btn.append(tile, text, key);
    // Tekan profil/avatar: tidurkan agent hidup / bangunkan yang tidur.
    // Tekan bagian lain baris: buka agent seperti biasa.
    tile.title = active ? account.name
      : sleeping ? 'Tekan profil untuk bangunkan ' + account.name
      : 'Tekan profil untuk tidurkan ' + account.name;
    btn.addEventListener('click', async (event) => {
      if (!active && tile.contains(event.target)) {
        if (account.created) await window.wannaTalk.closeAgent(account.id);
        else await window.wannaTalk.switchAccount(account.id);
        return;
      }
      await window.wannaTalk.switchAccount(account.id);
    });
    li.append(btn);

    attachRowGestures(li, account);
    els.agentList.append(li);
  });
  // Bersihkan cache avatar agent yang sudah tidak ada di daftar.
  const liveIds = new Set(state.accounts.map(a => a.id));
  for (const id of avatarImgCache.keys()) {
    if (!liveIds.has(id)) avatarImgCache.delete(id);
  }
}

function renderThemes(state) {
  els.themeGrid.innerHTML = '';
  (state.themes || []).forEach((theme, index) => {
    const active = index === state.theme;
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'theme-btn' + (active ? ' active' : '');
    btn.setAttribute('role', 'radio');
    btn.setAttribute('aria-checked', active ? 'true' : 'false');
    btn.setAttribute('aria-label', 'Warna tema ' + theme.name);
    btn.title = theme.name;
    const swatch = document.createElement('span');
    swatch.className = 'theme-swatch';
    swatch.setAttribute('aria-hidden', 'true');
    swatch.style.background = theme.swatch.bg;
    const strip = document.createElement('span');
    strip.className = 'theme-swatch-strip';
    strip.style.background = theme.swatch.accent;
    swatch.append(strip);
    if (active) {
      const check = document.createElement('span');
      check.innerHTML = window.wannaIcon('check', 'theme-check');
      check.firstChild.style.color = theme.swatch.text;
      swatch.append(check.firstChild);
    }
    const label = document.createElement('span');
    label.className = 'theme-label';
    label.textContent = THEME_SHORT[index] || theme.name;
    btn.append(swatch, label);
    // Ganti warna tidak menyentuh gaya, dan sebaliknya.
    btn.addEventListener('click', () => window.wannaTalk.setTheme(index));
    els.themeGrid.append(btn);
  });
}

// Kartu gaya: preview mini baris agent sungguhan (tile merek +
// nama/peran + badge nomor) dalam bentuk gayanya sendiri, dicat
// warna aktif saat ini, jadi kombinasi gaya x warna yang sedang
// dipilih langsung kelihatan sebelum diklik.
function renderStyles(state) {
  const names = Array.isArray(state.themeStyles) && state.themeStyles.length
    ? state.themeStyles : STYLE_FALLBACK;
  const current = Number.isInteger(state.themeStyle) ? state.themeStyle : 0;
  els.styleGrid.innerHTML = '';
  names.forEach((name, index) => {
    const active = index === current;
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'style-card' + (active ? ' active' : '');
    btn.setAttribute('role', 'radio');
    btn.setAttribute('aria-checked', active ? 'true' : 'false');
    btn.setAttribute('aria-label', 'Gaya tema ' + name);
    const preview = document.createElement('span');
    preview.className = 'style-preview';
    preview.dataset.preview = STYLE_KEYS[index] || 'wanna';
    preview.setAttribute('aria-hidden', 'true');
    preview.innerHTML =
      '<span class="sp-row sp-active"><span class="sp-tile">'
      + window.wannaIcon('muse') + '</span><span class="sp-text">'
      + '<span class="sp-name">Muse</span>'
      + '<span class="sp-role">muse.ai</span></span>'
      + '<span class="sp-badge">1</span></span>'
      + '<span class="sp-row"><span class="sp-tile">'
      + window.wannaIcon('claude') + '</span><span class="sp-text">'
      + '<span class="sp-name">Claude</span>'
      + '<span class="sp-role">claude.ai</span></span>'
      + '<span class="sp-badge">2</span></span>';
    const label = document.createElement('span');
    label.className = 'style-card-name';
    label.innerHTML = (active ? window.wannaIcon('check') : '')
      + '<span></span>';
    label.lastChild.textContent = name;
    btn.append(preview, label);
    btn.addEventListener('click', () => window.wannaTalk.setThemeStyle(index));
    els.styleGrid.append(btn);
  });
}

function render(state) {
  currentState = state;
  if (state.language === 'en' || state.language === 'id') uiLang = state.language;
  window.applyWannaTheme(state);
  renderStyles(state);
  renderThemes(state);
  renderTalk(state);
  document.getElementById('set-version').textContent = 'v' + state.version;
  document.getElementById('set-profiles').textContent = state.sessionsDir;
  document.getElementById('set-manifest').textContent = state.manifestUrl;
  if (els.notificationsToggle.checked !== state.notificationsEnabled) {
    els.notificationsToggle.checked = state.notificationsEnabled;
  }
  if (els.memorySaverToggle.checked !== state.memorySaverEnabled) {
    els.memorySaverToggle.checked = state.memorySaverEnabled !== false;
  }
  if (els.openLinksToggle.checked !== !!state.openLinksExternal) {
    els.openLinksToggle.checked = !!state.openLinksExternal;
  }
  els.backBtn.disabled = !state.canGoBack;
  els.forwardBtn.disabled = !state.canGoForward;
  if (!presetsReady && Array.isArray(state.presets)) {
    els.preset.innerHTML = '';
    for (const preset of state.presets) {
      const option = document.createElement('option');
      option.value = preset.id;
      option.textContent = preset.label;
      option.dataset.url = preset.url;
      option.dataset.label = preset.label;
      els.preset.append(option);
    }
    buildPresetChips(state.presets);
    presetsReady = true;
  }
  renderAgentList(state);
  renderDownloads(state);
  applyUiLang();
  // Avatar otomatis bisa tiba selagi form edit terbuka (deteksi dari
  // halaman agent): segarkan preview-nya tanpa menyentuh manual.
  if (formOpen && editingId) {
    const account = state.accounts.find((a) => a.id === editingId);
    if (account && (account.autoAvatar || null) !== formAutoAvatar) {
      formAutoAvatar = account.autoAvatar || null;
      if (!formAvatar) renderAvatarPreview(account);
    }
  }
}

// Wanna di Pengaturan: URL tampil apa adanya (prefill proyek
// , bisa diganti), key TIDAK pernah datang mentah dari proses
// utama — hanya mask-nya sebagai placeholder. Isian key kosong saat
// Simpan = key tersimpan dipertahankan.
function renderTalk(state) {
  const talk = state.talk || {};
  if (document.activeElement !== els.talkUrl) {
    els.talkUrl.value = talk.url || '';
  }
  els.talkKey.placeholder = talk.anonKeyMasked
    ? talk.anonKeyMasked + ' (tersimpan, kosongkan untuk mempertahankan)'
    : 'anon/publishable key';
  els.talkClearBtn.hidden = !talk.anonKeyMasked;
  if (!els.talkStatus.dataset.dirty) {
    els.talkStatus.textContent = talk.configured
      ? 'Terhubung: config tersimpan, tab Talk memakainya.'
      : 'Belum lengkap: isi anon/publishable key lalu Simpan Talk.';
  }
}

// Seksi Talk bisa dilipat (hide/show), pilihan diingat.
(function initTalkToggle() {
  const btn = document.getElementById('btn-talk-toggle');
  const body = document.getElementById('talk-section-body');
  if (!btn || !body) return;
  const KEY = 'wanna-talk-section-open';
  function apply(open) {
    body.hidden = !open;
    btn.setAttribute('aria-expanded', open ? 'true' : 'false');
    btn.setAttribute('aria-label', open
      ? 'Sembunyikan seksi Wanna' : 'Tampilkan seksi Wanna');
    btn.title = open ? 'Sembunyikan' : 'Tampilkan';
  }
  let open = true;
  try { open = localStorage.getItem(KEY) !== '0'; } catch (e) { /* abaikan */ }
  apply(open);
  btn.addEventListener('click', () => {
    open = body.hidden;
    apply(open);
    try { localStorage.setItem(KEY, open ? '1' : '0'); } catch (e) { /* abaikan */ }
  });
})();

els.talkForm.addEventListener('submit', async (event) => {
  event.preventDefault();
  const result = await window.wannaTalk.setTalkConfig(
    els.talkUrl.value, els.talkKey.value, false);
  els.talkKey.value = '';
  els.talkStatus.dataset.dirty = '1';
  els.talkStatus.textContent = result.ok
    ? 'Tersimpan. Tab Talk dimuat ulang dengan config baru.'
    : (result.error || 'Config Talk tidak bisa disimpan.');
});
els.talkClearBtn.addEventListener('click', async () => {
  const result = await window.wannaTalk.setTalkConfig(
    els.talkUrl.value, '', true);
  els.talkKey.value = '';
  els.talkStatus.dataset.dirty = '1';
  els.talkStatus.textContent = result.ok
    ? 'Key dihapus dari laptop ini.'
    : (result.error || 'Key tidak bisa dihapus.');
});
els.talkOpenBtn.addEventListener('click', () => {
  window.wannaTalk.switchAccount('talk');
});

// --- Form tambah/edit agent custom -------------------------------------

// Chip preset berikon menggantikan tampilan select; select aslinya tetap
// sumber kebenaran, chip hanya menggerakkannya + memicu change yang sama.
function buildPresetChips(presets) {
  els.presetChips.innerHTML = '';
  for (const preset of presets) {
    const chip = document.createElement('button');
    chip.type = 'button';
    chip.className = 'preset-chip';
    chip.dataset.presetId = preset.id;
    chip.setAttribute('aria-pressed', 'false');
    chip.innerHTML = window.wannaIcon(window.wannaPresetIcon(preset.id))
      + '<span></span>';
    chip.lastChild.textContent = preset.id === 'custom' ? 'Custom' : preset.label;
    chip.addEventListener('click', () => {
      els.preset.value = preset.id;
      els.preset.dispatchEvent(new Event('change'));
    });
    els.presetChips.append(chip);
  }
  syncPresetChips();
}

function syncPresetChips() {
  els.presetChips.querySelectorAll('.preset-chip').forEach((chip) => {
    const active = chip.dataset.presetId === els.preset.value;
    chip.classList.toggle('active', active);
    chip.setAttribute('aria-pressed', active ? 'true' : 'false');
  });
}

function setFormError(message) {
  els.error.textContent = message || '';
  els.error.hidden = !message;
}

function selectedPreset() {
  const option = els.preset.selectedOptions[0];
  return option
    ? { id: option.value, label: option.dataset.label, url: option.dataset.url }
    : { id: 'custom', label: 'Custom URL', url: '' };
}

function presetForUrl(url) {
  if (!currentState || !Array.isArray(currentState.presets)) return 'custom';
  const hit = currentState.presets.find((p) => p.url && p.url === url);
  return hit ? hit.id : 'custom';
}

// Agent bawaan tersembunyi: daftar tambah lagi di form +.
function renderHiddenBuiltins() {
  const wrap = document.getElementById('hidden-builtins');
  const list = document.getElementById('hidden-builtin-list');
  const hidden = (currentState && currentState.hiddenBuiltins) || [];
  wrap.hidden = !hidden.length;
  list.innerHTML = '';
  for (const h of hidden) {
    const row = document.createElement('div');
    row.className = 'hidden-builtin-row';
    const tile = document.createElement('span');
    tile.className = 'agent-tile';
    tile.innerHTML = window.wannaIcon(
      window.wannaAgentIcon({ service: h.service, name: h.name }));
    const name = document.createElement('span');
    name.className = 'agent-name';
    name.textContent = h.name;
    const btn = document.createElement('button');
    btn.type = 'button'; btn.className = 'ghost';
    btn.textContent = 'Tambah lagi';
    btn.addEventListener('click', async () => {
      await window.wannaTalk.restoreBuiltinAccount(h.id);
      closeForm();
    });
    row.append(tile, name, btn);
    list.append(row);
  }
}

function openForm(account) {
  editingId = account ? account.id : null;
  editingCustom = !!(account && account.custom);
  const builtin = !!(account && !account.custom);
  formOpen = true;
  els.listView.hidden = true;
  els.formView.hidden = false;
  els.formTitle.textContent = account ? 'Edit agent' : 'Tambah akun';
  els.formSubtitle.textContent = '';
  els.saveBtn.innerHTML = window.wannaIcon(account ? 'check' : 'plus')
    + '<span>' + (account ? 'Simpan' : 'Tambah') + '</span>';
  els.note.textContent = account
    ? 'Sesi login tidak berubah.'
    : 'Sesi login terpisah per agent.';
  // Preset hanya untuk tambah/edit custom; rename bawaan tanpa preset
  // dan URL-nya terkunci.
  els.presetField.hidden = builtin;
  els.url.disabled = builtin;
  els.url.readOnly = builtin;
  els.preset.value = account
    ? (account.service && account.service !== 'custom'
      ? account.service : presetForUrl(account.url))
    : 'muse';
  syncPresetChips();
  const preset = selectedPreset();
  els.name.value = account ? account.name : preset.label;
  els.noteInput.value = account ? (account.shortRole || account.role || '') : '';
  if (els.emailInput) els.emailInput.value = account ? (account.email || '') : '';
  els.url.value = account ? account.url : preset.url;
  formAvatar = account && account.manualAvatar ? account.manualAvatar : null;
  formAvatarOriginal = formAvatar;
  formAutoAvatar = account && account.autoAvatar ? account.autoAvatar : null;
  els.avatarInput.value = '';
  renderAvatarPreview(account);
  els.deleteZone.hidden = !editingCustom;
  document.getElementById('hidden-builtins').hidden =
    !!account || !((currentState && currentState.hiddenBuiltins) || []).length;
  if (!account) renderHiddenBuiltins();
  els.deleteConfirm.hidden = true;
  els.deleteSession.checked = false;
  if (account) {
    els.deleteText.textContent = 'Hapus ' + account.name + ' dari daftar?';
  }
  setFormError('');
  els.name.focus();
  els.name.select();
}

// Preview avatar di form: manual kalau ada, selain itu hasil deteksi
// otomatis dari halaman agent, selain itu ikon merek agent/preset.
// Tombol hapus hanya untuk manual; menghapusnya kembali ke otomatis.
function renderAvatarPreview(account) {
  els.avatarPreview.innerHTML = '';
  const shown = formAvatar || formAutoAvatar;
  if (shown) {
    const img = document.createElement('img');
    img.className = 'avatar-img';
    img.alt = '';
    img.draggable = false;
    img.src = shown;
    els.avatarPreview.append(img);
  } else {
    const iconName = account
      ? window.wannaAgentIcon(account)
      : window.wannaPresetIcon(els.preset.value);
    els.avatarPreview.innerHTML = window.wannaIcon(iconName);
  }
  els.avatarRemoveBtn.hidden = !formAvatar;
  els.avatarSource.textContent = formAvatar ? 'Manual'
    : formAutoAvatar ? 'Otomatis' : '';
}

// Kecilkan gambar pilihan jadi avatar persegi maks 256px (potong
// tengah) supaya state.json tetap kecil. WebP menjaga transparansi
// dan kompresinya bagus; kalau tidak didukung, JPEG latar putih.
function fileToAvatar(file) {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.onload = () => {
      URL.revokeObjectURL(url);
      try {
        const side = Math.min(img.naturalWidth, img.naturalHeight);
        if (!side) throw new Error('kosong');
        const size = Math.min(256, side);
        const canvas = document.createElement('canvas');
        canvas.width = size;
        canvas.height = size;
        const ctx = canvas.getContext('2d');
        ctx.drawImage(img,
          (img.naturalWidth - side) / 2, (img.naturalHeight - side) / 2,
          side, side, 0, 0, size, size);
        let dataUrl = canvas.toDataURL('image/webp', 0.85);
        if (!dataUrl.startsWith('data:image/webp')) {
          ctx.globalCompositeOperation = 'destination-over';
          ctx.fillStyle = '#ffffff';
          ctx.fillRect(0, 0, size, size);
          dataUrl = canvas.toDataURL('image/jpeg', 0.85);
        }
        resolve(dataUrl);
      } catch (e) {
        reject(e);
      }
    };
    img.onerror = () => {
      URL.revokeObjectURL(url);
      reject(new Error('gambar tidak terbaca'));
    };
    img.src = url;
  });
}

els.avatarInput.addEventListener('change', async () => {
  const file = els.avatarInput.files && els.avatarInput.files[0];
  if (!file) return;
  try {
    formAvatar = await fileToAvatar(file);
    setFormError('');
    renderAvatarPreview(null);
  } catch (e) {
    setFormError('Gambar avatar tidak terbaca. Coba file gambar lain.');
  }
  els.avatarInput.value = '';
});
els.avatarRemoveBtn.addEventListener('click', () => {
  formAvatar = null;
  renderAvatarPreview(null);
});

function closeForm() {
  formOpen = false;
  editingId = null;
  editingCustom = false;
  els.formView.hidden = true;
  els.listView.hidden = false;
  setFormError('');
  els.addBtn.focus();
}

els.addBtn.addEventListener('click', () => openForm(null));
els.cancelBtn.addEventListener('click', closeForm);

els.preset.addEventListener('change', () => {
  syncPresetChips();
  if (!formAvatar) renderAvatarPreview(null);
  const preset = selectedPreset();
  if (preset.url) els.url.value = preset.url;
  // Nama mengikuti preset selama belum diketik sendiri jadi nama lain.
  const labels = currentState && Array.isArray(currentState.presets)
    ? currentState.presets.map((p) => p.label) : [];
  if (!els.name.value.trim() || labels.includes(els.name.value.trim())) {
    els.name.value = preset.id === 'custom' ? '' : preset.label;
  }
  if (preset.id === 'custom') els.url.focus();
});

els.form.addEventListener('submit', async (event) => {
  event.preventDefault();
  const input = {
    name: els.name.value, note: els.noteInput.value.trim().slice(0, 40),
    email: els.emailInput ? els.emailInput.value.trim().slice(0, 80) : '',
    url: els.url.value, preset: els.preset.value,
  };
  els.saveBtn.disabled = true;
  try {
    const result = editingId && !editingCustom
      ? await window.wannaTalk.renameAccount(editingId, els.name.value, input.note, input.email)
      : editingId
        ? await window.wannaTalk.updateCustomAccount(editingId, input)
        : await window.wannaTalk.addCustomAccount(input);
    if (!result.ok) {
      setFormError(result.error || 'Agent tidak bisa disimpan.');
      return;
    }
    // Avatar disimpan terpisah per id agent (berlaku bawaan + custom,
    // termasuk Muse bawaan). Tambah baru: id baru lahir dari hasil.
    const avatarId = editingId || result.id;
    if (avatarId && formAvatar !== formAvatarOriginal) {
      const avatarResult = await window.wannaTalk
        .setAccountAvatar(avatarId, formAvatar);
      if (!avatarResult.ok) {
        setFormError(avatarResult.error || 'Avatar tidak bisa disimpan.');
        return;
      }
      formAvatarOriginal = formAvatar;
    }
    // Tambah baru: proses utama langsung membuka tab agent itu dan
    // menutup popup. Edit: kembali ke daftar dengan nama/URL baru.
    if (editingId) closeForm();
  } finally {
    els.saveBtn.disabled = false;
  }
});

els.deleteBtn.addEventListener('click', () => {
  els.deleteConfirm.hidden = false;
  els.deleteNoBtn.focus();
});
els.deleteNoBtn.addEventListener('click', () => {
  els.deleteConfirm.hidden = true;
  els.deleteBtn.focus();
});
els.deleteYesBtn.addEventListener('click', async () => {
  if (!editingId) return;
  els.deleteYesBtn.disabled = true;
  try {
    const result = await window.wannaTalk.deleteCustomAccount(
      editingId, els.deleteSession.checked);
    if (!result.ok) {
      setFormError(result.error || 'Agent tidak bisa dihapus.');
      return;
    }
    closeForm();
  } finally {
    els.deleteYesBtn.disabled = false;
  }
});

els.notificationsToggle.addEventListener('change', () => {
  window.wannaTalk.setNotifications(els.notificationsToggle.checked);
});
els.memorySaverToggle.addEventListener('change', () => {
  window.wannaTalk.setMemorySaver(els.memorySaverToggle.checked);
});
els.openLinksToggle.addEventListener('change', () => {
  window.wannaTalk.setOpenLinksExternal(els.openLinksToggle.checked);
});
els.settingsClose.addEventListener('click', () => window.wannaTalk.closeOverlay());
els.backBtn.addEventListener('click', () => window.wannaTalk.nav('back'));
els.forwardBtn.addEventListener('click', () => window.wannaTalk.nav('forward'));
els.reloadBtn.addEventListener('click', () => window.wannaTalk.nav('reload'));
els.openSettingsBtn.addEventListener('click', () => window.wannaTalk.toggleOverlay('settings'));
if (els.openDownloadsBtn) els.openDownloadsBtn.addEventListener('click',
  () => window.wannaTalk.toggleOverlay('downloads'));
if (els.downloadsBackBtn) els.downloadsBackBtn.addEventListener('click',
  () => window.wannaTalk.toggleOverlay('agents'));
if (els.chooseDownloadDirBtn) els.chooseDownloadDirBtn.addEventListener('click',
  async () => { try { await window.wannaTalk.chooseDownloadDir(); } catch (e) {} });

document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape') {
    if (rowMenu) { closeRowMenu(); return; }
    if (els.guide && !els.guide.hidden) { showGuide(false); return; }
    // Di form, Esc kembali ke daftar dulu; di daftar, Esc menutup popup.
    if (formOpen && kind === 'agents') closeForm();
    else window.wannaTalk.closeOverlay();
    return;
  }
  // Sedang mengetik di form: Ctrl+angka/koma bukan shortcut tab.
  const tag = event.target && event.target.tagName;
  if (tag === 'INPUT' || tag === 'SELECT' || tag === 'TEXTAREA') return;
  if (!event.ctrlKey || event.altKey || event.metaKey) return;
  if (event.key === ',') {
    event.preventDefault();
    window.wannaTalk.toggleOverlay('settings');
    return;
  }
  const index = Number(event.key) - 1;
  if (!currentState || index < 0 || index >= Math.min(currentState.accounts.length, 9)) return;
  event.preventDefault();
  window.wannaTalk.switchAccount(currentState.accounts[index].id);
});

// Update dari Pengaturan. Cek otomatis sekali saat app dibuka, diam kalau
// gagal; pemasangan hanya atas klik Update.
async function runCheckUpdate(silent) {
  els.checkUpdateBtn.disabled = true;
  if (!silent) els.updateStatus.textContent = 'Memeriksa update';
  try {
    const result = await window.wannaTalk.checkUpdate();
    if (!result.ok) {
      if (!silent) els.updateStatus.textContent = result.error;
      els.applyUpdateBtn.hidden = true;
      els.updateNotes.hidden = true;
      return;
    }
    if (result.status === 'available') {
      els.updateStatus.textContent = 'Update v' + result.manifest.version + ' tersedia.';
      els.applyUpdateBtn.hidden = false;
      els.applyUpdateBtn.textContent = 'Update ke v' + result.manifest.version;
      els.updateNotes.hidden = !result.manifest.notes;
      els.updateNotes.textContent = result.manifest.notes;
    } else {
      if (!silent) els.updateStatus.textContent = 'Sudah versi terbaru.';
      els.applyUpdateBtn.hidden = true;
      els.updateNotes.hidden = true;
    }
  } finally {
    els.checkUpdateBtn.disabled = false;
  }
}

els.checkUpdateBtn.addEventListener('click', () => runCheckUpdate(false));
els.applyUpdateBtn.addEventListener('click', async () => {
  els.applyUpdateBtn.disabled = true;
  els.checkUpdateBtn.disabled = true;
  els.updateStatus.textContent = 'Mengunduh dan memeriksa file update';
  const result = await window.wannaTalk.applyUpdate();
  if (result.ok) {
    els.updateStatus.textContent = result.message;
  } else {
    els.updateStatus.textContent = result.error;
    els.applyUpdateBtn.disabled = false;
    els.checkUpdateBtn.disabled = false;
  }
});

window.wannaTalk.onState(render);
window.wannaTalk.onOverlayKind((next) => {
  // Popup dibuka lagi selalu mulai dari daftar, bukan sisa form kemarin
  // (misalnya sesudah tambah agent yang langsung membuka tab barunya).
  if (next === 'agents' && formOpen) {
    formOpen = false;
    editingId = null;
    editingCustom = false;
    els.formView.hidden = true;
    els.listView.hidden = false;
    setFormError('');
  }
  showKind(next);
});
showKind(kind);
window.wannaTalk.getState().then((state) => { render(state); showKind(kind); });
runCheckUpdate(true);

// Panduan: tiap topik bisa diklik buka/tutup langkahnya.
document.querySelectorAll('.guide-head').forEach((head) => {
  head.addEventListener('click', () => {
    const detail = head.parentElement.querySelector('.guide-detail');
    const open = head.getAttribute('aria-expanded') === 'true';
    head.setAttribute('aria-expanded', String(!open));
    if (detail) detail.hidden = open;
  });
});

// Tooltip Emil (RP-124): hover pertama menunggu 450ms (tidak muncul
// sekejap), tooltip berikutnya dalam 350ms sesudah yang lama tutup
// muncul sekejap tanpa animasi. Title bawaan ditahan selama tooltip
// kustom tampil supaya tidak dobel; aria-label tidak disentuh.
(function initTooltips() {
  if (!window.matchMedia('(hover: hover) and (pointer: fine)').matches) return;
  const tip = document.createElement('div');
  tip.className = 'wanna-tip';
  tip.setAttribute('aria-hidden', 'true');
  document.body.appendChild(tip);
  let timer = 0, current = null, lastClosedAt = -1e9;
  function hide() {
    clearTimeout(timer);
    if (current && current.dataset.wannaTitle) {
      current.title = current.dataset.wannaTitle;
      delete current.dataset.wannaTitle;
    }
    if (tip.classList.contains('show')) lastClosedAt = performance.now();
    tip.classList.remove('show', 'instant');
    current = null;
  }
  function show(el, instant) {
    const text = el.dataset.wannaTitle || el.title;
    if (!text) return;
    el.dataset.wannaTitle = text;
    el.removeAttribute('title');
    tip.textContent = text;
    tip.classList.toggle('instant', instant);
    const r = el.getBoundingClientRect();
    tip.style.visibility = 'hidden';
    tip.classList.add('show');
    const tw = tip.offsetWidth, th = tip.offsetHeight;
    let x = r.left + r.width / 2 - tw / 2;
    x = Math.max(6, Math.min(x, innerWidth - tw - 6));
    let y = r.top - th - 8;
    if (y < 6) y = r.bottom + 8;
    tip.style.left = x + 'px';
    tip.style.top = y + 'px';
    tip.style.visibility = '';
  }
  document.addEventListener('mouseover', (e) => {
    const el = e.target.closest('[title]');
    if (!el || el === current) return;
    hide();
    current = el;
    const instant = performance.now() - lastClosedAt < 350;
    if (instant) show(el, true);
    else timer = setTimeout(() => { if (current === el) show(el, false); }, 450);
  });
  document.addEventListener('mouseout', (e) => {
    if (current && !current.contains(e.relatedTarget)) hide();
  });
  document.addEventListener('mousedown', hide, true);
  document.addEventListener('keydown', hide, true);
})();
