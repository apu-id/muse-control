package id.apu.musecontrol

import android.graphics.Bitmap
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import android.widget.VideoView
import java.io.File
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextOverflow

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
object Space { val xs=4.dp; val sm=8.dp; val md=12.dp; val lg=16.dp; val xl=24.dp }
val CardRadius = 18.dp
val ButtonRadius = 12.dp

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

fun statusColor(status: String?) = when (status) {
    "Hidup" -> Color(0xFF7DDC8B); "Mati" -> Color(0xFFFF8A80)
    "Captcha" -> Color(0xFFFFD166); else -> Color(0xFFB8B3C4)
}

@Composable fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected, onClick, { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = Modifier.heightIn(min = 48.dp)
            .semantics { contentDescription = "Filter $text" + if (selected) ", dipilih" else "" },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer))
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
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
            verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onToggle() }
                .semantics { contentDescription =
                    "$title, " + if (open) "terbuka, ketuk untuk menutup"
                    else "tertutup, ketuk untuk membuka" },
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
                Text(if (open) "▾" else "▸",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
            AnimatedVisibility(open) {
                Column(Modifier.fillMaxWidth().padding(bottom = Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.sm)) { content() }
            }
        }
    }
}

@Composable fun InfoPill(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.13f))
        .border(1.dp, color.copy(alpha = 0.28f), RoundedCornerShape(50))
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
    val digit = clean.lastOrNull { it.isDigit() }
    val letter = clean.firstOrNull { it.isLetter() }?.uppercase() ?: "M"
    return if (digit != null && clean.any { it.isLetter() }) "$letter$digit" else letter
}

@Composable fun AccountAvatar(label: String, status: String?, accountId: String = label, bitmap: Bitmap? = null, animated: AnimatedImageDrawable? = null, video: File? = null, animate: Boolean = true, size: androidx.compose.ui.unit.Dp = 56.dp) {
    val accent = accountAccent(accountId)
    Box(Modifier.size(size).semantics { contentDescription = "Avatar $label, status ${status ?: "belum dicek"}" }, contentAlignment = Alignment.BottomEnd) {
        Box(Modifier.size(size).clip(CircleShape)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.42f), Color(0xFF24212E))))
            .border(1.dp, accent.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center) {
            // Placeholder inisial selalu di belakang, ukuran sama persis;
            // avatar cache (file lokal, tampil tanpa buka slot) crossfade masuk.
            Text(accountInitials(label), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = accent)
            val avatarState = when {
                video != null && animate -> "video"
                animated != null && animate -> "animasi"
                bitmap != null -> "bitmap"
                else -> "placeholder"
            }
            Crossfade(avatarState, label = "avatar", modifier = Modifier.fillMaxSize()) { state ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    when (state) {
                        "video" -> if (video != null) {
                            androidx.compose.runtime.key(video.absolutePath, video.lastModified()) {
                            var player: VideoView? = null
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
                                    start()
                                }
                            } }, modifier = Modifier.fillMaxSize())
                            }
                        }
                        "animasi" -> if (animated != null) {
                            DisposableEffect(animated) { animated.start(); onDispose { animated.stop() } }
                            AndroidView(factory = { ctx -> ImageView(ctx).apply {
                                scaleType = ImageView.ScaleType.CENTER_CROP
                                contentDescription = "Avatar $label"
                            } }, update = { it.setImageDrawable(animated) }, modifier = Modifier.fillMaxSize())
                        }
                        "bitmap" -> if (bitmap != null) Image(bitmap.asImageBitmap(),
                            contentDescription = "Avatar $label",
                            Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else -> {}
                    }
                }
            }
        }
        // Status tidak warna saja: simbol beda per status.
        Box(Modifier.size(18.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface)
            .padding(2.dp).clip(CircleShape).background(statusColor(status)),
            contentAlignment = Alignment.Center) {
            Text(when (status) { "Hidup" -> "●"; "Mati" -> "×"; "Captcha" -> "!"; else -> "?" },
                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                color = Color(0xFF14121A))
        }
    }
}

/** Hides the password part of a proxy URL while typing. Keeps the text length. */
val MaskProxyPassword = VisualTransformation { text ->
    val range = (Regex("[?&]k=([^&\\s]+)").find(text.text) ?: Regex("://([^:@/]+)@").find(text.text) ?: Regex("://[^:@/]*:([^@]*)").find(text.text))?.groups?.get(1)?.range
    val shown = if (range == null || range.isEmpty()) text.text
        else text.text.replaceRange(range, "•".repeat(range.count()))
    TransformedText(AnnotatedString(shown), OffsetMapping.Identity)
}
