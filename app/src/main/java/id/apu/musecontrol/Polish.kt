package id.apu.musecontrol

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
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

/** Gentle one-shot entrance for cards and banners. */
@Composable fun Modifier.fadeSlide(index: Int = 0): Modifier {
    val ctx = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(ctx.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val progress = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reduceMotion)
            progress.animateTo(1f, tween(320, delayMillis = index.coerceAtMost(8) * 35, easing = FastOutSlowInEasing))
    }
    return graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 18f
    }
}

/** Status as a soft pill; the dot pulses only for states that need attention. */
@Composable fun StatusLine(status: String?, text: String) {
    val color by animateColorAsState(statusColor(status), label = "status")
    val ctx = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(ctx.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val pulse = if (!reduceMotion && (status == "Captcha" || status == "Mati")) {
        rememberInfiniteTransition(label = "pulse").animateFloat(1f, 0.25f,
            infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha")
    } else null
    Row(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f))
        .border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(50))
        .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(when (status) { "Hidup" -> "●"; "Mati" -> "×"; "Captcha" -> "!"; else -> "?" },
            color = color, style = MaterialTheme.typography.labelMedium,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            modifier = Modifier.graphicsLayer { alpha = pulse?.value ?: 1f })
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
