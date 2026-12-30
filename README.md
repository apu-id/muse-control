![Muse Control](docs/banner.png)

# Muse Control

**Banyak akun Muse dalam satu HP — setiap akun terpisah, sesi login tidak tercampur.**

[![Release](https://img.shields.io/github/v/release/apu-id/muse-control?label=release)](https://github.com/apu-id/muse-control/releases/latest)
[![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)](https://github.com/apu-id/muse-control/releases/latest)
[![Status](https://img.shields.io/badge/status-beta-orange)](CHANGELOG.md)

> **Beta, bukan aplikasi resmi Meta** dan tidak berafiliasi dengan Meta.
> Fitur bisa berubah dan belum teruji di semua HP.

## ⬇️ Unduh

**[Unduh APK terbaru dari GitHub Release →](https://github.com/apu-id/muse-control/releases/latest)**

Ambil file `muse-control-<versi>.apk`, izinkan install dari sumber itu bila
Android meminta. Syarat: **Android 10 (API 29) ke atas**. Setiap rilis juga
menyertakan file `.sha256` untuk verifikasi.

## Mulai dalam 3 langkah

1. **Tambah akun** — isi label saja dulu. Proxy boleh kosong.
2. **Buka akun, login** seperti biasa di halaman Muse.
3. **Lihat kartunya** — status sesi, sisa kuota, dan jalur internet akun itu
   tampil di kartu. Tombol **Buka Usage** membuka Settings → Usage supaya
   kuota terbaca.

## Fitur utama

- **Akun terisolasi** — tiap akun berjalan di proses dan penyimpanan
  terpisah; cookie/sesi tidak tercampur antar-akun.
- **Status + kuota per akun** — sesi hidup/mati, persen kuota terpakai/sisa
  dan waktu reset dari halaman Usage akun itu sendiri. Kalau belum terbaca,
  kartu bilang belum terbaca — angka tidak dikarang.
- **Avatar mengikuti state Muse** — idle, working, making something, dan
  state resmi lainnya, format animasi/video aslinya.
- **Pindah akun tanpa muat ulang** — halaman akun yang masih hidup tampil
  apa adanya; slider Pengaturan mengatur berapa akun yang tetap siap
  (makin banyak makin makan RAM/baterai).
- **Upload, download, mikrofon & kamera** untuk panggilan di dalam akun,
  terikat akun yang membuka.
- **Beri tahu saat selesai** — akun yang bekerja di latar memberi notifikasi
  lokal saat selesai; ketuk notifikasinya membuka akun itu. Bukan push:
  hanya jalan selama app/proses akunnya masih hidup.
- **Jalur internet per akun (opsional)** — proxy/WSS sendiri per akun;
  kalau jalurnya gagal, koneksi ditahan dan **tidak dialihkan ke internet
  biasa**.
- **Ekspor/impor terenkripsi** passphrase, backup harian, kunci aplikasi
  (biometrik/PIN), update dari dalam app dengan verifikasi SHA-256.
- **Log teredaksi** — password/cookie/token/OTP disamarkan otomatis.

## Privasi

Data akun, sesi login, kuota, avatar, dan log tersimpan **lokal di HP**,
terpisah per akun, dan tidak dikirim ke server pembuat app. Proxy yang kamu
isi sendiri akan melihat lalu lintas akun tersebut — pakai yang kamu
percaya. Ekspor terenkripsi passphrase; ekspor tidak memuat cookie/sesi
login. Jangan pernah membagikan password, cookie, atau token ke siapa pun,
termasuk di issue repo ini.

## Keterbatasan jujur (v0.7.0.0.19-beta)

- Halaman Muse, login, checkpoint, dan captcha di dalam WebView di luar
  kendali app; login bisa kena checkpoint seperti browser biasa.
- Kuota hanya terbaca sesudah halaman Settings → Usage akun itu dibuka.
- Status sesi dibaca dari halaman; tidak ada cek massal.
- APK rilis **masih ditandatangani debug keystore** dari GitHub
  Actions selama secret keystore permanen belum diisi pemilik repo
  (lihat Signing rilis). Nanti saat signature berganti ke permanen,
  APK baru tidak bisa menimpa yang lama — ekspor dulu, uninstall
  sekali, lalu install baru.
- Auto-approve mati secara bawaan; pahami risikonya sebelum menyalakan.

## Proxy (opsional)

Kebanyakan orang tidak perlu ini. Proxy hanya untuk akun yang memang harus
keluar lewat jalur/negara tertentu. Tentukan sebelum login pertama dan jaga
tetap konsisten; ganti jalur di tengah jalan bisa memicu checkpoint.

- Atur (⚙) di kartu → isi **Proxy baru** → Simpan. Kosong = tetap,
  `-` = tanpa proxy. Ada proxy cadangan dan saklar **Blokir kalau proxy
  gagal**; akun berproxy tidak pernah jatuh ke IP langsung.
- Format: `wss://host/ws?k=token`, `socks5://user:pass@host:port`, atau
  `http://host:port`. Token disimpan terenkripsi di HP.
- **Mode exit bersama** (Pengaturan → Jalur internet bersama): satu exit
  utama+cadangan dipakai semua akun, meng-override exit per akun selama
  nyala. Matikan = balik ke exit per akun yang tersimpan. Exit bersama
  mati = semua akun ditahan, tidak jatuh ke internet biasa.
- **Tes jalur** di kartu mengecek negara/kota jalur keluar akun itu tanpa
  login atau mengirim apa pun.

Impor cookie dari PC juga bisa (Atur → Impor cookie, format Netscape,
hanya domain Muse/Meta/Facebook) — file cookie setara password, hapus
sesudah dipakai.

## Build sendiri

Push ke GitHub → tab **Actions** → unduh artifact `muse-control-apk`.
Rilis dibuat workflow saat tag `v*` di-push: APK + `.sha256` naik ke
GitHub Release otomatis. Lokal: JDK 17 + Gradle 8.11.1,
`gradle testReleaseUnitTest assembleRelease`.

### Signing rilis (keystore permanen)

Workflow rilis menandatangani APK dengan keystore permanen dari GitHub
Secrets **kalau secret-nya sudah diisi**. Selama secret kosong,
workflow rilis tetap jalan dengan **debug keystore + warning**
(belum gagal/exit 1 — disengaja sampai keystore permanen siap).
Build biasa (termasuk fork/PR) sama: debug keystore + warning.
Tag rilis wajib sama persis dengan `versionName` (`v<versionName>`),
kalau beda workflow rilis gagal sebelum build.

Pemilik repo menyiapkan sekali:

1. Buat keystore (JDK 17, di komputer sendiri — jangan commit file ini):

   ```sh
   keytool -genkeypair -v -keystore musecontrol.jks -alias musecontrol \
     -keyalg RSA -keysize 2048 -validity 10000
   ```

   Pakai password kuat yang sama untuk store dan key (workflow memakai
   satu password untuk keduanya). Jangan pakai password contoh dari
   internet/dokumentasi mana pun.
2. Encode base64: `base64 -w0 musecontrol.jks` (macOS: `base64 -i musecontrol.jks`).
3. Di GitHub repo → Settings → Secrets and variables → Actions, isi:
   `KEYSTORE_B64` = hasil base64, `KEYSTORE_PASS` = password keystore.
4. Simpan backup `musecontrol.jks` + password-nya di tempat aman
   (password manager / penyimpanan terenkripsi). Hilang = tidak bisa
   update APK yang sudah terpasang, selamanya.

Catatan migrasi: rilis pertama bertanda keystore permanen tidak bisa
menimpa APK lama bertanda debug. Pengguna ekspor dulu dari dalam app,
uninstall sekali, install APK baru, lalu impor lagi.

## Dokumentasi internal

Catatan riset, pengujian, dan riwayat pengembangan ada di [`docs/`](docs/);
riwayat versi di [`CHANGELOG.md`](CHANGELOG.md). Kontribusi:
[`CONTRIBUTING.md`](CONTRIBUTING.md) · Keamanan: [`SECURITY.md`](SECURITY.md).

## Lisensi

[MIT](LICENSE) — bebas dipakai, dimodifikasi, dan disebarluaskan,
asal pemberitahuan copyright tetap dicantumkan.

---

Dibangun bareng Muse · muse.ai
