# Wanna Android (MatePad)

Versi tablet dari Wanna: halaman full screen tanpa header.
Pengguna lama tetap melihat roster lamanya (Grup, Muse,
Claude, ChatGPT, Crosswalk, Gemini, WhatsApp); instalasi fresh
mulai dengan satu Muse + Crosswalk saja. Layanan lain ditambah
lewat tombol + (preset Muse, Claude, ChatGPT, Gemini, WhatsApp,
Crosswalk, Perplexity, Grok, atau URL kustom), sampai 12 agent
kustom. Semua agent bisa diganti namanya dan avatarnya (ikon pensil di daftar:
  unggah gambar per agent, tampil di daftar, pop-out notifikasi,
  dan tombol melayang saat agent itu aktif; Muse bawaan juga bisa).
Avatar juga terdeteksi otomatis dari halaman agent itu sendiri
  (avatar/profil di DOM, lalu og:image, lalu ikon situs) dan
  diperbarui saat URL gambarnya berubah; unggahan manual selalu
  menimpa otomatis, menghapus manual kembali ke otomatis.
Pindah agent lewat tombol ikon melayang kiri atas (bisa digeser, posisinya diingat);
Pengaturan dan Muat ulang ada di footer popup daftar agent.
Versi APK 2.13.48, terpisah dari versi Windows.

## Install di MatePad

1. Download `Wanna-2.13.48.apk` ke MatePad, atau update dari dalam
   app (popup agent > Pengaturan > Periksa update) bila sudah 1.3.0.
2. Buka file-nya, izinkan "Install aplikasi tidak dikenal" bila diminta.
3. Ketuk tombol ikon kiri atas, pilih agent, login email/kode sekali
   per agent. Sesi tersimpan di tablet.

APK ditandatangani kunci debug (bukan Play Store).

## Jujur soal batasnya

- Tombol Google di WebView tertanam biasanya ditolak Google. Jalurnya
  login email/kode, sama seperti versi Windows.
- Sesi tiap agent terpisah total: proses sendiri + folder data WebView
  sendiri. Grup dan Muse berbagi sesi (panel grup Space akun Muse).
- 1.4.0: renderer WebView yang mati (memori penuh saat login) dimuat
  ulang, tidak lagi meng-crash app; popup login/file chooser dijaga.
- Update langsung dari app membaca field apk_* manifest yang sama
  dengan Windows, verifikasi SHA-256, lalu installer Android.
- Belum dites di MatePad beneran; itu hanya bisa dibuktikan di perangkat nyata.

- 2.4.0: unduhan dari semua tab (bawaan + kustom + popup login)
  ditangani DownloadListener: http/https lewat DownloadManager
  dengan cookie sesi agent + User-Agent + Referer ke folder
  Downloads, progres di notifikasi sistem + kartu pop-out dekat
  tombol melayang, selesai ketuk pop-out untuk membuka file.
  blob:/data: dialirkan ke MediaStore Downloads.

## Build

`./build.sh` — manual tanpa Gradle (javac + d8 + aapt2 + zipalign +
apksigner), toolchain user-space di `~/workspace/tools`.
- 1.6.0: ikon tombol melayang diganti gambar kiriman
  (49x49, kotak hitam border abu glyph putih), di-upscale
  bersih, desain tidak digambar ulang. Ikon launcher W (W hitam
  di latar merah #E50914) dibuat dari logo Wanna dan di-resize
  ke semua density mipmap (48/72/96/144/192).
  Source: `source/icon-official-w.png` + `source/icon-pixel.png`
  (di luar `res/` karena aapt2 menolak folder `res/source`);
  salinan sama di `wanna-talk-app/assets/icon-pixel.png` untuk Windows.
  Perilaku lain sama persis 1.5.0.
- 1.5.0: cookie login di-flush ke disk berkala (15 detik), tiap halaman
  selesai, pindah agent, pause/stop/destroy, dan sebelum installer
  update dibuka. Isolasi sesi satu mekanisme saja (folder data per
  proses); multi-profile AndroidX hanya fallback Android < 9, supaya
  lokasi cookie store tidak berpindah dan sesi tidak hilang sesudah
  update. Sesi yang sudah hilang tetap login sekali lagi sesudah 1.5.0.
  Pengaturan menampilkan diagnostik sesi (jumlah cookie domain agent,
  tanpa nilai cookie) dan tombol Simpan sesi sekarang.
- 1.7.0: perbaikan Space Muse gagal dimuat ("Couldn't load this
  space") di WebView tablet. Pengaturan WebView disamakan tab utama +
  popup: cookie pihak ketiga diterima, mixed content mode
  kompatibilitas, DOM/database storage, multiple windows, safe
  browsing aktif, content:// boleh, file:// ditolak, UA dibersihkan
  dari token WebView, service worker cache default. Cache HTTP lama
  dibuang sekali per profil sesudah update (cookie/sesi tetap).
  Pengaturan menampilkan error web terakhir (jenis + host + kode,
  tanpa path/token).

- 1.8.0: Space Muse masih gagal dimuat sesudah 1.7.0, jadi
  konfigurasi WebView disamakan dengan app multi-account Muse
  yang terbukti jalan di MatePad (dibedah read-only): hanya JS +
  DOM storage + database, UA tidak diubah, tanpa wide viewport/
  mixed-content/service-worker client/hardware layer/pre-raster,
  tab Muse tanpa multiple windows, WebView tidak di-pause dan
  tidak di-preload, suffix folder sesi dipasang di Application.
  Popup login agent non-Muse dan cookie pihak ketiga tetap.
  Enter di keyboard layar jadi baris baru di composer chat
  multiline (bukan kirim); input satu baris tetap Enter submit.

- 1.9.0: Space masih gagal sesudah 1.8.0, perbandingan exact
  manifest+dex dengan app pembanding. Satu WebView per proses
  (Grup<->Muse memuat URL di WebView sama, bukan dua WebView
  satu proses), cookie pihak ketiga tab Muse dimatikan (default
  pembanding), tanpa clearCache, navigasi tab Muse default
  WebView (blob:/data:/about: tidak dicegat), flush cookie hanya
  lifecycle, minSdk 28/targetSdk 35, configChanges persis
  pembanding, tanpa launchMode/softInput eksplisit, AndroidX
  WebKit dibuang (APK 38 KB). Enter baris baru, ikon, updater,
  isolasi, popup OAuth non-Muse tetap. Pindah Grup<->Muse
  sekarang memuat ulang halaman tujuan.

- 2.0.0: notifikasi tiap agent. Sinyal dari Notification API situs,
  serviceWorker.showNotification, badge angka "(n)" di judul tab, dan
  sinyal generik aria-live/role status-alert-log (teks halaman tidak
  dikirim ke native). Foreground: kartu pop-out 4 detik di dekat
  tombol melayang + titik merah di tombol dan baris agent sampai
  agent itu dibuka. App di latar: notifikasi sistem (izin
  POST_NOTIFICATIONS Android 13+, toggle + tombol izin di
  Pengaturan), ketuk membuka agent itu. Bukan web push/FCM: hanya
  agent yang sudah pernah dibuka dan prosesnya masih hidup yang bisa
  memberi sinyal. Konfigurasi WebView tab Muse persis 1.9.0.

- 2.1.0: agent kustom (akun/AI tambahan). Tombol + di daftar agent
  membuka form nama + preset layanan (Muse, Claude, ChatGPT, Gemini,
  Perplexity, Grok, atau URL kustom). Maksimal 12 agent kustom, tiap
  agent slot proses generik sendiri (:custom0..:custom11) dengan
  folder sesi sendiri, jadi akun kedua di layanan yang sama terpisah
  total; preset Muse memakai konfigurasi WebView persis tab Muse
  bawaan (Space tetap jalan). Baris agent kustom punya tombol ✎ untuk
  edit/hapus: edit nama/URL mempertahankan sesi/login yang sama,
  hapus (dengan konfirmasi) membuang sesi slot itu dan agent baru di
  slot yang sama mulai dari login kosong (generasi slot naik, folder
  sesi berganti; proses lama yang masih hidup dimulai ulang). Slot
  penuh menampilkan pesan batas. Notifikasi, titik merah, dan kartu
  pop-out berlaku juga untuk agent kustom (host sinyal = host URL
  agent itu). Definisi agent kustom tersimpan di
  files/custom-agents.txt supaya terbaca semua proses.

- 2.2.0: ikon launcher diganti W resmi dari logo Wanna
  (W hitam di latar merah, halus tanpa pixelate),
  sama dengan ikon Windows v3.8.0. Ikon tombol
  melayang tidak berubah.

- 2.7.0: sudut membulat terpotong rapi di popup/pengaturan/pop-out
  semua gaya (gaya pertama kini bernama "Wanna Talk", tidak ada lagi sudut
  kotak), popup agent lebih lebar, footer popup ikon saja tanpa
  teks. Tombol melayang hanya tanda E putih dari gambar kiriman
  (vector transparan, tanpa kotak hitam) di wadah membulat tema.
  Ikon layanan jadi ikon merek (Muse M biru, Claude starburst
  oranye, ChatGPT simpul heksagonal, Gemini sparkle gradasi,
  WhatsApp hijau, Crosswalk garis zebra biru). Instalasi fresh
  hanya Muse + Crosswalk; pengguna lama roster/sesi/namanya tidak
  berubah (indeks, proses, dan folder sesi persis sama, keputusan
  roster disimpan sekali di files/roster-mode.txt). Semua agent
  termasuk bawaan bisa diganti nama (files/agent-names.txt).

- 2.8.0: izin mic/kamera dibuka untuk semua agent https (sebelumnya
  hanya WhatsApp Web, jadi panggilan Muse ditolak dengan pesan
  "Allow microphone access ... browser's site settings"). Izin
  runtime Android diminta saat halaman meminta, request halaman
  ditahan lalu di-grant sesudah pengguna mengizinkan, jadi
  panggilan langsung jalan tanpa coba lagi. Berlaku juga popup.

- 2.9.0: ikon merek diperbaiki (ChatGPT sebelumnya kena tint tema
  jadi monokrom karena tidak masuk daftar ikon merek; sekarang
  simpul putih di kotak hitam membulat, Claude starburst lebih
  besar/gemuk, Muse M cair lebih tebal, Perplexity teal, Grok
  cakram hitam; ubin ikon + chip preset terpilih latar netral
  supaya warna merek tidak bertabrakan aksen). Avatar kustom per
  agent dari dialog edit/rename (ACTION_OPEN_DOCUMENT image/*,
  dipotong kotak + maks 256x256, files/avatars/<id>.png; slot
  kustom yang dipakai ulang tidak mewarisi avatar lama), preview
  + hapus di dialog, tampil di ubin daftar, pop-out notifikasi
  (+ ikon besar notifikasi sistem), dan tombol melayang agent
  aktif (tanpa avatar kembali tanda E). Pengaturan dibuka persis
  di posisi/lebar popup daftar agent, tidak lagi lompat ke tengah
  layar (termasuk dibuka ulang sesudah ganti gaya/warna). Panel
  Pengaturan didesain ulang (antislop DURING): hierarki teks,
  seksi dipisah garis tipis bukan kartu berkotak, aksen hanya
  untuk terpilih/primary, preview gaya berupa mock baris agent
  mini per gaya, swatch warna lingkaran bersih, ikon seksi redup.

- 2.10.0: avatar otomatis per agent. JS di onPageFinished (hanya
  host agent itu sendiri, guard yang sama dengan notifikasi)
  mencari satu gambar avatar dari halaman agent itu: img/elemen
  avatar-profil di DOM (Muse: avatar agent; generik: foto profil
  header/nav/sidebar), lalu og:image/twitter:image, lalu
  apple-touch-icon/favicon PNG; scan ulang terjadwal +
  MutationObserver ter-throttle menangkap render SPA, dan rute
  SPA yang berganti memicu scan lagi. URL gambar dikirim lewat
  bridge WannaNotify yang sudah ada; native memvalidasi https
  (http hanya host lokal), menolak host IP privat literal selain
  host halaman itu, mengunduh maks 2 MB dengan cookie sesi agent
  itu yang ter-scope host URL gambar (termasuk redirect), tanpa
  nilai cookie dicatat, memvalidasi gambar 16..4096 px, lalu
  menyimpan files/avatars/<id>-auto.png maks 256x256. Dedupe
  lewat hash URL di <id>-auto.meta (URL tidak disimpan) +
  peringkat sumber dom > og > ikon, jadi favicon halaman login
  tidak menimpa avatar profil dan URL yang sama tidak diunduh
  ulang; URL berubah memperbarui file. Manual (<id>.png) selalu
  menimpa otomatis, hapus manual jatuh ke otomatis lalu ikon
  merek; hapus agent membuang manual+otomatis+meta. Tampil di
  ubin daftar, pop-out, ikon besar notifikasi sistem, tombol
  melayang, dan preview dialog. Grup dilewati (panel Space akun
  Muse, bukan identitas agent). SVG/ICO tidak bisa didekode
  BitmapFactory jadi dilewati JS. Konfigurasi WebView tab Muse
  persis 1.9.0, satu WebView per proses tidak berubah.

- 2.11.0: agent bawaan Talk (ruang grup realtime Wanna) di
  daftar paling atas, proses + folder sesi sendiri (`:talk`),
  memuat halaman Talk lokal (assets/talk). Indeks agent lama tidak
  bergeser (Talk indeks 19 sesudah slot kustom; Grup lama tetap
  ada selama transisi). Pengaturan > Talk: Project URL +
  anon key Supabase diisi sekali, tampil ter-mask (password field,
  status ••••4 terakhir, tombol Lihat/Sembunyikan + Hapus config),
  tersimpan di files/talk-config.txt — bukan hardcode di APK,
  service_role tidak pernah masuk. Config diteruskan ke halaman
  Talk sekali lewat fragment `#url=..&key=..` (tidak dikirim ke
  server); halaman menyimpannya di localStorage profil talk lalu
  membersihkan fragment. Ganti config selagi tab Talk terbuka/di
  latar memuat ulang tab itu dengan fragment baru. Tab Talk
  memakai konfigurasi WebView umum non-Muse; konfigurasi tab Muse
  persis 1.9.0 tidak berubah (configureWebView identik). Avatar
  otomatis dilewati untuk Talk seperti Grup; notifikasi/pop-out/
  titik merah memakai jalur yang sudah ada (badge `(n)` judul
  halaman Talk). Gaya tema baru Nebula: panel gradien ungu->teal
  dicampur warna latar tema terpilih, kartu kaca radius 26/20
  border putih tipis + blur-behind, aksi utama pill putih teks
  gelap, judul seksi kapital tracking lebar; tetap bisa
  dipasangkan warna tema apa pun, default tidak berubah.
