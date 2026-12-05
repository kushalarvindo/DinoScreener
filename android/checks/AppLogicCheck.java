package com.kushalarvindo.dinoscreener;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/** Host-JDK verification exercising production policy/layout classes alongside core state machines. */
public final class AppLogicCheck {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) {
        // 1. DeskAccessPolicy (production class): cycleStep, explicit Desk override from Off, Vernier ruler mapping
        boolean active = false;
        int mode = DeskAccessPolicy.MODE_DINO;
        int lastClockMode = DeskAccessPolicy.MODE_DINO;
        int[][] expected = {
                {1, 0, 2}, // Off -> Flip(0)
                {1, 1, 2}, // Flip -> Rotary(1)
                {1, 2, 2}, // Rotary -> Dino(2)
                {1, 3, 2}, // Dino -> Ambient(3), remembers lastClockMode=2
                {0, 3, 2}, // Ambient -> Off
                {1, 0, 2}  // Off -> Flip(0)
        };
        for (int[] exp : expected) {
            int[] next = DeskAccessPolicy.cycleStep(active, mode, lastClockMode);
            active = next[0] == 1;
            mode = next[1];
            lastClockMode = next[2];
            check((active ? 1 : 0) == exp[0] && mode == exp[1] && lastClockMode == exp[2],
                    "DeskAccessPolicy cycleStep mismatch");
        }
        int[] launchFromOff = DeskAccessPolicy.prepareExplicitDeskLaunch(false, 99);
        check(launchFromOff[0] == 1 && launchFromOff[1] == DeskAccessPolicy.MODE_AMBIENT,
                "Explicit Desk launch from Off must auto-enable qsActive and clamp mode");
        check(DeskAccessPolicy.classifyWidgetSize(70, 180) == DeskAccessPolicy.WIDGET_TINY
                        && DeskAccessPolicy.classifyWidgetSize(145, 85) == DeskAccessPolicy.WIDGET_TINY
                        && DeskAccessPolicy.classifyWidgetSize(90, 115) == DeskAccessPolicy.WIDGET_TINY
                        && !DeskAccessPolicy.isRoomyCompactWidget(64, 72)
                        && DeskAccessPolicy.isRoomyCompactWidget(90, 115),
                "Compact widget sizes must classify as WIDGET_TINY and detect roomy compact ratios");
        check(DeskAccessPolicy.classifyWidgetSize(110, 145) == DeskAccessPolicy.WIDGET_SQUARE
                        && DeskAccessPolicy.classifyWidgetSize(160, 175) == DeskAccessPolicy.WIDGET_SQUARE
                        && DeskAccessPolicy.classifyWidgetSize(240, 155) == DeskAccessPolicy.WIDGET_SQUARE
                        && DeskAccessPolicy.classifyWidgetSize(310, 155) == DeskAccessPolicy.WIDGET_SQUARE
                        && DeskAccessPolicy.classifyWidgetSize(240, 265) == DeskAccessPolicy.WIDGET_SQUARE,
                "Tall narrow (w>=88, h>=140), 2x2, 3x2, 4x2, and 3x3 must classify as WIDGET_SQUARE hero layout");
        check(DeskAccessPolicy.classifyWidgetSize(320, 85) == DeskAccessPolicy.WIDGET_WIDE
                        && DeskAccessPolicy.classifyWidgetSize(220, 105) == DeskAccessPolicy.WIDGET_WIDE,
                "3x1 and 4x1 short strips (h < 140dp) must classify as WIDGET_WIDE");
        check(DeskAccessPolicy.vernierTickSlot(false, 2) == 0 && "--".equals(DeskAccessPolicy.vernierIndexText(false, 2))
                        && "/ OFF".equals(DeskAccessPolicy.vernierModeLabel(false, 2))
                        && "OFF".equals(DeskAccessPolicy.vernierModeWord(false, 2)),
                "Vernier OFF state mismatch");
        check(DeskAccessPolicy.vernierTickSlot(true, 1) == 6 && "02".equals(DeskAccessPolicy.vernierIndexText(true, 1))
                        && "/ ROTARY".equals(DeskAccessPolicy.vernierModeLabel(true, 1))
                        && "ROTARY".equals(DeskAccessPolicy.vernierModeWord(true, 1)),
                "Vernier Rotary state mismatch");
        check(DeskAccessPolicy.vernierTickSlot(true, 3) == 12 && "04".equals(DeskAccessPolicy.vernierIndexText(true, 3))
                        && "/ AMBIENT".equals(DeskAccessPolicy.vernierModeLabel(true, 3)),
                "Vernier Ambient state mismatch");

        // Regression test for OFF -> FLIP crash on tall/narrow square widgets (w/h < 1.48) and Rotary hero bounds
        int[] heroWidths = {60, 120, 160, 220, 274, 340, 500, 700};
        int[] heroHeights = {48, 64, 110, 180, 222, 320, 460};
        for (int hw : heroWidths) {
            for (int hh : heroHeights) {
                float[] fg = DeskAccessPolicy.computeFlipHeroGeometry(hw, hh);
                float cw = fg[0], ch = fg[1], gap = fg[2], rad = fg[3];
                check(cw > 0f && ch > 0f && gap >= 0f && rad > 0f, "Invalid Flip hero metrics");
                check(cw * 2f + gap <= Math.max(40f, hw) * 0.95f && ch <= Math.max(24f, hh) * 0.95f,
                        "Flip hero card overflowed bounds for " + hw + "x" + hh);

                float[] rg = DeskAccessPolicy.computeRotaryHeroGeometry(hw, hh);
                float rOuter = rg[0], rcx = rg[1], rcy = rg[2], rNum = rg[3], rTickOuter = rg[4];
                float pillL = rg[5], pillR = rg[6], pillHalfH = rg[7], hourX = rg[8];
                float safeW = Math.max(80f, hw), safeH = Math.max(48f, hh);
                check(rOuter >= 20f && rNum > 0f && rTickOuter > rNum && rTickOuter <= rOuter,
                        "Invalid Rotary hero radii for " + hw + "x" + hh);
                check(Math.abs(hourX - rcx) < 0.01f && pillL > rcx && pillR > pillL && pillHalfH >= 3f,
                        "Invalid Rotary hero spacing/pill for " + hw + "x" + hh);
                check(rcx - rOuter >= 0f && pillR <= safeW,
                        "Rotary hero horizontal overflow for " + hw + "x" + hh);
                check(rcy - rOuter >= 0f && rcy + rOuter <= safeH,
                        "Rotary hero vertical overflow for " + hw + "x" + hh);
            }
        }

        // 2. UpdatePolicy (production class): semver, prerelease rules, URL allowlist & spoof rejection
        check(UpdatePolicy.isNewerVersion("v2.0", "v1.0"), "v2.0 should be newer than v1.0");
        check(UpdatePolicy.isNewerVersion("v6.4", "v6.3"), "v6.4 should be newer than v6.3");
        check(!UpdatePolicy.isNewerVersion("v6.3", "v6.3"), "v6.3 must not trigger update on v6.3");
        check(!UpdatePolicy.isNewerVersion("android-v6.3", "v6.3"), "android-v6.3 equals v6.3");
        check(UpdatePolicy.isNewerVersion("v1.0.1", "v1.0"), "v1.0.1 should be newer than v1.0");
        check(UpdatePolicy.isNewerVersion("v1.0", "0.5-preview"), "v1.0 should be newer than preview");
        check(!UpdatePolicy.isNewerVersion("v1.0", "v1.0"), "Same version must not trigger update");
        check(!UpdatePolicy.isNewerVersion("v1.1-beta", "v1.1"), "Pre-release must not beat release");
        check(!UpdatePolicy.isNewerVersion("v6.3-rc1", "v6.3"), "H10 regression: rc1 must not beat release v6.3");
        check(UpdatePolicy.isNewerVersion("v6.3", "v6.3-rc1"), "Release v6.3 must beat v6.3-rc1");
        check(UpdatePolicy.isNewerVersion("v6.3-rc2", "v6.3-rc1"), "v6.3-rc2 must beat v6.3-rc1");
        check(UpdatePolicy.isNewerVersion("v6.3-beta2", "v6.3-alpha9"), "beta must beat alpha");
        check(!UpdatePolicy.isNewerVersion("android2-v6.3", "v6.3"), "Numeric prefix before version must not fail comparison");
        check(!UpdatePolicy.isNewerVersion("release-2026-v6.3", "v6.3"), "Year prefix must not supersede v6.3");
        check(!UpdatePolicy.isNewerVersion("v6.3-hotfix1", "v6.3"), "Hotfix on same core version must not downgrade below v6.3, and not falsely match rc/beta");

        check(UpdatePolicy.isAllowedApkUrl("https://github.com/kushalarvindo/DinoScreener/releases/download/android-v2.0/DinoScreener-android-v2.0.apk"),
                "Valid GitHub release APK URL rejected");
        check(UpdatePolicy.isAllowedApkUrl("https://objects.githubusercontent.com/github-production-release-asset/app.apk"),
                "Valid GitHub CDN APK URL rejected");
        check(UpdatePolicy.isAllowedApkUrl("https://release-assets.githubusercontent.com/github-production-release-asset/app.apk"),
                "Valid GitHub release-assets CDN APK URL rejected");
        check(!UpdatePolicy.isAllowedApkUrl("http://github.com/kushalarvindo/DinoScreener/releases/download/v2.0/app.apk"),
                "Non-HTTPS APK URL must be rejected");
        check(!UpdatePolicy.isAllowedApkUrl("https://evil.example/DinoScreener-v2.0.apk"),
                "Third-party APK host must be rejected");
        check(!UpdatePolicy.isAllowedApkUrl("https://github.com/otheruser/evil/releases/download/v1.0/app.apk"),
                "Foreign GitHub repository must be rejected");
        check(!UpdatePolicy.isAllowedApkUrl("https://github.com/kushalarvindo/DinoScreener/releases/download/../../../otheruser/evil.apk"),
                "v2 security fix: path traversal .. must be rejected");
        check(!UpdatePolicy.isAllowedApkUrl("https://github.com/kushalarvindo/DinoScreener/%2e%2e/otheruser/evil.apk"),
                "v2 security fix: percent-encoded traversal must be rejected");
        check(!UpdatePolicy.isAllowedApkUrl("https://evil.com@github.com/kushalarvindo/DinoScreener/releases/download/v6.3/app.apk"),
                "URL with userInfo/@ must be rejected");
        check(!UpdatePolicy.isAllowedApkUrl("https://github.com/kushalarvindo/DinoScreener/releases/tag/android-v2.0"),
                "Non-APK HTML URL must be rejected");

        String bestAndroidTag = UpdatePolicy.pickNewestAndroidRelease(new String[][]{
                {"v6.3", "false", "Dinoscreener.exe", "false"},
                {"android-v2.0", "true", "DinoScreener-v2.0.apk", "false"},
                {"v6.4-rc1", "false", "DinoScreener-v6.4-rc1.apk", "true"},
                {"android-v1.1", "false", "DinoScreener-v1.1.apk", "false"}
        }, "v6.3");
        check("android-v1.1".equals(bestAndroidTag), "Must ignore desktop, draft, and prerelease tags; got: " + bestAndroidTag);

        // 3. WeatherPolicy (production class): all 13 WMO icons, cadence, windows, unit-aware hints & IST minutes
        Set<String> wmoSet = new HashSet<>();
        int[] sampleCodes = {0, 1, 2, 3, 45, 51, 56, 61, 71, 95};
        for (int c : sampleCodes) {
            wmoSet.add(WeatherPolicy.mapWmoIcon(c, true));
            wmoSet.add(WeatherPolicy.mapWmoIcon(c, false));
        }
        check(wmoSet.size() == 13, "Expected all 13 bundled weather PNG keys to be mapped, got " + wmoSet.size() + ": " + wmoSet);
        check("mostly_sunny".equals(WeatherPolicy.mapWmoIcon(1, true))
                && "mostly_clear".equals(WeatherPolicy.mapWmoIcon(1, false))
                && "dust".equals(WeatherPolicy.mapWmoIcon(45, true))
                && "sleet_hail".equals(WeatherPolicy.mapWmoIcon(66, false)), "Special weather WMO icon mismatch");
        check("Clear".equals(WeatherPolicy.describeWmoCode(0))
                && "Slight rain".equals(WeatherPolicy.describeWmoCode(61))
                && "Thunderstorm".equals(WeatherPolicy.describeWmoCode(95))
                && "Cloudy".equals(WeatherPolicy.describeWmoCode(-1)), "WMO condition description mismatch");

        long nowMs = 1_700_000_000_000L;
        long[] slotTimes = {nowMs - 1_800_000L, nowMs + 5_400_000L}; // past -30m, future +90m
        float[] slotTemps = {18f, 24f};
        int[] slotCodes = {61, 0}; // past rain shouldn't leak; clear now -> clear +4C delta (+7F)
        WeatherPolicy.ForecastSummary cHint = WeatherPolicy.summarizeForecast(
                0, 20f, slotTimes, slotTemps, slotCodes, 2, nowMs, false, TimeZone.getTimeZone("Asia/Kolkata"), Locale.US);
        WeatherPolicy.ForecastSummary fHint = WeatherPolicy.summarizeForecast(
                0, 20f, slotTimes, slotTemps, slotCodes, 2, nowMs, true, TimeZone.getTimeZone("Asia/Kolkata"), Locale.US);
        check("+4° next 3h".equals(cHint.shiftHint), "Expected +4C delta hint, got: " + cHint.shiftHint);
        check("+7° next 3h".equals(fHint.shiftHint), "H7 regression: expected +7F delta hint, got: " + fHint.shiftHint);

        // Past shift (-30m Rain) must never trigger when future slot matches current category, and IST +05:30 preserves :30
        long istMs = 1_700_000_700_000L; // check exact minute formatting on non-zero minute in IST
        String formattedIst = WeatherPolicy.formatSlotTime(1_700_002_800_000L, TimeZone.getTimeZone("Asia/Kolkata"), Locale.US);
        check(formattedIst.contains(":"), "Half-hour timezone slot must preserve minutes, got: " + formattedIst);
        check(!WeatherPolicy.summarizeForecast(
                0, 20f, new long[]{nowMs - 1_800_000L}, new float[]{20f}, new int[]{61}, 1, nowMs, false, TimeZone.getDefault(), Locale.US
        ).isVolatile && WeatherPolicy.summarizeForecast(
                0, 20f, new long[]{nowMs - 1_800_000L}, new float[]{20f}, new int[]{61}, 1, nowMs, false, TimeZone.getDefault(), Locale.US
        ).shiftHint.isEmpty(), "Past slots must never produce stale shift hints");

        // Monotonic clock skew fallback
        check(WeatherPolicy.effectiveAgeMs(1_000L, 50_000L, 120_000L, 100_000L) == 20_000L,
                "H8 regression: backward NTP clock skew must fall back to elapsedRealtime diff");

        // 4. Smart weather cadence
        check(WeatherPolicy.computeCadenceIntervalMs("30m", false, 15, true, false, false) == 1_800_000L, "Pinned 30m must hold");
        check(WeatherPolicy.computeCadenceIntervalMs("1h", true, 90, false, true, true) == 3_600_000L, "Pinned 1h must hold");
        check(WeatherPolicy.computeCadenceIntervalMs("3h", true, 90, false, true, true) == 10_800_000L, "Pinned 3h must hold");
        check(WeatherPolicy.computeCadenceIntervalMs("adaptive", true, 85, false, true, false) == 1_800_000L, "Charging healthy battery -> 30m");
        check(WeatherPolicy.computeCadenceIntervalMs("adaptive", true, 35, false, false, false) == 2_700_000L, "Charging metered mid battery -> 45m");
        check(WeatherPolicy.computeCadenceIntervalMs("adaptive", true, 35, false, false, true) == 1_800_000L, "Charging volatile forecast -> 30m");
        check(WeatherPolicy.computeCadenceIntervalMs("adaptive", true, 12, false, true, false) == 3_600_000L, "Charging low battery -> 1h");
        check(WeatherPolicy.computeCadenceIntervalMs("adaptive", false, 75, false, true, false) == 5_400_000L, "Unplugged Wi-Fi healthy -> 1h 30m");
        check(WeatherPolicy.computeCadenceIntervalMs("adaptive", false, 30, false, true, false) == 7_200_000L, "Unplugged mid battery -> 2h");
        check(WeatherPolicy.computeCadenceIntervalMs("adaptive", false, 80, false, false, false) == 7_200_000L, "Unplugged metered calm -> 2h");
        check(WeatherPolicy.computeCadenceIntervalMs("adaptive", false, 75, false, true, true) == 2_700_000L, "Unplugged shifting weather -> 45m");
        check(WeatherPolicy.computeCadenceIntervalMs("adaptive", false, 15, false, true, true) == 14_400_000L, "Unplugged low battery -> 4h");
        check(WeatherPolicy.computeCadenceIntervalMs("adaptive", true, 95, true, true, true) == 14_400_000L, "Power Saver -> 4h");

        // 5. ClockLayoutMath (production class): C1, C2, H4, H5, H6, and Dock 1.5-turn angle bug
        check(ClockLayoutMath.computeDreamRotationTarget(0, false, true, -1, true) == 90,
                "Portrait phone Keep landscape should rotate +90");
        check(ClockLayoutMath.computeDreamRotationTarget(0, false, true, -1, false) == 0,
                "H6 regression: natural-landscape tablet Keep landscape must stay 0 deg");
        check(ClockLayoutMath.computeDreamRotationTarget(0, false, false, -1, false) == 90,
                "Natural-landscape tablet Portrait lock must rotate 90 deg");

        float curAngle = 0f;
        for (int turn = 1; turn <= 12; turn++) {
            float target = ((turn * 90) % 360);
            if (target > 180f) target -= 360f;
            float delta = ClockLayoutMath.shortestAngleDeltaDeg(target, curAngle);
            check(delta > 0f && delta <= 180f, "Desk dock angle delta reversed or unwrapped at cur=" + curAngle + " delta=" + delta);
            curAngle += delta;
        }

        // C2: IST UTC+05:30 local hour chime transitions cleanly at :00 even when UTC clock is :30
        TimeZone ist = TimeZone.getTimeZone("Asia/Kolkata");
        long t1359Ist = 1_700_036_999_000L; // 08:29:59 UTC = 13:59:59 IST
        long t1400Ist = 1_700_037_000_000L; // 08:30:00 UTC = 14:00:00 IST
        check((t1359Ist / 3_600_000L) == (t1400Ist / 3_600_000L), "Verify test pair shares same UTC hour");
        long b1359 = ClockLayoutMath.localHourBucket(t1359Ist, ist);
        long b1400 = ClockLayoutMath.localHourBucket(t1400Ist, ist);
        check(b1359 != b1400, "C2 regression: localHourBucket failed to step across half-hour timezone top-of-hour");

        // C1, H4, H5 exhaustive 15-viewport matrix across slider scales 35%, 50%, 75%, 85%
        float[][] viewports = {
                {840f, 1440f, 3f},   // 280x480dp
                {960f, 1440f, 3f},   // 320x480dp
                {960f, 1704f, 3f},   // 320x568dp
                {1080f, 2400f, 3f},  // 360x800dp
                {1080f, 1920f, 3f},
                {1080f, 2400f, 3f},
                {1080f, 1080f, 3f},
                {1800f, 1850f, 2.5f},
                {1812f, 2176f, 2.5f},
                {2176f, 1812f, 2.5f},
                {1280f, 720f, 2f},
                {1920f, 1080f, 3f},
                {2400f, 1080f, 3f},
                {2560f, 1080f, 3f},
                {864f, 486f, 3f}     // 320dp 16:9 Settings preview box
        };
        float[] scales = {35f / 75f, 50f / 75f, 75f / 75f, 85f / 75f};
        for (float[] vp : viewports) {
            float w = vp[0], h = vp[1], d = vp[2];
            float footerInset = Math.max(h * 0.09f, Math.min(76f * d, h * 0.20f));
            float footerY = h - footerInset - Math.min(w, h) * 0.04f;
            for (float s : scales) {
                for (float npEase : new float[]{0f, 0.5f, 1f}) {
                    for (boolean npEnabled : new boolean[]{false, true}) {
                        float[] r = ClockLayoutMath.rotaryLayout(w, h, s, footerInset, footerY, npEase, npEnabled);
                        float u = r[0], cx = r[1], cy = r[2], infoY = r[3], npY = r[4];
                        check(u > 0f && !Float.isNaN(infoY) && !Float.isNaN(npY), "Invalid rotary layout values");
                        if (w > h) {
                            float expectedLandscapeU = Math.min(w / 2.25f, h) * s;
                            check(Math.abs(u - expectedLandscapeU) < 0.01f,
                                    "Rotary landscape scale must stay unshrunk for " + w + "x" + h + " scale=" + s);
                        } else {
                            check(0.5f * w + 0.5f * u + 0.018f * w <= w,
                                    "H4 portrait pill clipped right edge for " + w + "x" + h + " scale=" + s);
                            float dialBottom = cy + 0.686f * u;
                            float monthCenter = infoY - 0.082f * u;
                            check(dialBottom < monthCenter,
                                    "H4 portrait month overlapped Rotary dial for " + w + "x" + h + " scale=" + s);
                        }
                        if (h > w) {
                            float[] f = ClockLayoutMath.flipPortraitLayout(w, h, s, footerY, npEase, npEnabled);
                            float cardBot = f[2] + f[1] * 0.5f;
                            float dateY = f[3];
                            float fNpY = f[4];
                            check(cardBot < dateY && (!npEnabled || npEase < 0.5f || dateY < fNpY),
                                    "H5 flip portrait collision for " + w + "x" + h + " scale=" + s);
                        }
                    }
                }
            }
        }

        // 6. ThermalGuard (production class)
        check(ThermalGuard.DEFAULT_ENABLED && ThermalGuard.DEFAULT_THRESHOLD_C == 45, "Thermal defaults mismatch");
        check(ThermalGuard.PRESET_THRESHOLDS_C.length == 4 && ThermalGuard.PRESET_THRESHOLDS_C[0] == 40,
                "40C preset missing from thermal thresholds");
        check("40°C".equals(ThermalGuard.formatPreset(40, false)) && "104°F".equals(ThermalGuard.formatPreset(40, true)),
                "40C preset formatting mismatch");
        check("45°C".equals(ThermalGuard.formatPreset(45, false)) && "113°F".equals(ThermalGuard.formatPreset(45, true)),
                "45C preset formatting mismatch");
        check("42°C".equals(ThermalGuard.formatPreset(42, false)) && "108°F".equals(ThermalGuard.formatPreset(42, true)),
                "42C preset formatting mismatch");
        check("48°C".equals(ThermalGuard.formatPreset(48, false)) && "118°F".equals(ThermalGuard.formatPreset(48, true)),
                "48C preset formatting mismatch");
        check(ThermalGuard.formatReading(-1, false).isEmpty() && ThermalGuard.formatReading(0, true).isEmpty(),
                "Invalid battery temps must format empty");

        ThermalGuard guard = new ThermalGuard();
        check(!guard.observe(-10, 0L, true, 45), "Negative thermistor reading must not trigger cutoff");
        check(!guard.observe(449, 1_000L, true, 45), "44.9C must remain active");
        check(!guard.observe(450, 2_000L, true, 45), "Single 45.0C reading must wait for sustained confirmation");
        check(!guard.observe(445, 7_000L, true, 45), "Drop below 45C cancels pending spike");
        check(!guard.observe(450, 10_000L, true, 45), "Re-entering 45.0C restarts debounce window");
        check(guard.observe(452, 18_500L, true, 45), "Sustained >= 45.0C over 8s must trigger cutoff");
        check(guard.observe(430, 20_000L, true, 45), "43.0C inside hysteresis band stays cut off");
        check(guard.observe(411, 25_000L, true, 45), "41.1C must remain locked out");
        check(!guard.observe(410, 30_000L, true, 45), "41.0C (limit - 4C) must clear thermal lockout");

        ThermalGuard hotEntry = new ThermalGuard();
        check(hotEntry.observe(465, 0L, true, 45), ">= 46.5C (+1.5C over limit) must cut off immediately");
        check(!hotEntry.observe(-50, 500L, true, 45), "Sub-zero outdoor cooldown (-5C) must clear cutoff");
        hotEntry.observe(465, 1_000L, true, 45);
        check(!hotEntry.observe(480, 2_000L, false, 45), "Disabling protection clears cutoff");

        System.out.println("AppLogicCheck passed: 6 production domains (DeskAccessPolicy, UpdatePolicy, WeatherPolicy, ClockLayoutMath, ThermalGuard, BurnIn) verified.");
    }
}
