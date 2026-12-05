package com.kushalarvindo.dinoscreener;

/** Shared state transitions and layout rules for Quick Settings tiles, external Desk launch, and Vernier widgets. */
public final class DeskAccessPolicy {
    public static final int MODE_FLIP = 0;
    public static final int MODE_ROTARY = 1;
    public static final int MODE_DINO = 2;
    public static final int MODE_AMBIENT = 3;

    public static final int WIDGET_TINY = 0;
    public static final int WIDGET_SQUARE = 1;
    public static final int WIDGET_WIDE = 2;

    private DeskAccessPolicy() {}

    public static int clampMode(int mode) {
        return Math.max(MODE_FLIP, Math.min(MODE_AMBIENT, mode));
    }

    public static int clampClockMode(int mode) {
        return Math.max(MODE_FLIP, Math.min(MODE_DINO, mode));
    }

    /**
     * Advances the shared mode cycle: Off -> Flip(0) -> Rotary(1) -> Dino(2) -> Ambient(3) -> Off.
     * Returns { nextActive (0|1), nextMode (0..3), nextLastClockMode (0..2) }.
     */
    public static int[] cycleStep(boolean active, int mode, int lastClockMode) {
        int curMode = clampMode(mode);
        int curLast = clampClockMode(lastClockMode);
        if (!active) {
            return new int[]{1, MODE_FLIP, curLast};
        }
        if (curMode < MODE_AMBIENT) {
            int nextMode = curMode + 1;
            int nextLast = (nextMode == MODE_AMBIENT) ? curMode : curLast;
            return new int[]{1, nextMode, nextLast};
        }
        return new int[]{0, curMode, curLast};
    }

    /** Ensures explicit user Desk launches restore from "Off" without altering the chosen mode index. */
    public static int[] prepareExplicitDeskLaunch(boolean active, int mode) {
        return new int[]{1, clampMode(mode)};
    }

    /**
     * Classifies launcher cell dimensions (dp) into:
     * - WIDGET_TINY (wDp < 88 or (wDp < 175 && hDp < 140)): 1x1, 1.5x1.5, 2x1 compact layouts
     * - WIDGET_SQUARE (wDp >= 88 && hDp >= 140): tall 1.5x2, 2x2, 3x2, 4x2, 3x3 (hero + ruler + Desk pill)
     * - WIDGET_WIDE (wDp >= 175 && hDp < 140): 3x1, 4x1, 5x1 (slim horizontal row + right [•] keycap)
     */
    public static int classifyWidgetSize(int wDp, int hDp) {
        if (wDp < 88 || (wDp < 175 && hDp < 140)) {
            return WIDGET_TINY;
        }
        if (hDp >= 140) {
            return WIDGET_SQUARE;
        }
        return WIDGET_WIDE;
    }

    public static boolean isRoomyCompactWidget(int wDp, int hDp) {
        return wDp >= 72 && hDp >= 92;
    }

    public static boolean isExpandedWidget(int minWidthDp) {
        return minWidthDp >= 130;
    }

    /**
     * Safe proportional geometry for Flip split-flap card pairs: { cardW, cardH, gap, radius }.
     * Never throws when hero width is narrower than height (portrait / tall square cells).
     */
    public static float[] computeFlipHeroGeometry(float w, float h) {
        float safeW = Math.max(40f, w);
        float safeH = Math.max(24f, h);
        float maxW = safeW * 0.44f;
        float maxH = safeH * 0.88f;
        float cardW = Math.max(18f, Math.min(maxW, maxH * 1.12f));
        float rawGap = Math.max(2f, Math.min(cardW * 0.10f, Math.min(22f, safeW * 0.08f)));
        float pairScale = Math.min(1f, (safeW * 0.92f) / Math.max(1f, cardW * 2f + rawGap));
        float finalW = Math.max(16f, cardW * pairScale);
        float gap = rawGap * pairScale;
        float cardH = Math.max(16f, Math.min(safeH * 0.92f, finalW * 0.94f));
        float radiusMax = Math.max(3f, Math.min(24f, cardH * 0.28f));
        float radius = Math.max(3f, Math.min(radiusMax, cardH * 0.14f));
        return new float[]{finalW, cardH, gap, radius};
    }

    /**
     * Full circular Rotary dial geometry sized cleanly to the hero bounds:
     * { rOuter, cx, cy, rNum, rTickOuter, pillLeft, pillRight, pillHalfH, hourX }.
     * Maintains crisp spacing between the hour glyph, 360-deg dial numerals, and 3-o'clock minute pill.
     */
    public static float[] computeRotaryHeroGeometry(float w, float h) {
        float safeW = Math.max(80f, w);
        float safeH = Math.max(48f, h);
        // Circle spans [cx - rOuter .. cx + 1.16 * rOuter] horizontally and [cy - rOuter .. cy + rOuter] vertically.
        float rByHeight = (safeH * 0.92f) / 2f;
        float rByWidth = (safeW * 0.92f) / 2.16f;
        float rOuter = Math.max(20f, Math.min(rByHeight, rByWidth));

        float rNum = rOuter * 0.74f;
        float rTickOuter = rOuter * 0.96f;
        float cx = safeW * 0.5f - rOuter * 0.08f;
        float cy = safeH * 0.5f;
        float hourX = cx;
        float pillLeft = cx + rOuter * 0.58f;
        float pillRight = cx + rOuter * 1.16f;
        float pillHalfH = Math.max(3f, rOuter * 0.21f);
        return new float[]{
                rOuter, cx, cy, rNum, rTickOuter,
                pillLeft, pillRight, pillHalfH, hourX
        };
    }

    /** Evenly spaced positions across the 13-tick Vernier ruler: OFF=0, FLIP=3, ROTARY=6, DINO=9, AMBIENT=12. */
    public static int vernierTickSlot(boolean active, int mode) {
        if (!active) return 0;
        switch (clampMode(mode)) {
            case MODE_FLIP: return 3;
            case MODE_ROTARY: return 6;
            case MODE_DINO: return 9;
            case MODE_AMBIENT: return 12;
            default: return 0;
        }
    }

    public static String vernierIndexText(boolean active, int mode) {
        if (!active) return "--";
        switch (clampMode(mode)) {
            case MODE_FLIP: return "01";
            case MODE_ROTARY: return "02";
            case MODE_DINO: return "03";
            case MODE_AMBIENT: return "04";
            default: return "--";
        }
    }

    public static String vernierModeWord(boolean active, int mode) {
        if (!active) return "OFF";
        switch (clampMode(mode)) {
            case MODE_FLIP: return "FLIP";
            case MODE_ROTARY: return "ROTARY";
            case MODE_DINO: return "DINO";
            case MODE_AMBIENT: return "AMBIENT";
            default: return "OFF";
        }
    }

    public static String vernierModeLabel(boolean active, int mode) {
        return "/ " + vernierModeWord(active, mode);
    }
}
