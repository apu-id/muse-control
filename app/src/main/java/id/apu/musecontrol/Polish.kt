package id.apu.musecontrol

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext

/** Light tick; follows the system haptic setting. */
fun View.tick() { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

/** Last time each account was opened, for the "recent" sort. */
object Recent {
    private fun prefs(c: Context) = c.getSharedPreferences("recent", Context.MODE_PRIVATE)
    fun mark(c: Context, id: String) { prefs(c).edit().putLong(id, System.currentTimeMillis()).apply() }
    fun at(c: Context, id: String) = prefs(c).getLong(id, 0L)
}

/** Entrance satu kali 180ms tanpa stagger: filter beruntun memotong
 *  animasi (kartu lama tidak fade ulang karena key akun), kartu
 *  hantu alpha<0,99 tidak bisa dipencet, kurangi gerak = seketika.
 *  Update kuota/exit di tengah fade tidak memicu animasi kedua
 *  (remember/LaunchedEffect Unit). */
@Composable fun Modifier.fadeSlide(index: Int = 0): Modifier {
    val ctx = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(ctx.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val progress = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reduceMotion)
            progress.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 150f))
    }
    return this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (!ghostCardClickable(progress.value))
                        event.changes.forEach { it.consume() }
                }
            }
        }
        .graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * 26f
            scaleX = 0.98f + 0.02f * progress.value
            scaleY = 0.98f + 0.02f * progress.value
        }
}

/** Status pill teks saja (Online/Offline/Captcha + jam), tanpa dot/simbol.
 *  Warna hanya di teks/border pill, label teks tetap kebaca tanpa warna. */
@Composable fun StatusLine(status: String?, text: String) {
    val color by animateColorAsState(statusColor(status), label = "status")
    Row(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f))
        .border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(50))
        .padding(horizontal = 9.dp, vertical = 4.dp)
        .semantics { contentDescription = "Status " + statusLabel(status) + ", " + text },
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = color, style = MaterialTheme.typography.labelMedium,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            maxLines = 1, softWrap = false)
    }
}
