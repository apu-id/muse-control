# Muse Control (id.apu.musecontrol)

## Build dan install
Push ke GitHub, buka tab Actions, unduh artifact `muse-control-apk`, lalu install APK-nya.
Tanda tangan memakai debug keystore yang disimpan di cache Actions (`debug-keystore-v1`). Cache bisa kedaluwarsa;
kalau kunci berganti, APK baru tidak bisa menimpa yang lama. **Ekspor dulu sebelum uninstall.**
Ganti keystore permanen: tambahkan `signingConfigs` di `app/build.gradle.kts`, isi dari GitHub Secrets.

## Proxy
Saat menambah akun isi `socks5://user:pass@host:port` atau `http://...`. Proxy mati berarti halaman tidak dimuat.
WebRTC diblokir pada akun berproxy.

## Impor cookie dari PC
1. Ekspor cookie dari container Firefox akun itu dalam format Netscape (`cookies.txt`), lewat ekstensi ekspor cookie yang kamu percaya.
2. Pindahkan ke HP (Tailscale atau kabel), pilih **Atur > Impor cookie**, lalu buka akunnya.
3. Hapus file `cookies.txt` di PC dan HP: isinya setara password.

Hanya domain muse.ai, meta.com, dan facebook.com yang diterima. Meta bisa menolak sesi yang pindah perangkat/IP.

## Keterbatasan
- Urutan memakai tombol Naik/Turun, bukan drag. Proxy akun belum bisa diedit (hapus lalu tambah lagi).
- Status sesi adalah tebakan dari halaman; cek massal tidak ada.
- Backup harian menimpa satu file; waktunya ditentukan Android (HyperOS bisa menunda).
- Ekspor/backup tidak memuat cookie atau sesi.
- Kunci aplikasi memakai PIN/biometrik HP dan tidak melindungi jendela akun di Recents.
- Aplikasi lain di HP secara teori bisa memakai port proxy lokal.
- Upload/download file, izin mikrofon/kamera, dan FLAG_SECURE belum ada.
