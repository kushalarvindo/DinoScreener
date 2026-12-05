package com.kushalarvindo.dinoscreener

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.CancellationException
import java.util.Locale
import kotlin.math.hypot

private val swatches = listOf(
    "Slate" to SLATE, "Lilac" to 0xffaf96e3.toInt(),
    "Fern" to 0xff79ad91.toInt(), "Apricot" to 0xffe3a176.toInt()
)

private val pickerPresets = listOf(
    SLATE, 0xff80caff.toInt(), 0xffaf96e3.toInt(), 0xff9cd8b3.toInt(),
    0xff79ad91.toInt(), 0xfff3be84.toInt(), 0xfff28b82.toInt(), 0xfffdd663.toInt()
)

internal fun SharedPreferences.systemInterfaceColors(): Boolean =
    Build.VERSION.SDK_INT >= 31 && getBoolean("uiSystemColors", getBoolean("deviceColors", true))

internal fun SharedPreferences.recentColors(): List<Int> {
    val raw = getString("recentColors", "").orEmpty()
    if (raw.isBlank()) return emptyList()
    return raw.split(',')
        .mapNotNull { it.trim().removePrefix("#").toIntOrNull(16)?.or(0xff000000.toInt()) }
        .distinct()
        .take(6)
}

internal fun SharedPreferences.rememberCustomColor(color: Int) {
    val opaque = color or 0xff000000.toInt()
    val updated = (listOf(opaque) + recentColors().filter { it != opaque }).take(6)
    edit().putString(
        "recentColors",
        updated.joinToString(",") { String.format(Locale.ROOT, "%06X", it and 0xffffff) }
    ).apply()
}

internal fun Context.interfaceColors(system: Boolean, seed: Int): ColorScheme {
    if (system && Build.VERSION.SDK_INT >= 31) {
        val neutral = getColor(android.R.color.system_neutral2_500)
        return dynamicDarkColorScheme(this).clockSurfaces(neutral)
    }
    val lab = DoubleArray(3)
    ColorUtils.colorToLAB(seed, lab)
    val chroma = hypot(lab[1], lab[2])
    fun tone(lightness: Int, saturation: Int): Color {
        val scale = saturation.coerceAtMost(64) / chroma.coerceAtLeast(1.0)
        val strength = scale.coerceAtMost(1.0)
        return Color(ColorUtils.LABToColor(lightness.toDouble(), lab[1] * strength, lab[2] * strength))
    }
    return darkColorScheme(
        primary = tone(80, 48), onPrimary = tone(20, 40),
        primaryContainer = tone(30, 40), onPrimaryContainer = tone(90, 28),
        secondary = tone(80, 18), onSecondary = tone(20, 18),
        secondaryContainer = tone(30, 18), onSecondaryContainer = tone(90, 16),
        tertiary = tone(84, 28), onTertiary = tone(18, 24),
        tertiaryContainer = tone(32, 24), onTertiaryContainer = tone(92, 18),
        inverseSurface = tone(90, 4), inverseOnSurface = tone(18, 4), inversePrimary = tone(40, 40),
        error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
        errorContainer = Color(0xFF4F2429), onErrorContainer = Color(0xFFFFDAD6)
    ).clockSurfaces(seed)
}

private fun ColorScheme.clockSurfaces(neutral: Int): ColorScheme {
    val lab = DoubleArray(3)
    ColorUtils.colorToLAB(neutral, lab)
    val chroma = hypot(lab[1], lab[2]).coerceAtLeast(1.0)
    fun neutralTone(lightness: Double, maxChroma: Double): Color {
        val scale = (maxChroma / chroma).coerceAtMost(1.0)
        return Color(ColorUtils.LABToColor(lightness, lab[1] * scale, lab[2] * scale))
    }
    val canvas = neutralTone(5.5, 4.5)
    val text = neutralTone(93.0, 5.0)
    return copy(
        background = canvas, onBackground = text,
        surface = canvas, onSurface = text,
        surfaceDim = neutralTone(4.0, 3.0), surfaceBright = neutralTone(24.0, 8.0),
        surfaceContainerLowest = neutralTone(4.0, 3.0),
        surfaceContainerLow = neutralTone(8.5, 4.5),
        surfaceContainer = neutralTone(11.5, 5.5),
        surfaceContainerHigh = neutralTone(16.5, 7.0),
        surfaceContainerHighest = neutralTone(22.0, 8.5),
        surfaceVariant = neutralTone(22.0, 8.5),
        onSurfaceVariant = neutralTone(78.0, 8.0),
        outline = neutralTone(61.0, 8.0), outlineVariant = neutralTone(29.0, 7.0)
    )
}

private val spectrumWheel = listOf(
    Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red
)

@Composable internal fun ColorWheelDot(selectedColor: Int?, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        if (selectedColor != null) {
            val stroke = (this.size.minDimension * 0.14f).coerceAtLeast(1.8.dp.toPx())
            drawCircle(
                brush = Brush.sweepGradient(spectrumWheel),
                radius = radius - stroke / 2f,
                style = Stroke(width = stroke)
            )
            drawCircle(
                color = Color(selectedColor or 0xff000000.toInt()),
                radius = (radius - stroke).coerceAtLeast(1f)
            )
        } else {
            drawCircle(
                brush = Brush.sweepGradient(spectrumWheel),
                radius = radius
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x99FFFFFF), Color.Transparent),
                    radius = radius * 0.72f
                ),
                radius = radius
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun InterfacePalette(
    system: Boolean,
    seed: Int,
    select: (Boolean, Int, Offset) -> Unit
) {
    val context = LocalContext.current
    val prefs = context.prefs()
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    val named = swatches.firstOrNull { it.second == seed }?.first
    var editing by rememberSaveable { mutableStateOf(false) }
    var customChipCenter by remember { mutableStateOf(Offset.Zero) }
    val recent = remember(editing, seed) { prefs.recentColors() }
    val isCustom = !system && named == null
    val activeLabel = when {
        system -> "Wallpaper"
        named != null -> named
        else -> String.format(Locale.ROOT, "#%06X", seed and 0xffffff)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("App colors", style = MaterialTheme.typography.bodyLarge)
        SmoothText(
            text = activeLabel,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceContainerHigh
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)) {
            val fontScale = LocalDensity.current.fontScale
            val useSingleRow = maxWidth >= 224.dp && fontScale <= 1.25f
            val compactRow = useSingleRow && maxWidth < 252.dp
            val boxSize = if (compactRow) 28.dp else 32.dp
            val dotSize = if (compactRow) 24.dp else 28.dp
            val pillHPad = if (compactRow) 10.dp else 14.dp
            @Composable
            fun PaletteStripChips() {
                if (Build.VERSION.SDK_INT >= 31) {
                    var chipOrigin by remember { mutableStateOf(Offset.Zero) }
                    val wallInteraction = remember { MutableInteractionSource() }
                    val wallScale = rememberPressScale(wallInteraction, 0.94f)
                    val pillColor by animateColorAsState(
                        if (system) colors.secondaryContainer else colors.surfaceContainerHighest,
                        tween(180), label = "wallpaperPillBg"
                    )
                    val pillInk by animateColorAsState(
                        if (system) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        tween(180), label = "wallpaperPillFg"
                    )
                    Surface(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            select(true, seed, chipOrigin)
                        },
                        interactionSource = wallInteraction,
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .graphicsLayer { scaleX = wallScale; scaleY = wallScale }
                            .onGloballyPositioned { chipOrigin = it.boundsInRoot().center },
                        shape = CircleShape,
                        color = pillColor,
                        contentColor = pillInk
                    ) {
                        Box(Modifier.padding(horizontal = pillHPad, vertical = 6.dp), contentAlignment = Alignment.Center) {
                            Text("Wallpaper", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 1)
                        }
                    }
                }
                for ((name, color) in swatches) {
                    val selected = !system && name == named
                    var chipOrigin by remember { mutableStateOf(Offset.Zero) }
                    val interaction = remember { MutableInteractionSource() }
                    val bounce = rememberPressScale(interaction)
                    Box(
                        modifier = Modifier
                            .size(boxSize)
                            .graphicsLayer { scaleX = bounce; scaleY = bounce }
                            .onGloballyPositioned { chipOrigin = it.boundsInRoot().center }
                            .clip(CircleShape)
                            .clickable(interactionSource = interaction, indication = null) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                select(false, color, chipOrigin)
                            }
                            .semantics { contentDescription = "$name app color" },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .size(dotSize)
                                .clip(CircleShape)
                                .background(Color(color), CircleShape)
                                .then(if (selected) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                        )
                    }
                }
                val wheelInteraction = remember { MutableInteractionSource() }
                val wheelBounce = rememberPressScale(wheelInteraction)
                Box(
                    modifier = Modifier
                        .size(boxSize)
                        .graphicsLayer { scaleX = wheelBounce; scaleY = wheelBounce }
                        .onGloballyPositioned { customChipCenter = it.boundsInRoot().center }
                        .clip(CircleShape)
                        .clickable(interactionSource = wheelInteraction, indication = null) {
                            editing = true
                        }
                        .semantics { contentDescription = "Custom app color" },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(dotSize)
                            .clip(CircleShape)
                            .then(if (isCustom) Modifier.border(2.dp, Color.White, CircleShape) else Modifier),
                        contentAlignment = Alignment.Center
                    ) {
                        ColorWheelDot(
                            selectedColor = if (isCustom) seed else null,
                            size = dotSize
                        )
                    }
                }
            }
            if (useSingleRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PaletteStripChips()
                }
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PaletteStripChips()
                }
            }
        }
    }
    if (editing) {
        ColorPickerDialog(
            title = "Custom app color",
            initialColor = seed,
            recentColors = recent,
            onDismiss = { editing = false },
            onSelect = { picked ->
                prefs.rememberCustomColor(picked)
                select(false, picked, customChipCenter)
                editing = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorPickerDialog(
    title: String,
    initialColor: Int,
    recentColors: List<Int>,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit
) {
    val startArgb = initialColor or 0xff000000.toInt()
    val initHsv = remember(startArgb) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(startArgb, it) }
    }
    var hue by rememberSaveable(startArgb) { mutableFloatStateOf(initHsv[0]) }
    var sat by rememberSaveable(startArgb) { mutableFloatStateOf(initHsv[1]) }
    var value by rememberSaveable(startArgb) { mutableFloatStateOf(initHsv[2]) }
    var hexInput by rememberSaveable(startArgb) {
        mutableStateOf(String.format(Locale.ROOT, "%06X", startArgb and 0xffffff))
    }

    fun applyHsv(h: Float, s: Float, v: Float) {
        hue = h.coerceIn(0f, 360f)
        sat = s.coerceIn(0f, 1f)
        value = v.coerceIn(0f, 1f)
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
        hexInput = String.format(Locale.ROOT, "%06X", argb and 0xffffff)
    }

    fun applyArgb(argb: Int) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(argb or 0xff000000.toInt(), hsv)
        applyHsv(hsv[0], hsv[1], hsv[2])
    }

    val currentArgb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
    val pureHueColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
    val cleanHex = hexInput.trim().removePrefix("#")
    val validRgb = cleanHex.takeIf { it.length == 6 && it.all { d -> d in "0123456789abcdefABCDEF" } }?.toIntOrNull(16)

    val view = LocalView.current
    var targetShown by remember { mutableStateOf(false) }
    var dismissing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { targetShown = true }
    val morphProgress by animateFloatAsState(
        targetValue = if (targetShown) 1f else 0f,
        animationSpec = if (targetShown) {
            spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(durationMillis = 190, easing = FastOutSlowInEasing)
        },
        label = "pickerMorph"
    )
    LaunchedEffect(dismissing, morphProgress) {
        if (dismissing && morphProgress <= 0.02f) {
            onDismiss()
        }
    }
    fun triggerDismiss() {
        if (!dismissing) {
            dismissing = true
            targetShown = false
        }
    }

    Dialog(onDismissRequest = { triggerDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ClockTheme(MaterialTheme.colorScheme) {
            var backProgress by remember { mutableFloatStateOf(0f) }
            var backEdge by remember { mutableIntStateOf(0) }
            PredictiveBackHandler(enabled = !dismissing) { progress ->
                try {
                    progress.collect { event ->
                        backProgress = event.progress
                        backEdge = event.swipeEdge
                    }
                    onDismiss()
                } catch (_: CancellationException) {
                    backProgress = 0f
                }
            }
            val shiftPx = with(LocalDensity.current) { 28.dp.toPx() }
            Box(Modifier.fillMaxSize()) {
                Spacer(
                    Modifier.matchParentSize()
                        .background(Color(0x99000000).copy(alpha = 0.62f * morphProgress * (1f - backProgress)))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { triggerDismiss() }
                        )
                )
                Box(
                    Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                GlassCard(
                    Modifier.widthIn(max = 420.dp).fillMaxWidth().graphicsLayer {
                        val open = morphProgress.coerceIn(0f, 1f)
                        val scale = (0.86f + 0.14f * open) * (1f - 0.11f * backProgress)
                        transformOrigin = if (backProgress > 0.01f) TransformOrigin.Center else TransformOrigin(0.5f, 0.56f)
                        scaleX = scale
                        scaleY = scale
                        translationX = (if (backEdge == 0) shiftPx else -shiftPx) * backProgress
                        alpha = ((open - 0.05f) / 0.95f).coerceIn(0f, 1f) * (1f - 0.14f * backProgress)
                    }
                ) {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Row(Modifier.height(26.dp).clip(CircleShape)) {
                                        Box(Modifier.width(24.dp).fillMaxHeight().background(Color(startArgb)))
                                        Box(Modifier.width(24.dp).fillMaxHeight().background(Color(currentArgb)))
                                    }
                                }
                                Surface(
                                    modifier = Modifier.size(30.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    IconButton(onClick = { triggerDismiss() }, modifier = Modifier.fillMaxSize()) {
                                        Glyph(R.drawable.close, description = "Close color picker")
                                    }
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(168.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Brush.horizontalGradient(listOf(Color.White, pureHueColor)))
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        fun pick(pos: Offset) {
                                            applyHsv(
                                                hue,
                                                (pos.x / size.width).coerceIn(0f, 1f),
                                                (1f - pos.y / size.height).coerceIn(0f, 1f)
                                            )
                                        }
                                        pick(down.position)
                                        drag(down.id) { change ->
                                            change.consume()
                                            pick(change.position)
                                        }
                                    }
                                }
                        ) {
                            Spacer(
                                Modifier.fillMaxSize()
                                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                            )
                            Canvas(Modifier.fillMaxSize()) {
                                val center = Offset(sat * size.width, (1f - value) * size.height)
                                drawCircle(Color(currentArgb), 9.dp.toPx(), center)
                                drawCircle(Color.White, 9.dp.toPx(), center, style = Stroke(2.5.dp.toPx()))
                                drawCircle(Color(0x66000000), 10.5.dp.toPx(), center, style = Stroke(1.dp.toPx()))
                            }
                        }

                        val hueSpectrum = remember {
                            listOf(
                                Color.Red, Color.Yellow, Color.Green, Color.Cyan,
                                Color.Blue, Color.Magenta, Color.Red
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                                .clip(CircleShape)
                                .background(Brush.horizontalGradient(hueSpectrum))
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        fun pick(pos: Offset) {
                                            val h = (pos.x / size.width).coerceIn(0f, 1f) * 360f
                                            applyHsv(h, sat, value)
                                        }
                                        pick(down.position)
                                        drag(down.id) { change ->
                                            change.consume()
                                            pick(change.position)
                                        }
                                    }
                                }
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                val x = (hue / 360f) * size.width
                                val c = Offset(x.coerceIn(11.dp.toPx(), size.width - 11.dp.toPx()), size.height / 2f)
                                drawCircle(pureHueColor, 9.dp.toPx(), c)
                                drawCircle(Color.White, 9.dp.toPx(), c, style = Stroke(2.5.dp.toPx()))
                                drawCircle(Color(0x66000000), 10.5.dp.toPx(), c, style = Stroke(1.dp.toPx()))
                            }
                        }

                        if (recentColors.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Recent", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    recentColors.forEach { color ->
                                        val selected = (currentArgb and 0xffffff) == (color and 0xffffff)
                                            val hex = String.format(Locale.ROOT, "#%06X", color and 0xffffff)
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(color), CircleShape)
                                                    .then(if (selected) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                                                    .semantics { contentDescription = "Recent color $hex" }
                                                    .clickable {
                                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                        applyArgb(color)
                                                    }
                                            )
                                    }
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Palette", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                pickerPresets.forEach { color ->
                                    val selected = (currentArgb and 0xffffff) == (color and 0xffffff)
                                    val hex = String.format(Locale.ROOT, "#%06X", color and 0xffffff)
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(Color(color), CircleShape)
                                            .then(if (selected) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                                            .semantics { contentDescription = "Preset color $hex" }
                                            .clickable {
                                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                applyArgb(color)
                                            }
                                    )
                                }
                            }
                        }

                        TextField(
                            value = hexInput,
                            onValueChange = { next ->
                                hexInput = next
                                val parsed = next.trim().removePrefix("#")
                                    .takeIf { it.length == 6 && it.all { c -> c in "0123456789abcdefABCDEF" } }
                                    ?.toIntOrNull(16)
                                if (parsed != null) {
                                    val hsv = FloatArray(3)
                                    android.graphics.Color.colorToHSV(parsed or 0xff000000.toInt(), hsv)
                                    hue = hsv[0]; sat = hsv[1]; value = hsv[2]
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            singleLine = true,
                            label = { Text("Hex") },
                            prefix = { Text("#") },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent
                            ),
                            trailingIcon = {
                                Spacer(
                                    Modifier.size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color(validRgb?.or(0xff000000.toInt()) ?: currentArgb), CircleShape)
                                )
                            }
                        )

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(onClick = { triggerDismiss() }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                            FilledTonalButton(
                                enabled = validRgb != null,
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    val finalArgb = (validRgb ?: (currentArgb and 0xffffff)) or 0xff000000.toInt()
                                    onSelect(finalArgb)
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Apply") }
                        }
                    }
                }
                }
            }
        }
    }
}
