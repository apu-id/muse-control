# Checklist satu halaman (per rilis)
Catat: model HP, Android, versi app, font, terang/gelap/grayscale.
- [ ] 0/1/6 akun utuh tanpa scroll berlebih; kartu 88–112dp font 1,0/1,3.
- [ ] Sentuh min 48dp, kontras 4,5:1, CTA/status/kuota tidak kepotong.
- [ ] Alias panjang elipsis; status+jam+exit+kuota persen tetap utuh.
- [ ] Filter/cari: hasil kosong + Reset; jumlah hasil diumumkan TalkBack;
      fokus pindah ke kartu pertama bila kartu fokus terfilter.
- [ ] Fade kartu 180ms, kartu hantu tidak bisa dipencet; kurangi gerak
      seketika; update kuota/exit tidak animasi kedua.
- [ ] TalkBack satu putaran: tambah → buka → cek video → Pengaturan →
      hapus (batal); label ber-nama akun, fokus dialog balik pemicu,
      polling diam, cuma perubahan diminta yang diumumkan.
- [ ] Slider Hidup: nilai+satuan terbaca, korban/sematan/cap jelas,
      sematan penuh ada Naikkan cap/Lepas terlama sekali ketuk,
      hemat baterai sistem label cap otomatis jujur.
- [ ] Pindah akun: tap langsung tanpa stagger; skeleton nama+avatar+
      status terakhir; timeout bedakan exit/jaringan/sesi, retry maks 2,
      Batal sebut + kembali akun sebelumnya utuh.
- [ ] Identitas: pindah A/B 5x avatar/kuota/status tidak ketukar;
      logout/login ulang cache lama hilang; slot beda akun ditolak.
- [ ] Cache basi: kuota >24j/avatar >7 hari berlabel lama + umur.
- [ ] Rotasi/process death: daftar/filter/pengaturan pulih, slot akun
      sama pulih, rotasi background tidak relayout/kedip.
- [ ] Wallpaper ekstrem + gelap + grayscale: status beda simbol+teks.
- [ ] Pola dibekukan kartu/chip/switch/dialog; komponen baru = uji baru.

- [ ] Loop9 retry: hitung mundur terbaca, Berhenti/Batal 48dp selalu aktif selama backoff, timeout sebab beda sesudah pulih diumumkan sekali.
- [ ] Loop10 countdown: angka 12→09 lebar sama tombol/kartu diam, TalkBack tidak umumkan tiap detik, Coba sekarang/Batal/Tunda 48dp selama countdown.
