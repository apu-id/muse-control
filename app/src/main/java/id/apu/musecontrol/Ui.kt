package id.apu.musecontrol

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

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

/** Hides the password part of a proxy URL while typing. Keeps the text length. */
val MaskProxyPassword = VisualTransformation { text ->
    val range = (Regex("[?&]k=([^&\\s]+)").find(text.text) ?: Regex("://([^:@/]+)@").find(text.text) ?: Regex("://[^:@/]*:([^@]*)").find(text.text))?.groups?.get(1)?.range
    val shown = if (range == null || range.isEmpty()) text.text
        else text.text.replaceRange(range, "•".repeat(range.count()))
    TransformedText(AnnotatedString(shown), OffsetMapping.Identity)
}
