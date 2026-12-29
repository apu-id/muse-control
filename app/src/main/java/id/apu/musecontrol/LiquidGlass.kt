package id.apu.musecontrol

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.style.TextOverflow

/**
 * Token desain Liquid Glass (terinspirasi iOS 26 Liquid Glass & visionOS).
 * Seluruh warna diturunkan dari [MaterialTheme.colorScheme] agar kontras
 * tetap aman di tema terang/gelap maupun dynamic color Material You.
 */
object LiquidGlassTokens {
    val CardCorner: Dp = 24.dp
    val HeroCorner: Dp = 32.dp
    val PillCorner: Dp = 999.dp
    val BorderWidth: Dp = 1.dp
    val MinTouchTarget: Dp = 48.dp

    /** Animasi pegas responsif untuk micro-interaction kartu/tombol kaca. */
    fun pressSpring() = spring<Float>(
        dampingRatio = 0.6f,
        stiffness = 400f
    )

    @Composable
    fun glassFill(alphaScale: Float = 1f): Brush {
        val dark = isSystemInDarkTheme()
        val scheme = MaterialTheme.colorScheme
        val top = scheme.surfaceContainerHigh.copy(alpha = (if (dark) 0.62f else 0.78f) * alphaScale)
        val bottom = scheme.surfaceContainerLow.copy(alpha = (if (dark) 0.42f else 0.56f) * alphaScale)
        return Brush.linearGradient(
            colors = listOf(top, bottom),
            start = Offset.Zero,
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        )
    }

    @Composable
    fun luminousBorder(glowIntensity: Float = 1f): Brush {
        val dark = isSystemInDarkTheme()
        val scheme = MaterialTheme.colorScheme
        val edge = if (dark) scheme.onSurface else scheme.surfaceContainerLowest
        val peak = (if (dark) 0.34f else 0.85f) * glowIntensity.coerceIn(0f, 1.5f)
        val mid = (if (dark) 0.14f else 0.35f) * glowIntensity.coerceIn(0f, 1.5f)
        return Brush.linearGradient(
            colors = listOf(
                edge.copy(alpha = peak.coerceIn(0f, 1f)),
                edge.copy(alpha = mid.coerceIn(0f, 1f)),
                scheme.primary.copy(alpha = (if (dark) 0.16f else 0.10f) * glowIntensity.coerceIn(0f, 1.5f)),
                Color.Transparent
            ),
            start = Offset.Zero,
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        )
    }

    @Composable
    fun specularHighlight(intensity: Float = 1f): Brush {
        val dark = isSystemInDarkTheme()
        val highlight = if (dark) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerLowest
        val alpha = (if (dark) 0.10f else 0.32f) * intensity.coerceIn(0f, 1.5f)
        return Brush.linearGradient(
            colors = listOf(
                highlight.copy(alpha = alpha.coerceIn(0f, 1f)),
                Color.Transparent
            ),
            start = Offset.Zero,
            end = Offset(0f, 220f)
        )
    }
}

/**
 * Memuat sumber AGSL dari `res/raw/liquid_glass.agsl` sekali per Context.
 * Hanya dipanggil di Android 13 (API 33+) agar aman di API 29-32.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun rememberLiquidShader(): RuntimeShader? {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val source = context.resources.openRawResource(R.raw.liquid_glass)
                .bufferedReader().use { it.readText() }
            RuntimeShader(source)
        }.getOrNull()
    }
}

/**
 * Modifier reusable untuk efek Liquid Glass:
 * - Lapisan transparansi bertingkat + specular highlight di atas
 * - Border tipis bercahaya (1dp gradient)
 * - Fallback otomatis untuk API < 31 (tanpa RenderEffect) dan API 31-32 (tanpa AGSL)
 * - Refraksi AGSL opsional (API 33+) saat [shaderIntensity] > 0f
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
    borderGradient: Brush = LiquidGlassTokens.luminousBorder(),
    fillBrush: Brush = LiquidGlassTokens.glassFill(),
    glowIntensity: Float = 1f,
    blurRadius: Dp = 0.dp,
    shaderIntensity: Float = 0f,
    shaderTime: Float = 0f,
    touchPoint: Offset = Offset(0.5f, 0.5f)
): Modifier {
    val density = LocalDensity.current
    val blurPx = with(density) { blurRadius.toPx() }
    val specular = LiquidGlassTokens.specularHighlight(glowIntensity)

    val effectModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shaderIntensity > 0f) {
        val shader = rememberLiquidShader()
        if (shader != null) {
            Modifier.graphicsLayer {
                shader.setFloatUniform("size", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                shader.setFloatUniform("time", shaderTime)
                shader.setFloatUniform("intensity", shaderIntensity)
                shader.setFloatUniform("touchPoint", touchPoint.x, touchPoint.y)
                val agsl = RenderEffect.createRuntimeShaderEffect(shader, "content")
                renderEffect = if (blurPx > 0.5f) {
                    val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                    RenderEffect.createChainEffect(agsl, blur).asComposeRenderEffect()
                } else {
                    agsl.asComposeRenderEffect()
                }
            }
        } else Modifier
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.5f) {
        Modifier.graphicsLayer {
            renderEffect = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                .asComposeRenderEffect()
        }
    } else {
        Modifier
    }

    return this
        .clip(shape)
        .then(effectModifier)
        .background(fillBrush, shape)
        .drawWithContent {
            drawContent()
            drawRect(brush = specular)
        }
        .border(BorderStroke(LiquidGlassTokens.BorderWidth, borderGradient), shape)
}

/**
 * Latar belakang mesh gradient animasi sangat halus (hemat GPU, tanpa blur berat).
 * Cocok dipakai di belakang kartu kaca agar transparansi terlihat hidup.
 */
@Composable
fun LiquidBackground(
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val shift by if (animate) {
        val transition = rememberInfiniteTransition(label = "liquidBg")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bgShift"
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0.25f) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.background)
            .drawWithContent {
                val w = size.width
                val h = size.height
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            scheme.primary.copy(alpha = if (dark) 0.22f else 0.14f),
                            Color.Transparent
                        ),
                        center = Offset(w * (0.18f + 0.12f * shift), h * (0.10f + 0.08f * shift)),
                        radius = w * 0.78f
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            scheme.secondary.copy(alpha = if (dark) 0.24f else 0.14f),
                            Color.Transparent
                        ),
                        center = Offset(w * (0.85f - 0.14f * shift), h * (0.28f + 0.16f * shift)),
                        radius = w * 0.72f
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            scheme.tertiary.copy(alpha = if (dark) 0.18f else 0.10f),
                            Color.Transparent
                        ),
                        center = Offset(w * (0.45f + 0.10f * shift), h * (0.86f - 0.10f * shift)),
                        radius = w * 0.68f
                    )
                )
                drawContent()
            },
        content = content
    )
}

/** Kartu Liquid Glass reusable dengan opsi glow dan radius besar. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
    blurRadius: Dp = 0.dp,
    borderGradient: Brush = LiquidGlassTokens.luminousBorder(),
    glowIntensity: Float = 1f,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .liquidGlass(
                shape = shape,
                borderGradient = borderGradient,
                glowIntensity = glowIntensity,
                blurRadius = blurRadius
            )
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

/**
 * Tombol Liquid Glass dengan spring press animation, target sentuh minimal 48dp,
 * dan aksesibilitas penuh.
 */
@Composable
fun LiquidButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = true,
    shape: Shape = RoundedCornerShape(LiquidGlassTokens.PillCorner),
    contentDescriptionText: String? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = LiquidGlassTokens.pressSpring(),
        label = "liquidBtnScale"
    )
    val scheme = MaterialTheme.colorScheme
    val fill = if (accent && enabled) {
        Brush.linearGradient(
            listOf(
                scheme.primaryContainer.copy(alpha = 0.92f),
                scheme.secondaryContainer.copy(alpha = 0.78f)
            )
        )
    } else if (!enabled) {
        Brush.linearGradient(
            listOf(
                scheme.surfaceVariant.copy(alpha = 0.45f),
                scheme.surfaceVariant.copy(alpha = 0.35f)
            )
        )
    } else {
        LiquidGlassTokens.glassFill()
    }
    val contentColor = when {
        !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.55f)
        accent -> scheme.onPrimaryContainer
        else -> scheme.onSurface
    }

    Row(
        modifier = modifier
            .scale(scale)
            .defaultMinSize(minWidth = LiquidGlassTokens.MinTouchTarget, minHeight = LiquidGlassTokens.MinTouchTarget)
            .liquidGlass(shape = shape, fillBrush = fill, glowIntensity = if (pressed) 1.35f else 1f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .semantics {
                if (!contentDescriptionText.isNullOrBlank()) contentDescription = contentDescriptionText
            }
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

/** Pill chip gaya Liquid Glass dengan radius 999dp dan tinggi sentuh minimal 48dp. */
@Composable
fun GlassChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(LiquidGlassTokens.PillCorner)
    val fill = if (selected) {
        Brush.linearGradient(
            listOf(
                scheme.primaryContainer.copy(alpha = 0.90f),
                scheme.primaryContainer.copy(alpha = 0.68f)
            )
        )
    } else {
        LiquidGlassTokens.glassFill(alphaScale = 0.85f)
    }
    val textColor = when {
        !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.5f)
        selected -> scheme.onPrimaryContainer
        else -> scheme.onSurface
    }

    Box(
        modifier = modifier
            .heightIn(min = LiquidGlassTokens.MinTouchTarget)
            .liquidGlass(
                shape = shape,
                fillBrush = fill,
                glowIntensity = if (selected) 1.25f else 0.9f
            )
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .semantics {
                contentDescription = "Filter $text" + if (selected) ", dipilih" else ""
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

/** Header melayang gaya pill kaca. */
@Composable
fun GlassTopBar(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlass(
                shape = RoundedCornerShape(LiquidGlassTokens.PillCorner),
                glowIntensity = 1.1f
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/** Pembungkus permukaan kaca buram untuk dialog atau bottom sheet. */
@Composable
fun GlassDialogSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(LiquidGlassTokens.HeroCorner),
        color = Color.Transparent
    ) {
        GlassCard(
            shape = RoundedCornerShape(LiquidGlassTokens.HeroCorner),
            contentPadding = PaddingValues(20.dp),
            glowIntensity = 1.15f,
            content = content
        )
    }
}


/** Model ringkas satu akun pada [ProfileSwitcherSheet]. */
data class ProfileSwitcherItem(
    val id: String,
    val label: String,
    val status: String?,
    val exitLabel: String = "",
    val active: Boolean = false
)

/**
 * Bottom sheet pemilih akun cepat bergaya Liquid Glass.
 * Sengaja memakai alpha-gradient + luminous border tanpa RenderEffect blur berat
 * agar aman dan mulus saat tampil di atas WebView (termasuk di HyperOS/MIUI).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSwitcherSheet(
    items: List<ProfileSwitcherItem>,
    onSelect: (ProfileSwitcherItem) -> Unit,
    onDismiss: () -> Unit,
    title: String = "Ganti akun cepat"
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null
    ) {
        GlassDialogSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                Text(
                    text = "${items.size} akun",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items, key = { it.id }) { item ->
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val rowScale by animateFloatAsState(
                        targetValue = if (pressed) 0.98f else 1f,
                        animationSpec = LiquidGlassTokens.pressSpring(),
                        label = "switcherRowScale"
                    )
                    val rowFill = if (item.active) {
                        Brush.linearGradient(
                            listOf(
                                scheme.primaryContainer.copy(alpha = 0.85f),
                                scheme.secondaryContainer.copy(alpha = 0.60f)
                            )
                        )
                    } else {
                        LiquidGlassTokens.glassFill(alphaScale = 0.80f)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .scale(rowScale)
                            .heightIn(min = 56.dp)
                            .liquidGlass(
                                shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
                                fillBrush = rowFill,
                                glowIntensity = if (item.active) 1.3f else 0.85f
                            )
                            .clickable(
                                interactionSource = interaction,
                                indication = null,
                                role = Role.Button
                            ) { onSelect(item) }
                            .semantics {
                                contentDescription = "Buka akun ${item.label}" +
                                    (if (item.active) ", sedang aktif" else "") +
                                    (item.status?.let { ", status $it" } ?: "")
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (item.active) scheme.primary.copy(alpha = 0.25f)
                                    else scheme.surfaceVariant.copy(alpha = 0.7f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = item.label.trim().take(1).uppercase().ifEmpty { "?" },
                                style = MaterialTheme.typography.titleSmall,
                                color = if (item.active) scheme.primary else scheme.onSurfaceVariant
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (item.active) FontWeight.SemiBold else FontWeight.Medium,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = listOfNotNull(
                                item.status?.takeIf { it.isNotBlank() },
                                item.exitLabel.takeIf { it.isNotBlank() }
                            ).joinToString(" · ")
                            if (sub.isNotEmpty()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (item.status == "Hidup") statusColor("Hidup")
                                        else scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (item.active) {
                            Text(
                                text = "Aktif",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}
