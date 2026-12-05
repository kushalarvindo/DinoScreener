package com.kushalarvindo.dinoscreener

import android.app.Application
import android.app.KeyguardManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.text.format.DateFormat
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class DinoScreenerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        WidgetTimeTicker.syncRegistration(this)
    }
}

internal object WidgetAssetCache {
    @Volatile private var regularFace: Typeface? = null
    @Volatile private var boldFace: Typeface? = null
    @Volatile private var bungeeFace: Typeface? = null
    @Volatile private var runnerBitmap: Bitmap? = null

    fun font(context: Context, assetPath: String, weight: Int = 700): Typeface {
        return when {
            assetPath == "Bungee-Regular.ttf" -> {
                bungeeFace ?: synchronized(this) {
                    bungeeFace ?: runCatching { Typeface.createFromAsset(context.assets, assetPath) }
                        .getOrElse { Typeface.DEFAULT_BOLD }
                        .also { bungeeFace = it }
                }
            }
            weight <= 550 -> {
                regularFace ?: synchronized(this) {
                    regularFace ?: loadVariable(context, assetPath, 500).also { regularFace = it }
                }
            }
            else -> {
                boldFace ?: synchronized(this) {
                    boldFace ?: loadVariable(context, assetPath, 700).also { boldFace = it }
                }
            }
        }
    }

    fun runnerSheet(context: Context): Bitmap? {
        val existing = runnerBitmap
        if (existing != null && !existing.isRecycled) return existing
        return synchronized(this) {
            val cached = runnerBitmap
            if (cached != null && !cached.isRecycled) cached
            else runCatching { BitmapFactory.decodeResource(context.resources, R.drawable.runner) }
                .getOrNull()
                .also { runnerBitmap = it }
        }
    }

    private fun loadVariable(context: Context, assetPath: String, weight: Int): Typeface {
        return runCatching {
            if (Build.VERSION.SDK_INT >= 26 && assetPath == "GoogleSansFlex.ttf") {
                Typeface.Builder(context.assets, assetPath).setFontVariationSettings("'wght' $weight").build()
            } else {
                Typeface.createFromAsset(context.assets, assetPath)
            }
        }.getOrElse { Typeface.DEFAULT_BOLD }
    }
}

internal object WidgetTimeTicker {
    private var receiver: BroadcastReceiver? = null

    @Synchronized
    fun syncRegistration(context: Context) {
        val app = context.applicationContext ?: return
        val hasWidgets = DeskWidgetProvider.hasWidgets(app)
        if (hasWidgets && receiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    if (!DeskWidgetProvider.hasWidgets(ctx)) {
                        unregister(ctx)
                        return
                    }
                    when (intent.action) {
                        Intent.ACTION_TIME_TICK -> {
                            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                            val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                            val interactive = pm?.isInteractive != false
                            val unlocked = km?.isKeyguardLocked != true
                            val active = ctx.prefs().getBoolean("qsActive", true)
                            val mode = ctx.mode()
                            if (interactive && unlocked && active && mode != DeskAccessPolicy.MODE_AMBIENT) {
                                DeskWidgetProvider.requestSync(ctx)
                            }
                        }
                        Intent.ACTION_USER_PRESENT,
                        Intent.ACTION_TIME_CHANGED,
                        Intent.ACTION_TIMEZONE_CHANGED,
                        Intent.ACTION_CONFIGURATION_CHANGED -> {
                            DeskWidgetProvider.requestSync(ctx)
                        }
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_CONFIGURATION_CHANGED)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    app.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("DEPRECATION")
                    app.registerReceiver(r, filter)
                }
                receiver = r
            }
        } else if (!hasWidgets) {
            unregister(app)
        }
    }

    @Synchronized
    fun unregister(context: Context) {
        val r = receiver ?: return
        receiver = null
        val app = context.applicationContext ?: return
        runCatching { app.unregisterReceiver(r) }
    }
}

class DeskWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetTimeTicker.syncRegistration(context)
    }

    override fun onDisabled(context: Context) {
        WidgetTimeTicker.unregister(context)
        super.onDisabled(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_CYCLE_MODE) {
            runCatching {
                val p = context.prefs()
                val next = DeskAccessPolicy.cycleStep(
                    p.getBoolean("qsActive", true),
                    context.mode(),
                    p.getInt("lastClockMode", DeskAccessPolicy.MODE_DINO)
                )
                p.edit()
                    .putBoolean("qsActive", next[0] == 1)
                    .putInt("mode", next[1])
                    .putInt("lastClockMode", next[2])
                    .apply()
                syncExternalControlSurfaces(context)
            }
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetTimeTicker.syncRegistration(context)
        val prefs = context.prefs()
        val active = prefs.getBoolean("qsActive", true)
        val mode = context.mode()
        for (id in appWidgetIds) {
            updateOneWidgetSafely(context, appWidgetManager, id, active, mode)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        WidgetTimeTicker.syncRegistration(context)
        val prefs = context.prefs()
        updateOneWidgetSafely(
            context,
            appWidgetManager,
            appWidgetId,
            prefs.getBoolean("qsActive", true),
            context.mode(),
            newOptions
        )
    }

    companion object {
        const val ACTION_CYCLE_MODE = "com.kushalarvindo.dinoscreener.ACTION_CYCLE_WIDGET_MODE"
        private const val REQUEST_CYCLE_MODE = 4201
        private const val TOTAL_MAP_HERO_PIXELS = 115_000f
        private const val SINGLE_HERO_PIXELS = 155_000f

        private val TICK_IDS = intArrayOf(
            R.id.desk_tick_0, R.id.desk_tick_1, R.id.desk_tick_2, R.id.desk_tick_3,
            R.id.desk_tick_4, R.id.desk_tick_5, R.id.desk_tick_6, R.id.desk_tick_7,
            R.id.desk_tick_8, R.id.desk_tick_9, R.id.desk_tick_10, R.id.desk_tick_11,
            R.id.desk_tick_12
        )

        fun hasWidgets(context: Context): Boolean = runCatching {
            val mgr = AppWidgetManager.getInstance(context) ?: return false
            mgr.getAppWidgetIds(ComponentName(context, DeskWidgetProvider::class.java)).isNotEmpty()
        }.getOrDefault(false)

        fun requestSync(context: Context) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context) ?: return
                val ids = mgr.getAppWidgetIds(ComponentName(context, DeskWidgetProvider::class.java))
                if (ids.isEmpty()) return
                WidgetTimeTicker.syncRegistration(context)
                val prefs = context.prefs()
                val active = prefs.getBoolean("qsActive", true)
                val mode = context.mode()
                for (id in ids) {
                    updateOneWidgetSafely(context, mgr, id, active, mode)
                }
            }
        }

        private fun updateOneWidgetSafely(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            active: Boolean,
            mode: Int,
            optsOverride: Bundle? = null
        ) {
            val opts = optsOverride ?: mgr.getAppWidgetOptions(widgetId)
            val pal = resolveWidgetPalette(context, active, mode)
            val primaryAttempt = runCatching {
                updateOneWidget(context, mgr, widgetId, active, mode, pal, opts)
            }
            if (primaryAttempt.isFailure) {
                // Emergency Binder-safe fallback (zero bitmap) if launcher ever sends oversized SizeF map
                runCatching {
                    val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 140).coerceAtLeast(56)
                    val minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72).coerceAtLeast(48)
                    val safeClass = if (DeskAccessPolicy.classifyWidgetSize(minW, minH) == DeskAccessPolicy.WIDGET_TINY) {
                        DeskAccessPolicy.WIDGET_TINY
                    } else {
                        DeskAccessPolicy.WIDGET_WIDE
                    }
                    mgr.updateAppWidget(widgetId, buildRemoteViews(context, safeClass, minW, minH, active, mode, pal, 64_000f))
                }
            }
        }

        private fun updateOneWidget(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            active: Boolean,
            mode: Int,
            pal: WidgetPalette,
            opts: Bundle
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val sizes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    opts.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    opts.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                }
                if (!sizes.isNullOrEmpty()) {
                    val squareCount = sizes.count { sz ->
                        val wDp = sz.width.roundToInt().coerceAtLeast(56)
                        val hDp = sz.height.roundToInt().coerceAtLeast(48)
                        DeskAccessPolicy.classifyWidgetSize(wDp, hDp) == DeskAccessPolicy.WIDGET_SQUARE
                    }
                    val heroBudget = (TOTAL_MAP_HERO_PIXELS / max(1, squareCount))
                        .coerceIn(48_000f, SINGLE_HERO_PIXELS)
                    val map = LinkedHashMap<SizeF, RemoteViews>(sizes.size)
                    for (sz in sizes) {
                        val wDp = sz.width.roundToInt().coerceAtLeast(56)
                        val hDp = sz.height.roundToInt().coerceAtLeast(48)
                        val sizeClass = DeskAccessPolicy.classifyWidgetSize(wDp, hDp)
                        map[sz] = buildRemoteViews(context, sizeClass, wDp, hDp, active, mode, pal, heroBudget)
                    }
                    mgr.updateAppWidget(widgetId, RemoteViews(map))
                    return
                }
            }
            val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 220).coerceAtLeast(56)
            val minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72).coerceAtLeast(48)
            val sizeClass = DeskAccessPolicy.classifyWidgetSize(minW, minH)
            mgr.updateAppWidget(widgetId, buildRemoteViews(context, sizeClass, minW, minH, active, mode, pal, SINGLE_HERO_PIXELS))
        }

        private fun buildRemoteViews(
            context: Context,
            sizeClass: Int,
            wDp: Int,
            hDp: Int,
            active: Boolean,
            mode: Int,
            pal: WidgetPalette,
            heroPixelBudget: Float
        ): RemoteViews {
            val layoutId = when (sizeClass) {
                DeskAccessPolicy.WIDGET_TINY -> {
                    if (DeskAccessPolicy.isRoomyCompactWidget(wDp, hDp)) R.layout.desk_widget_compact_md
                    else R.layout.desk_widget_compact
                }
                DeskAccessPolicy.WIDGET_SQUARE -> R.layout.desk_widget_square
                else -> R.layout.desk_widget_expanded
            }
            val views = RemoteViews(context.packageName, layoutId)
            val launchPi = PendingIntent.getActivity(
                context,
                Desk.REQUEST_WIDGET_LAUNCH,
                Desk.launchIntent(context, overLockScreen = false, explicitLaunch = true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val cyclePi = PendingIntent.getBroadcast(
                context,
                REQUEST_CYCLE_MODE,
                Intent(context, DeskWidgetProvider::class.java).apply { action = ACTION_CYCLE_MODE },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val accentColor = if (active) pal.accent else withAlpha(pal.muted, 0.72f)
            val wordColor = if (active) pal.onSurface else withAlpha(pal.muted, 0.65f)
            val keycapColor = if (active) pal.keycap else pal.keycapMuted

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                views.setColorStateList(R.id.desk_widget_root, "setBackgroundTintList", ColorStateList.valueOf(pal.surface))
                views.setColorStateList(R.id.desk_widget_launch_zone, "setBackgroundTintList", ColorStateList.valueOf(keycapColor))
                if (sizeClass != DeskAccessPolicy.WIDGET_TINY) {
                    views.setColorStateList(R.id.desk_widget_index, "setBackgroundTintList", ColorStateList.valueOf(keycapColor))
                }
            }

            views.setInt(R.id.desk_widget_launch_icon, "setColorFilter", accentColor)
            views.setOnClickPendingIntent(R.id.desk_widget_root, cyclePi)
            views.setOnClickPendingIntent(R.id.desk_widget_launch_zone, launchPi)

            if (sizeClass == DeskAccessPolicy.WIDGET_TINY) {
                views.setTextViewText(R.id.desk_widget_mode_label, DeskAccessPolicy.vernierModeWord(active, mode))
                views.setTextColor(R.id.desk_widget_mode_label, accentColor)
                views.setOnClickPendingIntent(R.id.desk_widget_mode_label, cyclePi)
                return views
            }

            views.setTextViewText(R.id.desk_widget_index, DeskAccessPolicy.vernierIndexText(active, mode))
            views.setTextColor(R.id.desk_widget_index, accentColor)
            views.setTextViewText(R.id.desk_widget_mode_label, DeskAccessPolicy.vernierModeWord(active, mode))
            views.setTextColor(R.id.desk_widget_mode_label, wordColor)

            val clampedMode = DeskAccessPolicy.clampMode(mode)
            val motifRes = when (clampedMode) {
                DeskAccessPolicy.MODE_FLIP -> R.drawable.ic_qs_flip
                DeskAccessPolicy.MODE_ROTARY -> R.drawable.ic_widget_rotary
                DeskAccessPolicy.MODE_DINO -> R.drawable.ic_widget_dino_pixel
                else -> R.drawable.badge_ambient
            }
            views.setImageViewResource(R.id.desk_widget_motif, motifRes)
            views.setInt(R.id.desk_widget_motif, "setColorFilter", withAlpha(accentColor, if (active) 0.88f else 0.45f))

            if (sizeClass == DeskAccessPolicy.WIDGET_SQUARE) {
                val narrowSquare = wDp < 132
                views.setViewVisibility(R.id.desk_widget_motif, if (narrowSquare) View.GONE else View.VISIBLE)
                views.setTextViewText(R.id.desk_widget_launch_text, if (narrowSquare) "Desk" else "Desk mode")
                views.setTextColor(R.id.desk_widget_launch_text, if (active) pal.onSurface else withAlpha(pal.muted, 0.78f))
                views.setOnClickPendingIntent(R.id.desk_widget_header_cycle, cyclePi)
                views.setOnClickPendingIntent(R.id.desk_widget_hero_stage, cyclePi)

                val heroWdp = (wDp - (if (narrowSquare) 18 else 26)).coerceAtLeast(64)
                val heroHdp = (hDp - 104).coerceAtLeast(52)
                views.setImageViewBitmap(
                    R.id.desk_widget_hero_image,
                    renderHeroBitmap(context, heroWdp, heroHdp, clampedMode, active, pal, heroPixelBudget)
                )
            }

            val activeSlot = DeskAccessPolicy.vernierTickSlot(active, mode)
            for (i in TICK_IDS.indices) {
                val isActive = i == activeSlot
                val isMajor = i % 3 == 0
                val res = when {
                    isActive -> R.drawable.widget_tick_active
                    isMajor -> R.drawable.widget_tick_major
                    else -> R.drawable.widget_tick_minor
                }
                val tickColor = when {
                    isActive && active -> pal.accent
                    isActive -> withAlpha(pal.muted, 0.72f)
                    isMajor -> withAlpha(pal.muted, 0.50f)
                    else -> withAlpha(pal.muted, 0.25f)
                }
                views.setImageViewResource(TICK_IDS[i], res)
                views.setInt(TICK_IDS[i], "setColorFilter", tickColor)
            }

            views.setOnClickPendingIntent(R.id.desk_widget_cycle_zone, cyclePi)
            return views
        }

        private fun renderHeroBitmap(
            context: Context,
            heroWdp: Int,
            heroHdp: Int,
            mode: Int,
            active: Boolean,
            pal: WidgetPalette,
            pixelBudget: Float
        ): Bitmap {
            val density = context.resources.displayMetrics.density.coerceIn(2.0f, 3.0f)
            val rawW = heroWdp * density
            val rawH = heroHdp * density
            val areaScale = sqrt(pixelBudget / max(1f, rawW * rawH)).coerceAtMost(1f)
            val w = (rawW * areaScale).roundToInt().coerceAtLeast(120)
            val h = (rawH * areaScale).roundToInt().coerceAtLeast(64)

            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = context.prefs()
            val military = p.getBoolean("military", DateFormat.is24HourFormat(context))
            val zero = p.getBoolean("zero$mode", mode == DeskAccessPolicy.MODE_ROTARY)
            val cal = Calendar.getInstance()
            val hour24 = cal.get(Calendar.HOUR_OF_DAY)
            val min = cal.get(Calendar.MINUTE)
            val displayHour = if (military) hour24 else {
                val mod = hour24 % 12
                if (mod == 0) 12 else mod
            }
            val hh = if (zero) displayHour.toString().padStart(2, '0') else displayHour.toString()
            val mm = min.toString().padStart(2, '0')
            val amPm = if (military) "" else if (hour24 < 12) "AM" else "PM"

            when (mode) {
                DeskAccessPolicy.MODE_FLIP -> renderFlipHero(context, c, w.toFloat(), h.toFloat(), hh, mm, amPm, active, pal)
                DeskAccessPolicy.MODE_ROTARY -> renderRotaryHero(context, c, w.toFloat(), h.toFloat(), hh, mm, min, active, pal)
                DeskAccessPolicy.MODE_DINO -> renderDinoHero(context, c, w.toFloat(), h.toFloat(), hh, mm, min, active, pal)
                else -> renderAmbientHero(c, w.toFloat(), h.toFloat(), active, pal.orbColors)
            }
            return bmp
        }

        private fun renderFlipHero(
            context: Context,
            c: Canvas,
            w: Float,
            h: Float,
            hh: String,
            mm: String,
            amPm: String,
            active: Boolean,
            pal: WidgetPalette
        ) {
            val font = WidgetAssetCache.font(context, "GoogleSansFlex.ttf", 700)
            val metrics = DeskAccessPolicy.computeFlipHeroGeometry(w, h)
            val cardW = metrics[0]
            val cardH = metrics[1]
            val gap = metrics[2]
            val radius = metrics[3]

            val totalW = cardW * 2f + gap
            val startX = (w - totalW) * 0.5f
            val topY = (h - cardH) * 0.5f
            val cy = h * 0.5f

            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.flipTile }
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = font
                textAlign = Paint.Align.CENTER
                textSize = cardH * 0.60f
            }
            val ref88 = ink.measureText("88").coerceAtLeast(1f)
            val digitSize = min(cardH * 0.60f, cardH * 0.60f * ((cardW * 0.80f) / ref88))
            ink.textSize = digitSize
            val fm = ink.fontMetrics
            val textOffsetY = -(fm.ascent + fm.descent) * 0.5f

            val hourColor = if (active) pal.onSurface else withAlpha(pal.muted, 0.65f)
            val minColor = if (active) pal.accent else withAlpha(pal.muted, 0.58f)
            val creasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ColorUtils.setAlphaComponent(pal.surface, 200)
            }
            val creaseHalf = (cardH * 0.018f).coerceAtLeast(1.2f)

            fun drawFlipCard(left: Float, digits: String, textColor: Int, tag: String) {
                val rect = RectF(left, topY, left + cardW, topY + cardH)
                c.drawRoundRect(rect, radius, radius, cardPaint)
                c.save()
                val cx = rect.centerX()
                c.scale(0.92f, 1f, cx, cy)
                ink.color = textColor
                c.drawText(digits, cx, cy + textOffsetY, ink)
                c.restore()
                if (tag.isNotEmpty()) {
                    val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = font
                        textSize = (cardH * 0.12f).coerceAtLeast(8f)
                        color = withAlpha(textColor, 0.72f)
                        textAlign = Paint.Align.LEFT
                    }
                    c.drawText(tag, left + cardW * 0.12f, topY + cardH * 0.87f, tagPaint)
                }
                c.drawRect(left, cy - creaseHalf, left + cardW, cy + creaseHalf, creasePaint)
            }

            drawFlipCard(startX, hh, hourColor, amPm)
            drawFlipCard(startX + cardW + gap, mm, minColor, "")
        }

        private fun renderRotaryHero(
            context: Context,
            c: Canvas,
            w: Float,
            h: Float,
            hh: String,
            mm: String,
            min: Int,
            active: Boolean,
            pal: WidgetPalette
        ) {
            val regular = WidgetAssetCache.font(context, "GoogleSansFlex.ttf", 500)
            val bold = WidgetAssetCache.font(context, "GoogleSansFlex.ttf", 700)
            val metrics = DeskAccessPolicy.computeRotaryHeroGeometry(w, h)
            val rOuter = metrics[0]
            val cx = metrics[1]
            val cy = metrics[2]
            val rNum = metrics[3]
            val rTickOuter = metrics[4]
            val pillLeft = metrics[5]
            val pillRight = metrics[6]
            val pillHalfH = metrics[7]
            val hourX = metrics[8]

            val activeAccent = if (active) pal.accent else withAlpha(pal.muted, 0.60f)

            // Subtle circular bezel ring uniting the full watch silhouette
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1.2f, rOuter * 0.014f)
                color = withAlpha(pal.muted, if (active) 0.16f else 0.10f)
            }
            c.drawCircle(cx, cy, rTickOuter, ringPaint)

            val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
            val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = bold
                textAlign = Paint.Align.CENTER
                textSize = max(6.5f, rOuter * 0.145f)
            }
            val nFm = numPaint.fontMetrics
            val minValue = min.toFloat()
            val fullNumerals = rOuter >= 52f

            for (i in 0..59) {
                val offset = (minValue - i + 90f) % 60f - 30f
                val dist = abs(offset) * 6f
                val focus = 1f - (dist / 180f).coerceIn(0f, 1f)
                val opacity = 0.34f + 0.66f * focus
                val angle = Math.toRadians(offset * 6.0)
                val dx = cos(angle).toFloat()
                val dy = sin(angle).toFloat()

                if (i % 5 == 0 && (fullNumerals || dist <= 135f)) {
                    val pillGap = when {
                        dist < 22f -> 0f
                        dist < 34f -> (dist - 22f) / 12f
                        else -> 1f
                    }
                    val numAlpha = opacity * pillGap
                    if (numAlpha > 0.03f) {
                        val baseColor = if (active) pal.onSurface else pal.muted
                        numPaint.color = withAlpha(baseColor, numAlpha * (if (active) 0.78f else 0.50f))
                        c.drawText(
                            i.toString().padStart(2, '0'),
                            cx + rNum * dx,
                            cy + rNum * dy - (nFm.ascent + nFm.descent) * 0.5f,
                            numPaint
                        )
                    }
                }

                val isMajor = i % 5 == 0
                val tickLen = rOuter * (if (isMajor) 0.075f else 0.042f)
                val startR = rTickOuter - tickLen
                tickPaint.color = if (isMajor) {
                    withAlpha(activeAccent, opacity * (if (active) 0.85f else 0.50f))
                } else {
                    withAlpha(pal.muted, opacity * (if (active) 0.42f else 0.24f))
                }
                tickPaint.strokeWidth = max(1.1f, rOuter * (if (isMajor) 0.018f else 0.010f))
                c.drawLine(
                    cx + startR * dx,
                    cy + startR * dy,
                    cx + rTickOuter * dx,
                    cy + rTickOuter * dy,
                    tickPaint
                )
            }

            // Generous spacing between Hour (left of center) and right-side numerals & minute pill
            val hourPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = regular
                textSize = max(12f, rOuter * 0.52f)
                textAlign = Paint.Align.CENTER
                color = if (active) android.graphics.Color.WHITE else withAlpha(pal.muted, 0.72f)
            }
            val maxHourHalfW = max(1f, min(pillLeft - hourX - rOuter * 0.14f, hourX - (cx - rNum) - rOuter * 0.14f))
            val measuredHalfW = hourPaint.measureText(hh) * 0.5f
            if (measuredHalfW > maxHourHalfW) {
                hourPaint.textSize = hourPaint.textSize * (maxHourHalfW / measuredHalfW)
            }
            val hFm = hourPaint.fontMetrics
            c.drawText(hh, hourX, cy - (hFm.ascent + hFm.descent) * 0.5f, hourPaint)

            // Signature periwinkle-outlined minute pill cutting cleanly across the 3-o'clock axis
            val pillRect = RectF(pillLeft, cy - pillHalfH, pillRight, cy + pillHalfH)
            val pillBackdrop = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ColorUtils.setAlphaComponent(pal.surface, 248)
            }
            c.drawRoundRect(pillRect, pillHalfH, pillHalfH, pillBackdrop)
            val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(2f, rOuter * 0.025f)
                color = activeAccent
            }
            c.drawRoundRect(pillRect, pillHalfH, pillHalfH, pillStroke)

            val minPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = bold
                textSize = max(9f, rOuter * 0.27f)
                textAlign = Paint.Align.CENTER
                color = if (active) android.graphics.Color.WHITE else withAlpha(pal.muted, 0.74f)
            }
            val mFm = minPaint.fontMetrics
            val pillCenterX = (pillLeft + pillRight) * 0.5f
            c.drawText(mm, pillCenterX, cy - (mFm.ascent + mFm.descent) * 0.5f, minPaint)
        }

        private fun renderDinoHero(
            context: Context,
            c: Canvas,
            w: Float,
            h: Float,
            hh: String,
            mm: String,
            min: Int,
            active: Boolean,
            pal: WidgetPalette
        ) {
            val bungee = WidgetAssetCache.font(context, "Bungee-Regular.ttf")
            val sheet = WidgetAssetCache.runnerSheet(context)
            val timeStr = "$hh:$mm"
            val clockColor = if (active) android.graphics.Color.WHITE else withAlpha(pal.muted, 0.72f)
            val fullAlpha = if (active) 255 else 148
            val cloudAlpha = if (active) 210 else 120

            val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = bungee
                textAlign = Paint.Align.CENTER
                color = clockColor
            }

            fun drawSprite(
                sx: Int,
                sy: Int,
                sw: Int,
                sh: Int,
                dx: Float,
                dy: Float,
                dw: Float,
                dh: Float,
                alphaValue: Int
            ) {
                if (sheet == null) return
                val spPaint = Paint().apply {
                    isFilterBitmap = false
                    color = android.graphics.Color.WHITE
                    alpha = alphaValue.coerceIn(0, 255)
                }
                val src = Rect(sx, sy, sx + sw, sy + sh)
                val dst = RectF(dx, dy, dx + dw, dy + dh)
                c.drawBitmap(sheet, src, dst, spPaint)
            }

            val wideHero = w > h * 2.15f
            if (wideHero) {
                val baseTextSize = min(h * 0.62f, w * 0.22f)
                clockPaint.textSize = baseTextSize
                val refW = clockPaint.measureText("88:88").coerceAtLeast(1f)
                clockPaint.textSize = min(baseTextSize, baseTextSize * ((w * 0.46f) / refW))
                val cFm = clockPaint.fontMetrics
                c.drawText(timeStr, w * 0.25f, h * 0.5f - (cFm.ascent + cFm.descent) * 0.5f, clockPaint)

                val sceneLeft = w * 0.50f
                val sceneW = w * 0.46f
                val groundY = h * 0.84f
                val spScale = min(sceneW / 210f, (h * 0.58f) / 50f).coerceAtLeast(0.55f)

                drawSprite(2, 54, 520, 12, sceneLeft, groundY - 6f * spScale, sceneW, 10f * spScale, fullAlpha)
                drawSprite(86, 2, 46, 14, sceneLeft + sceneW * 0.60f, h * 0.14f, 46f * spScale, 14f * spScale, cloudAlpha)
                drawSprite(936, 2, 44, 47, sceneLeft + sceneW * 0.10f, groundY - 47f * spScale, 44f * spScale, 47f * spScale, fullAlpha)
                if (min % 2 == 0) {
                    drawSprite(332, 2, 25, 50, sceneLeft + sceneW * 0.72f, groundY - 50f * spScale, 25f * spScale, 50f * spScale, fullAlpha)
                } else {
                    drawSprite(134, 2, 46, 40, sceneLeft + sceneW * 0.66f, groundY - 58f * spScale, 46f * spScale, 40f * spScale, fullAlpha)
                }
            } else {
                val baseTextSize = min(h * 0.36f, w * 0.28f)
                clockPaint.textSize = baseTextSize
                val refW = clockPaint.measureText("88:88").coerceAtLeast(1f)
                clockPaint.textSize = min(baseTextSize, baseTextSize * ((w * 0.86f) / refW))
                val cFm = clockPaint.fontMetrics
                val clockY = h * 0.25f - (cFm.ascent + cFm.descent) * 0.5f
                c.drawText(timeStr, w * 0.5f, clockY, clockPaint)

                val sceneW = (w * 0.86f)
                val sceneLeft = (w - sceneW) * 0.5f
                val groundY = h * 0.90f
                val availH = (groundY - h * 0.44f).coerceAtLeast(24f)
                val spScale = min(sceneW / 240f, availH / 52f).coerceAtLeast(0.55f)

                drawSprite(2, 54, 640, 12, sceneLeft, groundY - 6f * spScale, sceneW, 10f * spScale, fullAlpha)
                drawSprite(86, 2, 46, 14, sceneLeft + sceneW * 0.56f, h * 0.45f, 46f * spScale, 14f * spScale, cloudAlpha)
                drawSprite(936, 2, 44, 47, sceneLeft + sceneW * 0.14f, groundY - 47f * spScale, 44f * spScale, 47f * spScale, fullAlpha)
                if (min % 2 == 0) {
                    drawSprite(332, 2, 25, 50, sceneLeft + sceneW * 0.76f, groundY - 50f * spScale, 25f * spScale, 50f * spScale, fullAlpha)
                } else {
                    drawSprite(134, 2, 46, 40, sceneLeft + sceneW * 0.68f, groundY - 56f * spScale, 46f * spScale, 40f * spScale, fullAlpha)
                }
            }
        }

        private fun renderAmbientHero(
            c: Canvas,
            w: Float,
            h: Float,
            active: Boolean,
            orbColors: IntArray
        ) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val alphaScale = if (active) 1f else 0.45f
            val baseR = max(8f, min(w * 0.46f, h * 0.48f))

            val specs = arrayOf(
                Triple(w * 0.42f, h * 0.52f, max(1f, baseR * 0.96f)) to orbColors[0],
                Triple(w * 0.60f, h * 0.44f, max(1f, baseR * 0.84f)) to orbColors[1],
                Triple(w * 0.50f, h * 0.58f, max(1f, baseR * 0.72f)) to orbColors[2]
            )
            for (i in specs.indices) {
                val (pos, color) = specs[i]
                val a = ((if (i == 2) 160 else 120) * alphaScale).roundToInt().coerceIn(0, 255)
                val mid = ColorUtils.setAlphaComponent(color, a)
                val soft = ColorUtils.setAlphaComponent(color, (a * 0.42f).roundToInt())
                val edge = ColorUtils.setAlphaComponent(color, 0)
                paint.shader = RadialGradient(
                    pos.first, pos.second, pos.third,
                    intArrayOf(mid, soft, edge),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                c.drawCircle(pos.first, pos.second, pos.third, paint)
            }
        }

        private data class WidgetPalette(
            val surface: Int,
            val keycap: Int,
            val keycapMuted: Int,
            val flipTile: Int,
            val accent: Int,
            val onSurface: Int,
            val muted: Int,
            val orbColors: IntArray
        )

        private fun resolveWidgetPalette(context: Context, active: Boolean, mode: Int): WidgetPalette {
            val p = context.prefs()
            val sys = p.systemInterfaceColors()
            val seed = p.getInt("uiSeed", SLATE)
            val scheme = context.interfaceColors(sys, seed)

            val baseSurface = 0xFF1A1D2B.toInt()
            val surface = if (sys && Build.VERSION.SDK_INT >= 31) {
                val dyn = dynamicDarkColorScheme(context)
                blendArgb(baseSurface, dyn.secondaryContainer.toArgb(), 0.14f)
            } else if (sys) {
                baseSurface
            } else {
                blendArgb(baseSurface, blendArgb(scheme.surfaceContainer.toArgb(), scheme.primaryContainer.toArgb(), 0.25f), 0.75f)
            }

            val mood = p.getString("orbMood", "blue") ?: "blue"
            val customOrb = p.getInt("orbCustomColor", 0xFF7467DD.toInt())
            val orbColors = if (mood == "rainbow") {
                RAINBOW_ORB_PALETTES[0]
            } else {
                resolveStaticOrbPalette(context, mood, sys, seed, customOrb)
            }

            val sharedAccentRaw = if (sys && Build.VERSION.SDK_INT >= 31) {
                blendArgb(0xFFBAC3FF.toInt(), context.deviceAccent(), 0.45f)
            } else {
                0xFFBAC3FF.toInt()
            }
            val sharedAccent = ensureReadableLight(sharedAccentRaw)
            val sharedKeycap = blendArgb(surface, sharedAccent, 0.22f)

            val modePair: Pair<Int, Int> = when (DeskAccessPolicy.clampMode(mode)) {
                DeskAccessPolicy.MODE_FLIP -> sharedKeycap to sharedAccent
                DeskAccessPolicy.MODE_ROTARY -> {
                    val hasCustomAccent = p.contains("accent")
                    val rawRotary = if (hasCustomAccent) {
                        p.getInt("accent", 0xFFBAC3FF.toInt())
                    } else {
                        sharedAccentRaw
                    }
                    val legibleAccent = ensureReadableLight(rawRotary)
                    blendArgb(surface, legibleAccent, 0.22f) to legibleAccent
                }
                DeskAccessPolicy.MODE_DINO -> sharedKeycap to sharedAccent
                else -> {
                    val orbAccent = ensureReadableLight(orbColors[0])
                    val orbContainer = blendArgb(surface, orbColors[1], 0.28f)
                    orbContainer to orbAccent
                }
            }

            val keycap = modePair.first
            val accent = modePair.second
            val keycapMuted = blendArgb(keycap, surface, 0.55f)
            val flipTile = blendArgb(surface, 0xFF2D3450.toInt(), if (active) 0.52f else 0.25f)

            return WidgetPalette(
                surface = surface,
                keycap = keycap,
                keycapMuted = keycapMuted,
                flipTile = flipTile,
                accent = accent,
                onSurface = 0xFFE6E9F6.toInt(),
                muted = 0xFF9BA3BE.toInt(),
                orbColors = orbColors
            )
        }

        private fun ensureReadableLight(argb: Int): Int {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(argb, hsl)
            if (hsl[2] < 0.72f) {
                hsl[2] = 0.76f
                hsl[1] = hsl[1].coerceAtMost(0.85f)
            }
            return ColorUtils.HSLToColor(hsl)
        }

        private fun withAlpha(argb: Int, alphaFraction: Float): Int =
            Color(argb).copy(alpha = alphaFraction.coerceIn(0f, 1f)).toArgb()

        private fun blendArgb(c1: Int, c2: Int, ratio: Float): Int {
            val r = ratio.coerceIn(0f, 1f)
            val inv = 1f - r
            val a = (android.graphics.Color.alpha(c1) * inv + android.graphics.Color.alpha(c2) * r).roundToInt()
            val red = (android.graphics.Color.red(c1) * inv + android.graphics.Color.red(c2) * r).roundToInt()
            val green = (android.graphics.Color.green(c1) * inv + android.graphics.Color.green(c2) * r).roundToInt()
            val blue = (android.graphics.Color.blue(c1) * inv + android.graphics.Color.blue(c2) * r).roundToInt()
            return android.graphics.Color.argb(a, red, green, blue)
        }
    }
}
