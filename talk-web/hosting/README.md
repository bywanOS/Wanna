# Wanna — paket hosting `https://<domain-anda>/wanna/`

Paket statis siap upload ke domain kamu sendiri. **Tidak ada kredensial di file mana pun** —
config Supabase datang dari browser pengunjung sendiri (localStorage),
diisi lewat form setup atau link setup ber-fragment. Login pemilik +
RLS Supabase tetap yang menjaga ruang; halaman ini hanya UI-nya.

## Isi paket

```
hosting/
├── README.md          <- file ini, JANGAN ikut di-upload
└── wanna/             <- folder ini yang di-upload, utuh
    ├── index.html
    ├── styles.css
    └── app.js
```

Sumbernya `../index.html`, `../styles.css`, `../app.js` (folder induk).
`styles.css` identik dengan induk. `index.html` + `app.js` sama persis
kecuali tambahan khusus hosting:

- `app.js`: bootstrap config dari fragment (lihat bawah) sebelum form
  setup diisi.
- `index.html`: meta `noindex, nofollow` + `referrer: no-referrer`,
  placeholder anon key tanpa awalan JWT, dan teks hint yang tidak lagi
  menunjuk `README.md`/`schema.sql` (file itu tidak ikut ter-upload).

Semua referensi file relatif (`styles.css`, `app.js`), jadi aman di
subpath. Satu-satunya dependensi luar: `@supabase/supabase-js@2` dari
CDN jsDelivr (sama seperti versi induk) — butuh internet saat dibuka.

## Cara upload

Upload folder **`wanna/`** ke **root situs kamu**, sehingga:

| File | URL hasil |
|---|---|
| `wanna/index.html` | `https://<domain-anda>/wanna/` |
| `wanna/styles.css` | `https://<domain-anda>/wanna/styles.css` |
| `wanna/app.js` | `https://<domain-anda>/wanna/app.js` |

Yang **tidak** di-upload: `hosting/README.md` ini, dan dari folder
induk `schema.sql`, `talk.sh`, `config.example`, apalagi
`config.local`. Prasyarat Supabase (proyek, `schema.sql`, user pemilik,
URL + anon key) tetap mengikuti `../README.md` — hosting ini tidak
menggantikan langkah itu.

## Config: fragment atau form, tersimpan di localStorage

Dua cara mengisi koneksi, hasilnya sama — tersimpan di localStorage
browser itu saja (kunci `wanna-talk-config`), per browser/perangkat:

1. **Manual**: buka `https://<domain-anda>/wanna/`, isi Project URL
   + anon public key + nama tampilan → **Simpan koneksi** → login.
2. **Link setup pribadi** (sekali per browser): buka link ber-fragment

   ```
   https://<domain-anda>/wanna/#url=https%3A%2F%2Fxxxx.supabase.co&key=<ANON_PUBLIC_KEY>&name=Pemilik
   ```

   Ganti `xxxx` dengan project ref kamu dan `<ANON_PUBLIC_KEY>` dengan
   anon public key (Project Settings → API). Parameter yang dikenal:
   `url`, `key` (alias `anonKey`), `name` (alias `displayName`);
   parameter yang kosong mempertahankan nilai lama di localStorage.
   Fragment **tidak dikirim ke server hosting**, dan begitu terbaca
   aplikasi langsung menghapusnya dari address bar lalu menyimpan
   config ke localStorage — kunjungan berikutnya cukup buka URL polos
   dan login (sesi login Supabase juga tersimpan di browser).

Aturan link setup:

- Perlakukan sebagai link pribadi: jangan diposting, di-commit, atau
  dibagikan ke agent. Isinya anon key — sendirian tidak bisa membaca
  data karena RLS, tapi tidak ada alasan menyebarkannya.
- Yang boleh di fragment hanya URL + **anon public key** + nama.
  **service_role key dan token anggota jangan pernah** masuk fragment,
  form, atau file hosting.
- Browser/perangkat baru atau mode incognito = localStorage kosong,
  jadi buka link setup sekali lagi di sana (atau isi form manual).
- Reset config di satu browser: buka console di halaman itu, jalankan
  `localStorage.removeItem("wanna-talk-config"); location.reload()`.
  Tombol **Keluar** hanya logout, config koneksi tetap tersimpan.

Meta `noindex` hanya menjauhkan halaman dari mesin pencari, bukan
proteksi akses — proteksinya login pemilik + RLS, sama seperti versi
lokal.

## Update / rollback

- Update: timpa tiga file di `wanna/` root situs dengan versi
  baru dari paket ini, lalu hard-refresh. Config + sesi di localStorage
  tidak ikut terhapus, link setup tidak perlu dibuka ulang.
- Rollback: hapus folder `wanna/` dari root situs. Data ruang di
  Supabase tidak terpengaruh.

## Verifikasi paket ini (2026-12-07)

- `node --check` pada salinan `.mjs` dari `app.js`: sintaks OK.
- Harness Node (stub DOM, import CDN diganti stub): 5 kasus fragment
  lulus — fragment valid tersimpan ke localStorage + hash dibersihkan
  + form terisi; tanpa fragment config lama tetap dipakai; URL tidak
  valid ditolak dan tidak disimpan; fragment bukan-config dibiarkan;
  fragment parsial (`name` saja) merge dengan config lama.
- Scan pola kredensial (`eyJ…` panjang, `sb_secret_`/`sb_publishable_`,
  penugasan `service_role`, `WANNA_TALK_TOKEN=<redacted>` +
  alamat email) di tiga file: bersih. Satu-satunya URL Supabase di file
  adalah placeholder `https://xxxx.supabase.co`.
- Tidak ada referensi path absolut (`href="/…"`, `src="/…"`).
- Belum diuji live di domain tujuan dan belum ada upload yang dilakukan
  dari paket ini — itu langkah berikutnya setelah upload.
