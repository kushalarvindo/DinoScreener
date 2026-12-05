package com.kushalarvindo.dinoscreener

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

@SuppressLint("MissingPermission")
private fun bestLastKnownLocation(manager: LocationManager): Location? {
    val nowMs = System.currentTimeMillis()
    val providers = buildList {
        if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER) else add("fused")
        add(LocationManager.NETWORK_PROVIDER)
        add(LocationManager.GPS_PROVIDER)
        add(LocationManager.PASSIVE_PROVIDER)
    }
    return providers.mapNotNull { provider ->
        runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
    }.filter { nowMs - it.time in 0L..WeatherPolicy.FORECAST_HORIZON_MS }
        .maxByOrNull { it.time }
}

@SuppressLint("MissingPermission")
private suspend fun currentFromProvider(
    context: Context,
    manager: LocationManager,
    provider: String
): Location? = withTimeoutOrNull(4500L) {
    suspendCancellableCoroutine { continuation ->
        val cancel = CancellationSignal()
        continuation.invokeOnCancellation { cancel.cancel() }
        runCatching {
            LocationManagerCompat.getCurrentLocation(
                manager,
                provider,
                cancel,
                ContextCompat.getMainExecutor(context)
            ) { location ->
                if (continuation.isActive) continuation.resume(location)
            }
        }.onFailure {
            if (continuation.isActive) continuation.resume(null)
        }
    }
}

@SuppressLint("MissingPermission")
private suspend fun approximateFix(context: Context): Location? {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    if (!LocationManagerCompat.isLocationEnabled(manager)) {
        return null
    }
    val enabled = runCatching { manager.getProviders(true) }.getOrDefault(emptyList())
    val candidates = buildList {
        val fused = if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else "fused"
        if (fused in enabled) add(fused)
        if (LocationManager.NETWORK_PROVIDER in enabled) add(LocationManager.NETWORK_PROVIDER)
        if (LocationManager.GPS_PROVIDER in enabled) add(LocationManager.GPS_PROVIDER)
    }
    for (provider in candidates) {
        val fix = currentFromProvider(context, manager, provider)
        if (fix != null) return fix
    }
    return bestLastKnownLocation(manager)
}

private suspend fun resolveLocality(context: Context, lat: Double, lon: Double): String? =
    withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        val geocoder = Geocoder(context, Locale.getDefault())
        if (Build.VERSION.SDK_INT >= 33) {
            withTimeoutOrNull(2000L) {
                suspendCancellableCoroutine { continuation ->
                    runCatching {
                        geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<android.location.Address>) {
                                val place = addresses.firstOrNull()
                                val label = listOfNotNull(
                                    place?.locality ?: place?.subAdminArea,
                                    place?.adminArea
                                ).distinct().joinToString(", ").takeIf { it.isNotBlank() }
                                if (continuation.isActive) continuation.resume(label)
                            }

                            override fun onError(errorMessage: String?) {
                                if (continuation.isActive) continuation.resume(null)
                            }
                        })
                    }.onFailure {
                        if (continuation.isActive) continuation.resume(null)
                    }
                }
            }
        } else {
            withTimeoutOrNull(2000L) {
                @Suppress("DEPRECATION")
                runCatching {
                    val place = geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
                    listOfNotNull(
                        place?.locality ?: place?.subAdminArea,
                        place?.adminArea
                    ).distinct().joinToString(", ").takeIf { it.isNotBlank() }
                }.getOrNull()
            }
        }
    }

@Composable
internal fun WeatherLocation(
    savedCity: String,
    hasLocation: Boolean,
    issue: String?,
    autoLocateRequest: Int = 0,
    weatherTime: Long = 0L,
    weatherTempC: Float = 0f,
    weatherIconKey: String = "cloudy",
    weatherArea: String = "",
    weatherForecastRaw: String = "",
    weatherShiftHint: String = "",
    isFahrenheit: Boolean = false,
    cadence: String = "adaptive",
    onCadenceChange: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = context.prefs()
    val isRefreshing = Weather.refreshing
    var envRevision by remember { mutableIntStateOf(0) }
    var minuteTick by remember { mutableLongStateOf(System.currentTimeMillis() / 60_000L) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            minuteTick = now / 60_000L
            kotlinx.coroutines.delay((60_000L - (now % 60_000L)).coerceAtLeast(1000L))
        }
    }
    val lifecycleOwner = context as? androidx.lifecycle.LifecycleOwner
    DisposableEffect(context, lifecycleOwner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                envRevision++
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        var registered = false
        fun register() {
            if (registered) return
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }
            registered = true
        }
        fun unregister() {
            if (!registered) return
            runCatching { context.unregisterReceiver(receiver) }
            registered = false
        }
        if (lifecycleOwner == null) {
            register()
            onDispose { unregister() }
        } else {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                when (event) {
                    androidx.lifecycle.Lifecycle.Event.ON_START -> {
                        register()
                        envRevision++
                        minuteTick = System.currentTimeMillis() / 60_000L
                    }
                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> unregister()
                    else -> Unit
                }
            }
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                register()
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                unregister()
            }
        }
    }
    var locateToken by remember { mutableIntStateOf(0) }
    var locating by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var permanentlyDenied by remember { mutableStateOf(false) }
    var editCity by rememberSaveable { mutableStateOf(false) }
    var city by rememberSaveable { mutableStateOf(prefs.getString("city", "").orEmpty()) }
    LaunchedEffect(savedCity) {
        if (!editCity && savedCity.isEmpty() && city.isNotEmpty()) {
            city = ""
        }
    }
    val permission = Manifest.permission.ACCESS_COARSE_LOCATION

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            permanentlyDenied = false
            feedback = ""
            locateToken++
        } else {
            locating = false
            permanentlyDenied = (context as? Activity)?.let {
                !ActivityCompat.shouldShowRequestPermissionRationale(it, permission)
            } ?: false
            feedback = if (permanentlyDenied) {
                "Location permission blocked in system settings. Enable it or enter a city."
            } else {
                "Location access is off. Enter your city below."
            }
            editCity = true
        }
    }

    LaunchedEffect(autoLocateRequest) {
        if (autoLocateRequest > 0 && !hasLocation && savedCity.isBlank() && !locating) {
            if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
                feedback = ""
                locateToken++
            } else {
                launcher.launch(permission)
            }
        }
    }

    LaunchedEffect(locateToken) {
        if (locateToken == 0) return@LaunchedEffect
        locating = true
        try {
            val location = try {
                approximateFix(context)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            if (location == null) {
                val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                feedback = if (!LocationManagerCompat.isLocationEnabled(manager)) {
                    "Device Location is off. Turn on Location or enter a city."
                } else {
                    "Couldn’t get an approximate fix. Try entering your city."
                }
            } else {
                val area = String.format(Locale.US, "%.2f,%.2f", location.latitude, location.longitude)
                val placeName = resolveLocality(context, location.latitude, location.longitude)
                prefs.edit()
                    .putString("weatherCoords", area)
                    .remove("city")
                    .apply {
                        if (!placeName.isNullOrBlank()) putString("weatherArea", placeName)
                        else remove("weatherArea")
                    }
                    .remove("weatherTime")
                    .remove("weatherForecast")
                    .remove("weatherShiftHint")
                    .remove("weatherVolatile")
                    .remove("weatherIssue")
                    .remove("attempt")
                    .remove("attemptElapsed")
                    .remove("weatherElapsed")
                    .apply()
                feedback = ""
                Weather.refresh(context.applicationContext)
            }
        } finally {
            locating = false
        }
    }

    LaunchedEffect(hasLocation, savedCity, cadence) {
        if (hasLocation || savedCity.isNotBlank()) {
            Weather.refresh(context.applicationContext)
        }
    }

    val reading = remember(
        weatherTime,
        weatherTempC,
        weatherIconKey,
        weatherForecastRaw,
        weatherShiftHint,
        isRefreshing,
        isFahrenheit,
        envRevision,
        minuteTick
    ) {
        Weather.resolvedReading(prefs)
    }
    val locationLabel = when {
        savedCity.isNotBlank() && weatherArea.isNotBlank() -> weatherArea
        savedCity.isNotBlank() -> savedCity
        weatherArea.isNotBlank() -> weatherArea
        hasLocation -> "Approximate area"
        else -> "Live forecast"
    }

    AnimatedVisibility(
        visible = reading != null || locating || isRefreshing,
        enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(160, easing = FastOutSlowInEasing)) + fadeOut(tween(120))
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (reading != null) {
                    val formattedTemp = if (isFahrenheit) {
                        String.format(Locale.getDefault(), "%.1f°F", reading.tempC * 1.8 + 32)
                    } else {
                        String.format(Locale.getDefault(), "%.1f°C", reading.tempC)
                    }
                    val condition = WeatherPolicy.describeWmoCode(reading.code)
                    val subtitle = when {
                        reading.shiftHint.isNotBlank() -> "$condition · ${reading.shiftHint}"
                        reading.isForecastStep -> "$condition · Forecast"
                        else -> condition
                    }
                    AnimatedContent(
                        targetState = reading.iconKey,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                        label = "weatherIcon"
                    ) { iconKey ->
                        val iconBitmap = remember(iconKey) {
                            runCatching {
                                context.assets.open("weather/$iconKey.png").use {
                                    BitmapFactory.decodeStream(it)?.asImageBitmap()
                                }
                            }.getOrNull()
                        }
                        if (iconBitmap != null) {
                            Image(
                                bitmap = iconBitmap,
                                contentDescription = iconKey,
                                modifier = Modifier.size(28.dp)
                            )
                        } else {
                            Spacer(Modifier.size(28.dp))
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        SmoothText(
                            text = formattedTemp,
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        SmoothText(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    val refreshInteraction = remember { MutableInteractionSource() }
                    val refreshScale = rememberPressScale(refreshInteraction, 0.94f)
                    TextButton(
                        enabled = !isRefreshing,
                        onClick = {
                            prefs.edit().remove("attempt").remove("attemptElapsed").remove("weatherIssue").apply()
                            Weather.refresh(context.applicationContext, manual = true)
                        },
                        interactionSource = refreshInteraction,
                        modifier = Modifier.graphicsLayer { scaleX = refreshScale; scaleY = refreshScale }
                    ) {
                        AnimatedContent(
                            targetState = isRefreshing,
                            transitionSpec = { (fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.8f)) togetherWith (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f)) },
                            label = "weatherRefreshSpinner"
                        ) { loading ->
                            if (loading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    strokeCap = StrokeCap.Round,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                TintedGlyph(R.drawable.ic_refresh_duotone, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        SmoothText(if (isRefreshing) "Updating" else "Refresh", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.2.dp,
                            strokeCap = StrokeCap.Round,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        SmoothText(
                            text = if (locating) "Locating area…" else "Fetching weather…",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        SmoothText(
                            text = if (locating) "Getting approximate position" else locationLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    val source = when {
        feedback.isNotEmpty() -> feedback
        locating -> "Checking approximate location…"
        hasLocation && weatherArea.isNotBlank() -> "Area: $weatherArea"
        hasLocation -> "Approximate location active"
        savedCity.isNotBlank() -> "City: $savedCity"
        else -> "Pick location or enter a city"
    }
    SmoothText(
        text = source,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (permanentlyDenied && feedback.isNotEmpty()) {
        TextButton(
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            },
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
        ) {
            Text("Open App Settings")
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val locInteraction = remember { MutableInteractionSource() }
        val locScale = rememberPressScale(locInteraction, 0.95f)
        val cityToggleInteraction = remember { MutableInteractionSource() }
        val cityToggleScale = rememberPressScale(cityToggleInteraction, 0.95f)
        FilledTonalButton(
            enabled = !locating,
            onClick = {
                editCity = false
                if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
                    feedback = ""
                    locateToken++
                } else {
                    launcher.launch(permission)
                }
            },
            interactionSource = locInteraction,
            modifier = Modifier.weight(1f).heightIn(min = 36.dp).graphicsLayer { scaleX = locScale; scaleY = locScale },
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
        ) {
            TintedGlyph(R.drawable.ic_location_duotone, Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            SmoothText(
                text = if (locating) "Locating…" else "Use location",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1
            )
        }
        FilledTonalButton(
            onClick = {
                editCity = !editCity
                feedback = ""
            },
            interactionSource = cityToggleInteraction,
            modifier = Modifier.weight(1f).heightIn(min = 36.dp).graphicsLayer { scaleX = cityToggleScale; scaleY = cityToggleScale },
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = if (editCity) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (editCity) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
        ) {
            TintedGlyph(if (editCity) R.drawable.close else R.drawable.ic_city_duotone, Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            SmoothText(
                text = if (editCity) "Cancel" else "Enter city",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1
            )
        }
    }

    AnimatedVisibility(
        visible = editCity,
        enter = expandVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(200)),
        exit = shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) + fadeOut(tween(140))
    ) {
        val focusRequester = remember { FocusRequester() }
        val inputInteraction = remember { MutableInteractionSource() }
        val focused by inputInteraction.collectIsFocusedAsState()
        val fieldBg by animateColorAsState(
            if (focused) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerHigh,
            tween(180),
            label = "cityFieldBg"
        )
        LaunchedEffect(editCity) {
            if (editCity) {
                kotlinx.coroutines.delay(120L)
                runCatching { focusRequester.requestFocus() }
            }
        }
        val applyCity = {
            val trimmed = city.trim()
            if (trimmed.isNotEmpty()) {
                prefs.edit()
                    .putString("city", trimmed)
                    .putString("weatherArea", trimmed)
                    .remove("weatherCoords")
                    .remove("weatherIssue")
                    .remove("attempt")
                    .remove("attemptElapsed")
                    .remove("weatherTime")
                    .remove("weatherElapsed")
                    .remove("weatherForecast")
                    .remove("weatherShiftHint")
                    .remove("weatherVolatile")
                    .apply()
                editCity = false
                feedback = ""
                Weather.refresh(context.applicationContext)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).animateContentSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextField(
                value = city,
                onValueChange = { city = it },
                placeholder = {
                    Text(
                        "Enter city name",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    )
                },
                interactionSource = inputInteraction,
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                shape = RoundedCornerShape(14.dp),
                singleLine = true,
                trailingIcon = {
                    AnimatedVisibility(
                        visible = city.isNotEmpty(),
                        enter = scaleIn(tween(140)) + fadeIn(tween(140)),
                        exit = scaleOut(tween(110)) + fadeOut(tween(110))
                    ) {
                        IconButton(onClick = { city = "" }, modifier = Modifier.size(30.dp)) {
                            Glyph(R.drawable.close, Modifier.size(16.dp), description = "Clear city")
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = fieldBg,
                    unfocusedContainerColor = fieldBg,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { applyCity() })
            )
            val applyInteraction = remember { MutableInteractionSource() }
            val applyScale = rememberPressScale(applyInteraction, 0.94f)
            FilledTonalButton(
                enabled = city.isNotBlank(),
                onClick = applyCity,
                interactionSource = applyInteraction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(48.dp).graphicsLayer { scaleX = applyScale; scaleY = applyScale },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
            ) {
                Text("Apply")
            }
        }
    }

    val policyNote = remember(cadence, weatherTime, weatherShiftHint, isRefreshing, locating, envRevision) {
        Weather.describePolicy(context, prefs, cadence)
    }
    WeatherCadenceDropdown(
        selected = cadence,
        policyNote = policyNote,
        onSelect = onCadenceChange
    )

    AnimatedVisibility(
        visible = issue != null,
        enter = expandVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(140)) + fadeOut(tween(120))
    ) {
        Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            SmoothText(
                text = issue.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            TextButton(
                onClick = {
                    prefs.edit().remove("attempt").remove("attemptElapsed").remove("weatherIssue").apply()
                    Weather.refresh(context.applicationContext, manual = true)
                }
            ) {
                Text("Retry weather")
            }
        }
    }
}

private data class CadenceChoice(
    val key: String,
    val label: String,
    val detail: String
)

@Composable
private fun WeatherCadenceDropdown(
    selected: String,
    policyNote: String,
    onSelect: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable { mutableStateOf(false) }
    val choices = remember {
        listOf(
            CadenceChoice("adaptive", "Smart (Adaptive)", "Charger, battery & forecast aware"),
            CadenceChoice("30m", "Every 30 min", "Frequent updates while docked"),
            CadenceChoice("1h", "Every 1 hr", "Balanced hourly checks"),
            CadenceChoice("3h", "Every 3 hrs", "Minimal network use")
        )
    }
    val activeIndex = choices.indexOfFirst { it.key == selected }.coerceAtLeast(0)
    val active = choices[activeIndex]
    val rot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "weatherCadenceArrow"
    )
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp)) {
        Text(
            text = "Update interval",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface
        )
        AnimatedContent(
            targetState = activeIndex to policyNote,
            modifier = Modifier.fillMaxWidth().clipToBounds(),
            transitionSpec = {
                val forward = targetState.first >= initialState.first
                val enterY: (Int) -> Int = { h -> if (forward) h else -h }
                val exitY: (Int) -> Int = { h -> if (forward) -h else h }
                (slideInVertically(tween(260, easing = FastOutSlowInEasing), enterY) + fadeIn(tween(200)))
                    .togetherWith(slideOutVertically(tween(220, easing = FastOutSlowInEasing), exitY) + fadeOut(tween(150)))
                    .using(SizeTransform(clip = false))
            },
            label = "policyNoteRoll"
        ) { (_, note) ->
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(6.dp))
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
                TintedGlyph(R.drawable.ic_refresh_duotone, Modifier.size(16.dp), tint = colors.primary)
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
                    drawLine(colors.onSurfaceVariant, a, b, 1.7.dp.toPx(), StrokeCap.Round)
                    drawLine(colors.onSurfaceVariant, b, a.copy(x = size.width - a.x), 1.7.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(230, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) + fadeIn(tween(190)),
            exit = shrinkVertically(tween(230, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) + fadeOut(tween(170))
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceContainerHighest
            ) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    choices.forEach { choice ->
                        val isSelected = choice.key == active.key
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
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = choice.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) colors.onSecondaryContainer else colors.onSurface
                                )
                                Text(
                                    text = choice.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isSelected) colors.onSecondaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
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
}
