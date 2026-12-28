# Muse Control

Aplikasi Android untuk mengelola beberapa akun Muse (muse.ai) dalam satu HP.
Setiap akun berjalan di slot/proses terpisah, jadi sesi login tidak tercampur.

## Fitur
- Tambah/hapus akun, grup, pencarian, pin, urutan, edit label
- Proxy per akun (SOCKS5/HTTP), fail-closed: proxy mati = halaman tidak dimuat
- Status sesi (Hidup/Mati/Captcha) dari halaman akun
- Impor cookie, ekspor/impor terenkripsi passphrase, backup harian
- Kunci aplikasi (biometrik/PIN), kuota manual dengan peringatan reset
- Log control: panel log per akun/global, filter level, salin/bagikan/ekspor/hapus,
  dengan redaksi password/cookie/token/OTP

## Cara pakai
1. Install APK (lihat Build di bawah).
2. Tambah akun: isi label, grup (opsional), dan proxy bila perlu
   (`socks5://user:pass@host:port` atau `http://host:port`).
   Tentukan proxy sebelum login pertama dan jaga tetap konsisten.
3. Buka akun, login seperti biasa. Login Meta di WebView belum teruji penuh;
   kalau kena checkpoint, berhenti, jangan coba berulang-ulang.
4. Cek log lewat tombol **Log** di layar utama, atau **Atur > Lihat log** per akun.
5. Ekspor akun secara berkala (Atur > Ekspor) sebagai cadangan.
   Ekspor tidak memuat cookie/sesi login.

## Impor cookie dari PC
1. Ekspor cookie format Netscape (`cookies.txt`) dari browser akun itu.
2. Pindahkan ke HP, pilih **Atur > Impor cookie**, lalu buka akunnya.
3. Hapus file `cookies.txt` di PC dan HP: isinya setara password.
Hanya domain muse.ai, meta.com, dan facebook.com yang diterima.

## Build dan install
Push ke GitHub, buka tab Actions, unduh artifact `muse-control-apk`, install APK-nya.
Tanda tangan memakai debug keystore dari cache Actions; kalau kunci berganti,
APK baru tidak bisa menimpa yang lama. **Ekspor dulu sebelum uninstall.**

## Keterbatasan
- Proxy akun belum bisa diedit (hapus lalu tambah lagi, sesi ikut hilang).
- Status sesi tebakan dari halaman; tidak ada cek massal.
- Kuota manual, bukan dari API Muse.
- Auto-approve mati secara bawaan; jangan nyalakan di akun yang terhubung
  email/MCP, dan pahami risikonya sebelum memakai.
- Upload/download file, izin mikrofon/kamera, dan FLAG_SECURE belum ada.

## Keamanan
Jangan commit password, cookie, token, atau kredensial proxy ke repo ini.
Log aplikasi meredaksi rahasia, tapi periksa file ekspor log sebelum membagikannya.

## Edit proxy
Atur > isi "Proxy baru" > Simpan. Kosong = tetap, "-" = tanpa proxy. Akun dan sesi login tidak dihapus; halaman akun dimulai ulang saat dibuka lagi.

## Proxy cadangan
Atur > isi "Proxy cadangan baru" > Simpan ("-" menghapus). Butuh proxy utama. Cadangan dipakai hanya jika proxy utama
gagal uji ke ipinfo.io:443. Setelah pindah, tetap di cadangan sampai halaman akun dimulai ulang. Kalau keduanya mati,
koneksi ditolak; tidak pernah langsung. Ekspor/backup memuat kedua proxy hanya di dalam file terenkripsi.

## Tolak jika exit gagal
Atur > nyalakan saklar > Simpan. Default mati. Saat menyala: hanya proxy utama, halaman ditutup jika proxy gagal, akun tanpa proxy ditolak. Saat mati, akun berproxy tetap tidak pernah langsung.
