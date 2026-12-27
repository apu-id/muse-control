# RESEARCH — App Multi-Akun Muse versi kita
27 Des 2026 · swarm 6 jalur · belum build, nunggu verdict Regsi + konsultasi Claude
Draft fitur: DRAFT-FITUR.md · Repo: apute098/muse-multi (privat, lagi dibuat)

## Rekomendasi arsitektur (satu kalimat)
Kotlin native satu proses, AndroidX WebKit **Multi-Profile** per akun,
**satu akun aktif** dengan proxy fail-closed per akun, vault sesi terenkripsi
Keystore, build GitHub Actions gratis. Semua fitur kompetitor yang dipaywall
kita gratiskan.

## Temuan per jalur

### 1. WebView multi-profil
- **AndroidX WebKit Multi-Profile** (`ProfileStore.getOrCreateProfile`,
  `WebViewCompat.setProfile`): slot dinamis tak terbatas, cookie/storage/
  IndexedDB/service worker terisolasi per profile, satu proses, APK kecil.
  Syarat: System WebView HP melaporkan `WebViewFeature.MULTI_PROFILE` —
  dicek runtime saat startup, tidak bisa ditebak dari versi Android.
  **Uji gate ini di HP Regsi sebelum bangun UI penuh.** Gagal gate = layar
  error jujur, jangan fallback diam-diam ke profile bersama (akun ketuker).
- Slot tak terbatas ≠ WebView hidup tak terbatas: 1 aktif + cache LRU 2–3,
  sisanya destroy; sesi persisten di profile.
- Hapus slot pola tombstone (deleteProfile gagal kalau profile sudah
  ter-load; hapus saat cold start berikutnya).
- Ditolak: proses per akun (manifest statis, RAM berat), Custom Tabs
  (cookie nyampur Chrome), tukar cookie manual (bocor/race).
- Plan B: GeckoView contextId (APK +50–100MB, API besar) hanya kalau
  Multi-Profile tidak ada di HP target.

### 2. Proxy per akun
- `ProxyController` itu **global per proses**, bukan per WebView. Konsekuensi:
  satu akun aktif pada satu waktu (ganti akun = ganti proxy), atau
  multi-proses pool terbatas kalau simultan wajib.
- MVP: forwarder lokal `127.0.0.1:18081+N` per akun (upstream SOCKS5-auth /
  WireGuard-netstack exit JP) → ProxyController satu rule ke forwarder itu.
  Format ProxyConfig tidak mendukung username/password, makanya forwarder.
- **Fail-closed**: satu rule saja, tanpa addDirect/bypass; ganti akun =
  hancurkan WebView → setProxyOverride → tunggu listener → gate
  cloudflare trace `loc=JP` + colo allowlist (NRT) di WebView tersembunyi →
  baru load muse.ai. Proxy mati = load gagal, bukan bocor IP asli.
- Hindari VpnService: satu slot VPN per profile, bentrok Tailscale, tetap
  tidak bisa beda exit per akun simultan.
- Wajib tes kill-proxy di HP nyata sebelum rilis.

### 3. API Muse/Hatch — koreksi penting buat draft
- Terbukti bisa dari sesi akun: identitas, unread total/per chat, daftar
  sesi, approval pending + decide (auto-approve polling, pola yang sudah
  jalan di VM), lewat tunnel Noise ke VM akun itu. Port ke Kotlin: Noise XX
  + protobuf, satu koneksi serial per akun, cookie dari WebView profile.
- **Kuota/token mingguan: TIDAK ada endpoint.** 457 route hasil ekstraksi,
  tidak ada usage/quota. MuseDeck pun menolak menampilkan kuota.
  Draft fitur poin 3 harus dikoreksi: tampilkan "kuota tidak tersedia via
  API" + status sesi/unread, **jangan karang angka**. (Kompetitor yang
  menampilkan kuota kemungkinan scrape DOM — rapuh, token tak terbaca =
  keluhan berulang. Kita bisa coba scrape halaman subscription sebagai
  fase 2 dengan label fresh/stale/gagal, keputusan Regsi.)
- Sisa invite: route `invite.badge.get` ada, isi belum terbukti — probe
  read-only satu akun dulu sebelum dijanjikan.
- Risiko: API internal unversioned bisa berubah; TLS fingerprint Android
  mungkin ditolak edge muse.ai — tes di HP nyata sebelum janji fitur.

### 4. Kompetitor
| App | Slot/harga | Yang dipaywall / lemah |
|---|---|---|
| Musenatix Free | 10 slot; Pro Rp65rb | Talk, proxy per akun, auto-approve di Pro; bug login blank/crash |
| MuseDeck | Free 2 akun; Premium Rp49rb 100 akun | Talk, proxy per akun, auto-approve Premium; tanpa kuota |
| MuseSwitcher | Gratis MIT open source | Lengkap (proxy fail-closed, kuota, auto-approve) tapi kompleks, English-first, backup cookie plain |
| MAAM | Gratis Apache-2.0 | Android kelas dua, fitur desktop |
| Muse Multi | Gratis MIT | Tanpa proxy, fork bertebaran, broadcast rapuh |

Celah kita: semua gratis tanpa paywall, Bahasa Indonesia native, backup
terenkripsi yang benar-benar mindahin sesi, broadcast terverifikasi
identitas anti-salah-akun, health check satu layar, ringan (LRU WebView).

### 5. Keamanan sesi
- Jetpack Security (EncryptedSharedPreferences) **deprecated/mati** — jangan
  pakai. Envelope encryption: KEK AES-256-GCM di Android Keystore
  (StrongBox bila ada), DEK per akun, AAD=accountId, blob di noBackupFilesDir.
  Atau DataStore + datastore-tink AeadSerializer. Pilih satu.
- Gate biometrik/PIN unlock vault 5 menit. allowBackup=false +
  dataExtractionRules exclude semua (cloud + device transfer).
- Ekspor backup: Argon2id (m=64MiB,t=3) + AES-256-GCM, passphrase wajib
  kuat, lupa = tidak bisa pulih. Satu-satunya jalur pindah HP.
- **Cookie WebView aktif tetap plaintext di disk** (sandbox saja) — risiko
  residual di HP rooted; vault terenkripsi tidak menghapus fakta itu.
  Mitigasi: flush + bersihkan saat logout/switch, FLAG_SECURE layar vault,
  token tidak pernah ke log/clipboard.

### 6. Build
- VM ini: belum ada Java/Gradle/SDK; disk 98GB bebas aman, **RAM available
  ~201MiB** — build lokal rawan OOM/ganggu layanan.
- Jalur utama: **GitHub Actions repo privat gratis** ±2.000 menit/bulan
  Linux (build 3–8 mnt = ratusan build), spending limit 0.
- Stack pin: JDK Temurin 17, Gradle Wrapper 8.13 + AGP 8.13.x, SDK
  platform 35/build-tools 35.0.0, Kotlin + Compose, version catalog.
- Signing: keystore release sekali seumur app, secrets di Actions, backup
  terenkripsi di luar VM/GitHub. Hilang = tidak bisa update app terpasang.
- Distribusi: APK universal sideload ke HP, versionCode naik tiap rilis.

## MVP yang direkomendasikan (revisi draft)
1. Gate MULTI_PROFILE + PROXY_OVERRIDE di HP; gagal = berhenti jujur.
2. Slot tak terbatas, 1 WebView aktif + LRU 2–3, login OTP di app.
3. Proxy JP per akun fail-closed + gate trace loc/colo sebelum load.
4. Dashboard: label, status sesi, unread, terakhir aktif, exit IP/colo.
   Kuota: label tidak tersedia (fase 2: scrape opsional berlabel stale).
5. Approval inbox + auto-approve opt-in per akun (default mati, tidak
   pernah kartu pembayaran, audit log) via API sentinel.
6. Broadcast terverifikasi identitas + status per akun (fase 1.5, sesudah
   switch akun terbukti tidak ketuker).
7. Vault Keystore + ekspor/impor Argon2id terenkripsi.
8. Bahasa Indonesia, tema gelap/terang, grid/list.

## Urutan build
1. Spike HP: gate Multi-Profile + login 1 akun farm di WebView + proxy
   fail-closed + kill-proxy test. (Menentukan semua; jangan UI dulu.)
2. Kerangka repo + CI Actions build APK debug → install HP.
3. Slot + switch + vault + dashboard status/unread (API Noise port).
4. Approval inbox + auto-approve opt-in.
5. Broadcast, ekspor/impor, polish. Baru MUSE-0..5 masuk.

## Risiko terbesar
1. MULTI_PROFILE tidak ada di WebView HP → Plan B GeckoView/pool proses.
2. muse.ai menolak WebView/TLS Android → login/API gagal; spike membuktikan.
3. API internal berubah → parse defensif, fitur degrade anggun.
4. Cookie plaintext di HP rooted → residual, komunikasikan jujur.
5. Keystore signing hilang → backup terenkripsi wajib sejak rilis pertama.

## Keputusan yang butuh Regsi
- Nama app + package id (repo sementara: muse-multi).
- Kuota: label tidak tersedia, atau fase 2 scrape DOM berlabel stale?
- Simultan banyak akun wajib, atau satu aktif cukup? (Menentukan arsitektur.)
- Akun spike pertama: farm (disarankan) atau utama?
- Hasil konsultasi Claude sebelum gas build.
