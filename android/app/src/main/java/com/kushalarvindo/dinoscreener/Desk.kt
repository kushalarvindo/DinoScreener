package com.kushalarvindo.dinoscreener

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.service.dreams.DreamService
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun android.content.SharedPreferences.autoRotateActive() =
    getBoolean("rotateActive", !getBoolean("landscape", false))

internal fun android.content.Context.clockOrientation() = ActivityInfo.SCREEN_ORIENTATION_LOCKED

class ChargingClock : DreamService() {
    private var brightness: ClockBrightness? = null
    private var thermal: ThermalMonitor? = null
    private var dreamClock: ClockFace? = null
    private fun applyThermalBlackout(blackout: Boolean) {
        dreamClock?.thermalBlackout = blackout
        if (blackout) {
            brightness?.stop()
            brightness = null
            isScreenBright = false
        } else {
            isScreenBright = true
            window?.let { win ->
                brightness?.stop()
                brightness = ClockBrightness(this, win, dreamClock).also { it.start(prefs()) }
            }
        }
        dreamClock?.invalidate()
    }
    private fun applyWindowMode() {
        window?.let { win ->
            val lp = win.attributes
            val desiredOrientation = clockOrientation()
            if (lp.screenOrientation != desiredOrientation) {
                lp.screenOrientation = desiredOrientation
                win.attributes = lp
                runCatching {
                    if (win.decorView.isAttachedToWindow) windowManager.updateViewLayout(win.decorView, lp)
                }
            }
        }
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = true
        // Ensure pure black window before first ClockFace draw (OLED flash prevention)
        window?.decorView?.setBackgroundColor(android.graphics.Color.BLACK)
        applyWindowMode()
        dreamClock = ClockFace(this, live = true, dreamSensor = true)
        setContentView(dreamClock)
        applyWindowMode()
    }
    override fun onDreamingStarted() {
        super.onDreamingStarted()
        if (!prefs().getBoolean("qsActive", true)) {
            finish()
            return
        }
        applyWindowMode()
        thermal?.stop()
        val monitor = ThermalMonitor(this) { cutoff, deciC, reentry ->
            if (cutoff) {
                applyThermalBlackout(true)
                if (!reentry) {
                    ThermalMonitor.notifyPaused(this, deciC)
                    finish()
                }
            } else {
                applyThermalBlackout(false)
            }
        }
        thermal = monitor
        monitor.start()
        if (dreamClock?.thermalBlackout != true) {
            window?.let { win ->
                brightness?.stop()
                brightness = ClockBrightness(this, win, dreamClock).also { it.start(prefs()) }
            }
        }
        dreamClock?.refreshDreamRotation(snap = true)
    }
    override fun onDreamingStopped() {
        thermal?.stop()
        thermal = null
        brightness?.stop()
        brightness = null
        super.onDreamingStopped()
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        dreamClock?.refreshDreamRotation(snap = true)
    }
    override fun onDetachedFromWindow() {
        thermal?.stop()
        thermal = null
        brightness?.stop()
        brightness = null
        dreamClock = null
        super.onDetachedFromWindow()
    }
}
class Desk : ComponentActivity() {
    private lateinit var clock:ClockFace
    private var brightness: ClockBrightness? = null
    private var thermal: ThermalMonitor? = null
    private lateinit var controls:ComposeView
    private var paletteRevision by mutableIntStateOf(0)
    private var dockTargetDeg by mutableFloatStateOf(0f)
    private var dockVisible by mutableStateOf(false)
    private var dockRequested = false
    private var slideAnimator: ValueAnimator? = null
    private var overLockScreen = false

    companion object {
        const val ACTION_DESK_MODE = "com.kushalarvindo.dinoscreener.ACTION_DESK_MODE"
        const val EXTRA_OVER_LOCK_SCREEN = "over_lock_screen"
        const val EXTRA_EXPLICIT_DESK_LAUNCH = "explicit_desk_launch"
        const val REQUEST_TILE_LAUNCH = 4101
        const val REQUEST_WIDGET_LAUNCH = 4102

        fun launchIntent(
            context: Context,
            overLockScreen: Boolean = false,
            explicitLaunch: Boolean = true,
            newTask: Boolean = true
        ): Intent = Intent(context, Desk::class.java).apply {
            action = ACTION_DESK_MODE
            putExtra(EXTRA_OVER_LOCK_SCREEN, overLockScreen)
            putExtra(EXTRA_EXPLICIT_DESK_LAUNCH, explicitLaunch)
            if (newTask) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }
    }

    private fun handleLaunchIntent(intent: Intent?) {
        overLockScreen = intent?.getBooleanExtra(EXTRA_OVER_LOCK_SCREEN, false) == true
        applyLockScreenVisibility(overLockScreen)
        val explicit = intent == null ||
            intent.action == ACTION_DESK_MODE ||
            intent.getBooleanExtra(EXTRA_EXPLICIT_DESK_LAUNCH, false)
        if (explicit && !prefs().getBoolean("qsActive", true)) {
            val restored = DeskAccessPolicy.prepareExplicitDeskLaunch(false, mode())
            prefs().edit()
                .putBoolean("qsActive", restored[0] == 1)
                .putInt("mode", restored[1])
                .apply()
            syncExternalControlSurfaces(this)
        }
    }

    private fun applyLockScreenVisibility(show: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(show)
        } else {
            @Suppress("DEPRECATION")
            if (show) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            }
        }
    }

    private fun exitDesk() {
        if (isTaskRoot) finishAndRemoveTask() else finish()
    }

    private fun openSettingsFromDesk() {
        if (isTaskRoot) {
            startActivity(
                Intent(this, Home::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
            )
            finishAndRemoveTask()
        } else {
            finish()
        }
    }
    private val deskPrefListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { sp, key ->
        if (key == "qsActive" && !sp.getBoolean("qsActive", true)) {
            finish()
        } else if (key == null || key in listOf("mode", "ambient", "flipAmbient", "flipLock", "deviceColors", "uiSystemColors", "uiSeed", "orbMood", "orbCustomColor", "qsActive")) {
            paletteRevision++
            clock.invalidate()
        }
    }

    private fun displayControls(show: Boolean) {
        dockRequested = show
        dockVisible = show
        controls.animate().cancel()
        if (show && controls.visibility != View.VISIBLE) {
            controls.alpha = 0f
            controls.visibility = View.VISIBLE
        }
        controls.animate()
            .alpha(if (show) 1f else 0f)
            .setDuration(if (show) 190L else 140L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { if (!dockRequested) controls.visibility = View.GONE }
            .start()
    }
    private val hideControls = Runnable { displayControls(false) }
    private fun scheduleHide() {
        controls.removeCallbacks(hideControls)
        val access = getSystemService(ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
        if (!access.isTouchExplorationEnabled) controls.postDelayed(hideControls, 5500)
    }
    override fun onDestroy(){
        thermal?.stop(); thermal = null
        slideAnimator?.cancel(); slideAnimator = null
        controls.removeCallbacks(hideControls);controls.animate().cancel();super.onDestroy()
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        requestedOrientation = clockOrientation()
        handleLaunchIntent(intent)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        // Ensure pure black window before first ClockFace draw (OLED flash prevention)
        window.decorView.setBackgroundColor(android.graphics.Color.BLACK)
        val root=FrameLayout(this)
        clock=ClockFace(this,live=true,dreamSensor=true).apply {
            onRotationTargetChanged = { deg -> dockTargetDeg = deg }
        }
        dockTargetDeg = clock.targetRotationDeg()
        root.addView(clock)
        controls=ComposeView(this).apply { setContent {
            val mode = remember(paletteRevision) { mode() }
            val ambient = remember(paletteRevision) { ambient() }
            val colors = remember(paletteRevision, resources.configuration) {
                interfaceColors(prefs().systemInterfaceColors(), prefs().getInt("uiSeed", SLATE))
            }
            val dockAngle = remember { Animatable(dockTargetDeg) }
            LaunchedEffect(dockTargetDeg) {
                val cur = dockAngle.value
                val diff = ClockLayoutMath.shortestAngleDeltaDeg(dockTargetDeg, cur)
                dockAngle.animateTo(cur + diff, tween(250, easing = FastOutSlowInEasing))
            }
            val pillScale by animateFloatAsState(
                targetValue = if (dockVisible) 1f else 0.96f,
                animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                label = "deskDockScale"
            )
            val pillLift by animateFloatAsState(
                targetValue = if (dockVisible) 0f else 5f,
                animationSpec = tween(180, easing = FastOutSlowInEasing),
                label = "deskDockLift"
            )
            ClockTheme(colors) {
                BoxWithConstraints(
                    Modifier.fillMaxSize().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        controls.removeCallbacks(hideControls)
                        displayControls(false)
                    }
                ) {
                    val quad = (abs((dockTargetDeg / 90f).roundToInt()) % 2) == 1
                    val vw = if (quad) maxHeight else maxWidth
                    val vh = if (quad) maxWidth else maxHeight
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .requiredSize(vw, vh)
                            .graphicsLayer { rotationZ = dockAngle.value }
                    ) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 16.dp, vertical = 22.dp)
                                .graphicsLayer {
                                    scaleX = pillScale
                                    scaleY = pillScale
                                    translationY = pillLift.dp.toPx()
                                }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {},
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh
                        ) {
                            Row(Modifier.padding(horizontal=8.dp, vertical=2.dp),verticalAlignment=Alignment.CenterVertically) {
                                IconButton({cycle(1);scheduleHide()}){
                                    AnimatedContent(
                                        targetState = mode,
                                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                                        label = "deskModeIcon"
                                    ) { m ->
                                        Glyph(faceIcons[m], description = "Switch clock. Current mode: ${faces[m]}")
                                    }
                                }
                                HorizontalDivider(Modifier.width(1.dp).height(18.dp), color = colors.outlineVariant)
                                TextButton({toggle();scheduleHide()}){
                                    val label = if (mode == 3) "Ambient only" else if (ambient) "Ambient on" else "Ambient off"
                                    AnimatedContent(
                                        targetState = label,
                                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                                        label = "deskAmbientLabel"
                                    ) { text ->
                                        Text(
                                            text,
                                            color = if (ambient) colors.primary else colors.onSurfaceVariant
                                        )
                                    }
                                }
                                TextButton({openSettingsFromDesk()}){Text("Settings", color = colors.onSurfaceVariant)}
                                HorizontalDivider(Modifier.width(1.dp).height(18.dp), color = colors.outlineVariant)
                                IconButton({exitDesk()}){Glyph(R.drawable.close, description = "Exit Desk mode")}
                            }
                        }
                    }
                }
            }
        } }
        controls.alpha=0f
        controls.visibility=View.GONE
        root.addView(controls,FrameLayout.LayoutParams(-1,-1))
        val maxDrag = 28f * resources.displayMetrics.density
        val gestures=GestureDetector(this,object:GestureDetector.SimpleOnGestureListener(){
            override fun onDown(e:MotionEvent):Boolean { slideAnimator?.cancel(); return true }
            override fun onSingleTapUp(e:MotionEvent):Boolean {clock.performClick();return true}
            override fun onScroll(e1:MotionEvent?,e2:MotionEvent,dx:Float,dy:Float):Boolean {
                if(e1==null) return false
                val rad = Math.toRadians(clock.currentRotationDeg().toDouble())
                val visualDx = (e2.x - e1.x) * cos(rad).toFloat() + (e2.y - e1.y) * sin(rad).toFloat()
                clock.sceneSlideX = (visualDx * 0.16f).coerceIn(-maxDrag, maxDrag)
                clock.invalidate()
                return true
            }
            override fun onFling(e1:MotionEvent?,e2:MotionEvent,vx:Float,vy:Float):Boolean {
                if(e1==null) return false
                val rad = Math.toRadians(clock.currentRotationDeg().toDouble())
                val visualDx = (e2.x - e1.x) * cos(rad).toFloat() + (e2.y - e1.y) * sin(rad).toFloat()
                if (abs(visualDx) < 60 * resources.displayMetrics.density) return false
                val visualVx = vx * cos(rad).toFloat() + vy * sin(rad).toFloat()
                clock.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                cycle(if(visualVx<0)1 else -1);return true
            }
        })
        clock.contentDescription="Clock. Tap for Desk controls, or swipe to switch modes."
        clock.setOnClickListener {
            val show = !dockRequested
            controls.removeCallbacks(hideControls)
            displayControls(show)
            if(show) scheduleHide()
        }
        clock.setOnTouchListener { _, event ->
            val handled = gestures.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                if (clock.sceneSlideX != 0f) {
                    slideAnimator?.cancel()
                    slideAnimator = ValueAnimator.ofFloat(clock.sceneSlideX, 0f).apply {
                        duration = 220L
                        interpolator = DecelerateInterpolator()
                        addUpdateListener { anim ->
                            clock.sceneSlideX = anim.animatedValue as Float
                            clock.invalidate()
                        }
                        start()
                    }
                }
            }
            handled
        }
        setContentView(root)
    }
    private fun cycle(by:Int){
        val current = mode()
        val next = (current + by + faces.size) % faces.size
        prefs().edit().apply {
            putBoolean("qsActive", true)
            if (next == 3 && current != 3) putInt("lastClockMode", current)
            putInt("mode", next)
        }.apply()
        syncExternalControlSurfaces(this)
        paletteRevision++
        clock.invalidate()
    }
    private fun toggle(){
        if (mode() == 3) {
            val restore = prefs().getInt("lastClockMode", 2).coerceIn(0, 2)
            prefs().edit().putBoolean("qsActive", true).putInt("mode", restore).apply()
            syncExternalControlSurfaces(this)
        } else {
            prefs().edit().putBoolean(ambientKey(), !ambient()).apply()
        }
        paletteRevision++
        clock.invalidate()
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
        paletteRevision++
        if (::clock.isInitialized) clock.invalidate()
    }

    override fun onResume() {
        super.onResume()
        prefs().registerOnSharedPreferenceChangeListener(deskPrefListener)
        if (!prefs().getBoolean("qsActive", true)) {
            finish()
            return
        }
        requestedOrientation = clockOrientation()
        clock.refreshDreamRotation(snap = true)
        dockTargetDeg = clock.targetRotationDeg()
        thermal?.stop()
        val monitor = ThermalMonitor(this) { cutoff, deciC, reentry ->
            if (cutoff) {
                clock.thermalBlackout = true
                clock.invalidate()
                brightness?.stop()
                brightness = null
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val isF = prefs().getBoolean("fahrenheit", false)
                val limit = ThermalGuard.formatPreset(prefs().overheatThresholdC(), isF)
                val reading = ThermalGuard.formatReading(deciC, isF)
                val msg = if (reading.isNotEmpty()) {
                    "Device warm ($reading) — Desk mode paused"
                } else {
                    "Device warm ($limit reached) — Desk mode paused"
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                if (!reentry) ThermalMonitor.notifyPaused(this, deciC)
                finish()
            }
        }
        thermal = monitor
        monitor.start()
        if (isFinishing) return
        brightness?.stop()
        brightness = ClockBrightness(this, window, clock).also { it.start(prefs()) }
        paletteRevision++
        clock.invalidate()
    }
    override fun onPause() {
        runCatching { prefs().unregisterOnSharedPreferenceChangeListener(deskPrefListener) }
        thermal?.stop()
        thermal = null
        brightness?.stop()
        brightness = null
        super.onPause()
    }
    override fun onKeyUp(key:Int,event:KeyEvent):Boolean=when(key){
        KeyEvent.KEYCODE_DPAD_UP -> {cycle(1);true};KeyEvent.KEYCODE_DPAD_DOWN -> {cycle(-1);true}
        KeyEvent.KEYCODE_SPACE -> {toggle();true};else->super.onKeyUp(key,event)
    }
}
