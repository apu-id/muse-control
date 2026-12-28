package id.apu.musecontrol

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Light tick; follows the system haptic setting. */
fun View.tick() { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

/** Last time each account was opened, for the "recent" sort. */
object Recent {
    private fun prefs(c: Context) = c.getSharedPreferences("recent", Context.MODE_PRIVATE)
    fun mark(c: Context, id: String) { prefs(c).edit().putLong(id, System.currentTimeMillis()).apply() }
    fun at(c: Context, id: String) = prefs(c).getLong(id, 0L)
}

/** The dot pulses only for states that need attention, so most cards stay still. */
@Composable
fun StatusLine(status: String?, text: String) {
    val color by animateColorAsState(statusColor(status), label = "status")
    val pulse = if (status == "Captcha" || status == "Mati") {
        rememberInfiniteTransition(label = "pulse").animateFloat(1f, 0.25f,
            infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha")
    } else null
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(9.dp).graphicsLayer { alpha = pulse?.value ?: 1f }.background(color, CircleShape))
        Text(text, color = color)
    }
}
