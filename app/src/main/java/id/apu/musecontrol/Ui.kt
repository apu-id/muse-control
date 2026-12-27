package id.apu.musecontrol

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AppColors = darkColorScheme(
    primary = Color(0xFFFFB59B), onPrimary = Color(0xFF4A1700),
    secondaryContainer = Color(0xFF4B352C), onSecondaryContainer = Color(0xFFFFDBCF),
    background = Color(0xFF121116), surface = Color(0xFF121116),
    surfaceVariant = Color(0xFF1F1D25), surfaceContainerHighest = Color(0xFF1F1D25),
    surfaceContainerHigh = Color(0xFF25232C)
)

fun statusColor(status: String?) = when (status) {
    "Hidup" -> Color(0xFF7DDC8B)
    "Mati" -> Color(0xFFFF8A80)
    "Captcha" -> Color(0xFFFFD166)
    else -> Color(0xFF9E9AA7)
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) FilledTonalButton(onClick) { Text(text) } else TextButton(onClick) { Text(text) }
}
