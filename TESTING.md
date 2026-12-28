# Tes manual (pakai akun uji dulu)

## Tahap 1 (belum dites)
- [ ] Login Meta di WebView berhasil; tutup aplikasi, buka lagi, masih login.
- [ ] Isolasi: login akun A dan B yang berbeda, pindah bolak-balik; identitas tidak tertukar.
- [ ] Buka 7 akun, kembali ke akun pertama: reload tapi tetap login.
- [ ] Proxy Jepang: tampil `exit: JP`; situs cek IP/fitur video sesuai Jepang.
- [ ] Proxy salah port: muncul "Proxy mati", halaman tidak dimuat.
- [ ] Matikan proxy saat halaman terbuka lalu reload: gagal, tidak pindah ke IP asli (cek log server proxy).

## Tahap 2 (belum dites)
- [ ] Status Hidup setelah login, Mati setelah logout.
- [ ] Ekspor, uninstall, install, impor: akun dan proxy kembali. Passphrase salah ditolak.
- [ ] Kunci aplikasi: tinggalkan lebih dari 1 menit, diminta buka kunci.
- [ ] Kuota dan tanggal reset lampau menampilkan peringatan.
- [ ] Auto-approve pada tugas yang tidak berbahaya: tercatat di log; saklar global mati menghentikannya.
- [ ] Kartu berisi "hapus"/"kirim" tidak di-approve.

## Tahap 3
- [ ] Update dari 0.2 tanpa uninstall; daftar akun tetap ada.
- [ ] Impor cookie akun uji: jumlah dilaporkan, akun terbuka dalam keadaan login.
- [ ] File acak ditolak sebagai cookie.
- [ ] Pin, Naik/Turun, grup, dan pencarian benar setelah aplikasi dibuka ulang.
- [ ] Backup harian: setelah sekitar 1 hari status berhasil, dan file bisa diimpor.

## Log (0.5)
- [ ] Buka akun: muncul log slot dan halaman. Proxy port salah: muncul ERROR proxy.
- [ ] Filter per akun dan per level benar.
- [ ] Salin, Bagikan, Ekspor menghasilkan isi yang sama dengan filter.
- [ ] Hapus per akun tidak menghapus log akun lain.
- [ ] Periksa file ekspor: tidak ada password, cookie, token, OTP, atau URL lengkap.

## 0.5.4
- [ ] Ganti proxy MUSE-1 (port sama benar), buka: tetap login, exit JP.
- [ ] Isi port salah, buka (juga lewat Recents): halaman tidak dimuat. Kembalikan port benar: tetap login.
- [ ] Halaman login dan halaman OTP: status "Mati", bukan "Hidup".
- [ ] Setelah login: status berubah jadi "Hidup" dalam sekitar 10 detik.

## Failover (0.5.5)
- [ ] Utama port salah, cadangan benar: halaman terbuka, kartu "(cadangan)", log mencatat perpindahan.
- [ ] Matikan proxy utama saat halaman terbuka, lalu reload: pindah ke cadangan, tetap login.
- [ ] Keduanya salah: halaman tidak dimuat.
- [ ] Dua proxy mati saat halaman terbuka: reload gagal, tidak ada koneksi langsung.
- [ ] Log dan file ekspor log tidak memuat user atau password proxy.

## Mode ketat (0.5.6)
- [ ] Saklar mati secara default.
- [ ] Nyala + port salah: tulisan "Diblokir", tidak ada halaman; log ERROR tanpa user/password.
- [ ] Nyala, matikan proxy saat halaman terbuka: dalam sekitar 1 menit halaman hilang. "Coba lagi" gagal selama proxy mati, berhasil setelah hidup.
- [ ] Nyala + proxy cadangan hidup + utama mati: tetap diblokir.
- [ ] Nyala + akun tanpa proxy: diblokir.
- [ ] PCAPdroid (filter Muse Control) saat proxy mati: tidak ada koneksi ke alamat luar.

## Poles (0.6.0)
- [ ] Transisi Log dan panel Tambah/Pengaturan mulus; kunci aplikasi tetap muncul.
- [ ] Skeleton tampil saat cek proxy, hilang saat halaman dimuat, gagal, atau diblokir.
- [ ] Bilah progres dan tombol muat ulang bekerja, termasuk setelah "Coba lagi".
- [ ] Filter Hidup/Mati/Captcha, "Terakhir dibuka", dan "Hapus filter" benar; pin tetap di atas.
- [ ] Haptik terasa ringan. Daftar 80 akun tetap lancar digulir.
- [ ] Ulang tes mode ketat: port salah tetap "Diblokir".

## 0.6.1-beta WSS
- [ ] Proxy akun wss://host/ws?k=token benar: exit sesuai negara server, login tetap.
- [ ] Token salah/port salah + Tolak jika exit gagal ON: halaman diblokir, tidak direct.
- [ ] Matikan server WS tengah sesi: request gagal, halaman tertutup (mode ketat).
- [ ] Log ekspor tidak memuat token (?k=***).
