package com.kushalarvindo.dinoscreener

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.*
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.OrientationEventListener
import android.view.Surface
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.graphics.toArgb
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

internal fun isValidFontFile(file: File): Boolean {
    if (!file.isFile || file.length() < 64L) return false
    return runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val tag = ByteArray(4)
            if (raf.read(tag) != 4) return@use false
            val magic = ((tag[0].toInt() and 0xFF) shl 24) or
                ((tag[1].toInt() and 0xFF) shl 16) or
                ((tag[2].toInt() and 0xFF) shl 8) or
                (tag[3].toInt() and 0xFF)
            magic == 0x00010000 ||
                magic == 0x4F54544F || // OTTO
                magic == 0x74727565 || // true
                magic == 0x74746366    // ttcf
        }
    }.getOrDefault(false)
}

internal fun decodeBoundedSpriteFile(path: String, maxAxis: Int = 2048): Bitmap? {
    val file = File(path)
    if (!file.isFile) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > maxAxis || bounds.outHeight / sample > maxAxis) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeFile(path, opts)
}

internal val faces = listOf("Flip Clock", "Rotary Clock", "Dino Clock", "Ambient Only")
internal fun Context.prefs() = getSharedPreferences("clock", Context.MODE_PRIVATE)
internal fun Context.mode() = prefs().getInt("mode", 2).coerceIn(0, faces.lastIndex)
internal fun Context.ambientKey() = if (mode()==0 && prefs().getBoolean("flipLock", true)) "flipAmbient" else "ambient"
internal fun Context.ambient() = mode()==3 || prefs().getBoolean(ambientKey(), ambientKey()=="flipAmbient")
internal const val SLATE = 0xff9badc2.toInt()
internal fun Context.deviceAccent(): Int =
    if (Build.VERSION.SDK_INT >= 31) getColor(android.R.color.system_accent1_200) else SLATE
internal fun deriveCustomOrbPalette(baseColor: Int): IntArray {
    val hsv = FloatArray(3)
    Color.colorToHSV(baseColor, hsv)
    val shifts = floatArrayOf(0f, 0.045f, -0.045f)
    val strengths = floatArrayOf(1.0f, 0.82f, 0.92f)
    return IntArray(3) { i ->
        val out = floatArrayOf(
            ((hsv[0] + shifts[i] * 360f) % 360f + 360f) % 360f,
            hsv[1],
            (hsv[2] * strengths[i]).coerceIn(0f, 1f)
        )
        Color.HSVToColor(out)
    }
}

internal val RAINBOW_ORB_PALETTES = arrayOf(
    intArrayOf(0xFF8EA9DE.toInt(), 0xFF6F77BE.toInt(), 0xFFA891CE.toInt()),
    intArrayOf(0xFFB19BD5.toInt(), 0xFF876DB4.toInt(), 0xFFCC9CC4.toInt()),
    intArrayOf(0xFFD5A2B5.toInt(), 0xFFAD789A.toInt(), 0xFFD6A992.toInt()),
    intArrayOf(0xFFDCB792.toInt(), 0xFFB58F6F.toInt(), 0xFFD0C79C.toInt()),
    intArrayOf(0xFF9EBC9A.toInt(), 0xFF6E9E8B.toInt(), 0xFFA8C5AA.toInt()),
    intArrayOf(0xFF8CBEBC.toInt(), 0xFF6599AD.toInt(), 0xFF91ABD2.toInt())
)

internal fun orbDriftSpeedFactor(key: String?): Double = when (key) {
    "slow" -> 0.55
    "lively" -> 1.75
    else -> 1.0
}

internal fun orbRainbowPeriodSec(key: String?): Double = when (key) {
    "slow" -> 144.0
    "lively" -> 64.0
    else -> 96.0
}

internal fun blendRainbowOrbPalette(phase: Double, out: IntArray) {
    val pos = phase * RAINBOW_ORB_PALETTES.size
    val idx = floor(pos).toInt() % RAINBOW_ORB_PALETTES.size
    val nextIdx = (idx + 1) % RAINBOW_ORB_PALETTES.size
    val w = (pos - floor(pos)).toFloat()
    val eased = w * w * (3f - 2f * w)
    val src = RAINBOW_ORB_PALETTES[idx]
    val dst = RAINBOW_ORB_PALETTES[nextIdx]
    for (i in 0 until 3) {
        val c0 = src[i]; val c1 = dst[i]
        val r = (Color.red(c0) + (Color.red(c1) - Color.red(c0)) * eased).roundToInt()
        val g = (Color.green(c0) + (Color.green(c1) - Color.green(c0)) * eased).roundToInt()
        val b = (Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * eased).roundToInt()
        out[i] = Color.rgb(r, g, b)
    }
}

internal fun resolveStaticOrbPalette(
    context: Context,
    mood: String,
    systemColors: Boolean,
    seed: Int,
    customOrb: Int
): IntArray = when (mood) {
    "theme" -> {
        val scheme = context.interfaceColors(systemColors, seed)
        deriveCustomOrbPalette(scheme.primary.toArgb())
    }
    "custom" -> deriveCustomOrbPalette(customOrb)
    "mint" -> intArrayOf(0xFF00C28C.toInt(), 0xFF168CFF.toInt(), 0xFF5343D8.toInt())
    "ember" -> intArrayOf(0xFFFF6B4A.toInt(), 0xFFD93860.toInt(), 0xFF7A32B8.toInt())
    else -> intArrayOf(0xFF0C77FF.toInt(), 0xFF0038FF.toInt(), 0xFF4138D2.toInt())
}

class ClockFace(
    context: Context,
    private val live: Boolean = false,
    private val dreamSensor: Boolean = false
) : View(context) {
    private val p = context.prefs()
    private val wallpaperAccent = context.deviceAccent()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val calendar = Calendar.getInstance()
    private val regular = Typeface.createFromAsset(context.assets, "GoogleSansFlex.ttf")
    private fun weight(value: Int): Typeface =
        if (Build.VERSION.SDK_INT >= 26)
            Typeface.Builder(context.assets, "GoogleSansFlex.ttf").setFontVariationSettings("'wght' $value").build()
        else Typeface.create(regular, if (value >= 600) Typeface.BOLD else Typeface.NORMAL)
    private val medium = weight(500)
    private val bold = weight(700)
    private val black = weight(900)
    private val bungee = Typeface.createFromAsset(context.assets, "Bungee-Regular.ttf")
    private val sheet = BitmapFactory.decodeResource(resources, R.drawable.runner)
    private val spriteSource = Rect()
    private val spriteTarget = RectF()
    private val date = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault())
    private val day = SimpleDateFormat("EEEE", Locale.getDefault())
    private val month = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
    private var lastHour = -1L
    private var player: MediaPlayer? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    @Volatile
    private var chimeGeneration = 0
    private var checkedPower = 0L
    private var battery = -1
    private var charging = false
    private var saver = false
    private var sprite: Bitmap? = null
    private var pendingSpritePath: String? = null
    private var customFace: Typeface? = null
    private var isAttached = false
    private var listenersActive = false
    private val cloudSeeds = doubleArrayOf(
        Math.random(),
        (Math.random() * 0.25 + 0.36) % 1.0,
        (Math.random() * 0.25 + 0.69) % 1.0
    )
    private val cloudSpeeds = doubleArrayOf(0.125, 0.185, 0.152)
    private val cloudHeights = floatArrayOf(94f, 126f, 108f)
    private var previousSprite = ""
    private var previousFont = ""
    private var previousFontKey = ""
    private var fontPresetFace: Typeface? = null
    private val weatherIcons = mutableMapOf<String, Bitmap>()
    internal var previewDimAlpha = 0
    var previewPaused = false
    internal var thermalBlackout = false
    private val requestFrame = Runnable { invalidate() }
    private val digits = Array(60) { it.toString().padStart(2,'0') }
    private val digitWidths = HashMap<Pair<Typeface,Float>,Float>()
    private var calendarMinute = Long.MIN_VALUE
    private var system24Hour = false
    private var dateLabel = ""
    private var weekdayLabel = ""
    private var monthLabel = ""
    private var lastWeatherTemp = Float.NaN
    private var lastWeatherUnit = false
    private var weatherLabel = ""
    private val penWhite = Color.rgb(245,245,242)
    private val orbAlphas = intArrayOf(76, 76, 127)
    private var cachedOrbSignature = ""
    private var rainbowPhase = 0.0
    private var rainbowLastMs = 0L
    private var rainbowShaderUpdatedMs = 0L
    private val rainbowOut = IntArray(3)
    private val orbShaders = Array(3) { i ->
        val defaultColors = intArrayOf(0xFF0C77FF.toInt(), 0xFF0038FF.toInt(), 0xFF4138D2.toInt())
        val c = defaultColors[i]
        RadialGradient(0f, 0f, 1f, intArrayOf(c, c and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
    }
    private val orbMatrix = Matrix()
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var ambientFade = if (live) 0f else if (context.ambient()) 1f else 0f
    private var ambientLastMs = 0L
    private var orbElapsed = 0.0
    private var orbClockMs = 0L
    private val notePath = Path()
    private val noteOval = RectF()
    private val npTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var npCachedTitle = ""
    private var npCachedArtist = ""
    private var npCachedWidth = -1f
    private var npCachedSize = -1f
    private var npLine1 = ""
    private var npLine2 = ""
    private var nowPlayingSlide = 0f
    private var nowPlayingLastMs = 0L
    private var songBump = 0f
    private var songBumpLastMs = 0L
    private var prevBumpKey = ""
    private var retainedTrack: NowPlaying.Track? = null
    private val mediaRefresh = Runnable { invalidate() }
    private var attachedMs = 0L
    private var snappedInitialSensor = false
    private var lastSensorPosture = -1
    private var targetCanvasDeg = 0
    private var currentCanvasDeg = 0f
    private var canvasRotLastMs = 0L
    internal var sceneSlideX = 0f
    internal var onRotationTargetChanged: ((Float) -> Unit)? = null
    internal fun targetRotationDeg(): Float = targetCanvasDeg.toFloat()
    internal fun currentRotationDeg(): Float = currentCanvasDeg
    private val orientationListener: OrientationEventListener? = if (dreamSensor) {
        object : OrientationEventListener(context, SensorManager.SENSOR_DELAY_NORMAL) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val snapped = when {
                    orientation < 26 || orientation >= 334 -> 0
                    orientation in 64..116 -> 90
                    orientation in 154..206 -> 180
                    orientation in 244..296 -> 270
                    else -> lastSensorPosture
                }
                if (snapped >= 0 && snapped != lastSensorPosture) {
                    lastSensorPosture = snapped
                    val snapNow = !snappedInitialSensor || SystemClock.uptimeMillis() - attachedMs < 350L
                    snappedInitialSensor = true
                    refreshDreamRotation(snap = snapNow)
                }
            }
        }
    } else null

    private fun currentDisplayRotation(): Int {
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching { context.display?.rotation }.getOrNull()?.let { return it }
        }
        @Suppress("DEPRECATION")
        return (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.rotation ?: Surface.ROTATION_0
    }

    internal fun refreshDreamRotation(snap: Boolean = false) {
        if (!dreamSensor) return
        val rot = currentDisplayRotation()
        val displayPosture = when (rot) {
            Surface.ROTATION_90 -> 270
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 90
            else -> 0
        }
        val vw = if (width > 0) width.toFloat() else resources.displayMetrics.widthPixels.toFloat()
        val vh = if (height > 0) height.toFloat() else resources.displayMetrics.heightPixels.toFloat()
        val naturalPortrait = ClockLayoutMath.isNaturalPortrait(rot, vw, vh)
        val nextDelta = ClockLayoutMath.computeDreamRotationTarget(
            displayPosture,
            p.autoRotateActive(),
            p.getBoolean("landscape", false),
            lastSensorPosture,
            naturalPortrait
        )
        val changed = targetCanvasDeg != nextDelta
        targetCanvasDeg = nextDelta
        if (snap) {
            currentCanvasDeg = nextDelta.toFloat()
            canvasRotLastMs = 0L
        }
        if (changed || snap) {
            onRotationTargetChanged?.invoke(targetCanvasDeg.toFloat())
            postInvalidateOnAnimation()
        }
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, font: Typeface = bold, color: Int = penWhite, spacing: Float = 0f) {
        ink.style = Paint.Style.FILL; ink.typeface = font; ink.textSize = size; ink.color = color; ink.textAlign = Paint.Align.CENTER; ink.letterSpacing = spacing
        c.drawText(s, x, y - (ink.ascent()+ink.descent())/2, ink)
        ink.letterSpacing = 0f
    }
    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float, color: Int) {
        ink.color = color; ink.style = Paint.Style.FILL
        c.drawRoundRect(x,y,x+w,y+h,r,r,ink)
    }
    private fun ensureOrbShaders(nowMs: Long, wantsAmbient: Boolean) {
        val mood = p.getString("orbMood", "blue") ?: "blue"
        if (mood == "rainbow") {
            val periodSec = orbRainbowPeriodSec(p.getString("orbRainbowSpeed", "gentle"))
            if (wantsAmbient) {
                if (rainbowLastMs == 0L) {
                    rainbowLastMs = nowMs
                } else {
                    val stepSec = ((nowMs - rainbowLastMs) / 1000.0).coerceIn(0.0, 0.05)
                    rainbowPhase = (rainbowPhase + stepSec / periodSec) % 1.0
                    rainbowLastMs = nowMs
                }
            } else {
                rainbowLastMs = 0L
            }
            if (cachedOrbSignature == "rainbow" && nowMs - rainbowShaderUpdatedMs < 33L) return
            cachedOrbSignature = "rainbow"
            rainbowShaderUpdatedMs = nowMs
            blendRainbowOrbPalette(rainbowPhase, rainbowOut)
            for (i in 0 until 3) {
                val c = rainbowOut[i]
                orbShaders[i] = RadialGradient(0f, 0f, 1f, intArrayOf(c, c and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            }
            return
        }
        rainbowLastMs = 0L
        val sys = p.systemInterfaceColors()
        val seed = p.getInt("uiSeed", SLATE)
        val customOrb = p.getInt("orbCustomColor", 0xFF7467DD.toInt())
        val sig = when (mood) {
            "theme" -> "$mood:$sys:$seed:${if (sys && Build.VERSION.SDK_INT >= 31) context.deviceAccent() else 0}"
            "custom" -> "$mood:$customOrb"
            else -> mood
        }
        if (sig == cachedOrbSignature) return
        cachedOrbSignature = sig
        val palette = resolveStaticOrbPalette(context, mood, sys, seed, customOrb)
        for (i in 0 until 3) {
            val c = palette[i]
            orbShaders[i] = RadialGradient(0f, 0f, 1f, intArrayOf(c, c and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        }
    }

    private fun drawAmbientOrbs(c: Canvas, w: Float, h: Float, wantsAmbient: Boolean, nowMs: Long) {
        ensureOrbShaders(nowMs, wantsAmbient)
        val target = if (wantsAmbient) 1f else 0f
        if (ambientLastMs == 0L) {
            if (!live) ambientFade = target
        } else {
            val dt = ((nowMs - ambientLastMs) / 1000f).coerceIn(0f, 0.05f)
            val duration = when {
                ambientFade < target -> if (live) 1.75f else 0.45f
                else -> if (live) 0.72f else 0.30f
            }
            val step = dt / duration
            ambientFade = if (ambientFade < target) min(target, ambientFade + step) else max(target, ambientFade - step)
        }
        ambientLastMs = nowMs
        if (ambientFade <= 0.004f) {
            if (target == 0f) {
                orbElapsed = 0.0
                orbClockMs = 0L
            }
            return
        }
        val speedFactor = orbDriftSpeedFactor(p.getString("orbSpeed", "gentle"))
        if (orbClockMs == 0L) {
            orbClockMs = nowMs
        } else {
            val stepSec = ((nowMs - orbClockMs) / 1000.0).coerceIn(0.0, 0.05)
            orbElapsed += stepSec * speedFactor
            orbClockMs = nowMs
        }
        val elapsed = orbElapsed
        val span = max(w, h)
        fun drawOrb(index: Int, duration: Double, sx: Float, sy: Float, ss: Float, ex: Float, ey: Float, es: Float) {
            val stagger = index * 0.14f
            val raw = ((ambientFade - stagger) / (1f - stagger)).coerceIn(0f, 1f)
            val ease = raw * raw * (3f - 2f * raw)
            if (ease <= 0.004f) return
            val phase = ((sin(elapsed * (PI / duration) - (PI / 2.0)) + 1.0) / 2.0).toFloat()
            val ox = sx + (ex - sx) * phase
            val oy = sy + (ey - sy) * phase
            val radius = (ss + (es - ss) * phase) * 0.5f * (0.62f + 0.38f * ease)
            if (radius <= 1f) return
            orbMatrix.reset()
            orbMatrix.setScale(radius, radius)
            orbMatrix.postTranslate(ox, oy)
            orbShaders[index].setLocalMatrix(orbMatrix)
            orbPaint.shader = orbShaders[index]
            orbPaint.alpha = (orbAlphas[index] * ease).roundToInt().coerceIn(0, 255)
            c.drawRect(ox - radius, oy - radius, ox + radius, oy + radius, orbPaint)
        }
        drawOrb(0, 12.0, 0.45f * w, 0.52f * h, 0.30f * span, 0.70f * w, 0.61f * h, 0.80f * span)
        drawOrb(1, 11.5, 0.55f * w, 0.48f * h, 0.20f * span, 0.40f * w, 0.61f * h, 0.80f * span)
        drawOrb(2, 15.0, 0.45f * w, 0.48f * h, 0.20f * span, 0.40f * w, 0.57f * h, 1.20f * span)
    }
    private fun drawPixelNote(
        c: Canvas,
        cx: Float,
        cy: Float,
        s: Float,
        alpha: Float,
        isPlaying: Boolean,
        nowMs: Long
    ) {
        val pulse = if (isPlaying) 0.85f + 0.15f * (0.5f + 0.5f * sin(nowMs * 0.0022)).toFloat() else 0.88f
        val a = (232 * alpha * pulse).roundToInt().coerceIn(0, 255)
        if (a <= 2) return
        val y = cy - (if (isPlaying) sin(nowMs * 0.0022).toFloat() * s * .045f else 0f)
        val hx = cx - s * .10f
        val hy = y + s * .23f
        val rx = s * .21f
        val ry = s * .15f

        ink.style = Paint.Style.FILL
        ink.color = Color.argb(a, 240, 244, 248)
        c.save()
        c.rotate(-18f, hx, hy)
        noteOval.set(hx - rx, hy - ry, hx + rx, hy + ry)
        c.drawOval(noteOval, ink)
        c.restore()

        val stemX = hx + s * .16f
        val topY = y - s * .36f
        notePath.reset()
        notePath.moveTo(stemX, hy - s * .03f)
        notePath.lineTo(stemX, topY)
        notePath.quadTo(stemX + s * .29f, y - s * .23f, stemX + s * .21f, y + s * .02f)

        ink.style = Paint.Style.STROKE
        ink.strokeWidth = max(1.6f, s * .115f)
        ink.strokeCap = Paint.Cap.ROUND
        ink.strokeJoin = Paint.Join.ROUND
        c.drawPath(notePath, ink)
        ink.style = Paint.Style.FILL
        ink.strokeCap = Paint.Cap.BUTT
        ink.strokeJoin = Paint.Join.MITER
    }
    private fun drawNowPlaying(
        c: Canvas,
        track: NowPlaying.Track,
        x: Float,
        y: Float,
        size: Float,
        maxWidth: Float,
        alpha: Float,
        nowMs: Long
    ) {
        if (alpha <= 0.01f) return
        val bumpKey = "${track.title}\u0000${track.artist}"
        if (bumpKey != prevBumpKey) {
            prevBumpKey = bumpKey
            songBump = 1f
            songBumpLastMs = nowMs
        } else if (songBump > 0f) {
            val dt = ((nowMs - songBumpLastMs) / 1000f).coerceIn(0f, 0.05f)
            songBump = max(0f, songBump - dt * 2.4f)
            songBumpLastMs = nowMs
        }
        npTextPaint.typeface = medium
        npTextPaint.textSize = size
        if (track.title != npCachedTitle || track.artist != npCachedArtist ||
            abs(maxWidth - npCachedWidth) > 1f || abs(size - npCachedSize) > 0.5f
        ) {
            npCachedTitle = track.title
            npCachedArtist = track.artist
            npCachedWidth = maxWidth
            npCachedSize = size
            val single = track.displayLine
            val breakLimit = maxWidth * .64f
            if (track.artist.isBlank() || npTextPaint.measureText(single) <= breakLimit) {
                npLine1 = TextUtils.ellipsize(single, npTextPaint, maxWidth, TextUtils.TruncateAt.END).toString()
                npLine2 = ""
            } else {
                npLine1 = TextUtils.ellipsize(track.title, npTextPaint, maxWidth, TextUtils.TruncateAt.END).toString()
                npLine2 = TextUtils.ellipsize(track.artist, npTextPaint, maxWidth, TextUtils.TruncateAt.END).toString()
            }
        }
        val settleOffset = sin(songBump * PI).toFloat() * size * .22f
        val lineGap = size * 1.26f
        val noteSize = size * 1.15f
        val textOffset = size * 1.56f
        val centerShift = if (npLine2.isNotEmpty()) -lineGap * .44f else 0f
        val noteY = y - textOffset + centerShift - settleOffset
        val line1Y = y + centerShift
        drawPixelNote(c, x, noteY, noteSize, alpha, track.isPlaying, nowMs)
        text(c, npLine1, x, line1Y, size, medium, Color.argb((232 * alpha).roundToInt(), 240, 244, 248))
        if (npLine2.isNotEmpty()) {
            text(c, npLine2, x, line1Y + lineGap, size * .92f, regular, Color.argb((194 * alpha).roundToInt(), 184, 192, 204))
        }
    }
    private fun roll(c: Canvas, old: String, new: String, x: Float, y: Float, size: Float, t: Float, face: Typeface, canvasW: Float) {
        val previous = if(t>=1f) new else old
        val a = previous.padStart(max(previous.length,new.length)); val b = new.padStart(a.length)
        ink.typeface = face; ink.textSize = size
        val cell = digitWidths.getOrPut(face to size) {
            ('0'..'9').maxOf { ink.measureText(it.toString()).toDouble() }.toFloat()
        }
        c.save(); c.clipRect(0f,y-size*.63f,canvasW,y+size*.63f)
        val colonWidth = if (':' in b) ink.measureText(":") else cell
        var left = x - (b.length * cell - (cell - colonWidth)) / 2
        for (i in b.indices) {
            val advance = if (b[i] == ':') colonWidth else cell
            val dx = left + advance / 2
            left += advance
            if (a[i]!=b[i] && t<1f) text(c,a[i].toString(),dx,y+t*size*1.25f,size,face)
            text(c,b[i].toString(),dx,if(a[i]==b[i]) y else y-(1-t)*size*1.25f,size,face)
        }
        c.restore()
    }
    private fun number(hour: Int, military: Boolean, zero: Boolean): String {
        val n = if(military) hour else (hour+11)%12+1
        return n.toString().padStart(if(zero) 2 else 1,'0')
    }
    override fun onDraw(c: Canvas) {
        val now = System.currentTimeMillis()
        val nowMs = SystemClock.uptimeMillis()
        val vw = width.toFloat(); val vh = height.toFloat()
        if (vw <= 1f || vh <= 1f) return
        if (dreamSensor) {
            refreshDreamRotation()
            val diff = ClockLayoutMath.shortestAngleDeltaDeg(targetCanvasDeg.toFloat(), currentCanvasDeg)
            if (canvasRotLastMs == 0L || abs(diff) <= 0.4f) {
                currentCanvasDeg = targetCanvasDeg.toFloat()
            } else {
                val dt = ((nowMs - canvasRotLastMs) / 1000f).coerceIn(0f, 0.05f)
                val step = (abs(diff) * 9.5f * dt).coerceAtLeast(320f * dt)
                currentCanvasDeg = if (abs(diff) <= step) targetCanvasDeg.toFloat()
                    else (currentCanvasDeg + sign(diff) * step + 360f) % 360f
            }
            canvasRotLastMs = nowMs
        } else {
            currentCanvasDeg = 0f
        }
        val quad = (abs((currentCanvasDeg / 90f).roundToInt()) % 2) == 1
        val w = if (quad) vh else vw
        val h = if (quad) vw else vh
        c.drawColor(Color.BLACK)
        if (thermalBlackout) {
            removeCallbacks(requestFrame)
            return
        }
        val lw = max(vw, vh)
        val lh = min(vw, vh)
        val orbDeg = orbLockRotation(vw, vh)
        c.save()
        c.translate(vw / 2f, vh / 2f)
        if (orbDeg != 0f) c.rotate(orbDeg)
        c.translate(-lw / 2f, -lh / 2f)
        if (p.getBoolean("drift", true)) {
            c.translate((sin(now / 74000.0) * lw * .012).toFloat(), (cos(now / 89000.0) * lh * .012).toFloat())
        }
        drawAmbientOrbs(c, lw, lh, context.ambient(), nowMs)
        c.restore()
        c.save()
        if (currentCanvasDeg != 0f) {
            c.translate(vw / 2f, vh / 2f)
            c.rotate(currentCanvasDeg)
            c.translate(-w / 2f, -h / 2f)
        }
        if (sceneSlideX != 0f) c.translate(sceneSlideX, 0f)
        drawClockScene(c, w, h, now, nowMs)
        c.restore()
        if (previewDimAlpha > 0) c.drawColor(Color.argb(previewDimAlpha, 0, 0, 0))
    }

    private fun orbLockRotation(vw: Float, vh: Float): Float {
        if (!live) return if (vh > vw) 90f else 0f
        val rot = currentDisplayRotation()
        val naturalPortrait = ClockLayoutMath.isNaturalPortrait(rot, vw, vh)
        return if (naturalPortrait) {
            when (rot) {
                Surface.ROTATION_0 -> 90f
                Surface.ROTATION_90 -> 0f
                Surface.ROTATION_180 -> -90f
                Surface.ROTATION_270 -> 180f
                else -> 0f
            }
        } else {
            when (rot) {
                Surface.ROTATION_0 -> 0f
                Surface.ROTATION_90 -> -90f
                Surface.ROTATION_180 -> 180f
                Surface.ROTATION_270 -> 90f
                else -> 0f
            }
        }
    }

    private fun drawClockScene(c: Canvas, w: Float, h: Float, now: Long, nowMs: Long) {
        calendar.timeInMillis = now
        val hour = calendar.get(Calendar.HOUR_OF_DAY); val min = calendar.get(Calendar.MINUTE)
        val sec = calendar.get(Calendar.SECOND)+now%1000/1000f
        val mode = context.mode()
        val wantsAmbient = context.ambient()
        if(calendarMinute != now/60000){
            calendarMinute=now/60000
            system24Hour=DateFormat.is24HourFormat(context)
            val today=calendar.time
            dateLabel=date.format(today)
            weekdayLabel=day.format(today).uppercase()
            monthLabel=month.format(today).uppercase()
        }
        val military=p.getBoolean("military",system24Hour)
        val zero=p.getBoolean("zero$mode",mode==1)
        val hh=number(hour,military,zero); val mm=digits[min]
        val oldHour=number(if(min==0) (hour+23)%24 else hour,military,zero)
        val oldMin=digits[(min+59)%60]
        val progress=(sec/.68f).coerceAtMost(1f)
        val t=progress*progress*(3-2*progress)
        val accent=p.getInt("accent", if(p.getBoolean("deviceColors",true)) wallpaperAccent else SLATE)
        c.save()
        if(mode != 3 && p.getBoolean("drift",true)) {
            c.translate((sin(now/74000.0)*w*.018).toFloat(),(cos(now/89000.0)*h*.016).toFloat())
        }
        val scale=p.getInt("scale$mode",75)/75f
        val portrait = h > w
        // Reserve space for the Desk controls even while hidden so the clock stays still on tap.
        val footerInset = max(h * .09f, min(76f * resources.displayMetrics.density, h * .20f))
        val footerY = h - footerInset - min(w, h) * .04f
        val f=p.getString("fontPath","").orEmpty()
        if(f!=previousFont) {
            previousFont=f
            customFace=if(f.isNotEmpty() && isValidFontFile(File(f))) runCatching { Typeface.createFromFile(f) }.getOrNull() else null
        }
        val fontKey = resolveClockFontKey(p, mode)
        if (fontKey != previousFontKey) {
            previousFontKey = fontKey
            fontPresetFace = loadClockTypeface(context.assets, fontKey)
        }
        val flipFont = customFace ?: if (fontKey == "default") black else (fontPresetFace ?: black)
        val nowPlayingEnabled = mode != 3 && p.getBoolean("nowPlaying", true)
        val activeTrack = if (nowPlayingEnabled) NowPlaying.query(context) else null
        val npTarget = if (activeTrack != null) 1f else 0f
        if (nowPlayingLastMs == 0L) {
            nowPlayingSlide = npTarget
        } else {
            val dt = ((nowMs - nowPlayingLastMs) / 1000f).coerceIn(0f, 0.05f)
            val step = 2.8f * dt
            nowPlayingSlide = if (nowPlayingSlide < npTarget) min(npTarget, nowPlayingSlide + step) else max(npTarget, nowPlayingSlide - step)
        }
        nowPlayingLastMs = nowMs
        if (activeTrack != null) {
            retainedTrack = activeTrack
        } else if (nowPlayingSlide <= 0.004f) {
            retainedTrack = null
        }
        val npEase = nowPlayingSlide * nowPlayingSlide * (3f - 2f * nowPlayingSlide)
        when(mode) {
            0 -> {
                val flipLayout = if (portrait) {
                    ClockLayoutMath.flipPortraitLayout(w, h, scale, footerY, npEase, nowPlayingEnabled)
                } else null
                val cw = flipLayout?.get(0) ?: min(min(w * .44f, h * .64f) * scale, w * .46f)
                val ch = flipLayout?.get(1) ?: (cw * 1.15f)
                val cardY = flipLayout?.get(2) ?: (h / 2f)
                val cardAlpha = if (ambientFade > 0.05f) 185 else 242
                val surface = Color.argb(cardAlpha, 16, 20, 26)
                val borderWidth = max(1.5f, ch * .003f)
                val splitHeight = max(3f, ch * .015f)
                ink.typeface = flipFont; ink.textSize = ch * .65f
                val ref88 = ink.measureText("88").coerceAtLeast(1f)
                val flipDigitSize = min(ch * .65f, ch * .65f * ((cw * .84f) / ref88))
                fun card(x:Float, old:String, new:String, marker:String) {
                    val y=cardY; val left=x-cw/2; val top=y-ch/2
                    val radius=ch*.06f
                    fun drawFace(s:String, upper:Boolean, shade:Int) {
                        c.save(); c.clipRect(left,if(upper) top else y,left+cw,if(upper)y else top+ch)
                        box(c,left,top,cw,ch,radius,surface)
                        ink.style=Paint.Style.STROKE; ink.strokeWidth=borderWidth; ink.color=Color.argb(26,255,255,255)
                        c.drawRoundRect(left,top,left+cw,top+ch,radius,radius,ink)
                        c.save(); c.scale(.92f, 1f, x, y)
                        text(c, s, x, y, flipDigitSize, flipFont)
                        c.restore()
                        if(marker.isNotEmpty()) text(c,marker,left+cw*.15f,top+ch*.87f,ch*.09f)
                        if(shade>0) c.drawColor(Color.argb(shade,0,0,0))
                        c.restore()
                    }
                    drawFace(new,true,0); drawFace(if(t<1) old else new,false,0)
                    if(old!=new && t<1) {
                        val upper=t<.5f; val pFlip=if(upper) t*2f else (t-.5f)*2f
                        val foldShade=(180*(if(upper) pFlip else 1f-pFlip)).toInt()
                        c.save(); c.scale(1f,max(.001f,abs(1-2*t)),x,y)
                        drawFace(if(upper)old else new,upper,foldShade)
                        c.restore()
                    }
                    box(c,left,y-splitHeight/2,cw,splitHeight,0f,Color.BLACK)
                }
                card(w/2-cw*.535f,oldHour,hh,if(military) "" else if(hour<12)"AM" else "PM")
                card(w/2+cw*.535f,oldMin,mm,"")
                if (portrait && flipLayout != null) {
                    val dateY = flipLayout[3]
                    val npY = flipLayout[4]
                    text(c, dateLabel, w / 2, dateY, w * .038f, medium, Color.argb(235, 240, 244, 248))
                    retainedTrack?.let { track ->
                        if (npEase > 0.01f) {
                            drawNowPlaying(c, track, w / 2f, npY, w * .034f, w * .84f, npEase, nowMs)
                        }
                    }
                }
            }
            1 -> {
                val wide = w > h
                val rotLayout = ClockLayoutMath.rotaryLayout(w, h, scale, footerInset, footerY, npEase, nowPlayingEnabled)
                val u = rotLayout[0]
                val cx = rotLayout[1]
                val cy = rotLayout[2]
                val rMin=u*.45f; val rSec=u*.62f
                roll(c,oldHour,hh,cx,cy,u*.29f,t,regular,w)
                for (ring in 0..1) {
                    val radius=if(ring==0) rMin else rSec
                    val tickOuter=radius+u*(if(ring==0) .082f else .052f)
                    val value=if(ring==0) min-1+t else sec
                    for(i in 0..59) {
                        val offset=(value-i+90f)%60f-30f
                        val dist=abs(offset)*6f
                        val opacity=(1f-dist/75f).coerceIn(0f,1f)
                        if(opacity<=.01f) continue
                        val angle=Math.toRadians(offset*6.0)
                        val dx=cos(angle).toFloat(); val dy=sin(angle).toFloat()
                        if(i%5==0){
                            val textAlpha = if(ring==0) {
                                if(dist<8f) 0f else if(dist<18f) (dist-8f)/10f else opacity
                            } else opacity
                            if(textAlpha>.01f){
                                val numColor = if(ring==0) Color.argb((255*textAlpha).toInt(),145,150,155)
                                    else Color.argb((255*textAlpha).toInt(),Color.red(accent),Color.green(accent),Color.blue(accent))
                                text(c,digits[i],cx+radius*dx,cy+radius*dy,u*(if(ring==0).048f else .036f),medium,numColor)
                            }
                        }
                        val tx=cx+tickOuter*dx; val ty=cy+tickOuter*dy
                        val tickLen=u*(if(i%5==0).014f else .006f)
                        ink.color=Color.argb(((if(i%5==0)200 else 150)*opacity).toInt(),120,125,130)
                        ink.strokeWidth=u*(if(i%5==0).004f else .0025f)
                        c.drawLine(tx-dx*tickLen,ty-dy*tickLen,tx+dx*tickLen,ty+dy*tickLen,ink)
                    }
                }
                val pillLeft=cx+rMin-u*.14f; val pillRight=cx+rSec+u*.10f
                ink.style=Paint.Style.STROKE;ink.strokeWidth=u*.005f;ink.color=Color.argb(225,Color.red(accent),Color.green(accent),Color.blue(accent))
                c.drawRoundRect(pillLeft,cy-u*.08f,pillRight,cy+u*.08f,u*.08f,u*.08f,ink);ink.style=Paint.Style.FILL
                roll(c,oldMin,mm,cx+rMin,cy,u*.084f,t,bold,w)
                val infoX=if(wide)w*.77f else w*.5f
                val dateGap=if(wide) u*.072f else u*.082f
                val statusGap=if(wide) u*.096f else u*.108f
                val infoY = rotLayout[3]
                text(c,monthLabel,infoX,infoY-dateGap,u*(if(wide).038f else .040f),medium,accent,spacing=.18f)
                text(c,weekdayLabel,infoX,infoY,u*(if(wide).062f else .066f),bold,penWhite,spacing=.08f)
                status(c,infoX,infoY+statusGap,u*(if(wide).038f else .042f),now)
                retainedTrack?.let { track ->
                    if (npEase > 0.01f) {
                        val npSize = u * if (wide) .032f else .036f
                        val npY = rotLayout[4]
                        val npMaxW = if (wide) w * .36f else w * .82f
                        drawNowPlaying(c, track, infoX, npY, npSize, npMaxW, npEase, nowMs)
                    }
                }
            }
            2 -> {
                val font = customFace ?: if (fontKey == "default") bold else (fontPresetFace ?: bungee)
                val baseSize = if (portrait) min(w * .19f, h * .125f) * scale else min(w * .145f, h * .175f) * scale
                ink.typeface = font; ink.textSize = baseSize
                val refClockW = ink.measureText("88:88").coerceAtLeast(1f)
                val size = min(baseSize, baseSize * ((w * .86f) / refClockW))
                val clockY = if (portrait) max(h*.18f, 72f*resources.displayMetrics.density + size*.45f) else h*.25f
                roll(c,"$oldHour:$oldMin","$hh:$mm",w/2,clockY,size,t,font,w)
                text(c,dateLabel,w/2,clockY+size*.80f,if(portrait) w*.041f else min(w,h)*.035f,medium,Color.rgb(235,240,246))
                val ground = if (portrait) min(h*.67f, footerY - 36f*resources.displayMetrics.density) else h*.87f
                val factor = if (portrait) min(w / 440f, (ground - (clockY + size)) / 260f).coerceAtLeast(.4f)
                    else min(w / 680f, h / 365f)
                val elapsed=SystemClock.uptimeMillis()
                val distance=elapsed * .265 * factor
                fun draw(sx:Int,sy:Int,sw:Int,sh:Int,x:Float,y:Float) {
                    ink.color=Color.WHITE; ink.isFilterBitmap=false
                    spriteSource.set(sx,sy,sx+sw,sy+sh)
                    spriteTarget.set(x,y,x+sw*factor,y+sh*factor)
                    c.drawBitmap(sheet,spriteSource,spriteTarget,ink)
                    ink.isFilterBitmap=true
                }
                val travel=w+65*factor
                val ox=w-(distance%travel).toFloat()
                val runner=w*.19f
                val z=((runner+18*factor-ox)/(83*factor)).coerceIn(-1f,1f)
                val jump=(1-z*z)*79*factor
                val terrainWidth=1200*factor
                if (terrainWidth > 0f) {
                    var groundX = -(distance % terrainWidth).toFloat()
                    while (groundX > -w * .03f) groundX -= terrainWidth
                    while (groundX < w * 1.03f) {
                        draw(2, 54, 1200, 12, groundX, ground - 9 * factor)
                        groundX += terrainWidth
                    }
                }
                val obstacle=((distance/travel).toLong()%3).toInt()
                when(obstacle){
                    0 -> draw(332,2,25,50,ox,ground-50*factor)
                    1 -> draw(228,2,34,35,ox,ground-35*factor)
                    else -> draw(if(now/160%2==0L)134 else 180,2,46,40,ox,ground-46*factor)
                }
                for(layer in 0..2){
                    val span=w+60*factor
                    val cloudX=w-((distance*cloudSpeeds[layer]+span*cloudSeeds[layer])%span).toFloat()
                    draw(86,2,46,14,cloudX,ground-cloudHeights[layer]*factor)
                }
                val uri=p.getString("sprite","").orEmpty()
                if(uri!=previousSprite){
                    previousSprite=uri
                    sprite=null
                    loadSpriteAsync(uri)
                }
                val custom=sprite
                if(custom==null)draw(if(jump>1)848 else if(now/140%2==0L)936 else 980,2,44,47,runner,ground-47*factor-jump)
                else {
                    ink.color=Color.WHITE
                    spriteTarget.set(runner,ground-47*factor-jump,runner+44*factor,ground-jump)
                    c.drawBitmap(custom,null,spriteTarget,ink)
                }
                if (portrait) {
                    retainedTrack?.let { track ->
                        if (npEase > 0.01f) {
                            drawNowPlaying(c, track, w / 2f, footerY - w * .01f + (1f - npEase) * w * .04f, w * .034f, w * .84f, npEase, nowMs)
                        }
                    }
                }
            }
            else -> Unit
        }
        c.restore()
        val localHour = ClockLayoutMath.localHourBucket(now, calendar.timeZone)
        if(live && lastHour>=0 && lastHour!=localHour && min==0 && sec<5 && p.getBoolean("chime",false)) {
            triggerChimeAsync()
        }
        lastHour=localHour
        removeCallbacks(requestFrame)
        if(!previewPaused && isShown && windowVisibility==VISIBLE){
            val animatingRotation = dreamSensor && abs(ClockLayoutMath.shortestAngleDeltaDeg(targetCanvasDeg.toFloat(), currentCanvasDeg)) > 0.4f
            val animatingAmbient = wantsAmbient || ambientFade > 0.004f
            val displaysNowPlaying = mode == 1 || ((mode == 0 || mode == 2) && h > w)
            val animatingNowPlaying = displaysNowPlaying && nowPlayingEnabled && (nowPlayingSlide in 0.004f..0.996f || songBump > 0.01f || (activeTrack?.isPlaying == true))
            if (mode == 1 || mode == 2 || mode == 3 || t < 1f || animatingAmbient || animatingNowPlaying || animatingRotation) {
                postInvalidateOnAnimation()
            } else {
                val delay = minOf(if(p.getBoolean("drift",true)) 2000L else 60000L, 60000 - now % 60000)
                postOnAnimationDelayed(requestFrame, delay)
            }
        }
    }
    private fun loadSpriteAsync(path: String) {
        if (path.isEmpty()) {
            sprite = null
            pendingSpritePath = null
            return
        }
        if (pendingSpritePath == path) return
        pendingSpritePath = path
        Thread({
            val decoded = runCatching { decodeBoundedSpriteFile(path) }.getOrNull()
            post {
                if (previousSprite == path && isAttached) {
                    sprite = decoded
                    if (pendingSpritePath == path) pendingSpritePath = null
                    invalidate()
                } else {
                    decoded?.recycle()
                }
            }
        }, "dino-sprite-decode").start()
    }

    private fun releaseAudioFocusAndPlayer() {
        chimeGeneration++
        runCatching { player?.release() }
        player = null
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            val req = audioFocusRequest
            audioFocusRequest = null
            if (Build.VERSION.SDK_INT >= 26 && req != null) {
                runCatching { am.abandonAudioFocusRequest(req) }
            } else if (Build.VERSION.SDK_INT < 26) {
                @Suppress("DEPRECATION")
                runCatching { am.abandonAudioFocus(null) }
            }
        }
    }

    private fun triggerChimeAsync() {
        val gen = ++chimeGeneration
        val appCtx = context.applicationContext
        val customSound = p.getString("sound", null)
        val rawVol = p.getInt("volume", 45).coerceIn(0, 100)
        val gain = (rawVol / 100f).pow(1.3f)
        Thread({
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            fun buildPlayer(useCustom: Boolean): MediaPlayer? = runCatching {
                val mp = MediaPlayer()
                mp.setAudioAttributes(attrs)
                if (useCustom && customSound != null) {
                    mp.setDataSource(appCtx, Uri.parse(customSound))
                } else {
                    appCtx.resources.openRawResourceFd(R.raw.bell).use { afd ->
                        mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    }
                }
                mp.prepare()
                mp
            }.getOrNull()
            val prepared = buildPlayer(true) ?: buildPlayer(false) ?: return@Thread
            post {
                if (gen != chimeGeneration || !isAttached || windowVisibility != VISIBLE) {
                    runCatching { prepared.release() }
                    return@post
                }
                runCatching { player?.release() }
                player = prepared
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (am != null) {
                    if (Build.VERSION.SDK_INT >= 26) {
                        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                            .setAudioAttributes(attrs)
                            .build()
                        audioFocusRequest = req
                        runCatching { am.requestAudioFocus(req) }
                    } else {
                        @Suppress("DEPRECATION")
                        runCatching { am.requestAudioFocus(null, AudioManager.STREAM_NOTIFICATION, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK) }
                    }
                }
                prepared.setVolume(gain, gain)
                prepared.setOnCompletionListener { completed ->
                    if (player === completed) {
                        releaseAudioFocusAndPlayer()
                    } else {
                        runCatching { completed.release() }
                    }
                }
                prepared.setOnErrorListener { failed, _, _ ->
                    if (player === failed) {
                        releaseAudioFocusAndPlayer()
                    } else {
                        runCatching { failed.release() }
                    }
                    true
                }
                runCatching { prepared.start() }.onFailure { releaseAudioFocusAndPlayer() }
            }
        }, "dino-chime-prep").start()
    }

    private fun status(c:Canvas,x:Float,y:Float,size:Float,now:Long) {
        if(now-checkedPower>15000){
            Weather.refresh(context.applicationContext)
            val b=context.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            battery=(b?.getIntExtra("level",-1)?:-1)*100/(b?.getIntExtra("scale",100)?:100).coerceAtLeast(1)
            charging=b?.getIntExtra("status",0) in listOf(BatteryManager.BATTERY_STATUS_CHARGING,BatteryManager.BATTERY_STATUS_FULL)
            saver=(context.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode
            checkedPower=now
        }
        val showPower=p.getBoolean("battery",true) && battery in 0..100
        val resolvedWeather = if (p.getBoolean("weather", false)) Weather.resolvedReading(p, now) else null
        val weather = resolvedWeather != null
        val temp = resolvedWeather?.tempC ?: 0f
        val fahrenheit=p.getBoolean("fahrenheit",false)
        if(weather && (temp!=lastWeatherTemp || fahrenheit!=lastWeatherUnit)){
            lastWeatherTemp=temp
            lastWeatherUnit=fahrenheit
            weatherLabel=if(fahrenheit) String.format(Locale.getDefault(),"%.1f°F",temp*1.8+32) else String.format(Locale.getDefault(),"%.1f°C",temp)
        }
        val weatherText=weatherLabel
        val percent="$battery%";ink.typeface=bold;ink.textSize=size
        val weatherTextW = if (weather) ink.measureText(weatherText) else 0f
        val a = if (weather) size * 1.4f + weatherTextW else 0f
        val percentWidth=ink.measureText(percent)
        val batteryTextOffset=size*2.02f
        val b=if(showPower)batteryTextOffset+percentWidth else 0f
        val gap=if(weather && showPower) size*1.2f else 0f
        var left=x-(a+b+gap)/2
        if(weather){
            val key = resolvedWeather?.iconKey ?: "cloudy"
            val icon=weatherIcons.getOrPut(key){
                runCatching { context.assets.open("weather/$key.png").use { BitmapFactory.decodeStream(it) } }.getOrNull()
                    ?: context.assets.open("weather/cloudy.png").use { BitmapFactory.decodeStream(it) }
            }
            ink.isFilterBitmap = true
            ink.color=Color.WHITE;c.drawBitmap(icon,null,RectF(left,y-size*.6f,left+size*1.2f,y+size*.6f),ink)
            text(c, weatherText, left + size * 1.4f + weatherTextW / 2, y, size); left += a
        }
        if(gap>0){ink.color=Color.GRAY;c.drawCircle(left+gap/2,y,size*.09f,ink);left+=gap}
        if(showPower){
            val tint=when{battery<20->0xffefa6ab.toInt();saver->0xffeed28a.toInt();else->0xffacd9c7.toInt()}
            box(c,left,y-size*.37f,size*1.44f,size*.74f,size*.12f,0xff475750.toInt())
            val fillLeft = left + size * .07f
            val fillEnd = fillLeft + size * 1.29f * battery / 100f
            box(c,fillLeft,y-size*.30f,size*1.29f*battery/100,size*.6f,size*.07f,tint)
            box(c,left+size*1.48f,y-size*.15f,size*.09f,size*.3f,size*.03f,tint)
            if(charging){
                val boltX = left + size * .72f
                val boltSize = size * .72f
                c.save()
                c.clipRect(left, y - size * .45f, fillEnd, y + size * .45f)
                text(c, "ϟ", boltX, y, boltSize, bold, 0xff33433d.toInt())
                c.restore()
                c.save()
                c.clipRect(fillEnd, y - size * .45f, left + size * 1.44f, y + size * .45f)
                text(c, "ϟ", boltX, y, boltSize, bold, penWhite)
                c.restore()
            }
            text(c,percent,left+batteryTextOffset+percentWidth/2,y,size)
        }
    }
    private fun syncActiveListeners() {
        val shouldListen = isAttached && windowVisibility == VISIBLE
        if (shouldListen == listenersActive) return
        listenersActive = shouldListen
        if (shouldListen) {
            NowPlaying.addListener(mediaRefresh)
            if (orientationListener?.canDetectOrientation() == true) orientationListener.enable()
        } else {
            orientationListener?.disable()
            NowPlaying.removeListener(mediaRefresh)
            removeCallbacks(requestFrame)
        }
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isAttached = true
        attachedMs = SystemClock.uptimeMillis()
        snappedInitialSensor = false
        syncActiveListeners()
        refreshDreamRotation(snap = true)
        onRotationTargetChanged?.invoke(targetCanvasDeg.toFloat())
    }
    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        refreshDreamRotation(snap = true)
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        refreshDreamRotation(snap = true)
    }
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        syncActiveListeners()
        if (visibility == VISIBLE) invalidate()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        syncActiveListeners()
        if (visibility == VISIBLE) {
            invalidate()
        } else {
            releaseAudioFocusAndPlayer()
        }
    }
    override fun onDetachedFromWindow(){
        isAttached = false
        syncActiveListeners()
        removeCallbacks(requestFrame)
        releaseAudioFocusAndPlayer()
        super.onDetachedFromWindow()
    }
}
