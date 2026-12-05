package com.kushalarvindo.dinoscreener;

/** Runs against the app's brightness curve on a host JDK. */
public final class RoomLightCheck {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static int settle(RoomLightCurve curve, int start, int end) {
        int value = start;
        int steps = 0;
        while (curve.settling()) {
            int next = curve.advance();
            int change = next - value;
            check(end > start ? change > 0 && change <= 4 : change < 0 && change >= -2,
                    "Wrong ramp direction or size");
            value = next;
            check(++steps <= 50, "Ramp failed to settle");
        }
        check(value == end, "Incorrect final brightness");
        return steps;
    }

    public static void main(String[] args) {
        check(RoomLightCurve.retainedLight(-1) == 1f, "No dimming below zero");
        check(RoomLightCurve.retainedLight(0) == 1f, "Default retains the full sensor level");
        check(RoomLightCurve.retainedLight(50) == 0.5f, "Half of the room level");
        check(RoomLightCurve.retainedLight(80) == 0.2f, "Maximum dimming remains visible");
        check(RoomLightCurve.retainedLight(100) == 0.2f, "Clamp invalid saved preferences");
        for (int dim = 1; dim <= 80; dim++) {
            check(RoomLightCurve.retainedLight(dim) < RoomLightCurve.retainedLight(dim - 1),
                    "More dimming must always reduce output");
        }
        RoomLightCurve curve = new RoomLightCurve();
        for (float bad : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -1f}) curve.observe(bad);
        check(curve.advance() == -1, "Expected system fallback before the first reading");
        curve.observe(0f);
        check(curve.advance() == 6, "Dark room floor");
        curve.observe(Float.MAX_VALUE);
        int rise = settle(curve, 6, 100);
        curve.observe(0f);
        int fall = settle(curve, 100, 6);
        curve.observe(10000f);
        check(curve.advance() == 10, "First brightening step");
        curve.observe(0f);
        settle(curve, 10, 6);

        // Verify exact boundary snaps (level=8->6 and level=98->100) are not trapped by 3-point deadband.
        RoomLightCurve edges = new RoomLightCurve();
        edges.observe(0f);
        check(edges.advance() == 6, "Initial floor");
        edges.observe(2f);
        settle(edges, 6, 17);
        edges.observe(0.2f);
        settle(edges, 17, 8);
        edges.observe(0f);
        check(settle(edges, 8, 6) == 1 && !edges.settling(), "Floor 6 must remain reachable from 8");

        RoomLightCurve office = new RoomLightCurve();
        office.observe(100f);
        int baseline = office.advance();
        for (int i = 0; i < 100000; i++) {
            office.observe(98f + i % 5);
            check(!office.settling(), "Noise woke the brightness ramp");
        }
        check(office.advance() == baseline, "Stable room drifted");

        long start = System.nanoTime();
        int checksum = 0;
        for (int i = 0; i < 1000000; i++) {
            office.observe(i % 10001);
            checksum += office.advance();
        }
        double elapsedMs = (System.nanoTime() - start) / 1e6;
        System.out.printf("Passed: rise %d ticks, fall %d ticks, 100000 steady readings with zero ramps.%n", rise, fall);
        System.out.printf("1000000 simulated readings in %.1f ms (checksum %d).%n", elapsedMs, checksum);
    }
}
