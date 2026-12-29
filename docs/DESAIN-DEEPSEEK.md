# Desain app dari DeepSeek (29 Des 2026, draft — belum diterapkan)

Prinsip: Material You dinamis terang/gelap, status teks tanpa dot hijau,
6 akun bukan patokan — enak 1–24 akun.

- Warna peran: surface, surfaceContainerLow kartu, primary Online,
  tertiary Siap, errorContainer kartu proxy gagal (beda jelas dari Offline).
- Spasi 8dp, margin layar 16dp, kartu radius 12dp.
- Mode Nyaman: kartu min 72dp, avatar 40dp. Mode Padat: 56dp, avatar 32dp,
  11–12 akun per layar. Pilihan Nyaman/Padat segmented, bukan otomatis.
- Header: judul + "N siap · M latar", tambah akun, cari, segmented
  Nyaman/Padat, setujui otomatis, perbarui.
- Daftar LazyColumn key=id + contentType, grup stickyHeader buram,
  pin jadi seksi "Disematkan" di atas, cari label+grup.
- Kartu: avatar inisial, label, status teks + jam, kuota % + reset,
  proxy gagal = latar errorContainer + "Proxy gagal — keluar ditahan".
- Kode Compose lengkap (Theme, AccountCard, Header, AccountList, Screen)
  ada di chat DeepSeek 29 Des 2026; kekurangan: slider akun siap belum
  ada (diganti segmented + hitungan siap/latar), import remember/Icons
  belum lengkap di potongan header/daftar.
- Alasan: teks status lebih cepat dipindai daripada titik warna di daftar
  padat; LazyColumn hanya menggambar yang terlihat; header grup buram
  agar teks tidak tembus saat scroll; pin terpisah agar selalu di atas.

Status: menunggu verdict sebelum UI diganti. UI sekarang tidak diubah
oleh dokumen ini.

Final DeepSeek 29 Des 14:02: ReadySlider 0-24 + peringatan RAM/baterai di 10/16 akun, import lengkap, peta integrasi MainActivity, persistensi Nyaman/Padat. Catatan pasang: callback auto-approve di contoh DeepSeek tidak cocok tipe, DataStore belum jadi dependensi app — integrasi bertahap, jangan tempel mentah.
