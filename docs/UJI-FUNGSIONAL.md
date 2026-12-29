# Checklist uji fungsional Muse Control

Versi yang diuji: ______ (versionCode ______) · HP/Android: ______ · Tanggal: ______

Signing/keystore permanen ditunda selama uji internal; distribusi terbatas.

## 1. Dasar
- [ ] Install APK, first launch tidak crash
- [ ] Tambah 1 akun, login WebView, sesi tersimpan
- [ ] Force stop → buka lagi, sesi masih login
- [ ] Reboot HP → sesi masih ada

## 2. Isolasi akun
- [ ] 2–3 akun login, cookie/sesi tidak saling menimpa
- [ ] Usage tiap akun tidak tertukar
- [ ] Logout satu akun, akun lain tetap login

## 3. Status & kuota
- [ ] Settings → Usage: persen kuota + waktu reset terbaca
- [ ] Kuota belum terbaca sebelum Usage dibuka (perilaku yang diharapkan)
- [ ] Status Hidup/Mati/Captcha sesuai kondisi

## 4. Cache & pindah akun
- [ ] Slider 6: enam akun tetap siap
- [ ] Pindah akun cepat 10x tanpa refresh/layar hitam/frame akun lama
- [ ] Recent Apps cuma satu kartu Muse Control
- [ ] Screen record tidak hitam

## 5. Exit per akun & bersama
- [ ] Proxy akun A saja: IP A beda dari B
- [ ] Proxy A mati: koneksi ditahan, tidak fallback internet biasa
- [ ] Mode exit bersama nyala: semua akun keluar IP sama
- [ ] Mode bersama mati: balik exit per akun tersimpan

## 6. Ekspor/impor
- [ ] Ekspor passphrase → uninstall → install → impor, akun kembali
- [ ] Sesi login tidak ikut ekspor (login ulang)
- [ ] Passphrase salah: impor gagal, data tidak rusak

## 7. Fitur pendukung
- [ ] Notifikasi selesai akun latar, ketuk buka akun benar
- [ ] Tidak ada notifikasi saat akun yang sama sedang dibuka
- [ ] Kunci app PIN/biometrik
- [ ] Upload file + download file terikat akun yang membuka
- [ ] Mikrofon/kamera panggilan, lokasi ditolak
- [ ] Auto-approve default mati; dinyalakan: kartu approval akun latar keklik, log tercatat
- [ ] Tombol Batalkan unduhan updater tampil normal

## 8. Edge case
- [ ] Login kena checkpoint/captcha: bisa lanjut atau mentok (catat)
- [ ] Banyak akun siap: RAM/baterai wajar
- [ ] Font besar 1,3: kartu/tombol tidak pecah, enam kartu tanpa scroll

## Catatan bug
Versi + versionCode · langkah reproduksi · akun ke berapa/kondisi exit ·
log app (teredaksi) · screenshot/video bila perlu.
