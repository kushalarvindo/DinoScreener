package com.kushalarvindo.dinoscreener

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs

internal object Weather {
    private val busy = AtomicBoolean()
    private val pendingRefresh = AtomicBoolean()
    private val pendingManual = AtomicBoolean()
    private val mainHandler = Handler(Looper.getMainLooper())
    var refreshing by mutableStateOf(false)
        private set

    internal data class ResolvedReading(
        val tempC: Float,
        val iconKey: String,
        val code: Int,
        val updatedAtMs: Long,
        val isForecastStep: Boolean,
        val shiftHint: String
    )

    internal data class EnvironmentState(
        val charging: Boolean,
        val batteryPct: Int,
        val powerSave: Boolean,
        val online: Boolean,
        val unmetered: Boolean
    )

    internal fun mapWmoIcon(code: Int, daylight: Boolean): String =
        WeatherPolicy.mapWmoIcon(code, daylight)

    internal fun computeCadenceIntervalMs(
        cadence: String,
        charging: Boolean,
        batteryPct: Int,
        powerSave: Boolean,
        unmetered: Boolean,
        volatileForecast: Boolean
    ): Long = WeatherPolicy.computeCadenceIntervalMs(
        cadence, charging, batteryPct, powerSave, unmetered, volatileForecast
    )

    internal fun readEnvironment(context: Context): EnvironmentState {
        val b = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = (b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
        val batteryPct = if (level >= 0) (level * 100 / scale).coerceIn(0, 100) else -1
        val status = b?.getIntExtra(BatteryManager.EXTRA_STATUS, 0) ?: 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val powerSave = pm?.isPowerSaveMode == true
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val online = if (cm != null) {
            val net = cm.activeNetwork
            val caps = net?.let { cm.getNetworkCapabilities(it) }
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } else {
            true
        }
        val unmetered = cm != null && !cm.isActiveNetworkMetered
        return EnvironmentState(charging, batteryPct, powerSave, online, unmetered)
    }

    internal fun describePolicy(context: Context, prefs: SharedPreferences, cadence: String): String {
        val env = readEnvironment(context)
        val isVolatile = prefs.getBoolean("weatherVolatile", false)
        val ms = computeCadenceIntervalMs(cadence, env.charging, env.batteryPct, env.powerSave, env.unmetered, isVolatile)
        val mins = (ms / 60_000L).toInt()
        val freqLabel = when {
            mins % 60 == 0 -> "${mins / 60}h"
            mins > 60 -> "${mins / 60}h ${mins % 60}m"
            else -> "${mins}m"
        }
        return when (cadence) {
            "30m" -> "Updates every 30 min while active"
            "1h" -> "Updates every 1 hr while active"
            "3h" -> "Updates every 3 hrs (minimal network)"
            else -> when {
                !env.online -> "Adaptive · Offline (using cached forecast)"
                env.powerSave -> "Adaptive · 4h (Battery Saver on)"
                !env.charging && env.batteryPct in 0..19 -> "Adaptive · 4h on low battery"
                env.charging -> "Adaptive · $freqLabel when charging"
                else -> "Adaptive · $freqLabel on battery"
            }
        }
    }

    private fun parseSlotArrays(arr: JSONArray): Triple<LongArray, FloatArray, IntArray> {
        val n = arr.length()
        val times = LongArray(n)
        val temps = FloatArray(n)
        val codes = IntArray(n)
        for (i in 0 until n) {
            val obj = arr.optJSONObject(i) ?: continue
            times[i] = obj.optLong("t", 0L)
            val d = obj.optDouble("temp", Double.NaN)
            temps[i] = if (d.isFinite()) d.toFloat() else Float.NaN
            codes[i] = obj.optInt("code", 3)
        }
        return Triple(times, temps, codes)
    }

    internal fun resolvedReading(prefs: SharedPreferences, nowMs: Long = System.currentTimeMillis()): ResolvedReading? {
        val weatherTime = prefs.getLong("weatherTime", 0L)
        if (weatherTime <= 0L) return null
        val age = WeatherPolicy.effectiveAgeMs(
            nowMs,
            weatherTime,
            SystemClock.elapsedRealtime(),
            prefs.getLong("weatherElapsed", 0L)
        )
        if (age < 0L || age > WeatherPolicy.FORECAST_HORIZON_MS) return null
        val savedTemp = prefs.getFloat("temp", 0f)
        if (!savedTemp.isFinite()) return null
        val icon = prefs.getString("weatherIcon", "cloudy").orEmpty().ifBlank { "cloudy" }
        val code = prefs.getInt("weatherCode", 3)
        val fahrenheit = prefs.getBoolean("fahrenheit", false)
        val tz = TimeZone.getDefault()
        val locale = Locale.getDefault()
        val forecastRaw = prefs.getString("weatherForecast", null)
        val arr = if (!forecastRaw.isNullOrBlank()) runCatching { JSONArray(forecastRaw) }.getOrNull() else null
        val arrays = if (arr != null && arr.length() > 0) parseSlotArrays(arr) else null

        fun computeHint(curCode: Int, curTempC: Float): String {
            if (arrays != null) {
                return WeatherPolicy.summarizeForecast(
                    curCode, curTempC, arrays.first, arrays.second, arrays.third,
                    arr!!.length(), nowMs, fahrenheit, tz, locale
                ).shiftHint
            }
            return ""
        }

        if (age <= WeatherPolicy.LIVE_WINDOW_MS) {
            return ResolvedReading(savedTemp, icon, code, weatherTime, isForecastStep = false, shiftHint = computeHint(code, savedTemp))
        }
        if (arr != null) {
            var bestDiff = Long.MAX_VALUE
            var bestSlot: JSONObject? = null
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val slotMs = obj.optLong("t", 0L)
                val diff = abs(slotMs - nowMs)
                if (diff <= WeatherPolicy.LIVE_WINDOW_MS && diff < bestDiff) {
                    bestDiff = diff
                    bestSlot = obj
                }
            }
            if (bestSlot != null) {
                val rawIcon = if (bestSlot.isNull("icon")) "" else bestSlot.optString("icon", "")
                val stepIcon = if (rawIcon.isBlank() || rawIcon == "null") icon else rawIcon
                val rawStepTemp = bestSlot.optDouble("temp", savedTemp.toDouble())
                val stepTemp = if (rawStepTemp.isFinite()) rawStepTemp.toFloat() else savedTemp
                val stepCode = bestSlot.optInt("code", code)
                return ResolvedReading(
                    tempC = stepTemp,
                    iconKey = stepIcon,
                    code = stepCode,
                    updatedAtMs = bestSlot.optLong("t", weatherTime),
                    isForecastStep = true,
                    shiftHint = computeHint(stepCode, stepTemp)
                )
            }
        }
        if (age <= WeatherPolicy.CACHE_GRACE_MS) {
            return ResolvedReading(savedTemp, icon, code, weatherTime, isForecastStep = false, shiftHint = computeHint(code, savedTemp))
        }
        return null
    }

    private fun json(url: String): JSONObject {
        val conn = URL(url).openConnection() as HttpsURLConnection
        return try {
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            conn.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally {
            conn.disconnect()
        }
    }

    fun refresh(context: Context, manual: Boolean = false) {
        val p = context.prefs()
        val city = p.getString("city", "").orEmpty().trim()
        val coords = p.getString("weatherCoords", null)
        if (!p.getBoolean("weather", false) || (coords == null && city.isEmpty())) return
        val env = readEnvironment(context)
        if (!env.online) {
            if (manual) {
                val hasCached = resolvedReading(p) != null
                p.edit().putString(
                    "weatherIssue",
                    if (hasCached) "Offline. Showing cached forecast." else "Offline. Connect to load weather."
                ).apply()
            }
            return
        }
        val lastAttempt = p.getLong("attempt", 0L)
        val lastAttemptElapsed = p.getLong("attemptElapsed", 0L)
        val hasIssue = !p.getString("weatherIssue", null).isNullOrEmpty()
        val cadence = p.getString("weatherCadence", "adaptive") ?: "adaptive"
        val isVolatile = p.getBoolean("weatherVolatile", false)
        val cooldownMs = if (hasIssue) 20_000L else computeCadenceIntervalMs(
            cadence, env.charging, env.batteryPct, env.powerSave, env.unmetered, isVolatile
        )
        val attemptAge = WeatherPolicy.effectiveAgeMs(
            System.currentTimeMillis(),
            lastAttempt,
            SystemClock.elapsedRealtime(),
            lastAttemptElapsed
        )
        if (!manual && attemptAge in 0L until cooldownMs) return
        if (!busy.compareAndSet(false, true)) {
            if (manual) pendingManual.set(true)
            pendingRefresh.set(true)
            return
        }
        pendingRefresh.set(false)
        pendingManual.set(false)
        fun currentSource() = p.getBoolean("weather", false) && p.getString("weatherCoords", null) == coords && p.getString("city", "").orEmpty().trim() == city
        p.edit()
            .putLong("attempt", System.currentTimeMillis())
            .putLong("attemptElapsed", SystemClock.elapsedRealtime())
            .apply()
        val startedMs = SystemClock.uptimeMillis()
        mainHandler.post { refreshing = true }
        Thread {
            try {
                var resolvedArea: String? = null
                val position = coords ?: run {
                    val query = URLEncoder.encode(city, "UTF-8")
                    val place = json("https://geocoding-api.open-meteo.com/v1/search?count=1&name=$query").optJSONArray("results")?.optJSONObject(0)
                        ?: throw NoSuchElementException()
                    resolvedArea = listOfNotNull(
                        place.optString("name").takeIf { it.isNotBlank() && it != "null" },
                        place.optString("admin1").takeIf { it.isNotBlank() && it != "null" }
                    ).distinct().joinToString(", ")
                    "${place.getDouble("latitude")},${place.getDouble("longitude")}"
                }
                val (lat, lon) = position.split(',')
                val payload = json(
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code,is_day&hourly=temperature_2m,weather_code,is_day&forecast_hours=8&timeformat=unixtime"
                )
                val reading = payload.getJSONObject("current")
                val currentCode = reading.getInt("weather_code")
                val daylight = reading.getInt("is_day") == 1
                val icon = mapWmoIcon(currentCode, daylight)
                val rawCurrentTemp = reading.getDouble("temperature_2m")
                require(rawCurrentTemp.isFinite())
                val currentTemp = rawCurrentTemp.toFloat()
                val nowMs = System.currentTimeMillis()
                val forecastSlots = JSONArray()
                payload.optJSONObject("hourly")?.let { hourly ->
                    val times = hourly.optJSONArray("time")
                    val temps = hourly.optJSONArray("temperature_2m")
                    val codes = hourly.optJSONArray("weather_code")
                    val days = hourly.optJSONArray("is_day")
                    if (times != null && temps != null && codes != null) {
                        val n = minOf(times.length(), temps.length(), codes.length())
                        for (i in 0 until n) {
                            val tMs = times.optLong(i, 0L) * 1000L
                            if (tMs <= 0L) continue
                            val slotCode = codes.optInt(i, currentCode)
                            val fallbackDay = if (daylight) 1 else 0
                            val slotDay = (days?.optInt(i, fallbackDay) ?: fallbackDay) == 1
                            val slotTemp = temps.optDouble(i, currentTemp.toDouble())
                            val safeTemp = if (slotTemp.isFinite()) slotTemp else currentTemp.toDouble()
                            forecastSlots.put(JSONObject().apply {
                                put("t", tMs)
                                put("temp", safeTemp)
                                put("code", slotCode)
                                put("icon", mapWmoIcon(slotCode, slotDay))
                            })
                        }
                    }
                }
                val parsedArrays = parseSlotArrays(forecastSlots)
                val isF = p.getBoolean("fahrenheit", false)
                val summary = WeatherPolicy.summarizeForecast(
                    currentCode,
                    currentTemp,
                    parsedArrays.first,
                    parsedArrays.second,
                    parsedArrays.third,
                    forecastSlots.length(),
                    nowMs,
                    isF,
                    TimeZone.getDefault(),
                    Locale.getDefault()
                )
                if (currentSource()) p.edit()
                    .remove("weatherIssue")
                    .putFloat("temp", currentTemp)
                    .putString("weatherIcon", icon)
                    .putInt("weatherCode", currentCode)
                    .putLong("weatherTime", nowMs)
                    .putLong("weatherElapsed", SystemClock.elapsedRealtime())
                    .putString("weatherForecast", forecastSlots.toString())
                    .putBoolean("weatherVolatile", summary.isVolatile)
                    .putString("weatherShiftHint", summary.shiftHint)
                    .apply {
                        if (!resolvedArea.isNullOrBlank()) putString("weatherArea", resolvedArea)
                    }
                    .apply()
            } catch (error: Exception) {
                if (currentSource()) p.edit().putString(
                    "weatherIssue",
                    if (error is NoSuchElementException) "City not found. Try a nearby town."
                    else "Weather unavailable. Check your connection and retry."
                ).apply()
            } finally {
                val elapsed = SystemClock.uptimeMillis() - startedMs
                val remain = if (manual) (650L - elapsed).coerceAtLeast(0L) else 0L
                mainHandler.postDelayed({
                    refreshing = false
                    busy.set(false)
                    val queued = pendingRefresh.getAndSet(false)
                    val queuedManual = pendingManual.getAndSet(false)
                    if (!currentSource() || queued) refresh(context, manual = queuedManual)
                }, remain)
            }
        }.start()
    }
}
