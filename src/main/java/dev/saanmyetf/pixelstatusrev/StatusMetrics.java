package dev.saanmyetf.pixelstatusrev;

final class StatusMetrics {
    // The 15 dp frame includes the vertical bearings around the 11.25 dp drawing.
    // The handheld G84 BatteryFrame height, kept independent of text scaling.
    private static final float BATTERY_HEIGHT_DP = BatteryVectors.BODY_HEIGHT;

    private StatusMetrics() {}

    static int monochrome(int tint) {
        int luminance = 299 * ((tint >>> 16) & 255) + 587 * ((tint >>> 8) & 255) + 114 * (tint & 255);
        return (tint & 0xff000000) | (luminance >= 128_000 ? 0x00ffffff : 0);
    }

    static float stackHeight(float availableDp) {
        if (!Float.isFinite(availableDp) || availableDp <= 0) return availableDp;
        return Math.min(availableDp, NetworkVectors.SIGNAL_FRAME);
    }

    static int batteryHeight(int availablePx, float density) {
        if (availablePx <= 0 || !Float.isFinite(density) || density <= 0) return 0;
        return Math.min(availablePx, Math.round(BATTERY_HEIGHT_DP * density));
    }

    static int batteryWidth(int heightPx) {
        return (int) Math.ceil(heightPx * BatteryVectors.SLOT_WIDTH / BatteryVectors.BODY_HEIGHT);
    }
}
