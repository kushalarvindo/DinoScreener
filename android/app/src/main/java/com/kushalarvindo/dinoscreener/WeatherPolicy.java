package com.kushalarvindo.dinoscreener;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Pure weather icon mapping, adaptive cadence, cache windows, and unit-aware forecast hints. */
final class WeatherPolicy {
    private WeatherPolicy() {}

    static final long LIVE_WINDOW_MS = 3_600_000L;
    static final long CACHE_GRACE_MS = 14_400_000L;
    static final long FORECAST_HORIZON_MS = 21_600_000L;
    static final long FUTURE_HINT_MIN_OFFSET_MS = 600_000L;
    static final long FUTURE_HINT_MAX_OFFSET_MS = 14_400_000L;

    static String mapWmoIcon(int code, boolean daylight) {
        if (code <= 2) {
            if (code < 0) return "cloudy";
            String[] choices = daylight
                    ? new String[]{"sunny", "mostly_sunny", "partly_cloudy"}
                    : new String[]{"clear", "mostly_clear", "partly_clear"};
            return choices[code];
        }
        if (code == 45 || code == 48) return "dust";
        if (code == 56 || code == 57 || code == 66 || code == 67) return "sleet_hail";
        if (code >= 51 && code <= 55) return "drizzle";
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return "snow_showers";
        if ((code >= 61 && code <= 65) || (code >= 80 && code <= 82)) return "showers";
        if (code >= 95 && code <= 99) return "strong_tstorms";
        return "cloudy";
    }

    static String describeWmoCode(int code) {
        switch (code) {
            case 0: return "Clear";
            case 1: return "Mainly clear";
            case 2: return "Partly cloudy";
            case 3: return "Overcast";
            case 45:
            case 48: return "Foggy";
            case 51: return "Light drizzle";
            case 53: return "Drizzle";
            case 55: return "Heavy drizzle";
            case 56:
            case 57: return "Freezing drizzle";
            case 61: return "Slight rain";
            case 63: return "Rain";
            case 65: return "Heavy rain";
            case 66:
            case 67: return "Freezing rain";
            case 71: return "Light snow";
            case 73: return "Snow";
            case 75: return "Heavy snow";
            case 77: return "Snow grains";
            case 80: return "Slight showers";
            case 81: return "Showers";
            case 82: return "Heavy showers";
            case 85:
            case 86: return "Snow showers";
            case 95: return "Thunderstorm";
            case 96:
            case 99: return "Storm & hail";
            default: return "Cloudy";
        }
    }

    static int weatherCategory(int code) {
        if (code == 0 || code == 1 || code == 2) return 0; // Clear / partly
        if (code == 3 || code == 45 || code == 48) return 1; // Cloudy / fog
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return 3; // Snow
        if (code >= 95 && code <= 99) return 4; // Storm
        return 2; // Rain / drizzle / showers / sleet
    }

    static long computeCadenceIntervalMs(
            String cadence,
            boolean charging,
            int batteryPct,
            boolean powerSave,
            boolean unmetered,
            boolean volatileForecast
    ) {
        if ("30m".equals(cadence)) return 1_800_000L;
        if ("1h".equals(cadence)) return 3_600_000L;
        if ("3h".equals(cadence)) return 10_800_000L;
        if (powerSave || (!charging && batteryPct >= 0 && batteryPct <= 19)) return 14_400_000L;
        if (charging) {
            if (batteryPct >= 0 && batteryPct <= 19) return 3_600_000L;
            if (volatileForecast || unmetered || batteryPct < 0 || batteryPct >= 50) return 1_800_000L;
            return 2_700_000L;
        }
        if (volatileForecast) return 2_700_000L;
        if ((batteryPct >= 20 && batteryPct <= 44) || !unmetered) return 7_200_000L;
        return 5_400_000L;
    }

    static final class ForecastSummary {
        final boolean isVolatile;
        final String shiftHint;

        ForecastSummary(boolean isVolatile, String shiftHint) {
            this.isVolatile = isVolatile;
            this.shiftHint = shiftHint;
        }
    }

    static String formatSlotTime(long epochMs, TimeZone tz, Locale locale) {
        Calendar cal = Calendar.getInstance(tz, locale);
        cal.setTimeInMillis(epochMs);
        String pattern = cal.get(Calendar.MINUTE) == 0 ? "h a" : "h:mm a";
        SimpleDateFormat fmt = new SimpleDateFormat(pattern, locale);
        fmt.setTimeZone(tz);
        return fmt.format(new Date(epochMs));
    }

    static ForecastSummary summarizeForecast(
            int currentCode,
            float currentTempC,
            long[] slotTimesMs,
            float[] slotTempsC,
            int[] slotCodes,
            int count,
            long nowMs,
            boolean fahrenheit,
            TimeZone tz,
            Locale locale
    ) {
        int curCat = weatherCategory(currentCode);
        float maxTempDeltaC = 0f;
        int deltaTempSign = 0;
        String shiftLabel = "";
        int n = Math.min(count, Math.min(slotTimesMs.length, Math.min(slotTempsC.length, slotCodes.length)));
        for (int i = 0; i < n; i++) {
            long t = slotTimesMs[i];
            if (t <= nowMs + FUTURE_HINT_MIN_OFFSET_MS || t > nowMs + FUTURE_HINT_MAX_OFFSET_MS) continue;
            float temp = slotTempsC[i];
            if (!Float.isNaN(temp) && !Float.isInfinite(temp) && !Float.isNaN(currentTempC)) {
                float dTemp = temp - currentTempC;
                if (Math.abs(dTemp) > maxTempDeltaC) {
                    maxTempDeltaC = Math.abs(dTemp);
                    deltaTempSign = dTemp >= 0f ? 1 : -1;
                }
            }
            if (shiftLabel.isEmpty()) {
                int nextCat = weatherCategory(slotCodes[i]);
                if (nextCat != curCat) {
                    String timeStr = formatSlotTime(t, tz, locale);
                    if (nextCat == 4) shiftLabel = "Storms ~" + timeStr;
                    else if (nextCat == 3) shiftLabel = "Snow ~" + timeStr;
                    else if (nextCat == 2 && curCat < 2) shiftLabel = "Rain ~" + timeStr;
                    else if (nextCat <= 1 && curCat >= 2) shiftLabel = "Clearing ~" + timeStr;
                }
            }
        }
        boolean tempVolatile = maxTempDeltaC >= 2.5f;
        String hint = "";
        if (!shiftLabel.isEmpty()) {
            hint = shiftLabel;
        } else if (maxTempDeltaC >= 3.0f) {
            float displayDelta = fahrenheit ? (maxTempDeltaC * 1.8f) : maxTempDeltaC;
            hint = (deltaTempSign > 0 ? "+" : "-") + Math.round(displayDelta) + "° next 3h";
        }
        return new ForecastSummary(!shiftLabel.isEmpty() || tempVolatile, hint);
    }

    /**
     * Resolves reading age defensively against backward NTP/wall-clock skew.
     * Falls back to monotonic elapsed age when on the same boot.
     */
    static long effectiveAgeMs(
            long wallNowMs,
            long savedWallMs,
            long elapsedNowMs,
            long savedElapsedMs
    ) {
        if (savedWallMs <= 0L) return Long.MAX_VALUE;
        long wallAge = wallNowMs - savedWallMs;
        if (wallAge >= 0L) return wallAge;
        if (savedElapsedMs > 0L && elapsedNowMs >= savedElapsedMs) {
            return elapsedNowMs - savedElapsedMs;
        }
        if (wallAge >= -300_000L) return 0L;
        return -1L;
    }
}
