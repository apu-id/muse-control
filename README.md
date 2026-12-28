# Muse Control

Aplikasi Android untuk mengelola beberapa akun Muse (muse.ai) dalam satu HP.
Setiap akun berjalan di slot/proses terpisah, jadi sesi login tidak tercampur.

**Status: beta.** Bukan aplikasi resmi Meta dan tidak berafiliasi dengan Meta.
Fitur bisa berubah, sebagian belum teruji di semua HP.

## Unduh APK

APK siap install ada di halaman Release:
https://github.com/apute098/muse-multi/releases

Unduh `muse-control-<versi>.apk` terbaru, izinkan install dari sumber itu
bila Android meminta, lalu buka app-nya. Syarat: Android 10 (API 29) ke atas.

## Mulai dalam 3 langkah

1. **Tambah akun** — isi label saja dulu. Proxy kosong tidak apa-apa.
2. **Buka akun, login** seperti biasa. Login Meta di WebView belum teruji
   penuh; kalau kena checkpoint, berhenti, jangan coba berulang-ulang.
3. **Cek kartu akun** — status sesi + jam verifikasi, quota, dan exit jalur
   tampil di kartu. Tombol **Buka Usage** membuka Settings → Usage akun itu
   supaya quota terbaca.

## Fitur

- Tambah/hapus akun, grup, pencarian, pin, urutan, edit label
- Status sesi (Hidup/Mati/Captcha) + jam verifikasi terakhir
- Kuota per akun dari halaman Settings → Usage akun itu sendiri: persen
  terpakai/sisa, reset, dan tier yang terbaca labelnya. Token tidak
  dikarang; kalau belum terbaca, kartu bilang belum terbaca, bukan angka
  tebakan. Kuota manual hanya fallback berlabel.
- Cek video per akun/bulk kecil: cek ketersediaan, bukan janji unlock.
  Hasil akhir tercatat di kartu, bisa dibatalkan, antrean macet
  difinalisasi tanpa kirim ulang.
- Avatar akun mengikuti format aslinya (animasi/video/statis); animasi
  hanya jalan di kartu yang terlihat.
- Impor cookie, ekspor/impor terenkripsi passphrase, backup harian.
  Ekspor ikut membawa cache quota, hasil cek video terakhir, dan avatar.
  Ekspor tidak memuat cookie/sesi login; impor minta konfirmasi sebelum
  menimpa akun yang sama dan tidak menimpa sesi login yang sudah ada.
- Kunci aplikasi (biometrik/PIN), update dari app dengan anti-downgrade
  dan verifikasi SHA-256 bila rilis menyediakannya.
- Log control per akun/global, filter level, salin/bagikan/ekspor/hapus,
  dengan redaksi password/cookie/token/OTP. Log dibatasi ukurannya.

## Proxy (opsional, lanjutan)

Kebanyakan orang tidak perlu ini. Proxy hanya untuk akun yang memang harus
keluar lewat jalur/negara tertentu. Tentukan proxy sebelum login pertama
dan jaga tetap konsisten; ganti jalur di tengah jalan bisa memicu
checkpoint.

- **Edit proxy:** Atur (⚙) > isi "Proxy baru" > Simpan. Kosong = tetap,
  "-" = tanpa proxy. Akun dan sesi login tidak dihapus; halaman akun
  dimulai ulang saat dibuka lagi.
- **Proxy cadangan:** Atur > isi "Proxy cadangan baru" > Simpan
  ("-" menghapus). Butuh proxy utama. Cadangan dipakai hanya jika proxy
  utama gagal; kalau keduanya mati, koneksi ditolak, tidak pernah
  langsung pakai IP asli.
- **Blokir kalau proxy gagal**:
  Atur > nyalakan saklar > Simpan. Default mati. Saat menyala hanya proxy
  utama yang dipakai, halaman diblokir jika proxy gagal, dan akun tanpa
  proxy ditolak. Saat mati pun akun berproxy tidak pernah jatuh ke IP
  langsung.
- **Tes proxy** di kartu mengecek exit negara/kota lewat proxy akun itu
  tanpa login atau mengirim apa pun.

Detail teknis WSS: proxy bisa berupa `wss://host/ws?k=token`,
`socks5://user:pass@host:port`, atau `http://host:port`. WSS tanam di app
(tanpa Termux): frame teks pertama `host:port` tujuan, frame biner
sesudahnya data TCP; server harus protokol yang sama. Token WSS disimpan
terenkripsi di HP, jangan commit ke repo. Gagal upgrade/token salah =
koneksi ditolak, tidak jatuh ke IP langsung.

## Impor cookie dari PC

1. Ekspor cookie format Netscape (`cookies.txt`) dari browser akun itu.
2. Pindahkan ke HP, pilih **Atur > Impor cookie**, lalu buka akunnya.
3. Hapus file `cookies.txt` di PC dan HP: isinya setara password.

Hanya domain muse.ai, meta.com, dan facebook.com yang diterima.

## Update dari app

App mengecek GitHub Release terbaru saat dibuka; kalau ada versi baru,
kartu update + changelog muncul. Ketuk **Unduh & install**, izinkan
install dari Muse Control bila diminta, lalu konfirmasi installer
Android. Cek manual: **Pengaturan > Cek update**. Rilis lebih tua/sama
ditolak (anti-downgrade). Bila rilis punya asset `.sha256`, verifikasi
hash wajib; tidak cocok/gagal diambil = update berhenti.

## Privasi

Data akun, sesi login, quota, avatar, dan log tersimpan lokal di HP ini,
terpisah per akun. App tidak mengirim data itu ke server pembuat app.
Proxy yang kamu isi melihat lalu lintas akun tersebut, jadi pakai proxy
yang kamu percaya. Ekspor terenkripsi passphrase; jaga file dan
passphrase-nya. Jangan commit password, cookie, token, atau kredensial
proxy ke repo ini. Log meredaksi rahasia, tapi periksa file ekspor log
sebelum membagikannya.

## Keterbatasan

- Status sesi tebakan dari halaman; tidak ada cek massal.
- Kuota hanya terbaca sesudah halaman Settings → Usage akun itu dibuka.
- Auto-approve mati secara bawaan; jangan nyalakan di akun yang
  terhubung email/MCP, dan pahami risikonya sebelum memakai.
- Upload/download file, izin mikrofon/kamera, dan FLAG_SECURE belum ada.
- Tanda tangan APK masih debug keystore dari cache Actions; kalau kunci
  berganti, APK baru tidak bisa menimpa yang lama. **Ekspor dulu sebelum
  uninstall.** PR sebelum stable: signing key permanen sebagai secret
  Actions (keystore/secret tidak boleh masuk repo).

## Build sendiri

Push ke GitHub, buka tab Actions, unduh artifact `muse-control-apk`.
Rilis dibuat workflow saat tag `v*` di-push.

## Screenshot

Belum ada screenshot resmi di README ini.

## Lisensi

Belum ada file lisensi di repo ini; anggap semua hak dilindungi sampai
lisensi ditambahkan.

## Cache akun Hidup/Ditangguhkan

Hidup = halaman siap tanpa muat ulang; Ditangguhkan = sesi tetap,
buka lagi memuat ulang. Slider Pengaturan mengatur maks akun Hidup
(cap keras, ikut RAM perangkat). Sematan favorit anti Ditangguhkan
di dalam cap; sematan penuh/melebihi cap ditolak/dilabeli terang,
cap tidak dilanggar diam-diam. Turun cap minta konfirmasi urutan
akun yang Ditangguhkan; Urungkan hanya membalik cap, halaman yang
sudah Ditangguhkan tidak hidup lagi otomatis. Tap akun selalu prioritas
pertama (stagger hanya antrian bulk). Hemat baterai sistem menurunkan cap
otomatis dengan label jujur; pilihan slidermu tidak ditimpa. Cap naik menunggu stabil terukur beberapa detik + margin PSS positif (turun seketika). Retry gagal terjadwal menampilkan hitung mundur; selalu bisa Coba sekarang, Batal, atau Tunda tanpa tekanan waktu. Cache avatar/
kuota terkunci identitas akun dan dibuang saat logout/login ulang/impor
cookie, jadi tidak ketukar antar-akun; kuota lewat 24 jam dan avatar lewat
7 hari dilabeli lama.

## Batas WebView/checkpoint

Halaman muse.ai, login, checkpoint, dan captcha di dalam WebView
di luar kendali app. Yang dijamin app: chrome/bar akun berlabel,
jalan keluar ‹ Akun selalu ada, loading diumumkan, timeout memuat
menampilkan Coba lagi/Batal pindah, dan status hasil tampil sebagai
teks menetap yang bisa dibaca ulang (bukan cuma getar/toast).
Pola kartu/chip/switch/dialog dibekukan; komponen baru wajib uji baru.
