package com.kushalarvindo.dinoscreener;

import java.util.Locale;

/** Debounced battery thermal guard with hysteresis to pause OLED clocks safely above limit. */
final class ThermalGuard {
    static final boolean DEFAULT_ENABLED = true;
    static final int DEFAULT_THRESHOLD_C = 45;
    static final int[] PRESET_THRESHOLDS_C = {40, 42, 45, 48};
    static final int HYSTERESIS_DECI_C = 40;
    static final long SUSTAINED_MS = 8_000L;
    static final int MISSING_TEMP_DECI_C = Integer.MIN_VALUE;

    private boolean cutoffActive;
    private long hotSinceMs = -1L;
    private int lastDeciC = -1;

    static int normalizeThresholdC(int valueC) {
        if (valueC < 40 || valueC > 55) return DEFAULT_THRESHOLD_C;
        return valueC;
    }

    static boolean isValidDeciC(int deciC) {
        return deciC > 0 && deciC <= 1200;
    }

    private static boolean isSubZeroCooldown(int deciC) {
        return deciC <= -2 && deciC >= -300;
    }

    static int toFahrenheitRounded(int tempC) {
        return (int) Math.round(tempC * 1.8 + 32.0);
    }

    static String formatPreset(int tempC, boolean fahrenheit) {
        int clamped = normalizeThresholdC(tempC);
        return fahrenheit ? (toFahrenheitRounded(clamped) + "°F") : (clamped + "°C");
    }

    static String formatReading(int deciC, boolean fahrenheit) {
        if (!isValidDeciC(deciC)) return "";
        double celsius = deciC / 10.0;
        if (fahrenheit) {
            return String.format(Locale.getDefault(), "%.1f°F", celsius * 1.8 + 32.0);
        }
        return String.format(Locale.getDefault(), "%.1f°C", celsius);
    }

    boolean isCutoffActive() {
        return cutoffActive;
    }

    int lastTempDeciC() {
        return lastDeciC;
    }

    long pendingHotSinceMs() {
        return hotSinceMs;
    }

    void reset() {
        cutoffActive = false;
        hotSinceMs = -1L;
    }

    void restoreCutoff(boolean active) {
        cutoffActive = active;
        hotSinceMs = -1L;
    }

    boolean observe(int rawDeciC, long nowMs, boolean enabled, int thresholdC) {
        if (!enabled) {
            reset();
            return false;
        }
        if (isSubZeroCooldown(rawDeciC)) {
            hotSinceMs = -1L;
            cutoffActive = false;
            return false;
        }
        if (!isValidDeciC(rawDeciC)) {
            return cutoffActive;
        }
        lastDeciC = rawDeciC;
        int tripDeciC = normalizeThresholdC(thresholdC) * 10;
        int resumeDeciC = tripDeciC - HYSTERESIS_DECI_C;

        if (cutoffActive) {
            if (rawDeciC <= resumeDeciC) {
                cutoffActive = false;
                hotSinceMs = -1L;
            }
            return cutoffActive;
        }

        if (rawDeciC >= tripDeciC) {
            if (rawDeciC >= tripDeciC + 15) {
                cutoffActive = true;
                return true;
            }
            if (hotSinceMs < 0L) {
                hotSinceMs = nowMs;
            }
            if (nowMs - hotSinceMs >= SUSTAINED_MS) {
                cutoffActive = true;
            }
        } else {
            hotSinceMs = -1L;
        }
        return cutoffActive;
    }
}
