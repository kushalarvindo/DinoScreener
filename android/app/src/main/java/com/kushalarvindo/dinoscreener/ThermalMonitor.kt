package com.kushalarvindo.dinoscreener

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

internal fun SharedPreferences.overheatProtectionEnabled(): Boolean =
    getBoolean("overheatProtection", ThermalGuard.DEFAULT_ENABLED)

internal fun SharedPreferences.overheatThresholdC(): Int =
    ThermalGuard.normalizeThresholdC(getInt("overheatTempC", ThermalGuard.DEFAULT_THRESHOLD_C))

/** Passive battery thermal monitor shared by Desk and ChargingClock. */
internal class ThermalMonitor(
    private val context: Context,
    private val onStateChanged: (cutoffActive: Boolean, deciC: Int, reentry: Boolean) -> Unit
) {
    private val prefs = context.prefs()
    private val handler = Handler(Looper.getMainLooper())
    private val guard = ThermalGuard()
    private var started = false
    private var receiverRegistered = false
    private var recheckPending = false
    private var reenteredWhileLocked = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val raw = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: readBatteryTempDeciC(context)
            processReading(raw)
        }
    }

    private val recheck = Runnable {
        recheckPending = false
        if (!started) return@Runnable
        processReading(readBatteryTempDeciC(context))
    }

    fun initialLockoutActive(): Boolean {
        val enabled = prefs.overheatProtectionEnabled()
        val limitC = prefs.overheatThresholdC()
        if (!enabled) {
            clearLockout(context)
            return false
        }
        val currentDeciC = readBatteryTempDeciC(context)
        if (currentDeciC in -300..-2) {
            clearLockout(context)
            return false
        }
        if (!ThermalGuard.isValidDeciC(currentDeciC)) return false
        val resumeDeciC = limitC * 10 - ThermalGuard.HYSTERESIS_DECI_C
        if (currentDeciC <= resumeDeciC) {
            clearLockout(context)
            return false
        }
        val fresh = isLockoutFresh(context)
        if (!fresh) clearLockout(context)
        return fresh
    }

    fun start() {
        if (started) return
        started = true
        val lockedOnEntry = initialLockoutActive()
        reenteredWhileLocked = lockedOnEntry
        guard.restoreCutoff(lockedOnEntry)
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
        receiverRegistered = true
        val raw = sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: readBatteryTempDeciC(context)
        processReading(raw, notifyChange = lockedOnEntry)
        if (!guard.isCutoffActive()) reenteredWhileLocked = false
    }

    fun stop() {
        started = false
        reenteredWhileLocked = false
        cancelRecheck()
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
    }

    private fun cancelRecheck() {
        if (recheckPending) {
            handler.removeCallbacks(recheck)
            recheckPending = false
        }
    }

    private fun scheduleRecheck() {
        if (recheckPending) return
        recheckPending = true
        handler.postDelayed(recheck, ThermalGuard.SUSTAINED_MS + 250L)
    }

    private fun processReading(rawDeciC: Int, notifyChange: Boolean = false) {
        if (!started) return
        val enabled = prefs.overheatProtectionEnabled()
        val limitC = prefs.overheatThresholdC()
        val wasCutoff = guard.isCutoffActive()
        val isCutoff = guard.observe(rawDeciC, SystemClock.uptimeMillis(), enabled, limitC)
        if (isCutoff) {
            cancelRecheck()
            if (!wasCutoff) {
                markLockout(context, rawDeciC)
            } else if (ThermalGuard.isValidDeciC(rawDeciC)) {
                val meta = context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
                val prevTemp = meta.getInt(KEY_CUTOFF_DECI_C, -1)
                if (rawDeciC > prevTemp) meta.edit().putInt(KEY_CUTOFF_DECI_C, rawDeciC).apply()
            }
        } else {
            reenteredWhileLocked = false
            if (wasCutoff) clearLockout(context)
            if (enabled && guard.pendingHotSinceMs() >= 0L) scheduleRecheck()
            else cancelRecheck()
        }
        if (notifyChange || isCutoff != wasCutoff) {
            onStateChanged(isCutoff, guard.lastTempDeciC(), reenteredWhileLocked)
        }
    }

    companion object {
        private const val META_PREFS = "dinoscreener_meta"
        private const val KEY_LOCKOUT = "thermalLockout"
        private const val KEY_CUTOFF_AT = "thermalCutoffAtMs"
        private const val KEY_CUTOFF_ELAPSED = "thermalCutoffElapsedMs"
        private const val KEY_CUTOFF_DECI_C = "thermalCutoffDeciC"
        private const val LOCKOUT_MAX_AGE_MS = 7_200_000L
        private const val CHANNEL_ID = "dinoscreener_protection"
        private const val NOTIF_ID = 4111

        fun readBatteryTempDeciC(context: Context): Int {
            val intent = runCatching {
                context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            return intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, ThermalGuard.MISSING_TEMP_DECI_C)
                ?: ThermalGuard.MISSING_TEMP_DECI_C
        }

        private fun isLockoutFresh(context: Context): Boolean {
            val meta = context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            if (!meta.getBoolean(KEY_LOCKOUT, false)) return false
            val savedElapsed = meta.getLong(KEY_CUTOFF_ELAPSED, 0L)
            val nowElapsed = SystemClock.elapsedRealtime()
            if (savedElapsed > 0L && nowElapsed >= savedElapsed) {
                return (nowElapsed - savedElapsed) <= LOCKOUT_MAX_AGE_MS
            }
            val age = System.currentTimeMillis() - meta.getLong(KEY_CUTOFF_AT, 0L)
            return age in 0L..LOCKOUT_MAX_AGE_MS
        }

        fun markLockout(context: Context, deciC: Int) {
            val meta = context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            val edit = meta.edit()
                .putBoolean(KEY_LOCKOUT, true)
                .putLong(KEY_CUTOFF_AT, System.currentTimeMillis())
                .putLong(KEY_CUTOFF_ELAPSED, SystemClock.elapsedRealtime())
            if (ThermalGuard.isValidDeciC(deciC)) edit.putInt(KEY_CUTOFF_DECI_C, deciC)
            edit.apply()
        }

        fun clearLockout(context: Context) {
            val meta = context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            if (meta.getBoolean(KEY_LOCKOUT, false) || meta.contains(KEY_CUTOFF_ELAPSED)) {
                meta.edit()
                    .putBoolean(KEY_LOCKOUT, false)
                    .remove(KEY_CUTOFF_ELAPSED)
                    .apply()
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            runCatching { nm?.cancel(NOTIF_ID) }
        }

        fun notifyPaused(context: Context, deciC: Int) {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Overheat protection", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Silent notice when DinoScreener pauses to protect OLED display"
                        enableVibration(false)
                        vibrationPattern = longArrayOf(0L)
                        setSound(null, null)
                        enableLights(false)
                    }
                )
            }
            val p = context.prefs()
            val isF = p.getBoolean("fahrenheit", false)
            val limit = ThermalGuard.formatPreset(p.overheatThresholdC(), isF)
            val reading = ThermalGuard.formatReading(deciC, isF)
            val shownTemp = reading.ifEmpty { limit }
            val body = "Hit $shownTemp ✧ Resting your screen for a bit."
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val tap = PendingIntent.getActivity(
                context,
                NOTIF_ID,
                Intent(context, Home::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                flags
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_brightness_high_duotone)
                .setContentTitle("Paused to cool down! (っ °Д °;)っ")
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setVibrate(longArrayOf(0L))
                .setContentIntent(tap)
                .build()
            nm.notify(NOTIF_ID, notif)
        }
    }
}
