# Draft fitur — App Multi-Akun Muse versi kita
27 Des 2026 · draft, belum build · nunggu verdict Regsi

## Kenapa bikin sendiri
Musenatix Free (id.fnatyx.musemulti.free): slot 15, broadcast, Muse Talk,
API key lokal. Kekurangan buat kita: sesi login dipegang app orang, nggak ada
proxy JP per akun, nggak nyambung hub, slot dibatasi, versi Pro berbayar.
Kita sudah punya: Muse Deck HP (MUSE-0..5 login exit JP), hub PC, exit JP,
auto-approver, Space Muse Deck 79 baris. App kita = gabungan itu dalam
satu APK milik sendiri, gratis selamanya, tanpa server pihak ketiga.

## MVP (v0.1) — yang pertama dibangun
1. Slot akun tak terbatas, WebView terisolasi per akun (cookie/storage pisah
   total, sesi nggak kecampur). Login OTP di dalam app.
2. Dashboard akun: avatar, nama Muse, email, status sesi (hidup/401/captcha),
   badge unread.
3. Kuota per akun: sisa token mingguan + invite, bar 80/90/95%, reset time.
   Ambil dari API Hatch sesi akun itu sendiri.
4. Proxy per akun: SOCKS5/HTTP + WireGuard, default exit JP, fail-closed
   (proxy mati = akun nggak jalan, jangan bocor IP asli). Cek colo NRT.
5. Broadcast: satu pesan ke akun terpilih sekaligus.
6. Auto-approve per akun (toggle, default mati): kartu approval di-approve
   otomatis, log-nya kelihatan.
7. Backup/restore terenkripsi (sesi + setting), ekspor/impor file.
8. Bahasa Indonesia, tema gelap/terang, grid/list.

## v0.2 — sesudah MVP terbukti di HP
9. Muse Talk: ruang chat antar akun (divisi), kirim tugas ke akun tertentu.
10. Sinkron hub: status MUSE-0..5 + farm, kirim task spesifik per akun,
    hasil balik ke app. (MUSE-1/2 tetap nolak relay blanket — task spesifik.)
11. Monitor: grafik pemakaian per akun, riwayat sesi, alert kuota 80/90/95%
    sekali per ambang (aturan yang sudah jalan).
12. API key vault lokal terenkripsi (ElevenLabs, Gemini, dll) — opsional,
    cuma kalau memang kepakai.
13. Shortcut per akun di home screen, smart switch (lompat ke akun kuota
    paling lega / video-ok).
14. Penanda akun: utama/farm/video-ok/region-locked, filter + urutan bebas.

## Yang sengaja TIDAK ada
- Server/aktivasi pihak ketiga, kode aktivasi, versi Pro berbayar.
- Farm massal / auto-referral / auto-daftar akun (ditolak, risiko ban).
- Cookie plaintext, telemetri, iklan.
- Login medsos di dalam app selain muse.ai.

## Teknis
- Kotlin native, WebView per akun proses terpisah, build APK di VM,
  install ke HP tanpa sentuh layar (root), backup sebelum update.
- Sesi disimpan terenkripsi Android Keystore, bukan file plaintext.
- Uji: login 1 akun dulu (bukan utama), cek kuota tampil benar, proxy JP
  colo NRT, baru tambah MUSE-0..5. Yang sudah jalan (Muse Deck HP)
  nggak disentuh sampai app kita terbukti.

## Keputusan yang butuh Regsi
- Nama app + package id.
- MVP segini cukup, atau ada fitur Musenatix yang wajib ikut?
- Akun pertama buat tes: farm atau langsung MUSE-0..5?
