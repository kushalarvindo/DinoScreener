package com.kushalarvindo.dinoscreener;

/** Maps ambient lux to a usable display level. Values are window brightness percentages. */
final class RoomLightCurve {
    private int target = -1;
    private int current = -1;

    static float retainedLight(int dimPercent) {
        return (100 - Math.max(0, Math.min(80, dimPercent))) / 100f;
    }

    void observe(float lux) {
        if (Float.isNaN(lux) || Float.isInfinite(lux) || lux < 0) return;
        int level = (int) Math.round(6 + 94 * Math.log1p(Math.min(lux, 10000)) / Math.log1p(10000));
        if (target < 0 || Math.abs(level - target) >= 3 || (level != target && (level == 6 || level == 100))) {
            target = level;
        }
        if (current < 0) current = target;
    }

    int advance() {
        if (current < target) current += Math.min(4, target - current);
        if (current > target) current -= Math.min(2, current - target);
        return current;
    }

    boolean settling() {
        return current != target;
    }
}
