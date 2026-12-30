package id.apu.musecontrol

import android.graphics.Bitmap
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import android.widget.VideoView
import java.io.File
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow

val AppColorsLight = lightColorScheme(
    primary = Color(0xFF8A3B12), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE3D6), onPrimaryContainer = Color(0xFF4A1700),
    secondary = Color(0xFF4B3A8F), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE7DEFF), onSecondaryContainer = Color(0xFF2E1B5E),
    tertiary = Color(0xFF0B5C40), onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFFAF8FC), onBackground = Color(0xFF1C1A24),
    surface = Color(0xFFFAF8FC), onSurface = Color(0xFF1C1A24),
    surfaceVariant = Color(0xFFE8E2F0), onSurfaceVariant = Color(0xFF4A4458),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF4F1F8),
    surfaceContainer = Color(0xFFEFEBF4), surfaceContainerHigh = Color(0xFFE9E3F2),
    surfaceContainerHighest = Color(0xFFE2DAEE),
    outline = Color(0xFF6B637D), outlineVariant = Color(0xFFCFC7DE),
    error = Color(0xFFB3261E), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B)
)
/** Tipografi konsisten, tidak lebay: judul tegas, isi 14sp, label 12sp. */
val AppTypography = Typography(
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Light),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
)
val AppColors = darkColorScheme(
    primary = Color(0xFFFFB59B), onPrimary = Color(0xFF4A1700),
    primaryContainer = Color(0xFF5A2A18), onPrimaryContainer = Color(0xFFFFE3D6),
    secondary = Color(0xFFCDBDFF), onSecondary = Color(0xFF2E1B5E),
    secondaryContainer = Color(0xFF3A3352), onSecondaryContainer = Color(0xFFE7DEFF),
    tertiary = Color(0xFF8FE3C0), onTertiary = Color(0xFF063827),
    background = Color(0xFF100F14), onBackground = Color(0xFFF2EFF7),
    surface = Color(0xFF100F14), onSurface = Color(0xFFF2EFF7),
    surfaceVariant = Color(0xFF24212D), onSurfaceVariant = Color(0xFFC9C2D6),
    surfaceContainerLowest = Color(0xFF0B0A0F), surfaceContainerLow = Color(0xFF17151E),
    surfaceContainer = Color(0xFF1C1A24), surfaceContainerHigh = Color(0xFF24212E),
    surfaceContainerHighest = Color(0xFF2D2938),
    outline = Color(0xFF554E66), outlineVariant = Color(0xFF373243),
    error = Color(0xFFFF9D94), onError = Color(0xFF5A0F0A)
)
/** Material You bersih: dynamic color Android 12+ (API 31) ikut
 *  wallpaper sistem, dark/light ikut sistem. Di bawah API 31 fallback
 *  aman ke tema sendiri AppColors/AppColorsLight kontras aman.
 *  Warna status Online/Offline/Captcha tetap semantik (statusColor),
 *  tidak ikut dynamic biar makna + kontras tidak berubah. */
@Composable fun appColorScheme(): ColorScheme {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S)
        return if (dark) AppColors else AppColorsLight
    val dyn = if (dark) dynamicDarkColorScheme(context)
        else dynamicLightColorScheme(context)
    val safe = if (dark) AppColors else AppColorsLight
    // Wallpaper ekstrem tidak boleh merusak kontras teks/pill/kuota:
    // aksen dynamic, netral+semantik dikunci palet aman.
    return dyn.copy(background = safe.background, onBackground = safe.onBackground,
        surface = safe.surface, onSurface = safe.onSurface,
        surfaceVariant = safe.surfaceVariant,
        onSurfaceVariant = safe.onSurfaceVariant,
        surfaceContainerLowest = safe.surfaceContainerLowest,
        surfaceContainerLow = safe.surfaceContainerLow,
        surfaceContainer = safe.surfaceContainer,
        surfaceContainerHigh = safe.surfaceContainerHigh,
        surfaceContainerHighest = safe.surfaceContainerHighest,
        outline = safe.outline, outlineVariant = safe.outlineVariant,
        error = safe.error, onError = safe.onError,
        errorContainer = safe.errorContainer,
        onErrorContainer = safe.onErrorContainer)
}
object Space { val xs=4.dp; val sm=8.dp; val md=12.dp; val lg=16.dp; val xl=24.dp }
val CardRadius = LiquidGlassTokens.CardCorner
val ButtonRadius = LiquidGlassTokens.PillCorner

@Composable fun QuotaBar(fraction: Float?, error: Boolean = false, height: androidx.compose.ui.unit.Dp = 8.dp) {
    // Statis: tidak animasi dari nol tiap kartu dibuka; null = track netral.
    Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50))
        .background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (fraction != null) Box(Modifier.fillMaxWidth(fraction.coerceIn(0f,1f)).fillMaxHeight()
            .clip(RoundedCornerShape(50))
            .background(if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary))
    }
}

val AppShapes = Shapes(extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(28.dp))
val AccentGradient = Brush.horizontalGradient(listOf(Color(0xFF3A241E), Color(0xFF2A2438), Color(0xFF17352B)))

@Composable fun statusColor(status: String?): Color {
    val dark = isSystemInDarkTheme()
    return when (status) {
        "Hidup" -> if (dark) Color(0xFF7DDC8B) else Color(0xFF0B5220)
        "Mati" -> if (dark) Color(0xFFFF8A80) else Color(0xFFB3261E)
        "Captcha" -> if (dark) Color(0xFFFFD166) else Color(0xFF5F3B00)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable fun McChip(text: String, selected: Boolean, enabled: Boolean = true,
                      onClick: () -> Unit) {
    // Centang lebar tetap: slot 14dp selalu ada, chip tidak lompat lebar.
    FilterChip(selected, onClick, { Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(14.dp), contentAlignment = Alignment.Center) {
                Text(chipCheckSlot(selected), maxLines = 1) }
            Text(text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) } },
        enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp)
            .semantics { contentDescription = "Filter $text" + if (selected) ", dipilih" else "" },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = 0.5f)),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled, selected = selected,
            borderColor = MaterialTheme.colorScheme.outline,
            selectedBorderColor = MaterialTheme.colorScheme.primary,
            disabledBorderColor = MaterialTheme.colorScheme.outlineVariant))
}

@Composable fun SectionTitle(text: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Section Pengaturan collapse/expand: tap header 48dp, chevron ▸/▾.
 *  Cuma pengelompokan UI, isi/logika di dalam tidak berubah. */
@Composable fun CollapsibleSection(title: String, subtitle: String? = null,
        open: Boolean, onToggle: () -> Unit,
        content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(CardRadius),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.78f)),
        border = androidx.compose.foundation.BorderStroke(LiquidGlassTokens.BorderWidth,
            LiquidGlassTokens.luminousBorder())) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
            verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(CardRadius)).clickable { onToggle() }
                .semantics {
                    contentDescription = title
                    stateDescription = if (open) "terbuka" else "tertutup"
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    if (subtitle != null) Text(subtitle,
                        style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box(Modifier.size(32.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center) {
                    Text(if (open) "▾" else "▸",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            AnimatedVisibility(open) {
                Column(Modifier.fillMaxWidth().padding(bottom = Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.sm)) { content() }
            }
        }
    }
}

@Composable fun InfoPill(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.18f))
        .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(50))
        .padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, softWrap = false)
    }
}

/** Aksen stabil per akun: akun sama selalu warna sama, antar akun beda. */
fun accountAccent(seed: String): Color {
    val palette = listOf(
        Color(0xFFFFB59B), Color(0xFF8FE3C0), Color(0xFFCDBDFF), Color(0xFF8ED0FF),
        Color(0xFFFFD166), Color(0xFFFF9EC7), Color(0xFFA7E88F), Color(0xFFFFA38A))
    return palette[(seed.hashCode() and Int.MAX_VALUE) % palette.size]
}

fun accountInitials(label: String): String {
    val clean = label.trim()
    val words = clean.split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.isNotEmpty() }
    if (words.isEmpty()) return "M"
    // MUSE-1 -> M1, "Regsi Wahyu" -> RW, satu kata -> 2 huruf awal.
    val digit = words.lastOrNull()?.takeIf { w ->
        w.all { it.isDigit() } }?.lastOrNull()
    val letters = words.filter { w -> w.any { it.isLetter() } }
    if (digit != null && letters.isNotEmpty())
        return "${letters.first().first { it.isLetter() }.uppercase()}$digit"
    if (letters.size >= 2)
        return letters.take(2).joinToString("") {
            it.first { c -> c.isLetter() }.uppercase() }
    val word = letters.firstOrNull() ?: return "M"
    return word.filter { it.isLetter() }.take(2).uppercase()
        .ifEmpty { "M" }
}

/** Avatar tanpa dot status: status tampil sebagai teks Online/Offline
 *  di kartu (warna teks saja), bukan titik di avatar. */
@Composable fun AccountAvatar(label: String, status: String?, accountId: String = label, bitmap: Bitmap? = null, animated: AnimatedImageDrawable? = null, video: File? = null, animate: Boolean = true, size: androidx.compose.ui.unit.Dp = 56.dp) {
    val accent = accountAccent(accountId)
    // Video/animasi avatar hanya jalan saat kartu di layar dan app
    // foreground; offscreen/background = pause (hemat CPU/GPU).
    var onScreen by remember { mutableStateOf(true) }
    var foreground by remember { mutableStateOf(true) }
    val avatarContext = LocalContext.current
    val reduceMotion = remember {
        android.provider.Settings.Global.getFloat(
            avatarContext.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f) == 0f }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            foreground = e != Lifecycle.Event.ON_PAUSE &&
                e != Lifecycle.Event.ON_STOP }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    // Frame akun tampil/foreground dilindungi eviksi budget
    // decode; lepas layar/background = boleh dieviksi LRU.
    DisposableEffect(accountId, onScreen, foreground) {
        Avatars.noteVisible(accountId, onScreen, foreground)
        onDispose { Avatars.noteVisible(accountId, false, false) }
    }
    Box(Modifier.size(size).semantics { contentDescription = "Avatar $label, status ${plainStatusLabel(status)}" }, contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val screenH = with(density) {
            LocalConfiguration.current.screenHeightDp.dp.toPx() }
        Box(Modifier.size(size).onGloballyPositioned { c ->
                val y = c.positionInWindow().y
                onScreen = y + c.size.height > 0 && y < screenH }
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.35f), MaterialTheme.colorScheme.surfaceContainerHigh)))
            .border(1.dp, accent.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center) {
            // Placeholder inisial selalu di belakang, ukuran sama persis;
            // avatar cache (file lokal, tampil tanpa buka slot) crossfade masuk.
            Text(accountInitials(label), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = accent)
            val playing = avatarAnimationAllowed(animate, onScreen, foreground, reduceMotion)
            // Pause tahan frame terakhir: view tetap terpasang,
            // tidak ganti bitmap/decode ulang saat offscreen.
            val avatarState = when {
                video != null -> "video"
                animated != null -> "animasi"
                bitmap != null -> "bitmap"
                else -> "placeholder"
            }
            Crossfade(avatarState, label = "avatar", modifier = Modifier.fillMaxSize()) { state ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    when (state) {
                        "video" -> if (video != null) {
                            androidx.compose.runtime.key(video.absolutePath, video.lastModified()) {
                            var player: VideoView? = null
                            val playingNow = playing
                            DisposableEffect(video.absolutePath) {
                                onDispose { runCatching { player?.stopPlayback() } }
                            }
                            AndroidView(factory = { ctx -> VideoView(ctx).apply {
                                player = this
                                contentDescription = "Avatar $label"
                                setVideoPath(video.absolutePath)
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true; mp.setVolume(0f, 0f)
                                    mp.setVideoScalingMode(android.media.MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                                    if (playingNow) start() else pause()
                                }
                            } }, update = { vv ->
                                runCatching {
                                    if (playingNow) { if (!vv.isPlaying) vv.start() }
                                    else if (vv.isPlaying) vv.pause()
                                }
                            }, modifier = Modifier.fillMaxSize())
                            }
                        }
                        "animasi" -> if (animated != null) {
                            DisposableEffect(animated) { onDispose { animated.stop() } }
                            AndroidView(factory = { ctx -> ImageView(ctx).apply {
                                scaleType = ImageView.ScaleType.CENTER_CROP
                                contentDescription = "Avatar $label"
                            } }, update = {
                                if (it.drawable !== animated)
                                    it.setImageDrawable(animated)
                                if (playing) animated.start()
                                else animated.stop()
                            }, modifier = Modifier.fillMaxSize())
                        }
                        "bitmap" -> if (bitmap != null) Image(bitmap.asImageBitmap(),
                            contentDescription = "Avatar $label",
                            Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else -> {}
                    }
                }
            }
        }
    }
}

/** Loop4 bahasa awam kartu: status nyata saja, istilah internal
 *  (state avatar/proxy/cache/dll) tidak tampil UI/TalkBack.
 *  Label murni di Rules.kt tidak diubah; pemetaan di titik tampil. */
fun plainStatusLabel(status: String?): String = when (status) {
    "Hidup" -> "tersambung"
    "Mati" -> "belum tersambung"
    "Captcha" -> "perlu verifikasi"
    else -> "belum dicek"
}
fun plainAvatarStateLabel(state: String?): String? = when (state) {
    "working" -> "sedang bekerja"
    "making_something", "making" -> "sedang membuat"
    "waiting_for_subagents", "waiting" -> "menunggu giliran"
    "connecting" -> "sedang menyambung"
    "waking" -> "sedang bangun"
    "milestone_level_up", "milestone" -> "baru naik tingkat"
    else -> null // idle/tidak diketahui: tanpa label
}
fun plainExitLabel(exit: String?, noProxy: Boolean): String = when {
    noProxy -> "langsung lewat internet biasa"
    exit.isNullOrBlank() || exit == "belum dicek" ->
        "jalur keluar belum dicek"
    exit == "proxy gagal" -> "jalur keluar gagal"
    exit == "diblokir" -> "jalur keluar ditahan"
    else -> plainUiText(exit)
}
/** Saring istilah internal dari teks sistem dinamis sebelum tampil/
 *  TalkBack. Log internal tidak lewat sini dan tidak diubah. */
fun plainUiText(text: String): String {
    var out = text
    val phrases = listOf(
        "Jalur internet: proxy gagal" to "Jalur keluar gagal",
        "Jalur internet: diblokir" to "Jalur keluar ditahan",
        "proxy gagal" to "jalur keluar gagal",
        "Proxy gagal" to "Jalur keluar gagal",
        "tanpa proxy" to "tanpa jalur khusus",
        "Tanpa proxy" to "Tanpa jalur khusus",
        "Jalur internet belum dicek" to "Jalur keluar belum dicek",
        "jalur internet belum dicek" to "jalur keluar belum dicek",
        "Jalur internet:" to "Jalur keluar:",
        "jalur internet" to "jalur keluar",
        "Jalur internet" to "Jalur keluar",
        "Kuota semua akun: belum terbaca" to
            "Sisa pemakaian semua akun: belum terbaca",
        "kuota belum terbaca" to "sisa pemakaian belum terbaca",
        "Kuota belum terbaca" to "Sisa pemakaian belum terbaca",
        "kuota sisa" to "sisa pemakaian",
        "Kuota terendah" to "Sisa pemakaian terendah",
        "Kuota terpakai" to "Pemakaian",
        "status Online" to "status tersambung",
        "status Keluar" to "status belum tersambung",
        "ada error" to "ada masalah",
        "cache-hit" to "sudah tersimpan",
        "lewat TTL" to "sudah lama",
        "tokenLen=" to "panjang kunci ",
        "loginLen=" to "panjang kunci masuk ",
        "di slot ini" to "untuk akun ini",
        "per slot" to "per akun",
        "working" to "sedang bekerja",
        "making" to "sedang membuat",
        "waiting" to "menunggu giliran",
        "milestone" to "baru naik tingkat",
        "idle" to "tidak bekerja",
        "PROXY" to "JALUR KHUSUS",
        "Proxy" to "Jalur khusus",
        "proxy" to "jalur khusus",
        "Cache" to "Tersimpan",
        "cache" to "tersimpan",
        "Renderer" to "Halaman",
        "renderer" to "halaman",
        "Dispatch" to "Pengiriman",
        "dispatch" to "pengiriman",
        "Permit" to "Giliran",
        "permit" to "giliran",
        "Aging" to "Urutan tunggu",
        "aging" to "urutan tunggu",
        "Generasi" to "Sesi",
        "generasi" to "sesi",
        "TTL" to "batas segar",
        "slot" to "akun",
    )
    for ((from, to) in phrases) out = out.replace(from, to)
    out = out.replace(Regex("Kuota (?=\\d)"), "Sisa pemakaian ")
    return out
}

/** Hides the password part of a proxy URL while typing. Keeps the text length. */
val MaskProxyPassword = VisualTransformation { text ->
    val range = (Regex("[?&]k=([^&\\s]+)").find(text.text) ?: Regex("://([^:@/]+)@").find(text.text) ?: Regex("://[^:@/]*:([^@]*)").find(text.text))?.groups?.get(1)?.range
    val shown = if (range == null || range.isEmpty()) text.text
        else text.text.replaceRange(range, "•".repeat(range.count()))
    TransformedText(AnnotatedString(shown), OffsetMapping.Identity)
}
