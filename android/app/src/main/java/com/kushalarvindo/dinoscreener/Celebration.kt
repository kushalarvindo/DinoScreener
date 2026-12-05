package com.kushalarvindo.dinoscreener

import android.os.SystemClock
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

private val pastels = listOf(0xfff1d7d1, 0xffe1b9eb, 0xffeea9cb, 0xfff2bd9e, 0xffa6dfb2,
    0xff9ad4dc, 0xffabc6e2, 0xffcfc7ed).map { Color(it) }
internal data class ConfettiPiece(val x: Float, val y: Float, val spin: Float, val color: Color, val shape: Int)
internal data class ConfettiBurst(val start: Long, val origin: Offset, val pieces: List<ConfettiPiece>)

@Stable
internal class ConfettiState {
    val bursts = mutableStateListOf<ConfettiBurst>()
    val now = mutableLongStateOf(0L)
    private var taps = 0

    fun trigger(origin: Offset, count: Int = 48) {
        taps++
        if (bursts.size >= 6) bursts.removeAt(0)
        bursts.add(ConfettiBurst(SystemClock.uptimeMillis(), origin, List(count) { i ->
            ConfettiPiece(
                Random.nextFloat(), Random.nextFloat(), Random.nextFloat() * 320f,
                pastels.random(), if ((taps % 5 == 0 || count > 48) && i < 7) 3 else Random.nextInt(3)
            )
        }))
    }
}

@Composable
internal fun ConfettiLayer(state: ConfettiState, modifier: Modifier = Modifier) {
    val dino = ImageBitmap.imageResource(R.drawable.badge_dino)
    LaunchedEffect(state.bursts.isNotEmpty()) {
        while (state.bursts.isNotEmpty()) {
            withFrameMillis { state.now.longValue = SystemClock.uptimeMillis() }
            state.bursts.removeAll { state.now.longValue - it.start >= 2200 }
        }
    }
    if (state.bursts.isEmpty()) return
    Canvas(modifier) {
        state.bursts.forEach { burst ->
            val t = ((state.now.longValue - burst.start) / 2200f).coerceIn(0f, 1f)
            val spread = 1f - (1f - t) * (1f - t) * (1f - t)
            val alpha = ((1f - t) * 4f).coerceAtMost(1f)
            burst.pieces.forEach { piece ->
                val x = burst.origin.x + (size.width * piece.x - burst.origin.x) * spread
                val y = burst.origin.y + (size.height * piece.y - burst.origin.y) * spread + size.height * t * (.7f * t - .55f)
                val pos = Offset(x, y)
                val color = piece.color.copy(alpha = alpha)
                rotate(piece.spin * t, pos) {
                    when (piece.shape) {
                        3 -> {
                            val side = 16.dp.roundToPx()
                            drawImage(dino, dstOffset = IntOffset(x.toInt() - side / 2, y.toInt() - side / 2), dstSize = IntSize(side, side), alpha = alpha)
                        }
                        2 -> {
                            drawLine(color, pos - Offset(4.dp.toPx(), 0f), pos + Offset(4.dp.toPx(), 0f), 1.5.dp.toPx())
                            drawLine(color, pos - Offset(0f, 4.dp.toPx()), pos + Offset(0f, 4.dp.toPx()), 1.5.dp.toPx())
                        }
                        1 -> drawCircle(color, 2.dp.toPx(), pos)
                        else -> drawRect(color, pos, Size(3.dp.toPx(), 7.dp.toPx()))
                    }
                }
            }
        }
    }
}

internal object UpdateChecker {
    private const val RELEASES_URL =
        "https://api.github.com/repos/kushalarvindo/DinoScreener/releases?per_page=10"
    private const val RELEASES_PAGE = "https://github.com/kushalarvindo/DinoScreener/releases"
    private const val CACHE_TTL_MS = 120_000L
    private const val COOLDOWN_WINDOW_MS = 30_000L
    private const val COOLDOWN_DURATION_MS = 30_000L
    private const val MAX_CHECKS_IN_WINDOW = 3
    private const val MIN_LOADER_MS = 2200L

    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    sealed interface Status {
        data object Idle : Status
        data object Checking : Status
        data class UpToDate(val currentVersion: String) : Status
        data class Available(val latestVersion: String, val downloadUrl: String) : Status
        data class RateLimited(val message: String, val waitSeconds: Int) : Status
        data class Error(val message: String) : Status
    }

    var status by mutableStateOf<Status>(Status.Idle)
        private set

    var cooldownUntilMs by mutableLongStateOf(0L)
        private set

    private var cachedResult: Status? = null
    private var cachedAtMs = 0L
    @Volatile
    private var cachedEtag: String? = null
    private val manualCheckTimes = ArrayDeque<Long>()

    fun triggerCheck(manual: Boolean = true) {
        workerScope.launch { check(manual = manual) }
    }

    private fun isNewer(candidate: String, current: String): Boolean =
        UpdatePolicy.isNewerVersion(candidate, current)

    private fun findApkAssetUrl(assets: JSONArray?): String? {
        if (assets == null) return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            val url = asset.optString("browser_download_url", "")
            if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) return url
        }
        return null
    }

    internal fun parseReleasesJson(body: String, currentVersion: String = BuildConfig.VERSION_NAME): Status {
        val allowPrerelease = UpdatePolicy.parseVersion(currentVersion).isPrerelease
        val releases = JSONArray(body)
        var newestTag: String? = null
        var newestUrl: String = RELEASES_PAGE
        for (i in 0 until releases.length()) {
            val rel = releases.optJSONObject(i) ?: continue
            if (rel.optBoolean("draft", false)) continue
            if (rel.optBoolean("prerelease", false) && !allowPrerelease) continue
            val tag = rel.optString("tag_name", "").trim()
            if (tag.isEmpty()) continue
            val apkUrl = findApkAssetUrl(rel.optJSONArray("assets"))
            val isAndroidRelease = apkUrl != null || tag.contains("android", ignoreCase = true)
            if (!isAndroidRelease) continue
            if (newestTag == null || isNewer(tag, newestTag)) {
                newestTag = tag
                newestUrl = apkUrl ?: rel.optString("html_url", RELEASES_PAGE)
            }
        }
        return if (newestTag != null && isNewer(newestTag, currentVersion)) {
            Status.Available(newestTag, newestUrl)
        } else {
            Status.UpToDate(currentVersion)
        }
    }

    internal fun fetchLatestReleaseSync(): Status = fetchLatestAndroidRelease()

    private fun fetchLatestAndroidRelease(): Status {
        val conn = URL(RELEASES_URL).openConnection() as HttpsURLConnection
        return try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "DinoScreener-Android/${BuildConfig.VERSION_NAME}")
            val prevEtag = cachedEtag
            if (!prevEtag.isNullOrBlank()) {
                conn.setRequestProperty("If-None-Match", prevEtag)
            }
            val code = conn.responseCode
            if (code == 304) {
                return cachedResult ?: Status.UpToDate(BuildConfig.VERSION_NAME)
            }
            if (code == 403 || code == 429) {
                val retryAfter = conn.getHeaderField("Retry-After")?.toLongOrNull()
                val resetEpoch = conn.getHeaderField("X-RateLimit-Reset")?.toLongOrNull()
                val nowSec = System.currentTimeMillis() / 1000L
                val waitSec = when {
                    retryAfter != null && retryAfter > 0 -> retryAfter.coerceIn(5L, 120L)
                    resetEpoch != null && resetEpoch > nowSec -> (resetEpoch - nowSec).coerceIn(5L, 120L)
                    else -> 30L
                }.toInt()
                cooldownUntilMs = System.currentTimeMillis() + waitSec * 1000L
                return Status.RateLimited("GitHub API rate limit reached.", waitSec)
            }
            if (code !in 200..299) {
                return Status.Error("GitHub returned HTTP $code.")
            }
            conn.getHeaderField("ETag")?.takeIf { it.isNotBlank() }?.let { cachedEtag = it }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            parseReleasesJson(body, BuildConfig.VERSION_NAME)
        } catch (_: Exception) {
            Status.Error("Could not reach GitHub. Check your connection.")
        } finally {
            conn.disconnect()
        }
    }

    suspend fun check(manual: Boolean) {
        if (status is Status.Checking) return
        val now = System.currentTimeMillis()
        if (cooldownUntilMs > now) {
            val rem = ((cooldownUntilMs - now + 999L) / 1000L).toInt().coerceAtLeast(1)
            if (manual) status = Status.RateLimited("Please wait before checking again.", rem)
            return
        }
        val cache = cachedResult
        if (!manual && cache != null && now - cachedAtMs < CACHE_TTL_MS) {
            status = cache
            return
        }
        if (manual) {
            while (manualCheckTimes.isNotEmpty() && now - manualCheckTimes.first() > COOLDOWN_WINDOW_MS) {
                manualCheckTimes.removeFirst()
            }
            if (manualCheckTimes.size >= MAX_CHECKS_IN_WINDOW) {
                cooldownUntilMs = now + COOLDOWN_DURATION_MS
                val rem = (COOLDOWN_DURATION_MS / 1000L).toInt()
                status = Status.RateLimited("Cooldown active after rapid checks.", rem)
                return
            }
            manualCheckTimes.addLast(now)
        }
        val prior = status
        status = Status.Checking
        val started = SystemClock.uptimeMillis()
        try {
            val freshCache = cache != null && now - cachedAtMs < CACHE_TTL_MS
            val result = if (cache != null && now - cachedAtMs < CACHE_TTL_MS) {
                cache
            } else {
                withContext(Dispatchers.IO) { fetchLatestAndroidRelease() }.also { fresh ->
                    if (fresh is Status.UpToDate || fresh is Status.Available) {
                        cachedResult = fresh
                        cachedAtMs = System.currentTimeMillis()
                    }
                }
            }
            if (manual) {
                val targetMs = if (freshCache) 1000L else MIN_LOADER_MS
                val elapsed = SystemClock.uptimeMillis() - started
                if (elapsed < targetMs) delay(targetMs - elapsed)
            }
            status = result
        } finally {
            if (status is Status.Checking) {
                status = cachedResult ?: prior
            }
        }
    }
}

@Composable
private fun MaterialYouLoader(modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val transition = rememberInfiniteTransition(label = "materialYouLoader")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 890, easing = LinearEasing)),
        label = "loaderPhase"
    )
    Canvas(modifier.fillMaxWidth().height(5.dp).clip(CircleShape)) {
        val w = size.width
        val h = size.height
        if (w <= 1f) return@Canvas
        val radius = CornerRadius(h / 2f, h / 2f)
        drawRoundRect(color = Color(0x14FFFFFF), cornerRadius = radius)

        val s1Head = min(1f, t * 1.5f)
        val s1Tail = max(0f, (t - 0.35f) * 1.5f)
        val x1 = s1Tail * w
        val x2 = s1Head * w
        val w1 = min(max(16.dp.toPx(), x2 - x1), (w - x1).coerceAtLeast(0f))
        if (w1 > 0.5f) {
            drawRoundRect(
                color = accent,
                topLeft = Offset(x1, 0f),
                size = Size(w1, h),
                cornerRadius = radius
            )
        }

        if (t > 0.35f) {
            val t2 = (t - 0.35f) / 0.65f
            val s2Head = min(1f, t2 * 1.4f)
            val s2Tail = max(0f, (t2 - 0.35f) * 1.4f)
            val x2_1 = s2Tail * w
            val x2_2 = s2Head * w
            val w2 = min(max(9.dp.toPx(), x2_2 - x2_1), (w - x2_1).coerceAtLeast(0f))
            if (w2 > 0.5f) {
                drawRoundRect(
                    color = accent.copy(alpha = 0.71f),
                    topLeft = Offset(x2_1, 0f),
                    size = Size(w2, h),
                    cornerRadius = radius
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun About(close: () -> Unit, openUrl: (String) -> Unit) {
    val confetti = remember { ConfettiState() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var cooldownSec by remember { mutableIntStateOf(0) }
    LaunchedEffect(UpdateChecker.cooldownUntilMs) {
        while (true) {
            val rem = ((UpdateChecker.cooldownUntilMs - System.currentTimeMillis() + 999L) / 1000L).toInt()
            if (rem <= 0) {
                cooldownSec = 0
                break
            }
            cooldownSec = rem
            delay(1000L)
        }
    }
    var targetShown by remember { mutableStateOf(false) }
    var dismissing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        targetShown = true
    }
    val morphProgress by animateFloatAsState(
        targetValue = if (targetShown) 1f else 0f,
        animationSpec = if (targetShown) {
            spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(durationMillis = 200, easing = FastOutSlowInEasing)
        },
        label = "aboutMorph"
    )
    LaunchedEffect(dismissing, morphProgress) {
        if (dismissing && morphProgress <= 0.02f) {
            close()
        }
    }
    fun triggerDismiss() {
        if (!dismissing) {
            dismissing = true
            targetShown = false
        }
    }
    Dialog({ triggerDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ClockTheme(MaterialTheme.colorScheme) {
            var backProgress by remember { mutableFloatStateOf(0f) }
            var backEdge by remember { mutableIntStateOf(0) }
            PredictiveBackHandler(enabled = !dismissing) { progress ->
                try {
                    progress.collect { event ->
                        backProgress = event.progress
                        backEdge = event.swipeEdge
                    }
                    close()
                } catch (_: CancellationException) {
                    backProgress = 0f
                }
            }
            val shiftPx = with(LocalDensity.current) { 28.dp.toPx() }
            Box(Modifier.fillMaxSize()) {
            Spacer(
                Modifier.matchParentSize()
                    .background(Color(0x99000000).copy(alpha = 0.64f * morphProgress * (1f - backProgress)))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = { triggerDismiss() })
            )
            Box(
                Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
            GlassCard(
                Modifier.widthIn(max = 480.dp).fillMaxWidth().graphicsLayer {
                    val open = morphProgress.coerceIn(0f, 1f)
                    val s = (0.30f + 0.70f * open) * (1f - 0.12f * backProgress)
                    transformOrigin = if (backProgress > 0.01f) TransformOrigin.Center else TransformOrigin(0.91f, 0.06f)
                    scaleX = s
                    scaleY = s
                    translationX = (if (backEdge == 0) shiftPx else -shiftPx) * backProgress
                    alpha = ((open - 0.06f) / 0.94f).coerceIn(0f, 1f) * (1f - 0.14f * backProgress)
                }
            ) {
                Column(
                    Modifier.padding(horizontal = 15.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .onGloballyPositioned {
                                    origin = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f)
                                }
                                .clickable { confetti.trigger(origin) }
                        ) {
                            DinoAppBadge(
                                modifier = Modifier.fillMaxSize(),
                                cornerRadius = 13.dp,
                                description = "Celebrate with Dino"
                            )
                        }
                        Surface(
                            modifier = Modifier.align(Alignment.TopEnd).size(30.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            IconButton(onClick = { triggerDismiss() }, modifier = Modifier.fillMaxSize()) {
                                Glyph(R.drawable.close, description = "Close About")
                            }
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("DinoScreener", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFFD1D1E5)
                            ) {
                                Text(
                                    BuildConfig.VERSION_NAME,
                                    Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF202733)
                                )
                            }
                        }
                        val authorLine = remember {
                            buildAnnotatedString {
                                append("Built by Kushal :) ")
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("·") }
                                append(" (@kushalarvindo)")
                            }
                        }
                        Text(authorLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(
                        Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            val stripReveal = ((morphProgress - 0.14f) / 0.86f).coerceIn(0f, 1f)
                            PaletteStrip(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        scaleX = 0.40f + 0.60f * stripReveal
                                        alpha = stripReveal
                                    },
                                roundedEnds = false
                            )
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "ABOUT",
                                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest
                            ) {
                                val boldHighlight = SpanStyle(fontWeight = FontWeight.SemiBold, color = Color(0xFFF3F5F8))
                                val starHighlight = SpanStyle(color = MaterialTheme.colorScheme.primary)
                                val mutedStarHighlight = SpanStyle(
                                    color = androidx.compose.ui.graphics.lerp(
                                        Color(0xFFAAB1BC),
                                        MaterialTheme.colorScheme.primary,
                                        0.35f
                                    ).copy(alpha = 0.62f)
                                )
                                val introText = remember(MaterialTheme.colorScheme.primary) {
                                    buildAnnotatedString {
                                        withStyle(starHighlight) { append("✦ ") }
                                        append("Hey! I’m Kushal 👋 Wanted my phone to feel calm and a little alive when resting, so I brought ")
                                        withStyle(boldHighlight) { append("DinoScreener") }
                                        append(" over from desktop.")
                                    }
                                }
                                val outroText = remember(MaterialTheme.colorScheme.primary) {
                                    buildAnnotatedString {
                                        withStyle(mutedStarHighlight) { append("✦ ") }
                                        append("Hope your phone feels alive now!! (^ . ^)")
                                    }
                                }
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Text(introText, style = MaterialTheme.typography.bodySmall, color = Color(0xFFD2D6DC))
                                    Text(
                                        outroText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFAAB1BC)
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                    Text(
                                        "Weather by Open-Meteo",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.clickable { openUrl("https://open-meteo.com/") }
                                    )
                                }
                            }
                            val badgeTints = listOf(Color(0xFFA9BEEB), Color(0xFFEEBD94), Color(0xFF95D8B4), Color(0xFF9AC8FA))
                            val shortNames = listOf("Flip", "Rotary", "Dino", "Ambient")
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                listOf(2, 0, 1, 3).forEach { i ->
                                    val tileColor = androidx.compose.ui.graphics.lerp(
                                        MaterialTheme.colorScheme.surfaceContainerHigh,
                                        badgeTints[i],
                                        0.10f
                                    )
                                    Surface(
                                        Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp),
                                        color = tileColor
                                    ) {
                                        Column(
                                            Modifier.padding(horizontal = 4.dp, vertical = 7.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Glyph(faceIcons[i], Modifier.size(18.dp))
                                            Text(
                                                shortNames[i],
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFFDADEE6),
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        val updateState = UpdateChecker.status
                        val checkInteraction = remember { MutableInteractionSource() }
                        val checkScale = rememberPressScale(checkInteraction, 0.96f)
                        Column(Modifier.fillMaxWidth().padding(12.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "UPDATES",
                                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (updateState is UpdateChecker.Status.Available) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        TintedGlyph(
                                            id = R.drawable.ic_update_available_duotone,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                            description = "Update available"
                                        )
                                        Text(
                                            updateState.latestVersion,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                } else {
                                    Text(
                                        BuildConfig.VERSION_NAME,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            val statusText = when (updateState) {
                                is UpdateChecker.Status.Idle -> "Check GitHub for newer Android releases."
                                is UpdateChecker.Status.Checking -> "Checking GitHub for updates…"
                                is UpdateChecker.Status.UpToDate -> "You’re on the latest release."
                                is UpdateChecker.Status.Available -> "Update available: ${updateState.latestVersion}"
                                is UpdateChecker.Status.RateLimited -> if (cooldownSec > 0) "${updateState.message} Try again in ${cooldownSec}s." else updateState.message
                                is UpdateChecker.Status.Error -> updateState.message
                            }
                            val statusColor = when (updateState) {
                                is UpdateChecker.Status.Available -> MaterialTheme.colorScheme.primary
                                is UpdateChecker.Status.RateLimited, is UpdateChecker.Status.Error -> MaterialTheme.colorScheme.error
                                else -> Color(0xFFD0D4DC)
                            }
                            SmoothText(statusText, style = MaterialTheme.typography.bodySmall, color = statusColor)
                            AnimatedVisibility(
                                visible = updateState is UpdateChecker.Status.Checking,
                                enter = expandVertically(tween(160)) + fadeIn(tween(160)),
                                exit = shrinkVertically(tween(160)) + fadeOut(tween(140))
                            ) {
                                MaterialYouLoader()
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val buttonEnabled = updateState !is UpdateChecker.Status.Checking && cooldownSec <= 0
                                val buttonLabel = when {
                                    updateState is UpdateChecker.Status.Checking -> "Checking…"
                                    cooldownSec > 0 -> "Check again in ${cooldownSec}s"
                                    else -> "Check for Updates"
                                }
                                FilledTonalButton(
                                    onClick = { UpdateChecker.triggerCheck(manual = true) },
                                    enabled = buttonEnabled,
                                    interactionSource = checkInteraction,
                                    modifier = Modifier.weight(1f).heightIn(min = 38.dp).graphicsLayer { scaleX = checkScale; scaleY = checkScale },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                                ) {
                                    TintedGlyph(R.drawable.ic_refresh_duotone, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    SmoothText(
                                        text = buttonLabel,
                                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                        maxLines = 1
                                    )
                                }
                                if (updateState is UpdateChecker.Status.Available) {
                                    val ctx = androidx.compose.ui.platform.LocalContext.current
                                    FilledTonalButton(
                                        onClick = {
                                            if (!UpdateScheduler.enqueueDownload(ctx, updateState.downloadUrl, updateState.latestVersion)) {
                                                openUrl(updateState.downloadUrl)
                                            } else {
                                                android.widget.Toast.makeText(ctx, "Downloading DinoScreener ${updateState.latestVersion}…", android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier.heightIn(min = 38.dp),
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                                    ) {
                                        TintedGlyph(R.drawable.ic_download_duotone, Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Download")
                                    }
                                }
                            }
                        }
                    }
                    }
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        SquiggleDivider(
                            color = androidx.compose.ui.graphics.lerp(
                                MaterialTheme.colorScheme.outlineVariant,
                                MaterialTheme.colorScheme.primary,
                                0.38f
                            ).copy(alpha = 0.62f),
                            period = 16.dp,
                            amplitude = 2.0.dp,
                            strokeWidth = 1.65.dp
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val ghInteraction = remember { MutableInteractionSource() }
                            val ghScale = rememberPressScale(ghInteraction, 0.96f)
                            val closeInteraction = remember { MutableInteractionSource() }
                            val closeScale = rememberPressScale(closeInteraction, 0.96f)
                            FilledTonalButton(
                                onClick = { openUrl("https://github.com/kushalarvindo/DinoScreener") },
                                interactionSource = ghInteraction,
                                modifier = Modifier.weight(1f).heightIn(min = 40.dp).graphicsLayer { scaleX = ghScale; scaleY = ghScale },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                            ) { TintedGlyph(R.drawable.github_twotone, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("GitHub") }
                            FilledTonalButton(
                                onClick = { triggerDismiss() },
                                interactionSource = closeInteraction,
                                modifier = Modifier.weight(1f).heightIn(min = 40.dp).graphicsLayer { scaleX = closeScale; scaleY = closeScale },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                            ) { Text("Close") }
                        }
                    }
                }
            }
            }
            if (confetti.bursts.isNotEmpty()) {
                ConfettiLayer(confetti, Modifier.matchParentSize())
            }
            }
        }
    }
}

@Composable
internal fun PaletteStrip(modifier: Modifier = Modifier, roundedEnds: Boolean = true) {
    val transition = rememberInfiniteTransition(label = "paletteStrip")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(60000, easing = LinearEasing)),
        label = "palettePhase"
    )
    val stops = remember {
        val cols = intArrayOf(
            0xFFF1DAD4.toInt(), 0xFFEFC9CB.toInt(), 0xFFDCB1EE.toInt(), 0xFFF1B5D8.toInt(),
            0xFFE89EAE.toInt(), 0xFFF48BAB.toInt(), 0xFFF8BDA2.toInt(), 0xFFF0CA99.toInt(),
            0xFFA1E4AD.toInt(), 0xFFA8E1D9.toInt(), 0xFF89BDD8.toInt(), 0xFF7CD7DE.toInt(),
            0xFFC6C6F0.toInt(), 0xFF9B8C9F.toInt(), 0xFFD5DCE8.toInt()
        )
        val n = cols.size
        val c = IntArray(n * 2 + 1)
        val p = FloatArray(n * 2 + 1)
        for (i in 0 until n) {
            c[i * 2] = cols[i]
            p[i * 2] = i.toFloat() / n
            c[i * 2 + 1] = cols[i]
            p[i * 2 + 1] = ((i + 1).toFloat() / n - 0.002f).coerceAtLeast(p[i * 2])
        }
        c[n * 2] = cols[0]
        p[n * 2] = 1f
        c to p
    }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val matrix = remember { android.graphics.Matrix() }
    var cachedW by remember { mutableFloatStateOf(0f) }
    var cachedShader by remember { mutableStateOf<android.graphics.LinearGradient?>(null) }
    val stripModifier = if (roundedEnds) modifier.fillMaxWidth().height(4.dp).clip(CircleShape) else modifier.fillMaxWidth().height(4.dp)
    Canvas(stripModifier) {
        if (size.width <= 1f) return@Canvas
        if (cachedShader == null || cachedW != size.width) {
            cachedW = size.width
            cachedShader = android.graphics.LinearGradient(
                0f, 0f, size.width, 0f,
                stops.first, stops.second, android.graphics.Shader.TileMode.REPEAT
            )
        }
        matrix.setTranslate(-phase * size.width, 0f)
        cachedShader?.setLocalMatrix(matrix)
        paint.shader = cachedShader
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}
