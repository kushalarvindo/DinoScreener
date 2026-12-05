package com.kushalarvindo.dinoscreener

import android.content.SharedPreferences
import android.content.res.AssetManager
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

internal val faceIcons = listOf(
    R.drawable.badge_flip,
    R.drawable.badge_rotary,
    R.drawable.badge_dino,
    R.drawable.badge_ambient
)

internal data class ClockFontOption(
    val key: String,
    val label: String,
    val assetPath: String,
    val variation: String? = null,
    val composeFont: (AssetManager) -> FontFamily
)

@OptIn(ExperimentalTextApi::class)
internal val clockFontOptions: List<ClockFontOption> = listOf(
    ClockFontOption(
        key = "default",
        label = "Google Sans Flex",
        assetPath = "GoogleSansFlex.ttf",
        variation = "'wght' 900",
        composeFont = { assets ->
            if (Build.VERSION.SDK_INT >= 26) {
                FontFamily(
                    Font(
                        "GoogleSansFlex.ttf",
                        assets,
                        weight = FontWeight.Bold,
                        variationSettings = FontVariation.Settings(FontVariation.weight(800))
                    )
                )
            } else {
                FontFamily(Font("GoogleSansFlex.ttf", assets))
            }
        }
    ),
    ClockFontOption(
        key = "bungee",
        label = "Bungee",
        assetPath = "Bungee-Regular.ttf",
        composeFont = { assets -> FontFamily(Font("Bungee-Regular.ttf", assets)) }
    ),
    ClockFontOption(
        key = "pixel",
        label = "Silkscreen",
        assetPath = "fonts/Silkscreen-Bold.ttf",
        composeFont = { assets -> FontFamily(Font("fonts/Silkscreen-Bold.ttf", assets)) }
    ),
    ClockFontOption(
        key = "arcade",
        label = "Jersey 10",
        assetPath = "fonts/Jersey10-Regular.ttf",
        composeFont = { assets -> FontFamily(Font("fonts/Jersey10-Regular.ttf", assets)) }
    ),
    ClockFontOption(
        key = "flip",
        label = "Bebas Neue",
        assetPath = "fonts/BebasNeue-Regular.ttf",
        composeFont = { assets -> FontFamily(Font("fonts/BebasNeue-Regular.ttf", assets)) }
    ),
    ClockFontOption(
        key = "unbounded",
        label = "Unbounded",
        assetPath = "fonts/Unbounded.ttf",
        variation = "'wght' 800",
        composeFont = { assets ->
            if (Build.VERSION.SDK_INT >= 26) {
                FontFamily(
                    Font(
                        "fonts/Unbounded.ttf",
                        assets,
                        weight = FontWeight.ExtraBold,
                        variationSettings = FontVariation.Settings(FontVariation.weight(800))
                    )
                )
            } else {
                FontFamily(Font("fonts/Unbounded.ttf", assets))
            }
        }
    ),
    ClockFontOption(
        key = "cyber",
        label = "Chakra Petch",
        assetPath = "fonts/ChakraPetch-Bold.ttf",
        composeFont = { assets -> FontFamily(Font("fonts/ChakraPetch-Bold.ttf", assets)) }
    ),
    ClockFontOption(
        key = "flex_wide",
        label = "Flex Wide",
        assetPath = "GoogleSansFlex.ttf",
        variation = "'wght' 850, 'wdth' 142, 'ROND' 100",
        composeFont = { assets ->
            if (Build.VERSION.SDK_INT >= 26) {
                FontFamily(
                    Font(
                        "GoogleSansFlex.ttf",
                        assets,
                        weight = FontWeight.ExtraBold,
                        variationSettings = FontVariation.Settings(
                            FontVariation.weight(850),
                            FontVariation.Setting("wdth", 142f),
                            FontVariation.Setting("ROND", 100f)
                        )
                    )
                )
            } else {
                FontFamily(Font("GoogleSansFlex.ttf", assets))
            }
        }
    )
)

internal fun resolveClockFontKey(prefs: SharedPreferences, mode: Int): String {
    val saved = prefs.getString("clockFont$mode", null)
    if (!saved.isNullOrEmpty() && clockFontOptions.any { it.key == saved }) return saved
    return if (mode == 2) {
        if (prefs.getBoolean("dinoClassic", true)) "bungee" else "default"
    } else {
        "default"
    }
}

internal fun loadClockTypeface(assets: AssetManager, key: String): Typeface {
    val opt = clockFontOptions.firstOrNull { it.key == key } ?: clockFontOptions.first()
    return runCatching {
        if (Build.VERSION.SDK_INT >= 26 && opt.variation != null) {
            Typeface.Builder(assets, opt.assetPath)
                .setFontVariationSettings(opt.variation)
                .build()
        } else {
            Typeface.createFromAsset(assets, opt.assetPath)
        }
    }.getOrElse { Typeface.DEFAULT_BOLD }
}

@Volatile
private var cachedGsfTypography: Typography? = null

@OptIn(ExperimentalTextApi::class)
internal fun buildGSFTypography(assets: AssetManager): Typography {
    cachedGsfTypography?.let { return it }
    val weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
    val family = if (Build.VERSION.SDK_INT >= 26) FontFamily(weights.map { w ->
        Font("GoogleSansFlex.ttf", assets, weight = w,
            variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
    }) else FontFamily(Font("GoogleSansFlex.ttf", assets))
    val base = Typography()
    return base.copy(
        titleLarge     = base.titleLarge.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        titleMedium    = base.titleMedium.copy(fontFamily = family, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall     = base.titleSmall.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
        bodyLarge      = base.bodyLarge.copy(fontFamily = family, fontWeight = FontWeight.Normal),
        bodyMedium     = base.bodyMedium.copy(fontFamily = family, fontWeight = FontWeight.Normal),
        bodySmall      = base.bodySmall.copy(fontFamily = family, fontWeight = FontWeight.Normal),
        labelLarge     = base.labelLarge.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        labelMedium    = base.labelMedium.copy(fontFamily = family, fontWeight = FontWeight.Medium),
        labelSmall     = base.labelSmall.copy(fontFamily = family, fontWeight = FontWeight.Medium),
        headlineSmall  = base.headlineSmall.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        headlineMedium = base.headlineMedium.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        displayLarge   = base.displayLarge.copy(fontFamily = family),
        displayMedium  = base.displayMedium.copy(fontFamily = family),
        displaySmall   = base.displaySmall.copy(fontFamily = family),
        headlineLarge  = base.headlineLarge.copy(fontFamily = family)
    ).also { cachedGsfTypography = it }
}

@Composable internal fun ClockTheme(colors: ColorScheme, content: @Composable () -> Unit) {
    val assets = LocalContext.current.assets
    val typography = remember(assets) { buildGSFTypography(assets) }
    val spec = remember { tween<Color>(durationMillis = 380, easing = FastOutSlowInEasing) }
    val primary by animateColorAsState(colors.primary, spec, label = "primary")
    val onPrimary by animateColorAsState(colors.onPrimary, spec, label = "onPrimary")
    val primaryContainer by animateColorAsState(colors.primaryContainer, spec, label = "primaryContainer")
    val onPrimaryContainer by animateColorAsState(colors.onPrimaryContainer, spec, label = "onPrimaryContainer")
    val secondary by animateColorAsState(colors.secondary, spec, label = "secondary")
    val secondaryContainer by animateColorAsState(colors.secondaryContainer, spec, label = "secondaryContainer")
    val onSecondaryContainer by animateColorAsState(colors.onSecondaryContainer, spec, label = "onSecondaryContainer")
    val tertiary by animateColorAsState(colors.tertiary, spec, label = "tertiary")
    val background by animateColorAsState(colors.background, spec, label = "background")
    val onBackground by animateColorAsState(colors.onBackground, spec, label = "onBackground")
    val surface by animateColorAsState(colors.surface, spec, label = "surface")
    val onSurface by animateColorAsState(colors.onSurface, spec, label = "onSurface")
    val surfaceDim by animateColorAsState(colors.surfaceDim, spec, label = "surfaceDim")
    val surfaceBright by animateColorAsState(colors.surfaceBright, spec, label = "surfaceBright")
    val surfaceContainerLowest by animateColorAsState(colors.surfaceContainerLowest, spec, label = "surfaceContainerLowest")
    val surfaceContainerLow by animateColorAsState(colors.surfaceContainerLow, spec, label = "surfaceContainerLow")
    val surfaceContainer by animateColorAsState(colors.surfaceContainer, spec, label = "surfaceContainer")
    val surfaceContainerHigh by animateColorAsState(colors.surfaceContainerHigh, spec, label = "surfaceContainerHigh")
    val surfaceContainerHighest by animateColorAsState(colors.surfaceContainerHighest, spec, label = "surfaceContainerHighest")
    val surfaceVariant by animateColorAsState(colors.surfaceVariant, spec, label = "surfaceVariant")
    val outline by animateColorAsState(colors.outline, spec, label = "outline")
    val outlineVariant by animateColorAsState(colors.outlineVariant, spec, label = "outlineVariant")
    val onSurfaceVariant by animateColorAsState(colors.onSurfaceVariant, spec, label = "onSurfaceVariant")
    val error by animateColorAsState(colors.error, spec, label = "error")
    val onError by animateColorAsState(colors.onError, spec, label = "onError")
    val errorContainer by animateColorAsState(colors.errorContainer, spec, label = "errorContainer")
    val onErrorContainer by animateColorAsState(colors.onErrorContainer, spec, label = "onErrorContainer")
    val animatedColors = remember(
        colors, primary, onPrimary, primaryContainer, onPrimaryContainer,
        secondary, secondaryContainer, onSecondaryContainer, tertiary,
        background, onBackground, surface, onSurface, surfaceDim, surfaceBright,
        surfaceContainerLowest, surfaceContainerLow, surfaceContainer,
        surfaceContainerHigh, surfaceContainerHighest, surfaceVariant,
        outline, outlineVariant, onSurfaceVariant, error, onError, errorContainer, onErrorContainer
    ) {
        colors.copy(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            surfaceDim = surfaceDim,
            surfaceBright = surfaceBright,
            surfaceContainerLowest = surfaceContainerLowest,
            surfaceContainerLow = surfaceContainerLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,
            surfaceVariant = surfaceVariant,
            outline = outline,
            outlineVariant = outlineVariant,
            onSurfaceVariant = onSurfaceVariant,
            error = error,
            onError = onError,
            errorContainer = errorContainer,
            onErrorContainer = onErrorContainer
        )
    }
    MaterialTheme(colorScheme = animatedColors, typography = typography, content = content)
}

@Composable
internal fun SmoothText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE
) {
    val animatedColor by animateColorAsState(
        targetValue = if (color == Color.Unspecified) LocalContentColor.current else color,
        animationSpec = tween(200),
        label = "smoothTextColor"
    )
    AnimatedContent(
        targetState = text,
        modifier = modifier.animateContentSize(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMedium)),
        transitionSpec = {
            (fadeIn(tween(200)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 4 })
                .togetherWith(fadeOut(tween(130)) + slideOutVertically(tween(140)) { -it / 5 })
        },
        label = "smoothText"
    ) { target ->
        Text(
            text = target,
            style = style,
            color = animatedColor,
            maxLines = maxLines,
            overflow = if (maxLines < Int.MAX_VALUE) TextOverflow.Ellipsis else TextOverflow.Clip
        )
    }
}

@Composable
internal fun TonalPillChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily = FontFamily.Default,
    horizontalPadding: Dp = 12.dp
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.94f)
    val bg by animateColorAsState(
        if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
        tween(180),
        label = "pillChipBg"
    )
    val fg by animateColorAsState(
        if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
        tween(180),
        label = "pillChipFg"
    )
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier
            .heightIn(min = 34.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        shape = RoundedCornerShape(10.dp),
        color = bg,
        contentColor = fg
    ) {
        Box(Modifier.padding(horizontal = horizontalPadding, vertical = 6.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontFamily = fontFamily,
                style = MaterialTheme.typography.labelLarge,
                fontSize = 13.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun GlassCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    border: BorderStroke? = null,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = border
    ) {
        content()
    }
}

@Composable internal fun PanelSurface(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    border: BorderStroke? = null,
    content: @Composable () -> Unit
) {
    GlassCard(modifier = modifier, containerColor = containerColor, border = border, content = content)
}

@Composable internal fun Glyph(id: Int, modifier: Modifier = Modifier, description: String? = null) {
    Image(painterResource(id), description, modifier.size(21.dp))
}

@Composable internal fun TintedGlyph(
    id: Int,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    description: String? = null
) {
    Image(
        painter = painterResource(id),
        contentDescription = description,
        modifier = modifier.size(18.dp),
        colorFilter = ColorFilter.tint(tint)
    )
}

@Composable internal fun DinoAppBadge(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    description: String? = null
) {
    Image(
        painter = painterResource(R.drawable.windows_app_icon),
        contentDescription = description,
        modifier = modifier.clip(RoundedCornerShape(cornerRadius)),
        contentScale = ContentScale.Fit
    )
}

@Composable internal fun LauncherAppBadge(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 21.5.dp,
    description: String? = null
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(Color(0xFF263541)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.launcher_foreground),
            contentDescription = description,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.42f; scaleY = 1.42f },
            contentScale = ContentScale.Crop
        )
    }
}

@Composable internal fun LiveClockGlyph(
    tint: Color,
    modifier: Modifier = Modifier
) {
    var tickMin by remember { mutableLongStateOf(System.currentTimeMillis() / 60000L) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            tickMin = now / 60000L
            kotlinx.coroutines.delay((60000L - (now % 60000L)).coerceAtLeast(100L))
        }
    }
    val cal = remember(tickMin) { java.util.Calendar.getInstance() }
    val hour = cal.get(java.util.Calendar.HOUR)
    val minute = cal.get(java.util.Calendar.MINUTE)
    Canvas(modifier.size(19.dp)) {
        val r = size.minDimension * 0.43f
        val strokeW = 1.75.dp.toPx()
        drawCircle(color = tint.copy(alpha = 0.22f), radius = r, center = center)
        drawCircle(color = tint, radius = r, center = center, style = Stroke(width = strokeW))
        val minAngle = Math.toRadians((minute * 6f - 90f).toDouble())
        val hrAngle = Math.toRadians(((hour + minute / 60f) * 30f - 90f).toDouble())
        val minLen = r * 0.62f
        val hrLen = r * 0.42f
        drawLine(
            color = tint,
            start = center,
            end = Offset(
                center.x + kotlin.math.cos(hrAngle).toFloat() * hrLen,
                center.y + kotlin.math.sin(hrAngle).toFloat() * hrLen
            ),
            strokeWidth = strokeW,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = center,
            end = Offset(
                center.x + kotlin.math.cos(minAngle).toFloat() * minLen,
                center.y + kotlin.math.sin(minAngle).toFloat() * minLen
            ),
            strokeWidth = strokeW * 0.9f,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
    }
}

@Composable internal fun SettingsPanel(
    title: String,
    expanded: Boolean,
    toggle: () -> Unit,
    icon: Int? = null,
    leadingContent: (@Composable (Color) -> Unit)? = null,
    summaryTag: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val iconTint by animateColorAsState(
        targetValue = if (expanded) colors.primary else colors.onSurfaceVariant,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "panelIconTint"
    )
    val inactiveBg = androidx.compose.ui.graphics.lerp(colors.surfaceContainer, colors.surfaceContainerLow, 0.25f)
    val activeBg = androidx.compose.ui.graphics.lerp(
        androidx.compose.ui.graphics.lerp(colors.surfaceContainerHigh, colors.secondaryContainer, 0.20f),
        colors.primaryContainer,
        0.14f
    )
    val panelBg by animateColorAsState(
        targetValue = if (expanded) activeBg else inactiveBg,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "panelBg"
    )
    PanelSurface(
        containerColor = panelBg
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = toggle)
                    .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                    .padding(horizontal = 18.dp)
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (leadingContent != null) {
                    leadingContent(iconTint)
                } else if (icon != null) {
                    TintedGlyph(
                        id = icon,
                        modifier = Modifier.size(19.dp),
                        tint = iconTint
                    )
                }
                Text(
                    title,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                AnimatedVisibility(
                    visible = !expanded && !summaryTag.isNullOrBlank(),
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(110))
                ) {
                    Text(
                        summaryTag.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Chevron(expanded)
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(
                    tween(durationMillis = 250, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Top
                ) + fadeIn(tween(180, easing = FastOutSlowInEasing)),
                exit = shrinkVertically(
                    tween(durationMillis = 250, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Top
                ) + fadeOut(tween(140))
            ) {
                Column(
                    Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = content
                )
            }
        }
    }
}

internal enum class SegmentPos { Single, Top, Middle, Bottom }

private fun segmentShape(pos: SegmentPos) = when (pos) {
    SegmentPos.Single -> RoundedCornerShape(16.dp)
    SegmentPos.Top -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
    SegmentPos.Middle -> RoundedCornerShape(6.dp)
    SegmentPos.Bottom -> RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 16.dp, bottomEnd = 16.dp)
}

@Composable internal fun ExpressiveGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        content = content
    )
}

@Composable internal fun ExpressiveTile(
    pos: SegmentPos = SegmentPos.Single,
    modifier: Modifier = Modifier,
    verticalPadding: Dp = 7.dp,
    verticalSpacing: Dp = 4.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = segmentShape(pos),
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = verticalPadding),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            content = content
        )
    }
}

@Composable internal fun InsetGroupCard(
    modifier: Modifier = Modifier,
    verticalPadding: Dp = 10.dp,
    verticalSpacing: Dp = 4.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    ExpressiveTile(
        pos = SegmentPos.Single,
        modifier = modifier,
        verticalPadding = verticalPadding,
        verticalSpacing = verticalSpacing,
        content = content
    )
}

@Composable internal fun ShimmerTileButton(
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Add Quick Settings tile",
    icon: Int = R.drawable.ic_screensaver_duotone
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.96f)
    val transition = rememberInfiniteTransition(label = "tileShimmer")
    val shimmerPhase by transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "tileShimmerX"
    )
    Surface(
        onClick = onTap,
        interactionSource = interaction,
        modifier = modifier
            .clip(CircleShape)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        shape = CircleShape,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer
    ) {
        Row(
            modifier = Modifier
                .drawWithContent {
                    drawContent()
                    val center = size.width * shimmerPhase
                    val span = size.width * 0.36f
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.14f),
                                Color.Transparent
                            ),
                            start = Offset(center - span, 0f),
                            end = Offset(center + span, size.height)
                        )
                    )
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            TintedGlyph(icon, Modifier.size(17.dp), tint = colors.onSecondaryContainer)
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSecondaryContainer,
                maxLines = 1
            )
        }
    }
}

@Composable internal fun QuickAccessTileButton(
    label: String,
    icon: Int,
    modifier: Modifier = Modifier,
    onTap: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.96f)
    Surface(
        onClick = onTap,
        interactionSource = interaction,
        modifier = modifier
            .height(42.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.48f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            TintedGlyph(icon, Modifier.size(16.dp), tint = colors.primary)
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                color = colors.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable internal fun ShimmerResetButton(
    armed: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.96f)
    val bg by animateColorAsState(
        targetValue = if (armed) Color(0xFF7D202B) else colors.errorContainer,
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "resetBg"
    )
    val fg by animateColorAsState(
        targetValue = if (armed) Color(0xFFFFE5E4) else colors.error,
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "resetFg"
    )
    val shimmerPhase = if (armed) {
        val transition = rememberInfiniteTransition(label = "resetShimmer")
        transition.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1250, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "resetShimmerX"
        ).value
    } else {
        -1f
    }

    Surface(
        onClick = onTap,
        interactionSource = interaction,
        modifier = modifier
            .clip(CircleShape)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .semantics {
                contentDescription = if (armed) "Sure? Tap again to reset everything" else "Reset defaults"
            },
        shape = CircleShape,
        color = bg,
        contentColor = fg
    ) {
        Row(
            modifier = Modifier
                .drawWithContent {
                    drawContent()
                    if (armed) {
                        val center = size.width * shimmerPhase
                        val span = size.width * 0.42f
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.22f),
                                    Color.Transparent
                                ),
                                start = Offset(center - span, 0f),
                                end = Offset(center + span, size.height)
                            )
                        )
                    }
                }
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            TintedGlyph(R.drawable.backup_restore, Modifier.size(18.dp), tint = fg)
            Spacer(Modifier.width(8.dp))
            SmoothText(
                text = if (armed) "Sure? Tap again" else "Reset defaults",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable internal fun Chevron(up: Boolean) {
    val colors = MaterialTheme.colorScheme
    val pillBg by animateColorAsState(
        targetValue = if (up) {
            androidx.compose.ui.graphics.lerp(colors.primaryContainer, colors.surfaceContainerHighest, 0.30f)
        } else {
            androidx.compose.ui.graphics.lerp(colors.surfaceContainerHigh, colors.secondaryContainer, 0.08f)
        },
        animationSpec = tween(200),
        label = "chevronPillBg"
    )
    val tint by animateColorAsState(
        targetValue = if (up) colors.onPrimaryContainer else colors.onSurfaceVariant,
        animationSpec = tween(200),
        label = "chevronTint"
    )
    val rotation by animateFloatAsState(
        if (up) 180f else 0f,
        spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
        label = "Chevron"
    )
    Surface(
        modifier = Modifier.size(32.dp),
        shape = RoundedCornerShape(10.dp),
        color = pillBg
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(15.dp).rotate(rotation)) {
                val mid = center
                val a = mid.copy(x = mid.x - size.width * .28f, y = mid.y - size.height * .12f)
                val b = mid.copy(y = mid.y + size.height * .15f)
                drawLine(tint, a, b, 1.8.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(tint, b, a.copy(x = size.width - a.x), 1.8.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }
}

@Composable internal fun SquiggleDivider(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.44f),
    period: Dp = 18.dp,
    amplitude: Dp = 2.6.dp,
    strokeWidth: Dp = 2.dp
) {
    val transition = rememberInfiniteTransition(label = "squiggleDivider")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "squigglePhase"
    )
    val wavePath = remember { Path() }
    Canvas(modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(4.dp))) {
        val w = size.width
        val cy = size.height / 2f
        if (w <= 1f) return@Canvas
        val periodPx = period.toPx()
        val halfPeriod = periodPx / 2f
        val amp = amplitude.toPx()
        val shift = phase * periodPx
        wavePath.reset()
        var x = -periodPx - shift
        var up = true
        wavePath.moveTo(x, cy + amp)
        while (x < w + periodPx) {
            val nextX = x + halfPeriod
            val nextY = if (up) cy - amp else cy + amp
            wavePath.lineTo(nextX, nextY)
            x = nextX
            up = !up
        }
        drawPath(
            path = wavePath,
            color = color,
            style = Stroke(
                width = strokeWidth.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round
            )
        )
    }
}

@Composable internal fun FacePicker(selected: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val labels = listOf("Flip", "Rotary", "Dino", "Ambient")
    val density = LocalDensity.current
    val gap = 4.dp
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLow
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(gap).selectableGroup()) {
            val minSlot = 24.dp + with(density) { 48.sp.toDp() }
            val columns = if (maxWidth >= minSlot * faces.size + gap * (faces.size - 1)) faces.size else 2
            val width = (maxWidth - gap * (columns - 1)) / columns
            val height = maxOf(48.dp, with(density) { 20.sp.toDp() } + 12.dp)
            // Reflow immediately on rotation. Animate transitions between selected tabs with our spring.
            val target = with(density) {
                IntOffset(
                    ((width + gap) * (selected % columns)).roundToPx(),
                    ((height + gap) * (selected / columns)).roundToPx()
                )
            }
            key(columns, maxWidth, height) {
                val offset by animateIntOffsetAsState(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow),
                    label = "Selected clock"
                )
                Spacer(
                    Modifier
                        .offset { offset }
                        .size(width, height)
                        .background(colors.secondaryContainer, CircleShape)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                faces.indices.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { index ->
                            val active = selected == index
                            val tint by animateColorAsState(
                                if (active) colors.onSecondaryContainer else colors.onSurfaceVariant,
                                tween(160),
                                label = "Clock label"
                            )
                            val labelScale by animateFloatAsState(
                                if (active) 1.02f else 0.97f,
                                spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
                                label = "Clock scale"
                            )
                            Row(
                                modifier = Modifier
                                    .size(width, height)
                                    .clip(CircleShape)
                                    .selectable(active, role = Role.Tab, onClick = { onSelect(index) })
                                    .semantics { contentDescription = faces[index] }
                                    .graphicsLayer { scaleX = labelScale; scaleY = labelScale },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Glyph(faceIcons[index], Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    labels[index],
                                    style = MaterialTheme.typography.labelMedium,
                                    color = tint,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun rememberPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.92f
): Float {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "pressScale"
    )
    return scale
}

@Composable internal fun HideLauncherCallout(
    visible: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    var targetVisible by remember { mutableStateOf(visible) }
    LaunchedEffect(visible) { targetVisible = visible }
    val anim by animateFloatAsState(
        targetValue = if (targetVisible) 1f else 0f,
        animationSpec = if (targetVisible) {
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(durationMillis = 150, easing = FastOutSlowInEasing)
        },
        label = "hideCalloutAnim"
    )
    val mounted = visible || anim > 0.02f
    Box(Modifier.fillMaxWidth()) {
        content()
        if (mounted) {
            val marginPx = with(density) { 12.dp.roundToPx() }
            val gapPx = with(density) { 4.dp.roundToPx() }
            var tailCenterOffsetPx by remember { mutableIntStateOf(0) }
            var placedAbove by remember { mutableStateOf(true) }
            val provider = remember(marginPx, gapPx, density) {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize
                    ): IntOffset {
                        val x = (anchorBounds.right - popupContentSize.width)
                            .coerceIn(marginPx, (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx))
                        val aboveY = anchorBounds.top - popupContentSize.height - gapPx
                        val fitsAbove = aboveY >= marginPx
                        placedAbove = fitsAbove
                        val y = if (fitsAbove) aboveY else (anchorBounds.bottom + gapPx)
                        val edgePadPx = with(density) { 24.dp.roundToPx() }
                        val switchTargetX = anchorBounds.right - with(density) { 26.dp.roundToPx() }
                        tailCenterOffsetPx = (switchTargetX - x).coerceIn(
                            edgePadPx,
                            (popupContentSize.width - edgePadPx).coerceAtLeast(edgePadPx)
                        )
                        return IntOffset(x, y)
                    }
                }
            }
            Popup(
                popupPositionProvider = provider,
                onDismissRequest = onDismiss,
                properties = PopupProperties(focusable = true)
            ) {
                val maxW = (LocalConfiguration.current.screenWidthDp - 24).coerceIn(220, 312).dp
                val maxH = (LocalConfiguration.current.screenHeightDp * 0.65f).coerceAtLeast(180f).dp
                val bubbleBg = colors.surfaceContainerHigh
                val bubbleBorder = androidx.compose.ui.graphics.lerp(colors.outlineVariant, colors.primary, 0.25f)
                Column(
                    modifier = Modifier
                        .widthIn(max = maxW)
                        .padding(horizontal = 4.dp)
                        .graphicsLayer {
                            val p = anim.coerceIn(0f, 1f)
                            val s = 0.88f + 0.12f * p
                            transformOrigin = TransformOrigin(0.86f, if (placedAbove) 1f else 0f)
                            scaleX = s
                            scaleY = s
                            translationY = if (placedAbove) (1f - p) * 6.dp.toPx() else -(1f - p) * 6.dp.toPx()
                            alpha = p
                        },
                    horizontalAlignment = Alignment.Start
                ) {
                    if (!placedAbove) {
                        Canvas(
                            Modifier
                                .offset {
                                    IntOffset(
                                        (tailCenterOffsetPx - with(density) { 9.dp.roundToPx() }).coerceAtLeast(0),
                                        with(density) { 1.dp.roundToPx() }
                                    )
                                }
                                .size(18.dp, 9.dp)
                        ) {
                            val fill = Path().apply {
                                moveTo(0f, size.height)
                                lineTo(size.width / 2f, 0f)
                                lineTo(size.width, size.height)
                                close()
                            }
                            val edge = Path().apply {
                                moveTo(0f, size.height)
                                lineTo(size.width / 2f, 0f)
                                lineTo(size.width, size.height)
                            }
                            drawPath(fill, color = bubbleBg)
                            drawPath(
                                edge,
                                color = bubbleBorder,
                                style = Stroke(width = 1.2.dp.toPx(), join = androidx.compose.ui.graphics.StrokeJoin.Round)
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier.heightIn(max = maxH),
                        shape = RoundedCornerShape(16.dp),
                        color = bubbleBg,
                        border = BorderStroke(1.2.dp, bubbleBorder)
                    ) {
                        Column(
                            Modifier.verticalScroll(rememberScrollState()).padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        "Important!",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.onSurface
                                    )
                                    Text(
                                        "If hidden, DinoScreener can only be opened from Android’s screensaver settings.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    val cancelInt = remember { MutableInteractionSource() }
                                    val cancelScale = rememberPressScale(cancelInt, 0.90f)
                                    Surface(
                                        onClick = onDismiss,
                                        interactionSource = cancelInt,
                                        modifier = Modifier.size(34.dp).graphicsLayer { scaleX = cancelScale; scaleY = cancelScale },
                                        shape = RoundedCornerShape(9.dp),
                                        color = colors.surfaceContainer,
                                        border = BorderStroke(1.dp, colors.outlineVariant)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            TintedGlyph(R.drawable.close, Modifier.size(15.dp), tint = colors.onSurfaceVariant, description = "Cancel")
                                        }
                                    }
                                    val okInt = remember { MutableInteractionSource() }
                                    val okScale = rememberPressScale(okInt, 0.90f)
                                    Surface(
                                        onClick = onConfirm,
                                        interactionSource = okInt,
                                        modifier = Modifier.size(34.dp).graphicsLayer { scaleX = okScale; scaleY = okScale },
                                        shape = RoundedCornerShape(9.dp),
                                        color = colors.primaryContainer,
                                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.65f))
                                    ) {
                                        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Confirm hide from launcher" }) {
                                            val path = Path().apply {
                                                moveTo(size.width * 0.28f, size.height * 0.52f)
                                                lineTo(size.width * 0.44f, size.height * 0.68f)
                                                lineTo(size.width * 0.74f, size.height * 0.34f)
                                            }
                                            drawPath(
                                                path,
                                                color = colors.onPrimaryContainer,
                                                style = Stroke(
                                                    width = 2.dp.toPx(),
                                                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                                                    join = androidx.compose.ui.graphics.StrokeJoin.Round
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp),
                                color = colors.surfaceContainer,
                                border = BorderStroke(0.8.dp, colors.outlineVariant.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    buildAnnotatedString {
                                        append("Android 10+ ")
                                        withStyle(SpanStyle(color = colors.error, fontWeight = FontWeight.SemiBold)) {
                                            append("may")
                                        }
                                        append(" keep a launcher icon.")
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                    if (placedAbove) {
                        Canvas(
                            Modifier
                                .offset {
                                    IntOffset(
                                        (tailCenterOffsetPx - with(density) { 9.dp.roundToPx() }).coerceAtLeast(0),
                                        -with(density) { 1.dp.roundToPx() }
                                    )
                                }
                                .size(18.dp, 9.dp)
                        ) {
                            val fill = Path().apply {
                                moveTo(0f, 0f)
                                lineTo(size.width / 2f, size.height)
                                lineTo(size.width, 0f)
                                close()
                            }
                            val edge = Path().apply {
                                moveTo(0f, 0f)
                                lineTo(size.width / 2f, size.height)
                                lineTo(size.width, 0f)
                            }
                            drawPath(fill, color = bubbleBg)
                            drawPath(
                                edge,
                                color = bubbleBorder,
                                style = Stroke(width = 1.2.dp.toPx(), join = androidx.compose.ui.graphics.StrokeJoin.Round)
                            )
                        }
                    }
                }
            }
        }
    }
}

internal data class OrbMoodChoice(
    val key: String,
    val label: String,
    val swatches: List<Color>
)

@Composable
private fun SwatchTriplet(colors: List<Color>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy((-4).dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        colors.take(3).forEach { c ->
            Box(
                Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(c)
                    .border(1.dp, Color(0x55000000), CircleShape)
            )
        }
    }
}

@Composable
internal fun OrbMoodDropdown(
    selectedKey: String,
    choices: List<OrbMoodChoice>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable { mutableStateOf(false) }
    val active = choices.firstOrNull { it.key == selectedKey } ?: choices.first()
    val rot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "orbDropdownArrow"
    )
    Column(modifier = modifier.fillMaxWidth()) {
        Surface(
            onClick = { expanded = !expanded },
            shape = RoundedCornerShape(12.dp),
            color = colors.surfaceContainerHigh,
            border = if (expanded) BorderStroke(1.dp, colors.primary.copy(alpha = 0.42f)) else null
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SwatchTriplet(active.swatches)
                Text(
                    text = active.label,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                Canvas(Modifier.size(14.dp).rotate(rot)) {
                    val mid = center
                    val a = mid.copy(x = mid.x - size.width * .28f, y = mid.y - size.height * .12f)
                    val b = mid.copy(y = mid.y + size.height * .15f)
                    drawLine(colors.onSurfaceVariant, a, b, 1.7.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                    drawLine(colors.onSurfaceVariant, b, a.copy(x = size.width - a.x), 1.7.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                }
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(200, easing = FastOutSlowInEasing)) + fadeIn(tween(170)),
            exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(120))
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceContainerHighest
            ) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    choices.forEach { choice ->
                        val isSelected = choice.key == selectedKey
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    expanded = false
                                    onSelect(choice.key)
                                }
                                .background(if (isSelected) colors.secondaryContainer.copy(alpha = 0.55f) else Color.Transparent)
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height(16.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) colors.primary else Color.Transparent)
                            )
                            SwatchTriplet(choice.swatches)
                            Text(
                                text = choice.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) colors.onSecondaryContainer else colors.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun OrbMotionPreview(
    mood: String,
    driftSpeedKey: String,
    rainbowSpeedKey: String,
    staticPalette: IntArray,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val animatorScale = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
    }
    var motionPhase by remember { mutableDoubleStateOf(0.0) }
    var rainbowPhase by remember { mutableDoubleStateOf(0.0) }
    val currentMood by rememberUpdatedState(mood)
    val currentDrift by rememberUpdatedState(driftSpeedKey)
    val currentRainbow by rememberUpdatedState(rainbowSpeedKey)
    val shouldAnimate = active && animatorScale > 0f

    LaunchedEffect(shouldAnimate) {
        if (!shouldAnimate) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L) {
                    val dt = ((frameNs - lastNs) / 1_000_000_000.0).coerceIn(0.0, 0.05)
                    motionPhase = (motionPhase + dt * orbDriftSpeedFactor(currentDrift)) % 2.4
                    if (currentMood == "rainbow") {
                        rainbowPhase = (rainbowPhase + dt / orbRainbowPeriodSec(currentRainbow)) % 1.0
                    }
                }
                lastNs = frameNs
            }
        }
    }

    val liveRainbow = remember { IntArray(3) }
    Canvas(
        modifier
            .width(96.dp)
            .height(20.dp)
            .semantics { contentDescription = "Live orb palette and drift preview" }
    ) {
        val colorsArgb = if (mood == "rainbow") {
            blendRainbowOrbPalette(rainbowPhase, liveRainbow)
            liveRainbow
        } else {
            staticPalette
        }
        val pillW = 28.dp.toPx()
        val pillH = 8.dp.toPx()
        val gap = 6.dp.toPx()
        val stride = pillW + gap
        val radius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        val startX = (size.width - (pillW * 3f + gap * 2f)).coerceAtLeast(0f)
        val topY = center.y - pillH / 2f
        val p = motionPhase
        for (i in 0 until 3) {
            val alpha = if (shouldAnimate) {
                val wave = sin(2.0 * PI * (p / 2.4 - i / 3.0)).toFloat()
                (0.83f + 0.17f * wave).coerceIn(0f, 1f)
            } else {
                0.92f
            }
            drawRoundRect(
                color = Color(colorsArgb[i]).copy(alpha = alpha),
                topLeft = Offset(startX + stride * i, topY),
                size = Size(pillW, pillH),
                cornerRadius = radius
            )
        }
    }
}

@Composable internal fun InfoIcon() {
    val tint=MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(21.dp).semantics {contentDescription="About DinoScreener"}){
        drawCircle(tint,size.width*.42f,style=Stroke(1.75.dp.toPx()))
        drawCircle(tint,1.2.dp.toPx(),center.copy(y=size.height*.33f))
        drawLine(tint,center.copy(y=size.height*.49f),center.copy(y=size.height*.69f),1.8.dp.toPx(),androidx.compose.ui.graphics.StrokeCap.Round)
    }
}
