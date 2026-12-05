package com.kushalarvindo.dinoscreener;

import java.util.Calendar;
import java.util.TimeZone;

/** Pure geometry, angle, and local-clock helpers shared across ClockFace, Desk, and host tests. */
final class ClockLayoutMath {
    private ClockLayoutMath() {}

    static float shortestAngleDeltaDeg(float targetDeg, float currentDeg) {
        float raw = (targetDeg - currentDeg) % 360f;
        return ((raw + 540f) % 360f) - 180f;
    }

    static boolean isNaturalPortrait(int surfaceRotation, float width, float height) {
        boolean rot0Or180 = surfaceRotation == 0 || surfaceRotation == 2;
        return rot0Or180 ? (width <= height) : (height <= width);
    }

    static int computeDreamRotationTarget(
            int displayPosture,
            boolean autoRotate,
            boolean wantLandscape,
            int lastSensorPosture,
            boolean naturalPortrait
    ) {
        int desiredPosture;
        if (autoRotate) {
            desiredPosture = lastSensorPosture >= 0 ? lastSensorPosture : displayPosture;
        } else if (naturalPortrait) {
            if (wantLandscape) {
                if (displayPosture == 90 || displayPosture == 270) {
                    desiredPosture = displayPosture;
                } else {
                    desiredPosture = lastSensorPosture == 90 ? 90 : 270;
                }
            } else {
                desiredPosture = 0;
            }
        } else {
            boolean currentlyLandscape = displayPosture == 0 || displayPosture == 180;
            if (wantLandscape == currentlyLandscape) {
                desiredPosture = displayPosture;
            } else if (wantLandscape) {
                desiredPosture = lastSensorPosture == 180 ? 180 : 0;
            } else {
                desiredPosture = lastSensorPosture == 90 ? 90 : 270;
            }
        }
        return ((displayPosture - desiredPosture + 540) % 360) - 180;
    }

    static long localHourBucket(long epochMs, TimeZone tz) {
        Calendar cal = Calendar.getInstance(tz);
        cal.setTimeInMillis(epochMs);
        int year = cal.get(Calendar.YEAR);
        int dayOfYear = cal.get(Calendar.DAY_OF_YEAR);
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        return (year * 1000L + dayOfYear) * 24L + hour;
    }

    /**
     * Computes Flip Portrait geometry `[cw, ch, cardY, dateY, npY]` with guaranteed
     * non-overlapping card, date caption, and 2-line Now Playing clearance above footerY.
     */
    static float[] flipPortraitLayout(float w, float h, float scale, float footerY, float npEase, boolean nowPlayingEnabled) {
        float dateSize = w * 0.038f;
        float npSize = w * 0.034f;
        float rawCw = Math.min(Math.min(w * 0.44f, h * 0.64f) * scale, w * 0.46f);
        float rawCh = rawCw * 1.15f;
        float npReserve = (nowPlayingEnabled && npEase > 0.01f) ? (npSize * 3.85f * npEase) : (nowPlayingEnabled ? 0f : 0f);
        float dateClearance = dateSize * 1.65f + Math.max(dateSize * 0.85f, w * 0.032f);
        float topMargin = h * 0.04f;
        float maxSpanH = Math.max(1f, footerY - topMargin - dateClearance - npReserve);
        float ch = Math.min(rawCh, maxSpanH * 0.92f);
        float cw = ch / 1.15f;

        float npY = footerY - npSize * 1.25f + (1f - npEase) * w * 0.04f;
        float maxCardBot = footerY - dateClearance - npReserve;
        float cardY = Math.min(h / 2f, maxCardBot - ch / 2f);
        cardY = Math.max(cardY, topMargin + ch / 2f);
        float cardBot = cardY + ch / 2f;

        float dateMinY = cardBot + Math.max(dateSize * 0.95f, w * 0.036f) + dateSize * 0.55f;
        float dateMaxY = footerY - npReserve - dateSize * 0.65f;
        float dateY = dateMinY <= dateMaxY
                ? Math.min(dateMaxY, Math.max(dateMinY, cardBot + w * 0.085f))
                : (cardBot + footerY) * 0.5f;

        return new float[]{cw, ch, cardY, dateY, npY};
    }

    /**
     * Computes safe Rotary Clock metrics `[u, cx, cy, infoY, npY]` across portrait,
     * square, foldable, and widescreen displays without throwing on coerce bounds.
     */
    static float[] rotaryLayout(
            float w,
            float h,
            float scale,
            float footerInset,
            float footerY,
            float npEase,
            boolean nowPlayingEnabled
    ) {
        boolean wide = w > h;
        if (wide) {
            float u = Math.min(w / 2.25f, h) * scale;
            float cx = w * 0.13f;
            float cy = h * 0.5f;
            float infoY = h * (0.50f - 0.118f * npEase);
            float npSize = u * 0.032f;
            float npY = Math.min(h * 0.854f, h - Math.max(npSize * 2.4f, h * 0.09f)) + (1f - npEase) * u * 0.04f;
            return new float[]{u, cx, cy, infoY, npY};
        }

        float rawU = Math.min(w * 0.86f, h * 0.45f) * scale;
        // Horizontal guard: pill right = 0.5w + 0.50u; with 1.8% drift must fit inside w.
        float maxPortraitW = w * 0.92f;
        // Vertical budget: top tick (0.665u) + bot ticks (0.686u) + gap + info stack + optional 2-line NP.
        float topPad = h * 0.025f;
        float availH = Math.max(1f, footerY - topPad);
        float verticalCoeff = nowPlayingEnabled ? 1.94f : 1.72f;
        float maxPortraitH = availH / verticalCoeff;
        float u = Math.min(rawU, Math.min(maxPortraitW, maxPortraitH));

        float cx = w * 0.5f - u * 0.22f;
        float cyPreferred = (h - footerInset) * 0.37f;
        float cyMin = topPad + u * 0.675f;
        float dateGap = u * 0.082f;
        float statusGap = u * 0.108f;
        float npReserve = nowPlayingEnabled ? u * 0.255f : u * 0.03f;
        float cyMax = Math.max(cyMin, footerY - statusGap - npReserve - dateGap - u * 0.80f);
        float cy = Math.max(cyMin, Math.min(cyPreferred, cyMax));

        float dialClearY = cy + u * 0.82f;
        float maxRestY = Math.max(dialClearY, footerY - statusGap - u * 0.03f);
        float restY = Math.max(dialClearY, Math.min(h * 0.79f, maxRestY));

        float minPlayingY = cy + u * 0.82f;
        float maxPlayingY = Math.max(minPlayingY, footerY - statusGap - npReserve);
        float playingY = Math.max(minPlayingY, Math.min(h * 0.653f, maxPlayingY));

        float infoY = restY + (playingY - restY) * npEase;
        float npY = Math.max(infoY + statusGap + u * 0.21f, footerY - u * 0.045f) + (1f - npEase) * u * 0.05f;
        return new float[]{u, cx, cy, infoY, npY};
    }
}
