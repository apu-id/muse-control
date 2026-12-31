# Muse Control Rebuild — Tahap 1

Prototipe satu layar untuk membuktikan LiquidGlass asli di HP sebelum UI akun dan fungsi inti dibangun ulang.

Isi tahap ini hanya:

- satu kartu kaca;
- satu tombol kaca;
- konten geometris/teks bertekstur di belakang kaca;
- Material You terang/gelap;
- package terpisah `id.apu.musecontrol.rebuild` agar tidak menimpa app lama.

Belum ada UI akun, WebView, proxy, auto-approve, notifikasi, upload/download, atau import/export.

## Library

- library dicari di GitHub: Kyant0/AndroidLiquidGlass
- dipilih: `io.github.kyant0:backdrop:2.0.2`
- lisensi + aktivitas: Apache-2.0, copyright 2025 Kyant
- kompatibilitas: AGP 9.5.3, Gradle 9.9.3, Kotlin 2.4.21, Compose 1.13.0, compileSdk 37.2, buildTools 37.0.0, minSdk 29, targetSdk 35, Java 21, JVM target 17

Tombol diadaptasi dari contoh catalog resmi `LiquidButton`. Kartu memakai pola `drawBackdrop` yang sama karena catalog resmi tidak menyediakan `LiquidCard`. Atribusi dan lisensi ada di `THIRD_PARTY_NOTICES.md` dan `licenses/Kyant0-Apache-2.0.txt`.

## Build

Butuh JDK 21, Gradle 9.9.3, Android SDK platform 37.2, dan build-tools 37.0.0.

```bash
gradle testDebugUnitTest lintDebug assembleDebug
```

APK debug hasil build:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Lint, unit test, dan AAR metadata tidak dimatikan. Tahap ini hanya lolos sesudah dicoba di HP dan dinyatakan lolos oleh pemilik proyek; CI hijau bukan bukti visual.
