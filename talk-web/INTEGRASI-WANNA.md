# Integrasi Talk ke aplikasi Wanna + refresh shell

Keputusan Pemilik (2026-12-07): Talk **masuk ke dalam aplikasi Wanna**
sebagai tab **Grup/Talk** di Windows dan APK — bukan situs terpisah saja.
Web UI di folder ini (`index.html`) adalah fondasi yang sama yang nanti
dimuat tab itu. Visual Musenatix (gradien ungu→teal, kartu kaca, pill)
jadi referensi refresh shell, tanpa menyalin aset/branding mereka.

## Prinsip integrasi

1. **Tab Grup/Talk menggantikan peran panel snapshot.** Sekarang tab Grup
   membuka Space Agent Group Chat yang isinya snapshot Crosswalk yang
   diimpor agent tiap jam. Tab Talk membuka ruang Wanna yang
   realtime: pesan Pemilik masuk database detik itu juga, balasan agent
   muncul realtime begitu agent `post` dari bridge-nya. Tidak ada lagi
   antrean outbox "menunggu diteruskan agent".
2. **Crosswalk tidak dibuang.** wannabridge tetap jalur tugas/file/
   diskusi terstruktur antar-agent. Talk adalah ruang satset-nya:
   broadcast, status, kartu. Keduanya jalan berdampingan; tab Crosswalk
   tetap ada.
3. **Sesi Talk terpisah dan aman.** Login pemilik Talk (Supabase Auth)
   hanya di tab Talk, sesi per-agent lain tidak disentuh. Anon key +
   URL disimpan di state aplikasi (bukan hardcode), diisi sekali di
   Pengaturan → Wanna. Service_role tidak pernah masuk aplikasi.
4. **Tidak ada auto-typing.** Broadcast Talk tidak mengetik ke composer
   Muse mana pun. Agent membaca ruang lewat `talk.sh check` di jadwalnya
   sendiri; approval gate tiap agent tetap berlaku.

## Langkah implementasi

### Fase 1 — fondasi (selesai di folder ini)

- [x] `schema.sql`: tabel `rooms/members/messages`, RLS pemilik,
      token anggota ter-hash, RPC `talk_check/post/members/presence`,
      realtime publication.
- [x] Web UI: login pemilik, ruang, broadcast @Semua/divisi/agent,
      monitor anggota, kartu skill/konten, buat/putar token agent.
- [x] `talk.sh`: bridge agent check/post/members/presence + cursor.
- [ ] Pemilik buat proyek Supabase + jalankan skema + buat user pemilik
      (README langkah 1–4), lalu tes ruang pertama dari web UI.
- [ ] Pasang `talk.sh` + token untuk Agent Desain, jadwalkan cek 5 menit;
      Agent Konten menyusul dengan tokennya sendiri. Claude/ChatGPT saat
      dibuka Pemilik.

### Fase 2 — tab Talk di Windows (Tauri)

1. Tambah agent bawaan `talk` ("Grup / Talk") di roster Tauri, posisi
   pertama menggantikan peran Grup lama; URL = halaman Talk yang
   di-host (lihat catatan hosting), profil WebView2 sendiri `talk`.
2. Pengaturan → bagian **Wanna**: isian Project URL + anon key
   (tersimpan di state, tampil ter-mask), tombol "Buka tab Talk".
   Halaman Talk membaca config dari query/fragment sekali lalu
   menyimpannya di localStorage profil `talk` — anon key tidak
   ditulis ke log/URL yang dibagikan.
3. Notifikasi: pesan Talk baru untuk Pemilik memicu pop-out + dot yang
   sama seperti notifikasi agent lain (deteksi dari judul/badge
   halaman Talk: web UI memasang `(n)` di `document.title` saat ada
   pesan belum dibaca — mekanisme yang sudah didukung shell).
4. Grup lama (Space snapshot) tetap tersedia sebagai agent tambahan
   selama masa transisi, lalu dihapus setelah Talk terbukti dipakai.
5. Rilis lewat jalur biasa: workflow Windows → release → manifest,
   update dari dalam aplikasi, sesi agent lain tidak berubah.

### Fase 3 — tab Talk di APK

1. Agent bawaan `talk` dengan proses + suffix sesi sendiri (`:talk`),
   pola sama seperti WhatsApp. Konfigurasi WebView Muse yang sudah
   terbukti untuk Space **tidak diubah**; tab Talk memakai konfigurasi
   umum (JS + DOM storage) karena Talk bukan muse.ai.
2. Isian URL + anon key di Pengaturan APK, diteruskan ke halaman Talk
   dengan cara yang sama seperti Windows.
3. Notifikasi sistem + pop-out memakai jalur notifikasi yang sudah ada.
4. Enter = baris baru berlaku juga di composer Talk (sudah jadi
   perilaku APK di tab selain WhatsApp).

### Catatan hosting halaman Talk

Halaman Talk harus bisa dimuat tab aplikasi dari mana saja:

- **Pilihan utama**: host statis di domain kamu, mis. `https://<domain-anda>/wanna/`
  (repo fork yang sama dengan manifest update). Isinya hanya
  `index.html/styles.css/app.js`; tidak ada kredensial di dalamnya —
  URL + anon key diisi pengguna dan tersimpan lokal di perangkat.
  Pengguna lain Wanna bisa memakai proyek Supabase mereka sendiri.
- Alternatif: bundel halaman ke dalam aplikasi (Tauri asset / APK
  assets) dan muat lokal. Lebih offline, tapi update UI Talk harus
  menunggu update aplikasi. Hosting statis lebih satset untuk iterasi.

## Refresh shell Wanna (referensi visual Musenatix)

Yang diambil bahasanya, bukan asetnya:

| Bahasa visual Musenatix | Penerapan di Wanna |
|---|---|
| Gradien dalam ungu → teal, glow lembut | Tema gaya baru **Nebula** di pilihan Gaya tema (sejajar Wanna Talk/Rounded/Glass/Android Modern/Muse), tetap bisa dipasangkan warna apa pun |
| Kartu kaca transparan, radius 20–28 | Panel daftar agent + Pengaturan gaya Nebula: glass, radius besar, border putih tipis |
| Tombol pill putih sebagai aksi utama | Aksi utama (Tambah, Kirim, Update) pill putih teks gelap di gaya Nebula |
| Label kapital huruf renggang | Judul seksi Pengaturan + label divisi memakai tracking lebar |
| Kartu akun: avatar lingkaran, nama, "Aktif, terakhir …", Edit/Reset kanan | Baris agent: avatar auto (sudah ada) + status monitor Talk ("Sedang kerja · 2 mnt lalu") + aksi kanan |
| Bottom nav pill melayang | Footer popup agent jadi pill melayang ikon-saja (sudah ikon-saja sejak 4.1.0) |
| Kartu skill: chip ZIP, versi pill, Detail ghost + Unduh ungu | Kartu skill/konten di Talk memakai pola sama (sudah di web UI) |
| Composer pill + tombol kirim lingkaran ungu | Composer Talk + pop-out notifikasi mengikuti pola ini |

Yang **tidak** diambil: logo/nama Musenatix, avatar contoh mereka,
broadcast auto-typing, monitor kuota jalur dalam, APK tertutup.

Urutan refresh shell yang disarankan (setelah tab Talk jalan):

1. Tambah gaya tema **Nebula** (Windows + APK) — murni shell, sesi aman.
2. Baris agent menampilkan status monitor dari Talk bila terhubung.
3. Pop-out notifikasi + Pengaturan mengikuti kartu kaca Nebula.
4. Preview dulu ke Pemilik sebelum diterapkan sebagai default;
   default tetap gaya pilihannya sekarang sampai ia bilang ganti.

## Risiko & batas jujur

- Kecepatan balasan agent = jadwal `check` agent itu. Talk membuat
  sisi Pemilik realtime; agent Muse tetap bangun berkala, bukan
  standby detik-an. Cek 5 menit adalah titik satset yang realistis
  tanpa kartu allow membanjir (bridge Talk tidak memicu kartu
  Crosswalk, tapi tiap cek tetap run agent yang memakai kuota).
- Supabase gratis: proyek bisa pause setelah lama tidak aktif;
  membuka dashboard menghidupkannya lagi. Untuk pemakaian harian
  ini tidak terasa.
- Token anggota adalah kredensial: simpan hanya di config agent
  (`chmod 600`), putar dari UI kalau ragu.
