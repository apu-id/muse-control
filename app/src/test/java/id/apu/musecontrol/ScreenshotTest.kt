package id.apu.musecontrol

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.detectEnvironment
import com.android.resources.Density
import com.android.resources.NightMode
import org.junit.Rule
import org.junit.Test

/**
 * Screenshot CI (Paparazzi, tanpa emulator/Tinydroid).
 * Ukuran HP Regsi 1280x2772 dpi 520 = 394x853 dp.
 *
 * Isi layar memakai composable + tema ASLI app (McChip,
 * QuotaBar, AppColors/AppColorsLight, AppTypography,
 * AppShapes, Space, statusColor, plainStatusLabel,
 * statusSymbol, accountAccent/accountInitials,
 * readyHeaderLabel) dengan fixture akun dummy: regresi
 * visual ketahuan dari artifact, bukan bukti perilaku HP.
 *
 * Yang sengaja TIDAK dipakai apa adanya:
 * - appColorScheme(): dynamic color dari Context, palette
 *   Layoutlib tidak deterministik; tema statis asli dipin.
 * - AccountAvatar: placeholder-nya tetap membaca
 *   Settings.Global tanpa runCatching, memasang observer
 *   LifecycleOwner, dan mutasi singleton Avatars; rawan
 *   crash/bocor antar-test di Paparazzi. Avatar di sini
 *   inisial murni dari accountAccent/accountInitials asli,
 *   ukuran densityAvatarDp(false) sama seperti kartu asli.
 *
 * Matriks varian (satu variabel berubah per test, tinggi
 * selalu 853dp): lebar 320/360/412dp, fontScale 1.3, tema
 * gelap, dan fixture 0/1/24 akun; baseline 394dp/6 akun.
 */
class ScreenshotTest {
    // 1280x2772 dpi 520 = 394x853 dp. Density enum tidak
    // punya 520: pakai XXXHIGH (640) dengan px diskala
    // 640/520, dp-nya sama persis dengan HP.
    // sdkVersion 34: layoutlib Paparazzi 1.3.5 belum punya
    // StaticLayout.setUseBoundsForWidth (API 35) yang dipanggil
    // Compose 1.9.5 saat SDK_INT >= 35. Di HP asli API 36 tetap
    // jalur normal; ini cuma batas renderer screenshot CI.
    private val configDasar = DeviceConfig(
        screenWidth = 1575, screenHeight = 3412,
        xdpi = 640, ydpi = 640, density = Density.XXXHIGH)

    @get:Rule val paparazzi = Paparazzi(
        // Layoutlib Paparazzi 1.3.5 belum punya API 35
        // StaticLayout.setUseBoundsForWidth yang dipanggil
        // Compose 1.9.5; render screenshot di SDK 34 saja.
        environment = detectEnvironment().copy(compileSdkVersion = 34),
        deviceConfig = configDasar)

    /**
     * Ganti lebar/fontScale dari baseline. Pada density
     * XXXHIGH (640dpi = 4x) lebar px = dp x 4; khusus
     * 394dp dipertahankan 1575px persis baseline lama
     * (394dp hasil pembulatan 393,85dp), bukan 1576px.
     */
    private fun pakaiConfig(lebarDp: Int = 394, fontScale: Float = 1f) {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = configDasar.copy(
                screenWidth = if (lebarDp == 394) 1575 else lebarDp * 4,
                fontScale = fontScale))
    }

    @Test fun layarUtama6Akun() {
        paparazzi.snapshot { LayarFixture(jumlah = 6) }
    }

    @Test fun layarUtamaLebar320dp() {
        pakaiConfig(lebarDp = 320)
        paparazzi.snapshot { LayarFixture(jumlah = 6) }
    }

    @Test fun layarUtamaLebar360dp() {
        pakaiConfig(lebarDp = 360)
        paparazzi.snapshot { LayarFixture(jumlah = 6) }
    }

    @Test fun layarUtamaLebar412dp() {
        pakaiConfig(lebarDp = 412)
        paparazzi.snapshot { LayarFixture(jumlah = 6) }
    }

    @Test fun layarUtamaFontScale1_3() {
        pakaiConfig(fontScale = 1.3f)
        paparazzi.snapshot { LayarFixture(jumlah = 6) }
    }

    @Test fun layarUtamaGelap() {
        // nightMode wajib: statusColor/isSystemInDarkTheme
        // baca konfigurasi, bukan cuma colorScheme gelap.
        paparazzi.unsafeUpdateConfig(
            deviceConfig = configDasar.copy(nightMode = NightMode.NIGHT))
        paparazzi.snapshot { LayarFixture(jumlah = 6, gelap = true) }
    }

    @Test fun layarUtama0Akun() {
        paparazzi.snapshot { LayarFixture(jumlah = 0) }
    }

    @Test fun layarUtama1Akun() {
        paparazzi.snapshot { LayarFixture(jumlah = 1) }
    }

    @Test fun layarUtama24Akun() {
        paparazzi.snapshot { LayarFixture(jumlah = 24) }
    }
}

/** Fixture deterministik: tanpa jam, jaringan, atau store. */
private data class AkunFixture(
    val label: String,
    val status: String?,
    val pinned: Boolean = false,
    val siap: Boolean = false,
    val kuotaTerpakai: Float? = null,
    val infoJalur: String = "Jalur ? · sisa ?",
)

private fun fixtureAkun(jumlah: Int): List<AkunFixture> {
    // Nama 6 pertama sama persis fixture lama; sisanya
    // TES7, TES8, dst. Status/kuota bervariasi tetap.
    val dasar = listOf(
        AkunFixture("FARMTEST", "Hidup", pinned = true, siap = true,
            kuotaTerpakai = 0.28f,
            infoJalur = "JP · sisa 72%"),
        AkunFixture("TES", null),
        AkunFixture("TES3", "Mati", kuotaTerpakai = 0.92f,
            infoJalur = "Jalur ? · sisa 8%"),
        AkunFixture("TES4", "Captcha",
            infoJalur = "Jalur ditahan · sisa ?"),
        AkunFixture("TES5", "Hidup", siap = true,
            kuotaTerpakai = 0.55f,
            infoJalur = "US · sisa 45%"),
        AkunFixture("TES6", null),
    )
    if (jumlah <= dasar.size) return dasar.take(jumlah)
    return dasar + (7..jumlah).map { n ->
        AkunFixture("TES$n", if (n % 3 == 0) "Hidup" else null,
            siap = n % 3 == 0,
            kuotaTerpakai = if (n % 3 == 0) (n % 10) / 10f else null,
            infoJalur = if (n % 3 == 0)
                "JP · sisa ${100 - (n % 10) * 10}%"
            else "Jalur ? · sisa ?")
    }
}

@Composable
private fun LayarFixture(jumlah: Int = 6, gelap: Boolean = false) {
    val akun = fixtureAkun(jumlah)
    val siap = akun.count { it.siap }
    // Tema statis asli app, bukan MaterialTheme() default
    // dan bukan dynamic color (lihat catatan di atas).
    MaterialTheme(
        colorScheme = if (gelap) AppColors else AppColorsLight,
        shapes = AppShapes,
        typography = AppTypography,
    ) {
        LiquidBackground(animate = false) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier.fillMaxSize()
                        .padding(horizontal = Space.lg)
                        .padding(vertical = Space.xs),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    // Header asli: judul + ringkasan, cari + menu 48dp.
                    GlassTopBar(Modifier.heightIn(min = 56.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Muse Control",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text("$jumlah akun · ${readyHeaderLabel(siap, jumlah)}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        LiquidButton({}, accent = false, modifier = Modifier.size(48.dp),
                            contentDescriptionText = "Cari akun",
                            contentPadding = PaddingValues(0.dp)) {
                            Text("🔍", maxLines = 1, softWrap = false)
                        }
                        LiquidButton({}, accent = false, modifier = Modifier.size(48.dp),
                            contentDescriptionText = "Menu",
                            contentPadding = PaddingValues(0.dp)) {
                            Text("⋮", maxLines = 1, softWrap = false)
                        }
                    }
                    // Chip ringkasan asli (McChip 48dp).
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        McChip(
                            text = if (jumlah == 0) "Belum ada akun"
                                else "Siap $siap/$jumlah",
                            selected = false, onClick = {})
                        McChip(text = "Sisa belum terbaca",
                            selected = false, onClick = {})
                    }
                    if (jumlah == 0) {
                        // Kartu kosong asli (tanpa AccountAvatar).
                        Card(Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(CardRadius)) {
                            Column(
                                Modifier.fillMaxWidth().padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                                AvatarInisial("Muse")
                                Text("Belum ada akun",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold)
                                Text("1. Tambah akun\n2. Buka akun, login\n" +
                                    "3. Cek status, sisa pemakaian, dan jalur keluar di kartu",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Button({}, Modifier.heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = Space.lg)) {
                                    Text("Tambah akun", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    } else {
                        // Baris filter asli: switcher + Grup + Status.
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            McChip(text = "⇄ Akun", selected = false, onClick = {})
                            McChip(text = "Grup ▾", selected = false, onClick = {})
                            McChip(text = "Status ▾", selected = false, onClick = {})
                        }
                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth(),
                            // Padding bawah FAB +Tambah (56+16):
                            // kartu terakhir tidak ketutup tombol.
                            contentPadding = PaddingValues(bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(Space.md),
                        ) {
                            items(akun, key = { it.label }) { a ->
                                KartuAkunFixture(a)
                            }
                        }
                    }
                }
                // FAB asli: Button 56dp, radius 16dp, kanan bawah.
                LiquidButton({}, Modifier.align(Alignment.BottomEnd)
                    .padding(end = Space.lg, bottom = Space.lg)
                    .heightIn(min = 56.dp),
                    shape = RoundedCornerShape(16.dp),
                    contentDescriptionText = "Tambah akun",
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
                    Text("+ Tambah", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** Placeholder inisial murni dari helper asli; lihat catatan
 *  AccountAvatar di kepala file. Ukuran sama kartu asli. */
@Composable
private fun AvatarInisial(label: String) {
    val accent = accountAccent(label)
    val size = densityAvatarDp(false).dp
    Box(Modifier.size(size).clip(CircleShape)
        .background(Brush.linearGradient(
            listOf(accent.copy(alpha = 0.35f),
                MaterialTheme.colorScheme.surfaceContainerHigh)))
        .border(1.dp, accent.copy(alpha = 0.55f), CircleShape)
        .semantics { contentDescription = "Avatar $label" },
        contentAlignment = Alignment.Center) {
        Text(accountInitials(label),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = accent)
    }
}

/** Kartu akun mengikuti kartu asli MainActivity: radius
 *  16dp, surfaceContainerLow/High (pin), border
 *  outlineVariant, padding 16/12, avatar 40dp, Buka 48dp
 *  (↪ di bawah 360dp), overflow ⋮ 48dp, QuotaBar 6dp. */
@Composable
private fun KartuAkunFixture(a: AkunFixture) {
    Card(
        Modifier.fillMaxWidth().liquidGlass(
            shape = RoundedCornerShape(16.dp),
            glowIntensity = if (a.pinned) 1.35f else 1.15f,
            fillBrush = LiquidGlassTokens.glassFill(
                alphaScale = if (a.pinned) 1.15f else 1f)),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent),
        border = BorderStroke(1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = Space.lg, vertical = Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Row(Modifier.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                AvatarInisial(a.label)
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(a.label + if (a.pinned) " 📌" else "",
                        Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(statusSymbol(a.status) + " " +
                            plainStatusLabel(a.status),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = statusColor(a.status),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(a.infoJalur, Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(shape = RoundedCornerShape(50),
                            color = if (a.siap)
                                MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant) {
                            Text(if (a.siap) "Siap" else "Belum siap",
                                Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (a.siap)
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, softWrap = false)
                        }
                    }
                }
                LiquidButton({}, Modifier.widthIn(min = 64.dp)
                    .heightIn(min = 48.dp),
                    contentDescriptionText = "Buka akun ${a.label}",
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)) {
                    Text(if (LocalConfiguration.current.screenWidthDp < 360)
                        "↪" else "Buka", maxLines = 1, softWrap = false)
                }
                LiquidButton({}, accent = false, modifier = Modifier.size(48.dp),
                    contentDescriptionText = "Aksi lain akun ${a.label}",
                    contentPadding = PaddingValues(0.dp)) {
                    Text("⋮", maxLines = 1, softWrap = false)
                }
            }
            QuotaBar(a.kuotaTerpakai,
                error = (a.kuotaTerpakai ?: 0f) >= 0.9f, height = 6.dp)
        }
    }
}
