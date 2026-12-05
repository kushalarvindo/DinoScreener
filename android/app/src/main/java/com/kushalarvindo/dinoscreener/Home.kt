package com.kushalarvindo.dinoscreener

import android.appwidget.AppWidgetManager
import android.content.*
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.media.MediaPlayer
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

class Home : ComponentActivity() {
    companion object {
        @Volatile
        private var splashPlayed = false
        private const val META_PREFS = "dinoscreener_meta"
        private const val KEY_PENDING_INSTALL_URI = "pendingInstallUri"
        private const val KEY_PENDING_ASKED_UNKNOWN = "pendingAskedUnknown"
        private const val STATE_PENDING_URI = "state_pending_uri"
        private const val STATE_ASKED_UNKNOWN = "state_asked_unknown"
        private const val STATE_OPEN_ABOUT = "state_open_about"
    }

    private var pendingInstallUri: Uri? = null
    private var requestedUnknownSources = false
    private var openAboutOnStart by mutableStateOf(false)
    private val installHostListener: (Uri) -> Unit = { uri ->
        runOnUiThread {
            requestedUnknownSources = false
            savePendingInstallState(uri, asked = false)
            pendingInstallUri = uri
            attemptPendingInstall()
        }
    }

    private fun savePendingInstallState(uri: Uri?, asked: Boolean) {
        val meta = getSharedPreferences(META_PREFS, MODE_PRIVATE)
        if (uri == null) {
            meta.edit().remove(KEY_PENDING_INSTALL_URI).remove(KEY_PENDING_ASKED_UNKNOWN).apply()
        } else {
            meta.edit()
                .putString(KEY_PENDING_INSTALL_URI, uri.toString())
                .putBoolean(KEY_PENDING_ASKED_UNKNOWN, asked)
                .apply()
        }
    }

    private fun restorePendingInstallState(state: Bundle?) {
        val fromBundle = state?.getString(STATE_PENDING_URI)
        if (!fromBundle.isNullOrBlank()) {
            pendingInstallUri = Uri.parse(fromBundle)
            requestedUnknownSources = state.getBoolean(STATE_ASKED_UNKNOWN, false)
            return
        }
        val meta = getSharedPreferences(META_PREFS, MODE_PRIVATE)
        val persisted = meta.getString(KEY_PENDING_INSTALL_URI, null)
        if (!persisted.isNullOrBlank()) {
            pendingInstallUri = Uri.parse(persisted)
            requestedUnknownSources = meta.getBoolean(KEY_PENDING_ASKED_UNKNOWN, false)
        }
    }

    private fun handleInstallIntent(intent: Intent?, clearAfter: Boolean = true) {
        if (intent == null) return
        if (intent.getBooleanExtra("openUpdates", false)) {
            openAboutOnStart = true
            intent.removeExtra("openUpdates")
        }
        if (intent.action != UpdateScheduler.ACTION_INSTALL_UPDATE_APK) return
        val raw = intent.getStringExtra(UpdateScheduler.EXTRA_INSTALL_URI).orEmpty()
        if (raw.isNotBlank()) {
            requestedUnknownSources = false
            val parsed = Uri.parse(raw)
            pendingInstallUri = parsed
            savePendingInstallState(parsed, asked = false)
        }
        if (clearAfter) {
            intent.action = null
            intent.removeExtra(UpdateScheduler.EXTRA_INSTALL_URI)
        }
    }

    private fun attemptPendingInstall() {
        val uri = pendingInstallUri ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            if (!requestedUnknownSources) {
                requestedUnknownSources = true
                savePendingInstallState(uri, asked = true)
                UpdateScheduler.launchApkInstallFlow(this, uri)
            } else {
                pendingInstallUri = null
                requestedUnknownSources = false
                savePendingInstallState(null, asked = false)
                message("Enable Install unknown apps to install update.")
            }
            return
        }
        pendingInstallUri = null
        requestedUnknownSources = false
        savePendingInstallState(null, asked = false)
        UpdateScheduler.launchApkInstallFlow(this, uri)
    }

    private fun launcherEntryComponent() = ComponentName(this, "${packageName}.LauncherEntry")

    private fun isLauncherHidden(): Boolean =
        packageManager.getComponentEnabledSetting(launcherEntryComponent()) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    private fun setLauncherHidden(hidden: Boolean) {
        val nextState = if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            else PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        packageManager.setComponentEnabledSetting(
            launcherEntryComponent(),
            nextState,
            PackageManager.DONT_KILL_APP
        )
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        restorePendingInstallState(state)
        if (state == null) {
            handleInstallIntent(intent)
        } else {
            openAboutOnStart = state.getBoolean(STATE_OPEN_ABOUT, false)
        }
        val shouldPlaySplash = !splashPlayed && state == null
        if (shouldPlaySplash) splashPlayed = true
        if (Build.VERSION.SDK_INT >= 31) {
            splashScreen.setOnExitAnimationListener { splashView ->
                runCatching { splashView.remove() }
            }
        }
        setContent { Screen(playSplash = shouldPlaySplash) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingInstallUri?.let { outState.putString(STATE_PENDING_URI, it.toString()) }
        outState.putBoolean(STATE_ASKED_UNKNOWN, requestedUnknownSources)
        outState.putBoolean(STATE_OPEN_ABOUT, openAboutOnStart)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleInstallIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        UpdateInstallHost.attach(installHostListener)
        attemptPendingInstall()
    }

    override fun onPause() {
        UpdateInstallHost.detach(installHostListener)
        super.onPause()
    }

    private fun cleanupImportedFile(path: String?) {
        if (path.isNullOrEmpty()) return
        val file = File(path)
        runCatching {
            val appFiles = filesDir.canonicalFile
            val target = file.canonicalFile
            if (target.parentFile == appFiles && target.name.startsWith("import-")) {
                target.delete()
            }
        }
    }

    private fun releaseSoundPermission(rawUri: String?) {
        if (rawUri.isNullOrBlank()) return
        runCatching {
            contentResolver.releasePersistableUriPermission(Uri.parse(rawUri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun message(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    private fun requestQuickTilePin(serviceClassName: String, label: String, iconRes: Int, alreadyMsg: String, fallbackMsg: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            val sbm = getSystemService(android.app.StatusBarManager::class.java)
            sbm?.requestAddTileService(
                ComponentName(packageName, serviceClassName),
                label,
                Icon.createWithResource(this, iconRes),
                mainExecutor
            ) { result ->
                when (result) {
                    android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> message("$label tile added!")
                    android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> message(alreadyMsg)
                }
            }
        } else {
            message(fallbackMsg)
        }
    }
    private fun pinDeskShortcut() {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
            message("Your launcher doesn't support pinned shortcuts.")
            return
        }
        val shortcut = ShortcutInfoCompat.Builder(this, "desk_mode_pinned")
            .setShortLabel("Desk mode")
            .setLongLabel("Open Desk mode")
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_desk_duotone))
            .setIntent(Desk.launchIntent(this, overLockScreen = false, explicitLaunch = true))
            .build()
        val pinned = ShortcutManagerCompat.requestPinShortcut(this, shortcut, null)
        if (!pinned) message("Couldn't pin Desk shortcut on this launcher.")
    }
    private fun pinDeskWidget() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = AppWidgetManager.getInstance(this)
            if (mgr != null && mgr.isRequestPinAppWidgetSupported) {
                val ok = mgr.requestPinAppWidget(ComponentName(this, DeskWidgetProvider::class.java), null, null)
                if (!ok) message("Add the Desk mode widget from your home screen's Widgets menu.")
                return
            }
        }
        message("Long-press your home screen and add the Desk mode widget.")
    }
    private fun picker(){
        for(action in listOf(Settings.ACTION_DREAM_SETTINGS,Settings.ACTION_DISPLAY_SETTINGS)){
            try { startActivity(Intent(action));return } catch(_:ActivityNotFoundException){}
        }
        message("Open Display settings and look for Screen saver.")
    }
    private fun importArt(uri:Uri,key:String) {
        val tmp=File.createTempFile("import-",null,filesDir)
        try {
            contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { out ->
                val buf=ByteArray(8192);var total=0
                while(true){val n=input.read(buf);if(n<0)break;total+=n;require(total<=8*1024*1024);out.write(buf,0,n)}
            }}
            if(key=="sprite"){
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeFile(tmp.path,bounds)
                require(bounds.outWidth in 1..4096 && bounds.outHeight in 1..4096 && bounds.outWidth.toLong()*bounds.outHeight<=4000000L)
            }else{
                require(isValidFontFile(tmp))
                Typeface.createFromFile(tmp)
            }
            val old=prefs().getString(key,"")
            prefs().edit().putString(key,tmp.path).apply()
            cleanupImportedFile(old)
        }catch(e:Exception){tmp.delete();message("Choose a valid font or image under 8 MB. Sprites max 4096px / 4 MP.")}
    }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
    @Composable private fun Screen(playSplash: Boolean) {
        val p=prefs()
        val meta = remember { getSharedPreferences("dinoscreener_meta", MODE_PRIVATE) }
        var revision by remember {mutableIntStateOf(0)}
        DisposableEffect(p){
            val syncKeys = setOf("mode", "qsActive", "uiSystemColors", "uiSeed", "deviceColors", "accent", "orbMood", "orbCustomColor")
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                revision++
                if (key == null || key in syncKeys) {
                    syncExternalControlSurfaces(this@Home)
                }
            }
            p.registerOnSharedPreferenceChangeListener(listener)
            onDispose { p.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        val tick=revision
        val values=remember(tick) { p.all }
        fun checked(key:String, fallback:Boolean) = values[key] as? Boolean ?: fallback
        fun amount(key:String, fallback:Int) = values[key] as? Int ?: fallback
        val mode=mode()
        val rotate = p.autoRotateActive()
        val hostView = LocalView.current
        var section by rememberSaveable { mutableIntStateOf(0) }
        var showHidePrompt by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(section) {
            if (section != 2) showHidePrompt = false
        }
        var about by rememberSaveable {mutableStateOf(openAboutOnStart)}
        LaunchedEffect(openAboutOnStart) {
            if (openAboutOnStart) {
                about = true
                openAboutOnStart = false
            }
        }
        var resetArmed by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(resetArmed) {
            if (resetArmed) {
                kotlinx.coroutines.delay(3500L)
                resetArmed = false
            }
        }
        val cardsWideScroll = rememberScrollState()
        val portraitScroll = rememberScrollState()
        var isWideLayout by remember { mutableStateOf(false) }
        val activeCardsScroll = if (isWideLayout) cardsWideScroll else portraitScroll
        LaunchedEffect(resetArmed, activeCardsScroll) {
            if (resetArmed) {
                activeCardsScroll.scroll {
                    val startVal = activeCardsScroll.value.toFloat()
                    var currentVal = startVal
                    val startNs = withFrameNanos { it }
                    val durationNs = 240_000_000L
                    while (true) {
                        val nowNs = withFrameNanos { it }
                        val rawUnclamped = (nowNs - startNs).toFloat() / durationNs
                        val rawT = rawUnclamped.coerceIn(0f, 1f)
                        val eased = FastOutSlowInEasing.transform(rawT)
                        val targetMax = activeCardsScroll.maxValue.toFloat()
                        val desired = startVal + (targetMax - startVal) * eased
                        val step = desired - currentVal
                        if (kotlin.math.abs(step) > 0.1f) {
                            currentVal += scrollBy(step)
                        }
                        if (rawUnclamped >= 1f && kotlin.math.abs(targetMax - currentVal) <= 0.5f) break
                        if (rawUnclamped >= 1.5f) break
                    }
                }
            }
        }
        var editingAccent by rememberSaveable { mutableStateOf(false) }
        var editingOrbCustom by rememberSaveable { mutableStateOf(false) }
        var weatherAutoLocate by remember { mutableIntStateOf(0) }
        var hasMediaAccess by remember { mutableStateOf(NowPlaying.hasAccess(this@Home)) }
        var mediaRevision by remember { mutableIntStateOf(0) }
        var hideLauncher by remember { mutableStateOf(isLauncherHidden()) }
        var batteryDeciC by remember { mutableIntStateOf(ThermalMonitor.readBatteryTempDeciC(this@Home)) }
        var homeStopped by remember { mutableStateOf(!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
        var kind by rememberSaveable {mutableStateOf("sprite")}
        var resetBumpSeq by remember { mutableIntStateOf(0) }
        var testPlayer by remember {mutableStateOf<MediaPlayer?>(null)}
        DisposableEffect(Unit) { onDispose { testPlayer?.release(); testPlayer = null } }
        DisposableEffect(this@Home) {
            val mediaObserver = Runnable { mediaRevision++ }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val temp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, ThermalGuard.MISSING_TEMP_DECI_C)
                        ?: ThermalMonitor.readBatteryTempDeciC(this@Home)
                    if (ThermalGuard.isValidDeciC(temp)) batteryDeciC = temp
                }
            }
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            var batteryRegistered = false
            fun registerBattery() {
                if (batteryRegistered) return
                val sticky = if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    registerReceiver(receiver, filter)
                }
                batteryRegistered = true
                val initial = sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, ThermalGuard.MISSING_TEMP_DECI_C)
                    ?: ThermalMonitor.readBatteryTempDeciC(this@Home)
                if (ThermalGuard.isValidDeciC(initial)) batteryDeciC = initial
            }
            fun unregisterBattery() {
                if (!batteryRegistered) return
                runCatching { unregisterReceiver(receiver) }
                batteryRegistered = false
            }
            var mediaAttached = false
            fun registerMedia() {
                if (mediaAttached) return
                NowPlaying.addListener(mediaObserver)
                mediaAttached = true
            }
            fun unregisterMedia() {
                if (!mediaAttached) return
                NowPlaying.removeListener(mediaObserver)
                mediaAttached = false
            }
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                registerBattery()
                registerMedia()
            }
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        homeStopped = false
                        registerBattery()
                        registerMedia()
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        homeStopped = false
                        hasMediaAccess = NowPlaying.hasAccess(this@Home)
                        hideLauncher = isLauncherHidden()
                        NowPlaying.invalidate(this@Home)
                        mediaRevision++
                        val latest = ThermalMonitor.readBatteryTempDeciC(this@Home)
                        if (ThermalGuard.isValidDeciC(latest)) batteryDeciC = latest
                        revision++
                    }
                    Lifecycle.Event.ON_STOP -> {
                        homeStopped = true
                        unregisterBattery()
                        unregisterMedia()
                        testPlayer?.release()
                        testPlayer = null
                    }
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                unregisterBattery()
                unregisterMedia()
            }
        }
        LaunchedEffect(Unit) {
            UpdateScheduler.ensureScheduled(applicationContext)
            UpdateChecker.check(manual = false)
        }
        val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        LaunchedEffect(Unit) {
            if (Build.VERSION.SDK_INT >= 33 && !meta.getBoolean("notifPermAsked", false)) {
                if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    meta.edit().putBoolean("notifPermAsked", true).apply()
                    notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    meta.edit().putBoolean("notifPermAsked", true).apply()
                }
            }
        }
        val open=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
            if(uri!=null) if(kind=="sound") {
                try {
                    contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    val oldSound = p.getString("sound", null)
                    p.edit().putString(kind,uri.toString()).apply()
                    if (oldSound != uri.toString()) releaseSoundPermission(oldSound)
                }catch(_:Exception){message("This sound could not be opened.")}
            } else importArt(uri,kind)
        }
        val dynamic = p.systemInterfaceColors()
        val seed = amount("uiSeed", SLATE)
        val palette=remember(dynamic, seed, resources.configuration){interfaceColors(dynamic, seed)}
        var showSplash by rememberSaveable { mutableStateOf(playSplash) }
        var welcomePending by rememberSaveable { mutableStateOf(!meta.getBoolean("welcomeConfettiDone", false)) }
        ClockTheme(palette){
            val confetti = remember { ConfettiState() }
            val rippleScope = rememberCoroutineScope()
            var rippleJob by remember { mutableStateOf<Job?>(null) }
            var rootSize by remember { mutableStateOf(IntSize.Zero) }
            var rippleOrigin by remember { mutableStateOf(Offset.Zero) }
            var rippleColor by remember { mutableStateOf(Color.Transparent) }
            val rippleRadius = remember { Animatable(0f) }
            val rippleAlpha = remember { Animatable(0f) }

            var headerIconRect by remember { mutableStateOf<Rect?>(null) }
            LaunchedEffect(showSplash, welcomePending, headerIconRect, rootSize) {
                if (!showSplash && welcomePending && headerIconRect != null && rootSize.width > 0) {
                    withFrameNanos { }
                    withFrameNanos { }
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        val targetOrigin = headerIconRect?.center ?: Offset(rootSize.width / 2f, rootSize.height * 0.14f)
                        confetti.trigger(targetOrigin, count = 64)
                        kotlinx.coroutines.delay(260L)
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            meta.edit().putBoolean("welcomeConfettiDone", true).apply()
                            welcomePending = false
                        }
                    }
                }
            }

            val changeMode: (Int) -> Unit = { next ->
                if (mode != next || !p.getBoolean("qsActive", true)) {
                    hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    p.edit().apply {
                        putBoolean("qsActive", true)
                        if (next == 3 && mode != 3) putInt("lastClockMode", mode)
                        putInt("mode", next)
                    }.apply()
                    requestQuickTileSync(this@Home)
                }
            }
            val preview:@Composable ()->Unit={
                var dragOffset by remember { mutableFloatStateOf(0f) }
                var previewBump by remember { mutableStateOf(false) }
                val activeFontKey = resolveClockFontKey(p, mode)
                val activeCustomFont = values["fontPath"] as? String ?: ""
                val activeSprite = values["sprite"] as? String ?: ""
                LaunchedEffect(mode, activeFontKey, activeCustomFont, activeSprite, resetBumpSeq) {
                    previewBump = true
                    kotlinx.coroutines.delay(95L)
                    previewBump = false
                }
                val previewScale by animateFloatAsState(
                    targetValue = if (previewBump) 0.974f else 1f,
                    animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMedium),
                    label = "previewScale"
                )
                val animatedDrag by animateFloatAsState(
                    dragOffset,
                    spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                    label = "previewDrag"
                )
                Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Surface(
                        modifier = Modifier.graphicsLayer {
                            translationX = animatedDrag
                            scaleX = previewScale
                            scaleY = previewScale
                        },
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ){
                        Box(
                            Modifier
                                .padding(5.dp)
                                .fillMaxWidth()
                                .aspectRatio(16f / 9)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black)
                                .pointerInput(mode){
                                    var delta=0f
                                    detectHorizontalDragGestures(
                                        onDragStart = { delta = 0f; dragOffset = 0f },
                                        onDragCancel = { dragOffset = 0f },
                                        onDragEnd = {
                                            val total = delta
                                            dragOffset = 0f
                                            if(kotlin.math.abs(total)>48.dp.toPx()) changeMode((mode+(if(total<0)1 else faces.size - 1))%faces.size)
                                        }
                                    ){ _, dx ->
                                        delta += dx
                                        dragOffset = (delta * 0.22f).coerceIn(-24.dp.toPx(), 24.dp.toPx())
                                    }
                                }
                        ){
                            AndroidView({ ClockFace(it) }, Modifier.fillMaxSize()) { clock ->
                                tick // Refresh the preview when clock preferences change.
                                clock.previewDimAlpha = if (p.autoBrightness())
                                    ((1f - RoomLightCurve.retainedLight(amount("autoDim", 0))) * 255f).roundToInt() else
                                    (100 - amount("brightness", 85).coerceIn(5, 100)) * 2
                                clock.previewPaused = about || editingAccent || editingOrbCustom || showSplash || homeStopped
                                clock.invalidate()
                            }
                        }
                    }
                    FacePicker(mode,changeMode)
                }
            }
            val cards:@Composable ()->Unit={
                val modeSummary = if (mode == 3) "Ambient" else "${faces[mode]} · ${amount("scale$mode", 75)}%"
                val displaySummary = if (p.autoBrightness()) "Auto · Colors" else "${amount("brightness", 85)}% · Colors"
                val systemSummary = if (checked("chime", false)) "Rotate · Chime" else "Rotate · Reset"
                val qsActive = checked("qsActive", true)
                Column(
                    verticalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    AnimatedVisibility(
                        visible = !qsActive,
                        enter = expandVertically(tween(200, easing = FastOutSlowInEasing)) + fadeIn(tween(160)),
                        exit = shrinkVertically(tween(160, easing = FastOutSlowInEasing)) + fadeOut(tween(120))
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("Paused from Quick Settings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text("Charging screensaver will stay off until resumed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.86f))
                                }
                                FilledTonalButton(
                                    onClick = {
                                        hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        p.edit().putBoolean("qsActive", true).apply()
                                        requestQuickTileSync(this@Home)
                                    },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) { Text("Resume") }
                            }
                        }
                    }
                    SettingsPanel(
                        "Clock",
                        section == 0,
                        { section = if (section == 0) -1 else 0 },
                        leadingContent = { tint -> LiveClockGlyph(tint, Modifier.size(19.dp)) },
                        summaryTag = modeSummary
                    ) {
                        AnimatedContent(
                            targetState = mode,
                            modifier = Modifier.fillMaxWidth().animateContentSize(tween(220, easing = FastOutSlowInEasing)),
                            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(130)) },
                            label = "clockModeOptions"
                        ) { activeMode ->
                            if (activeMode == 3) {
                                val restoreMode = (values["lastClockMode"] as? Int ?: 2).coerceIn(0, 2)
                                val orbMood = values["orbMood"] as? String ?: "blue"
                                val orbSpeed = values["orbSpeed"] as? String ?: "gentle"
                                val orbRainbowSpeed = values["orbRainbowSpeed"] as? String ?: "gentle"
                                val orbCustomColor = amount("orbCustomColor", 0xFF7467DD.toInt())
                                val customTriplet = remember(orbCustomColor) {
                                    deriveCustomOrbPalette(orbCustomColor).map { Color(it) }
                                }
                                val activeScheme = MaterialTheme.colorScheme
                                val themeTriplet = remember(activeScheme.primary) {
                                    deriveCustomOrbPalette(activeScheme.primary.toArgb()).map { Color(it) }
                                }
                                val moodChoices = listOf(
                                    OrbMoodChoice("blue", "Deep Blue", listOf(Color(0xFF0C77FF), Color(0xFF0038FF), Color(0xFF4138D2))),
                                    OrbMoodChoice("theme", "Match Theme", themeTriplet),
                                    OrbMoodChoice("mint", "Aurora Mint", listOf(Color(0xFF00C28C), Color(0xFF168CFF), Color(0xFF5343D8))),
                                    OrbMoodChoice("ember", "Warm Ember", listOf(Color(0xFFFF6B4A), Color(0xFFD93860), Color(0xFF7A32B8))),
                                    OrbMoodChoice("rainbow", "Rainbow", listOf(Color(0xFF8EA9DE), Color(0xFFD5A2B5), Color(0xFF9EBC9A))),
                                    OrbMoodChoice("custom", "Custom", customTriplet)
                                )
                                val rainbowSpeedOptions = listOf(
                                    "slow" to "Gradual",
                                    "gentle" to "Smooth",
                                    "lively" to "Vivid"
                                )
                                val speedOptions = listOf(
                                    "slow" to "Slow",
                                    "gentle" to "Gentle",
                                    "lively" to "Lively"
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    InsetGroupCard(verticalPadding = 12.dp, verticalSpacing = 6.dp) {
                                        Text("Just aurora orbs", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            remember {
                                                buildAnnotatedString {
                                                    append("No clock, no clutter. If you love Silence in this chaotic world ;) ")
                                                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                                        append("like me")
                                                    }
                                                    append(".")
                                                }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        FilledTonalButton(
                                            onClick = { changeMode(restoreMode) },
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.filledTonalButtonColors(
                                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                            ),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            modifier = Modifier.padding(top = 2.dp).height(34.dp)
                                        ) {
                                            Glyph(faceIcons[restoreMode], Modifier.size(16.dp), description = null)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Back to ${faces[restoreMode]}", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                    ExpressiveGroup {
                                        ExpressiveTile(SegmentPos.Top, verticalPadding = 12.dp, verticalSpacing = 8.dp) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("Orbs palette", style = MaterialTheme.typography.bodyLarge)
                                                if (orbMood == "custom") {
                                                    Surface(
                                                        onClick = { editingOrbCustom = true },
                                                        shape = RoundedCornerShape(8.dp),
                                                        color = MaterialTheme.colorScheme.secondaryContainer
                                                    ) {
                                                        Row(
                                                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            Box(
                                                                Modifier
                                                                    .size(10.dp)
                                                                    .clip(CircleShape)
                                                                    .background(Color(orbCustomColor))
                                                            )
                                                            Text(
                                                                "Pick color",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.Bold,
                                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            OrbMoodDropdown(
                                                selectedKey = orbMood,
                                                choices = moodChoices,
                                                onSelect = { key ->
                                                    hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                    p.edit().putString("orbMood", key).apply()
                                                    if (key == "custom") editingOrbCustom = true
                                                }
                                            )
                                            AnimatedVisibility(
                                                visible = orbMood == "rainbow",
                                                enter = expandVertically(spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow), expandFrom = Alignment.Top) + fadeIn(tween(160)),
                                                exit = shrinkVertically(spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium), shrinkTowards = Alignment.Top) + fadeOut(tween(120))
                                            ) {
                                                Column(
                                                    Modifier.fillMaxWidth().padding(top = 4.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text("Color Shift Speed", style = MaterialTheme.typography.bodyLarge)
                                                    Row(
                                                        Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        rainbowSpeedOptions.forEach { (key, label) ->
                                                            TonalPillChip(
                                                                selected = orbRainbowSpeed == key,
                                                                onClick = {
                                                                    hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                                    p.edit().putString("orbRainbowSpeed", key).apply()
                                                                },
                                                                label = label,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        ExpressiveTile(SegmentPos.Bottom, verticalPadding = 12.dp, verticalSpacing = 8.dp) {
                                            val staticOrbPalette = remember(orbMood, dynamic, seed, orbCustomColor) {
                                                resolveStaticOrbPalette(this@Home, orbMood, dynamic, seed, orbCustomColor)
                                            }
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    "Orb drift",
                                                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                                )
                                                OrbMotionPreview(
                                                    mood = orbMood,
                                                    driftSpeedKey = orbSpeed,
                                                    rainbowSpeedKey = orbRainbowSpeed,
                                                    staticPalette = staticOrbPalette,
                                                    active = section == 0 && !homeStopped && !about && !editingAccent && !editingOrbCustom && !showSplash
                                                )
                                            }
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                speedOptions.forEach { (key, label) ->
                                                    TonalPillChip(
                                                        selected = orbSpeed == key,
                                                        onClick = {
                                                            hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                            p.edit().putString("orbSpeed", key).apply()
                                                        },
                                                        label = label,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Column(
                                    Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ExpressiveGroup {
                                        ExpressiveTile(SegmentPos.Top, verticalPadding = 6.dp) {
                                            Toggle("24-hour format", checked("military", android.text.format.DateFormat.is24HourFormat(this@Home))) {
                                                p.edit().putBoolean("military", it).apply()
                                            }
                                        }
                                        ExpressiveTile(SegmentPos.Middle, verticalPadding = 6.dp) {
                                            Toggle("Leading Zero", checked("zero$activeMode", activeMode == 1)) {
                                                p.edit().putBoolean("zero$activeMode", it).apply()
                                            }
                                        }
                                        ExpressiveTile(SegmentPos.Bottom) {
                                            Range("Clock scale", amount("scale$activeMode", 75), 35..85, step = 5) {
                                                p.edit().putInt("scale$activeMode", it).apply()
                                            }
                                        }
                                    }
                                    if (activeMode == 0) {
                                        InsetGroupCard {
                                            Toggle("Ambient Mode Lock", checked("flipLock", true), caption = "Own Flip glow setting") {
                                                p.edit().putBoolean("flipLock", it).apply()
                                            }
                                        }
                                    }
                                    if (activeMode == 1) {
                                        val presetAccents = listOf("Slate" to SLATE, "Blue" to 0xff80caff.toInt(), "Mint" to 0xff9cd8b3.toInt(), "Peach" to 0xfff3be84.toInt())
                                        val hasAccent = values.containsKey("accent")
                                        val currentAccent = amount("accent", SLATE)
                                        val customAccent = hasAccent && presetAccents.none { it.second == currentAccent }
                                        InsetGroupCard(verticalPadding = 11.dp, verticalSpacing = 8.dp) {
                                            Text("Accent color", style = MaterialTheme.typography.labelLarge)
                                            Surface(
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                                            ) {
                                                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)) {
                                                    val useSingleRow = maxWidth >= 232.dp
                                                    @Composable
                                                    fun AccentRowChips() {
                                                        val autoInteraction = remember { MutableInteractionSource() }
                                                        val autoScale = rememberPressScale(autoInteraction, 0.94f)
                                                        val autoBg by animateColorAsState(
                                                            if (!hasAccent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                                                            tween(180), label = "autoAccentBg"
                                                        )
                                                        val autoFg by animateColorAsState(
                                                            if (!hasAccent) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                                            tween(180), label = "autoAccentFg"
                                                        )
                                                        Surface(
                                                            onClick = { p.edit().remove("accent").apply() },
                                                            interactionSource = autoInteraction,
                                                            modifier = Modifier.heightIn(min = 32.dp).graphicsLayer { scaleX = autoScale; scaleY = autoScale },
                                                            shape = CircleShape,
                                                            color = autoBg,
                                                            contentColor = autoFg
                                                        ) {
                                                            Box(modifier = Modifier.padding(horizontal = 15.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                                                                Text("Auto", style = MaterialTheme.typography.labelLarge)
                                                            }
                                                        }
                                                        presetAccents.forEach { (name, color) ->
                                                            val selected = hasAccent && currentAccent == color
                                                            val interaction = remember { MutableInteractionSource() }
                                                            val bounce = rememberPressScale(interaction)
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(32.dp)
                                                                    .graphicsLayer { scaleX = bounce; scaleY = bounce }
                                                                    .clip(CircleShape)
                                                                    .clickable(interactionSource = interaction, indication = null) {
                                                                        p.edit().putInt("accent", color).apply()
                                                                    }
                                                                    .semantics { contentDescription = name },
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Box(
                                                                    Modifier
                                                                        .size(28.dp)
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
                                                                .size(32.dp)
                                                                .graphicsLayer { scaleX = wheelBounce; scaleY = wheelBounce }
                                                                .clip(CircleShape)
                                                                .clickable(interactionSource = wheelInteraction, indication = null) { editingAccent = true }
                                                                .semantics { contentDescription = "Custom color" },
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Box(
                                                                Modifier
                                                                    .size(28.dp)
                                                                    .clip(CircleShape)
                                                                    .then(if (customAccent) Modifier.border(2.dp, Color.White, CircleShape) else Modifier),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                ColorWheelDot(selectedColor = if (customAccent) currentAccent else null, size = 28.dp)
                                                            }
                                                        }
                                                    }
                                                    if (useSingleRow) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            AccentRowChips()
                                                        }
                                                    } else {
                                                        FlowRow(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            AccentRowChips()
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        ExpressiveGroup {
                                            ExpressiveTile(SegmentPos.Top, verticalPadding = 6.dp) {
                                                Toggle("Show battery", checked("battery", true)) { p.edit().putBoolean("battery", it).apply() }
                                            }
                                            ExpressiveTile(SegmentPos.Middle, verticalPadding = 6.dp) {
                                                Toggle("Show weather", checked("weather", false)) { enabled ->
                                                    p.edit().putBoolean("weather", enabled).apply()
                                                    if (enabled && !values.containsKey("weatherCoords") && (values["city"] as? String).isNullOrBlank()) {
                                                        weatherAutoLocate++
                                                    }
                                                }
                                                AnimatedVisibility(
                                                    visible = checked("weather", false),
                                                    enter = expandVertically(spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow), expandFrom = Alignment.Top) + fadeIn(tween(180)),
                                                    exit = shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium), shrinkTowards = Alignment.Top) + fadeOut(tween(120))
                                                ) {
                                                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        WeatherLocation(
                                                            savedCity = values["city"] as? String ?: "",
                                                            hasLocation = values.containsKey("weatherCoords"),
                                                            issue = values["weatherIssue"] as? String,
                                                            autoLocateRequest = weatherAutoLocate,
                                                            weatherTime = values["weatherTime"] as? Long ?: 0L,
                                                            weatherTempC = values["temp"] as? Float ?: 0f,
                                                            weatherIconKey = values["weatherIcon"] as? String ?: "cloudy",
                                                            weatherArea = values["weatherArea"] as? String ?: "",
                                                            weatherForecastRaw = values["weatherForecast"] as? String ?: "",
                                                            weatherShiftHint = values["weatherShiftHint"] as? String ?: "",
                                                            isFahrenheit = checked("fahrenheit", false),
                                                            cadence = values["weatherCadence"] as? String ?: "adaptive",
                                                            onCadenceChange = { next ->
                                                                p.edit().putString("weatherCadence", next).remove("attempt").apply()
                                                                Weather.refresh(applicationContext)
                                                            }
                                                        )
                                                        Row(
                                                            Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text("Temperature unit", style = MaterialTheme.typography.bodyLarge)
                                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                                val isF = checked("fahrenheit", false)
                                                                TonalPillChip(!isF, { p.edit().putBoolean("fahrenheit", false).apply() }, "°C")
                                                                TonalPillChip(isF, { p.edit().putBoolean("fahrenheit", true).apply() }, "°F")
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            ExpressiveTile(SegmentPos.Bottom, verticalPadding = 6.dp) {
                                                val nowPlayingOn = checked("nowPlaying", true)
                                                Toggle(
                                                    label = "Now Playing",
                                                    on = nowPlayingOn,
                                                    caption = if (hasMediaAccess) "Live track on clock" else "Needs notification access"
                                                ) { enabled ->
                                                    p.edit().putBoolean("nowPlaying", enabled).apply()
                                                    if (enabled && !hasMediaAccess) {
                                                        NowPlaying.openAccessSettings(this@Home)
                                                    }
                                                }
                                                AnimatedVisibility(
                                                    visible = nowPlayingOn,
                                                    enter = expandVertically(spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow), expandFrom = Alignment.Top) + fadeIn(tween(180)),
                                                    exit = shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium), shrinkTowards = Alignment.Top) + fadeOut(tween(120))
                                                ) {
                                                    if (!hasMediaAccess) {
                                                        val colors = MaterialTheme.colorScheme
                                                        Surface(
                                                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).animateContentSize(),
                                                            shape = RoundedCornerShape(14.dp),
                                                            color = colors.errorContainer,
                                                            contentColor = colors.onErrorContainer
                                                        ) {
                                                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                                    Surface(shape = CircleShape, color = colors.onErrorContainer.copy(alpha = 0.14f)) {
                                                                        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                                                                            TintedGlyph(R.drawable.ic_music_alert_duotone, Modifier.size(16.dp), tint = colors.error)
                                                                        }
                                                                    }
                                                                    Text(
                                                                        "Notification access needed",
                                                                        style = MaterialTheme.typography.titleSmall,
                                                                        fontWeight = FontWeight.SemiBold,
                                                                        color = colors.onErrorContainer
                                                                    )
                                                                }
                                                                Text(
                                                                    "Grant access so DinoScreener can show active music neatly.",
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = colors.onErrorContainer.copy(alpha = 0.90f)
                                                                )
                                                                Text(
                                                                    "On sideloaded APKs: App info ▸ ⋮ ▸ Allow restricted settings.",
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = colors.onErrorContainer.copy(alpha = 0.92f)
                                                                )
                                                                val privacyLine = "Now Playing never uploads notifications! ¬_¬"
                                                                val basePrivacyStyle = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                                                val measurer = rememberTextMeasurer()
                                                                val density = LocalDensity.current
                                                                BoxWithConstraints(Modifier.fillMaxWidth()) {
                                                                    val maxPx = with(density) { maxWidth.toPx() }
                                                                    val fittedSize = remember(maxPx, basePrivacyStyle, density.fontScale) {
                                                                        listOf(11.sp, 10.5.sp, 10.sp, 9.5.sp, 9.sp, 8.5.sp).firstOrNull { sp ->
                                                                            measurer.measure(
                                                                                privacyLine,
                                                                                style = basePrivacyStyle.copy(fontSize = sp),
                                                                                maxLines = 1,
                                                                                softWrap = false
                                                                            ).size.width <= maxPx
                                                                        }
                                                                    }
                                                                    Text(
                                                                        privacyLine,
                                                                        style = basePrivacyStyle.copy(fontSize = fittedSize ?: 10.sp),
                                                                        color = colors.onErrorContainer,
                                                                        maxLines = if (fittedSize != null) 1 else 2
                                                                    )
                                                                }
                                                                val grantInteraction = remember { MutableInteractionSource() }
                                                                val grantScale = rememberPressScale(grantInteraction, 0.96f)
                                                                FilledTonalButton(
                                                                    onClick = { NowPlaying.openAccessSettings(this@Home) },
                                                                    interactionSource = grantInteraction,
                                                                    shape = CircleShape,
                                                                    colors = ButtonDefaults.filledTonalButtonColors(
                                                                        containerColor = colors.error,
                                                                        contentColor = colors.onError
                                                                    ),
                                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                                                    modifier = Modifier.heightIn(min = 36.dp).graphicsLayer { scaleX = grantScale; scaleY = grantScale }
                                                                ) {
                                                                    TintedGlyph(R.drawable.ic_music_alert_duotone, Modifier.size(16.dp), tint = colors.onError)
                                                                    Spacer(Modifier.width(6.dp))
                                                                    Text("Allow notification access", style = MaterialTheme.typography.labelLarge)
                                                                }
                                                            }
                                                        }
                                                    } else {
                                                        Surface(
                                                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).animateContentSize(),
                                                            shape = RoundedCornerShape(12.dp),
                                                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                                                        ) {
                                                            val active = remember(revision, mediaRevision, hasMediaAccess) {
                                                                NowPlaying.query(this@Home, force = true)
                                                            }
                                                            Row(
                                                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                                                verticalAlignment = Alignment.CenterVertically
                                                            ) {
                                                                SmoothText(
                                                                    text = active?.let { "Playing: ${it.displayLine}" } ?: "Ready to vibe! ;)",
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                    modifier = Modifier.weight(1f)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (activeMode != 1) {
                                        val customFont = !(values["fontPath"] as? String).isNullOrEmpty()
                                        val selectedKey = resolveClockFontKey(p, activeMode)
                                        val activeFontLabel = if (customFont) "Custom font" else (clockFontOptions.firstOrNull { it.key == selectedKey }?.label ?: "Default")
                                        InsetGroupCard {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text("Clock font", style = MaterialTheme.typography.bodyLarge)
                                                    SmoothText(
                                                        text = activeFontLabel,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    AnimatedVisibility(visible = customFont, enter = fadeIn(tween(150)), exit = fadeOut(tween(120))) {
                                                        TextButton(
                                                            onClick = {
                                                                val oldFont = p.getString("fontPath", null)
                                                                p.edit().remove("fontPath").apply()
                                                                cleanupImportedFile(oldFont)
                                                            },
                                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                                        ) { Text("Reset") }
                                                    }
                                                    TextButton(
                                                        onClick = {
                                                            kind = "fontPath"
                                                            open.launch(arrayOf("font/*", "application/octet-stream", "application/x-font-ttf", "application/x-font-otf"))
                                                        },
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                                    ) { Text(if (customFont) "Replace" else "Import…") }
                                                }
                                            }
                                            FlowRow(
                                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                clockFontOptions.forEach { option ->
                                                    val isSelected = !customFont && selectedKey == option.key
                                                    val chipFont = remember(option, assets) { option.composeFont(assets) }
                                                    TonalPillChip(
                                                        selected = isSelected,
                                                        onClick = {
                                                            hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                            p.edit()
                                                                .remove("fontPath")
                                                                .putString("clockFont$activeMode", option.key)
                                                                .also { if (activeMode == 2) it.putBoolean("dinoClassic", option.key == "bungee") }
                                                                .apply()
                                                        },
                                                        label = option.label,
                                                        fontFamily = chipFont
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (activeMode == 2) {
                                        val customSprite = !(values["sprite"] as? String).isNullOrEmpty()
                                        InsetGroupCard {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text("Dino sprite", style = MaterialTheme.typography.bodyLarge)
                                                    SmoothText(
                                                        text = if (customSprite) "Custom sprite loaded" else "Default Chrome Dino",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    AnimatedVisibility(visible = customSprite, enter = fadeIn(tween(150)), exit = fadeOut(tween(120))) {
                                                        TextButton(
                                                            onClick = {
                                                                val oldSprite = p.getString("sprite", null)
                                                                p.edit().remove("sprite").apply()
                                                                cleanupImportedFile(oldSprite)
                                                            },
                                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                                        ) { Text("Reset") }
                                                    }
                                                    FilledTonalButton(
                                                        onClick = { kind = "sprite"; open.launch(arrayOf("image/*")) },
                                                        shape = RoundedCornerShape(10.dp),
                                                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                        modifier = Modifier.heightIn(min = 34.dp)
                                                    ) { Text(if (customSprite) "Change" else "Import", style = MaterialTheme.typography.labelMedium) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    SettingsPanel("Display & Theme", section == 1, { section = if (section == 1) -1 else 1 }, icon = R.drawable.ic_palette_duotone, summaryTag = displaySummary) {
                        val flipOwnsAmbient = mode == 0 && checked("flipLock", true)
                        val ambientTitle = when {
                            mode == 3 -> "Ambient Mode"
                            flipOwnsAmbient -> "Flip Clock ambient"
                            else -> "Ambient Mode"
                        }
                        val ambientCaption = when {
                            mode == 3 -> "Always in Ambient"
                            flipOwnsAmbient -> "Own Flip glow"
                            else -> "Soft radial glow"
                        }
                        val automatic = p.autoBrightness()
                        val hasLightSensor = remember {
                            packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_LIGHT)
                        }
                        ExpressiveGroup {
                            ExpressiveTile(SegmentPos.Top, verticalPadding = 6.dp) {
                                Toggle(
                                    label = ambientTitle,
                                    on = mode == 3 || checked(ambientKey(), ambientKey() == "flipAmbient"),
                                    caption = ambientCaption,
                                    enabled = mode != 3
                                ) { p.edit().putBoolean(ambientKey(), it).apply() }
                            }
                            ExpressiveTile(SegmentPos.Middle, verticalPadding = 6.dp) {
                                Toggle(
                                    label = "Auto brightness",
                                    on = automatic,
                                    caption = if (hasLightSensor) "Match room light" else "Device brightness"
                                ) { p.edit().putBoolean("autoBrightness", it).apply() }
                            }
                            ExpressiveTile(SegmentPos.Middle) {
                                AnimatedContent(
                                    targetState = automatic,
                                    modifier = Modifier.fillMaxWidth().animateContentSize(tween(220, easing = FastOutSlowInEasing)),
                                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(130)) },
                                    label = "brightnessControl"
                                ) { isAuto ->
                                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (isAuto) {
                                            Range("Extra dimming", amount("autoDim", 0), 0..80) {
                                                p.edit().putInt("autoDim", it).apply()
                                            }
                                        } else {
                                            Range("Brightness", amount("brightness", 85), 5..100, sunIcons = true) {
                                                p.edit().putInt("brightness", it).apply()
                                            }
                                        }
                                    }
                                }
                            }
                            ExpressiveTile(SegmentPos.Middle, verticalPadding = 6.dp) {
                                Toggle("Burn-in protection", checked("drift", true)) { p.edit().putBoolean("drift", it).apply() }
                            }
                            ExpressiveTile(SegmentPos.Bottom, verticalPadding = 6.dp) {
                                val isFahrenheit = checked("fahrenheit", false)
                                val overheatOn = checked("overheatProtection", ThermalGuard.DEFAULT_ENABLED)
                                val overheatLimitC = ThermalGuard.normalizeThresholdC(
                                    amount("overheatTempC", ThermalGuard.DEFAULT_THRESHOLD_C)
                                )
                                val limitLabel = ThermalGuard.formatPreset(overheatLimitC, isFahrenheit)
                                val liveTemp = ThermalGuard.formatReading(batteryDeciC, isFahrenheit)
                                val overheatCaption = when {
                                    !overheatOn -> "Keep active even when warm"
                                    liveTemp.isNotEmpty() -> "Pauses above $limitLabel · Now $liveTemp"
                                    else -> "Pause screen saver at $limitLabel"
                                }
                                Toggle("Overheat protection", overheatOn, caption = overheatCaption) { enabled ->
                                    p.edit().putBoolean("overheatProtection", enabled).apply()
                                    if (!enabled) ThermalMonitor.clearLockout(this@Home)
                                }
                                AnimatedVisibility(
                                    visible = overheatOn,
                                    enter = expandVertically(spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow), expandFrom = Alignment.Top) + fadeIn(tween(160)),
                                    exit = shrinkVertically(spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium), shrinkTowards = Alignment.Top) + fadeOut(tween(120))
                                ) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            "Cut off at",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            ThermalGuard.PRESET_THRESHOLDS_C.forEach { presetC ->
                                                TonalPillChip(
                                                    selected = overheatLimitC == presetC,
                                                    onClick = {
                                                        hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                        ThermalMonitor.clearLockout(this@Home)
                                                        p.edit().putInt("overheatTempC", presetC).apply()
                                                    },
                                                    label = ThermalGuard.formatPreset(presetC, isFahrenheit),
                                                    modifier = Modifier.weight(1f),
                                                    horizontalPadding = 6.dp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        InsetGroupCard(verticalPadding = 11.dp, verticalSpacing = 8.dp) {
                            InterfacePalette(dynamic, seed) { system, color, origin ->
                                p.edit().putBoolean("uiSystemColors", system).putInt("uiSeed", color).apply()
                                val nextAccent = interfaceColors(system, color).primary
                                rippleOrigin = if (origin != Offset.Zero) origin else Offset(rootSize.width / 2f, rootSize.height * 0.65f)
                                rippleColor = nextAccent
                                rippleJob?.cancel()
                                rippleJob = rippleScope.launch {
                                    val maxR = kotlin.math.hypot(rootSize.width.toFloat(), rootSize.height.toFloat()).coerceAtLeast(1400f)
                                    rippleRadius.snapTo(12f)
                                    rippleAlpha.snapTo(1f)
                                    launch { rippleRadius.animateTo(maxR, tween(560, easing = FastOutSlowInEasing)) }
                                    rippleAlpha.animateTo(0f, tween(560, easing = FastOutSlowInEasing))
                                }
                            }
                        }
                    }
                    SettingsPanel("System", section == 2, { section = if (section == 2) -1 else 2 }, icon = R.drawable.ic_tune_duotone, summaryTag = systemSummary) {
                        ExpressiveGroup {
                            ExpressiveTile(SegmentPos.Top, verticalPadding = 6.dp) {
                                Toggle("Auto-rotate while active", rotate) { p.edit().putBoolean("rotateActive", it).apply() }
                                AnimatedVisibility(
                                    visible = !rotate,
                                    enter = expandVertically(tween(220, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) + fadeIn(tween(160)),
                                    exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) + fadeOut(tween(120))
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                                        Toggle("Keep clock in landscape", checked("landscape", false)) { p.edit().putBoolean("landscape", it).apply() }
                                    }
                                }
                            }
                            ExpressiveTile(SegmentPos.Middle, verticalPadding = 6.dp) {
                                Toggle("Hourly chime", checked("chime", false)) { p.edit().putBoolean("chime", it).apply() }
                                AnimatedVisibility(
                                    visible = checked("chime", false),
                                    enter = expandVertically(tween(220, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) + fadeIn(tween(160)),
                                    exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) + fadeOut(tween(120))
                                ) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val customSound = values["sound"] as? String
                                        var soundLabel by remember(customSound) {
                                            mutableStateOf(if (customSound.isNullOrEmpty()) "Choose chime sound" else "Custom sound")
                                        }
                                        LaunchedEffect(customSound) {
                                            if (customSound.isNullOrEmpty()) {
                                                soundLabel = "Choose chime sound"
                                            } else {
                                                soundLabel = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    runCatching {
                                                        val uri = Uri.parse(customSound)
                                                        contentResolver.query(
                                                            uri,
                                                            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                                                            null,
                                                            null,
                                                            null
                                                        )?.use { cursor ->
                                                            if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
                                                        } ?: uri.lastPathSegment?.substringAfterLast('/')
                                                    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Custom sound"
                                                }
                                            }
                                        }
                                        Range("Chime volume", amount("volume", 45), 0..100) { p.edit().putInt("volume", it).apply() }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            FilledTonalButton(
                                                onClick = { kind = "sound"; open.launch(arrayOf("audio/*")) },
                                                modifier = Modifier.weight(1f).height(42.dp),
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    contentColor = MaterialTheme.colorScheme.onSurface
                                                ),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                                            ) {
                                                TintedGlyph(R.drawable.ic_audio_duotone, Modifier.size(16.dp))
                                                Spacer(Modifier.width(7.dp))
                                                Text(
                                                    text = soundLabel,
                                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            FilledTonalButton(
                                                onClick = {
                                                    testPlayer?.release()
                                                    val rawVol = amount("volume", 45).coerceIn(0, 100)
                                                    val vol = Math.pow(rawVol / 100.0, 1.3).toFloat()
                                                    testPlayer = runCatching {
                                                        if (customSound.isNullOrEmpty()) MediaPlayer.create(this@Home, R.raw.bell)
                                                        else MediaPlayer.create(this@Home, Uri.parse(customSound))
                                                    }.getOrNull()?.apply {
                                                        setVolume(vol, vol)
                                                        setOnCompletionListener { mp -> mp.release(); if (testPlayer === mp) testPlayer = null }
                                                        start()
                                                    } ?: run {
                                                        message("This sound could not be opened.")
                                                        null
                                                    }
                                                },
                                                modifier = Modifier.height(42.dp),
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                                ),
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                                            ) {
                                                TintedGlyph(R.drawable.ic_volume_duotone, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                                Spacer(Modifier.width(6.dp))
                                                Text("Test", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                                            }
                                        }
                                        if (!customSound.isNullOrEmpty()) {
                                            TextButton(
                                                onClick = {
                                                    val oldSound = p.getString("sound", null)
                                                    p.edit().remove("sound").apply()
                                                    releaseSoundPermission(oldSound)
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) { Text("Reset to default bell") }
                                        }
                                    }
                                }
                            }
                            ExpressiveTile(SegmentPos.Bottom, verticalPadding = 6.dp) {
                                HideLauncherCallout(
                                    visible = showHidePrompt,
                                    onDismiss = { showHidePrompt = false },
                                    onConfirm = {
                                        hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        setLauncherHidden(true)
                                        hideLauncher = true
                                        showHidePrompt = false
                                    }
                                ) {
                                    Toggle(
                                        label = "Hide from launcher",
                                        on = hideLauncher,
                                        caption = if (hideLauncher) "Hidden in drawer" else "Visible in app drawer"
                                    ) { wantHide ->
                                        if (wantHide) {
                                            showHidePrompt = true
                                        } else {
                                            showHidePrompt = false
                                            setLauncherHidden(false)
                                            hideLauncher = false
                                        }
                                    }
                                }
                            }
                        }
                        InsetGroupCard(verticalPadding = 12.dp, verticalSpacing = 10.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "Quick access",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    "Launch Desk mode from Quick Settings (even locked) or your home screen",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    QuickAccessTileButton(
                                        label = "Desk tile",
                                        icon = R.drawable.ic_desk_duotone,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        requestQuickTilePin(
                                            "${packageName}.DeskTileService",
                                            "Desk mode",
                                            R.drawable.ic_desk_duotone,
                                            "Desk mode tile is already in Quick Settings.",
                                            "Open Quick Settings, tap Edit, and add Desk mode."
                                        )
                                    }
                                    QuickAccessTileButton(
                                        label = "Mode tile",
                                        icon = R.drawable.ic_screensaver_duotone,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        requestQuickTilePin(
                                            "${packageName}.QuickTileService",
                                            "DinoScreener",
                                            R.drawable.badge_dino,
                                            "Mode tile is already in Quick Settings.",
                                            "Open Quick Settings, tap Edit, and add DinoScreener."
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    QuickAccessTileButton(
                                        label = "Add widget",
                                        icon = R.drawable.ic_widget_duotone,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        pinDeskWidget()
                                    }
                                    QuickAccessTileButton(
                                        label = "Pin shortcut",
                                        icon = R.drawable.ic_shortcut_duotone,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        pinDeskShortcut()
                                    }
                                }
                            }
                        }
                        ShimmerResetButton(
                            armed = resetArmed,
                            onTap = {
                                hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                if (!resetArmed) {
                                    resetArmed = true
                                } else {
                                    val oldFont = p.getString("fontPath", null)
                                    val oldSprite = p.getString("sprite", null)
                                    val oldSound = p.getString("sound", null)
                                    p.edit().clear().apply()
                                    cleanupImportedFile(oldFont)
                                    cleanupImportedFile(oldSprite)
                                    releaseSoundPermission(oldSound)
                                    ThermalMonitor.clearLockout(this@Home)
                                    setLauncherHidden(false)
                                    syncExternalControlSurfaces(this@Home)
                                    hideLauncher = false
                                    showHidePrompt = false
                                    resetArmed = false
                                    section = 0
                                    resetBumpSeq++
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        AnimatedVisibility(
                            visible = resetArmed,
                            enter = expandVertically(tween(180, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) + fadeIn(tween(160)),
                            exit = shrinkVertically(tween(150, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) + fadeOut(tween(120))
                        ) {
                            Text(
                                "Resets all settings to default. Tap again to confirm.\nX _ O",
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
            var iconOrigin by remember { mutableStateOf(Offset.Zero) }
            var shimmerSeq by remember { mutableIntStateOf(0) }
            var tapCount by remember { mutableIntStateOf(0) }
            var firstTap by remember { mutableLongStateOf(0L) }
            var winkSequence by remember { mutableIntStateOf(0) }
            var winkVisible by remember { mutableStateOf(false) }
            val accessibility = LocalAccessibilityManager.current
            LaunchedEffect(winkSequence) {
                if (winkSequence > 0) {
                    winkVisible = true
                    kotlinx.coroutines.delay(accessibility?.calculateRecommendedTimeoutMillis(2200L, containsText = true) ?: 2200L)
                    winkVisible = false
                }
            }
            var shimmerActive by remember { mutableStateOf(false) }
            LaunchedEffect(shimmerSeq) {
                if (shimmerSeq > 0) {
                    shimmerActive = true
                    kotlinx.coroutines.delay(2600L)
                    shimmerActive = false
                }
            }
            Box(Modifier.fillMaxSize().onSizeChanged { rootSize = it }) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                        .imePadding()
                        .padding(horizontal = 16.dp)
                ){
                    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                        val iconInteraction = remember { MutableInteractionSource() }
                        val iconBounce = rememberPressScale(iconInteraction, 0.88f)
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .graphicsLayer {
                                    alpha = if (showSplash) 0f else 1f
                                    scaleX = iconBounce; scaleY = iconBounce
                                }
                                .then(
                                    if (shimmerActive) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.78f), RoundedCornerShape(11.dp))
                                    else Modifier
                                )
                                .onGloballyPositioned {
                                    val rect = it.boundsInRoot()
                                    headerIconRect = rect
                                    iconOrigin = rect.center
                                }
                                .clickable(
                                    interactionSource = iconInteraction,
                                    indication = null
                                ) {
                                    hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    confetti.trigger(iconOrigin)
                                    shimmerSeq++
                                    val now = SystemClock.uptimeMillis()
                                    if (tapCount == 0 || now - firstTap > 1000L) {
                                        firstTap = now
                                        tapCount = 0
                                    }
                                    if (++tapCount == 3) {
                                        winkSequence++
                                        tapCount = 0
                                    }
                                }
                                .semantics { contentDescription = "Celebrate with Dino" }
                        ) {
                            DinoAppBadge(Modifier.fillMaxSize(), cornerRadius = 11.dp)
                        }
                        Column(
                            modifier = Modifier.weight(1f).padding(start = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                "DinoScreener",
                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 22.sp),
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Screensaver Settings :)",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 15.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val infoInteraction = remember { MutableInteractionSource() }
                        val infoScale = rememberPressScale(infoInteraction, 0.88f)
                        val infoActiveScale by animateFloatAsState(
                            if (about) 0.92f else 1f,
                            spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
                            label = "infoActiveScale"
                        )
                        Box {
                            Surface(
                                modifier = Modifier.graphicsLayer {
                                    val s = infoScale * infoActiveScale
                                    scaleX = s; scaleY = s
                                },
                                shape = CircleShape,
                                color = if (about) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                IconButton(
                                    onClick = { about = true },
                                    interactionSource = infoInteraction,
                                    modifier = Modifier.size(42.dp)
                                ) { InfoIcon() }
                            }
                            if (UpdateChecker.status is UpdateChecker.Status.Available) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                        .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape)
                                )
                            }
                        }
                    }
                    val shimmerAlpha by animateFloatAsState(
                        targetValue = if (shimmerActive) 1f else 0f,
                        animationSpec = tween(durationMillis = if (shimmerActive) 220 else 480),
                        label = "headerShimmerAlpha"
                    )
                    val shimmerSpread by animateFloatAsState(
                        targetValue = if (shimmerActive) 1f else 0.15f,
                        animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow),
                        label = "headerShimmerSpread"
                    )
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp).height(6.dp), contentAlignment = Alignment.Center) {
                        if (shimmerAlpha > 0.01f) {
                            PaletteStrip(
                                Modifier.graphicsLayer {
                                    alpha = shimmerAlpha
                                    scaleX = shimmerSpread
                                }
                            )
                        }
                    }
                    BoxWithConstraints(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ){
                        val wide = maxWidth >= 600.dp && (maxWidth > maxHeight || maxWidth >= 840.dp)
                        val medium = maxWidth >= 600.dp
                        SideEffect { if (isWideLayout != wide) isWideLayout = wide }
                        if(wide){
                            Row(horizontalArrangement=Arrangement.spacedBy(16.dp)){
                                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())){preview()}
                                Column(Modifier.weight(1f).verticalScroll(cardsWideScroll)){cards()}
                            }
                        }else{
                            Column(Modifier.fillMaxWidth().verticalScroll(portraitScroll).padding(top = 6.dp, bottom = 6.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                                Box(Modifier.fillMaxWidth(), contentAlignment=Alignment.Center){
                                    Box(Modifier.fillMaxWidth(if(medium) .72f else 1f)){preview()}
                                }
                                cards()
                            }
                        }
                        val kaomojis = remember {
                            listOf(";)", ":)", ":D", ":O", ":o", ":P", ":3", "^ _ ^", "- . -", "- _ -", "o _ O", "> _ <", "• ‿ •")
                        }
                        val activeKaomoji = kaomojis[((winkSequence - 1).coerceAtLeast(0)) % kaomojis.size]
                        androidx.compose.animation.AnimatedVisibility(
                            visible = winkVisible,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                            enter = fadeIn(tween(150)),
                            exit = fadeOut(tween(170))
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF101016),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f))
                            ) {
                                SmoothText(
                                    text = activeKaomoji,
                                    modifier = Modifier
                                        .semantics {
                                            liveRegion = LiveRegionMode.Polite
                                            contentDescription = "Dino expression: $activeKaomoji"
                                        }
                                        .padding(horizontal = 20.dp, vertical = 10.dp),
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    SquiggleDivider(Modifier.padding(top = 8.dp, bottom = 6.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        val deskInteraction = remember { MutableInteractionSource() }
                        val deskScale = rememberPressScale(deskInteraction, 0.96f)
                        val saverInteraction = remember { MutableInteractionSource() }
                        val saverScale = rememberPressScale(saverInteraction, 0.96f)
                        Button(
                            onClick = {
                                startActivity(Desk.launchIntent(this@Home, overLockScreen = false, explicitLaunch = true, newTask = false))
                            },
                            interactionSource = deskInteraction,
                            modifier = Modifier.weight(1f).graphicsLayer { scaleX = deskScale; scaleY = deskScale },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            TintedGlyph(R.drawable.ic_desk_duotone, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Desk mode")
                        }
                        FilledTonalButton(
                            onClick = { picker() },
                            interactionSource = saverInteraction,
                            modifier = Modifier.weight(1f).graphicsLayer { scaleX = saverScale; scaleY = saverScale },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) { TintedGlyph(R.drawable.ic_screensaver_duotone, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Set screensaver") }
                    }
                }
            }
            if (showSplash) {
                LaunchSplashOverlay(
                    rootSize = rootSize,
                    targetBounds = headerIconRect,
                    onFinished = { showSplash = false }
                )
            }
            if (rippleAlpha.value > 0.01f) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = rippleRadius.value.coerceAtLeast(1f)
                    val a = rippleAlpha.value.coerceIn(0f, 1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.Transparent,
                                rippleColor.copy(alpha = 0.22f * a),
                                rippleColor.copy(alpha = 0.42f * a),
                                Color.Transparent
                            ),
                            center = rippleOrigin,
                            radius = r
                        ),
                        radius = r,
                        center = rippleOrigin
                    )
                    drawCircle(
                        color = rippleColor.copy(alpha = 0.56f * a),
                        radius = r,
                        center = rippleOrigin,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }
            }
            ConfettiLayer(confetti, Modifier.fillMaxSize())
            }
            if(editingAccent) {
                ClockTheme(MaterialTheme.colorScheme) {
                    ColorPickerDialog(
                        title = "Custom clock accent",
                        initialColor = amount("accent", SLATE),
                        recentColors = p.recentColors(),
                        onDismiss = { editingAccent = false },
                        onSelect = { picked ->
                            p.rememberCustomColor(picked)
                            p.edit().putInt("accent", picked).apply()
                            editingAccent = false
                        }
                    )
                }
            }
            if(editingOrbCustom) {
                ClockTheme(MaterialTheme.colorScheme) {
                    ColorPickerDialog(
                        title = "Custom orbs color",
                        initialColor = amount("orbCustomColor", 0xFF7467DD.toInt()),
                        recentColors = p.recentColors(),
                        onDismiss = { editingOrbCustom = false },
                        onSelect = { picked ->
                            p.rememberCustomColor(picked)
                            p.edit().putString("orbMood", "custom").putInt("orbCustomColor", picked).apply()
                            editingOrbCustom = false
                        }
                    )
                }
            }
            if(about) About({about=false}) { url ->
                try {startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}
                catch(_:ActivityNotFoundException){message("No browser available.")}
            }
        }
    }
}

@Composable
private fun LaunchSplashOverlay(
    rootSize: IntSize,
    targetBounds: Rect?,
    onFinished: () -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val context = LocalContext.current
    val density = LocalDensity.current
    val animatorScale = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
    }
    val glide = remember { Animatable(0f) }
    var dismissed by remember { mutableStateOf(false) }
    val layoutReady = rootSize.width > 0 && targetBounds != null

    val scope = rememberCoroutineScope()
    val startSizePx = with(density) { 82.dp.toPx() }
    val endSizePx = targetBounds?.width?.takeIf { it > 1f } ?: with(density) { 38.dp.toPx() }
    val fallbackEnd = Offset(with(density) { 43.dp.toPx() }, with(density) { 43.dp.toPx() })
    val startCenter = Offset(
        if (rootSize.width > 0) rootSize.width / 2f else fallbackEnd.x,
        if (rootSize.height > 0) rootSize.height / 2f else fallbackEnd.y
    )
    val endCenter = targetBounds?.center ?: fallbackEnd
    val endScale = (endSizePx / startSizePx).coerceIn(0.2f, 1f)
    val deltaX = endCenter.x - startCenter.x
    val deltaY = endCenter.y - startCenter.y

    LaunchedEffect(layoutReady) {
        if (!layoutReady) return@LaunchedEffect
        if (animatorScale <= 0f) {
            glide.snapTo(1f)
            onFinished()
            return@LaunchedEffect
        }
        // Let initial composition, font/bitmap uploads, and HWUI shaders settle before driving GPU transforms.
        withFrameNanos { }
        withFrameNanos { }
        kotlinx.coroutines.delay(95L)
        if (!dismissed) {
            glide.animateTo(1f, tween(380, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)))
            onFinished()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (!dismissed) {
                    dismissed = true
                    scope.launch {
                        glide.animateTo(1f, tween(160, easing = FastOutSlowInEasing))
                        onFinished()
                    }
                }
            }
    ) {
        Spacer(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - glide.value * 1.18f).coerceIn(0f, 1f) }
                .background(bg)
        )
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(82.dp)
                .graphicsLayer {
                    val g = glide.value
                    val s = 1f + (endScale - 1f) * g
                    scaleX = s
                    scaleY = s
                    translationX = deltaX * g
                    translationY = deltaY * g
                }
        ) {
            // Keep both badges mounted from frame 0 so zero composition/decoding occurs during animation frames.
            LauncherAppBadge(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = (1f - glide.value * 1.45f).coerceIn(0f, 1f) },
                cornerRadius = 20.5.dp,
                description = "DinoScreener"
            )
            DinoAppBadge(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = ((glide.value - 0.12f) / 0.68f).coerceIn(0f, 1f) },
                cornerRadius = 20.5.dp,
                description = "DinoScreener"
            )
        }
    }
}

@Composable private fun Toggle(
    label: String,
    on: Boolean,
    caption: String? = null,
    enabled: Boolean = true,
    change: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    Row(
        Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch) { next ->
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            change(next)
        }.heightIn(min=46.dp).padding(vertical=2.dp),
        verticalAlignment=Alignment.CenterVertically
    ){
        Column(Modifier.weight(1f)) {
            SmoothText(label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            if (caption != null) {
                SmoothText(caption, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = on,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = colors.primary,
                checkedThumbColor = colors.onPrimary,
                disabledCheckedTrackColor = colors.primary.copy(alpha = 0.55f),
                disabledCheckedThumbColor = colors.onPrimary.copy(alpha = 0.85f),
                uncheckedTrackColor = colors.surfaceContainerHigh,
                uncheckedThumbColor = colors.onSurfaceVariant,
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}
@Composable private fun Range(label:String,value:Int,range:IntRange,step:Int=0,sunIcons:Boolean=false,change:(Int)->Unit){
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    var drag by remember(value){mutableFloatStateOf(value.toFloat())}
    var lastSent by remember(value){mutableIntStateOf(value)}
    val displayedPct by animateIntAsState(
        targetValue = drag.roundToInt(),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessHigh),
        label = "rangePct"
    )
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
        Text(label)
        Surface(shape=RoundedCornerShape(8.dp),color=colors.surfaceContainerHigh){
            Text("$displayedPct%",Modifier.padding(horizontal=10.dp,vertical=3.dp),
                style=MaterialTheme.typography.labelMedium.copy(fontFeatureSettings="tnum"),color=colors.primary)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (step > 0) {
            val decInteraction = remember { MutableInteractionSource() }
            val decScale = rememberPressScale(decInteraction, 0.88f)
            Surface(
                modifier = Modifier.size(30.dp).graphicsLayer { scaleX = decScale; scaleY = decScale }.clip(CircleShape).clickable(
                    interactionSource = decInteraction,
                    indication = null
                ) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    val next = (drag.roundToInt() - step).coerceIn(range.first, range.last)
                    drag = next.toFloat(); lastSent = next; change(next)
                },
                shape = CircleShape,
                color = colors.surfaceContainerHigh
            ) { Box(contentAlignment = Alignment.Center) { Text("−", style = MaterialTheme.typography.labelLarge) } }
        } else if (sunIcons) {
            TintedGlyph(R.drawable.ic_brightness_low_duotone, Modifier.size(18.dp), tint = colors.onSurfaceVariant, description = "Minimum brightness")
        }
        Slider(
            value = drag,
            onValueChange = {
                drag = it
                val next = it.roundToInt().coerceIn(range.first, range.last)
                if (next != lastSent) {
                    if (next / 10 != lastSent / 10) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    lastSent = next
                    change(next)
                }
            },
            onValueChangeFinished = {
                val next = drag.roundToInt().coerceIn(range.first, range.last)
                if (next != lastSent) {
                    lastSent = next
                    change(next)
                }
            },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.weight(1f).semantics { contentDescription = label }
        )
        if (step > 0) {
            val incInteraction = remember { MutableInteractionSource() }
            val incScale = rememberPressScale(incInteraction, 0.88f)
            Surface(
                modifier = Modifier.size(30.dp).graphicsLayer { scaleX = incScale; scaleY = incScale }.clip(CircleShape).clickable(
                    interactionSource = incInteraction,
                    indication = null
                ) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    val next = (drag.roundToInt() + step).coerceIn(range.first, range.last)
                    drag = next.toFloat(); lastSent = next; change(next)
                },
                shape = CircleShape,
                color = colors.surfaceContainerHigh
            ) { Box(contentAlignment = Alignment.Center) { Text("+", style = MaterialTheme.typography.labelLarge) } }
        } else if (sunIcons) {
            TintedGlyph(R.drawable.ic_brightness_high_duotone, Modifier.size(20.dp), tint = colors.primary, description = "Maximum brightness")
        }
    }
}
