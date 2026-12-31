package id.apu.musecontrol.rebuild.ui

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

@Composable
fun PrototypeScreen() {
    val backdrop = rememberLayerBackdrop()
    var tapCount by rememberSaveable { mutableIntStateOf(0) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        TexturedBackdropContent(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
        )

        LiquidCard(
            backdrop = backdrop,
            modifier = Modifier
                .safeDrawingPadding()
                .padding(24.dp)
                .widthIn(max = 440.dp)
                .fillMaxWidth()
        ) {
            Text(
                text = "Muse Control Rebuild",
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Prototipe Tahap 1: satu kartu kaca dan satu tombol kaca " +
                    "di atas konten bertekstur yang direkam layerBackdrop.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = effectSupportLabel(Build.VERSION.SDK_INT),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (tapCount == 0) {
                    "Tombol belum ditekan."
                } else {
                    "Tombol ditekan $tapCount kali."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            LiquidButton(
                onClick = { tapCount++ },
                backdrop = backdrop,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                tint = MaterialTheme.colorScheme.primary
            ) {
                Text(
                    text = "Tes tombol kaca",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }
}

@Composable
private fun LiquidCard(
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val darkTheme = isSystemInDarkTheme()
    val surfaceColor = MaterialTheme.colorScheme.surface.copy(
        alpha = if (darkTheme) 0.62f else 0.68f
    )

    Column(
        modifier = modifier
            .drawBackdrop(
                backdrop = backdrop,
                shape = { RoundedCornerShape(32.dp) },
                effects = {
                    vibrancy()
                    blur(2f.dp.toPx())
                    lens(12f.dp.toPx(), 24f.dp.toPx())
                },
                onDrawSurface = {
                    drawRect(surfaceColor)
                }
            )
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        content()
    }
}

@Composable
private fun TexturedBackdropContent(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val blocks = listOf(
        colors.primaryContainer,
        colors.secondaryContainer,
        colors.tertiaryContainer,
        colors.errorContainer,
        colors.primary,
        colors.secondary,
        colors.tertiary,
        colors.error
    )

    Box(
        modifier = modifier
            .background(colors.background)
            .clearAndSetSemantics { }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val columns = 4
            val rows = 7
            val cellWidth = size.width / columns
            val cellHeight = size.height / rows

            for (row in 0 until rows) {
                for (column in 0 until columns) {
                    val color = blocks[(row * columns + column) % blocks.size]
                    drawRect(
                        color = color,
                        topLeft = Offset(column * cellWidth, row * cellHeight),
                        size = Size(cellWidth, cellHeight)
                    )
                }
            }

            val lineColor = colors.onBackground.copy(alpha = 0.72f)
            for (index in 0..columns) {
                drawLine(
                    color = lineColor,
                    start = Offset(index * cellWidth, 0f),
                    end = Offset(index * cellWidth, size.height),
                    strokeWidth = 3.dp.toPx()
                )
            }
            for (index in 0..rows) {
                drawLine(
                    color = lineColor,
                    start = Offset(0f, index * cellHeight),
                    end = Offset(size.width, index * cellHeight),
                    strokeWidth = 3.dp.toPx()
                )
            }

            drawCircle(
                color = colors.primary,
                radius = size.minDimension * 0.34f,
                center = Offset(size.width * 0.82f, size.height * 0.16f)
            )
            drawCircle(
                color = colors.tertiary,
                radius = size.minDimension * 0.28f,
                center = Offset(size.width * 0.12f, size.height * 0.86f)
            )
            drawCircle(
                color = colors.onBackground,
                radius = size.minDimension * 0.22f,
                center = Offset(size.width * 0.54f, size.height * 0.52f),
                style = Stroke(width = 10.dp.toPx())
            )

            val triangle = Path().apply {
                moveTo(size.width * 0.08f, size.height * 0.34f)
                lineTo(size.width * 0.42f, size.height * 0.08f)
                lineTo(size.width * 0.48f, size.height * 0.42f)
                close()
            }
            drawPath(triangle, colors.error)

            val diamond = Path().apply {
                moveTo(size.width * 0.72f, size.height * 0.62f)
                lineTo(size.width * 0.96f, size.height * 0.78f)
                lineTo(size.width * 0.72f, size.height * 0.96f)
                lineTo(size.width * 0.48f, size.height * 0.78f)
                close()
            }
            drawPath(diamond, colors.secondary)
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    rotationZ = -12f
                    scaleX = 1.35f
                    scaleY = 1.35f
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            repeat(7) { index ->
                Text(
                    text = if (index % 2 == 0) {
                        "MUSE • CONTROL • REBUILD"
                    } else {
                        "LIQUID • GLASS • KYANT0"
                    },
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Black,
                    color = colors.onBackground.copy(alpha = 0.58f),
                    maxLines = 1
                )
            }
        }
    }
}

internal fun effectSupportLabel(sdkInt: Int): String = when {
    sdkInt >= 33 -> "API $sdkInt: blur + lens/refraksi Kyant0 aktif."
    sdkInt >= 31 -> "API $sdkInt: blur aktif, lens/refraksi belum tersedia."
    else -> "API $sdkInt: fallback terbaca tanpa efek backdrop."
}
