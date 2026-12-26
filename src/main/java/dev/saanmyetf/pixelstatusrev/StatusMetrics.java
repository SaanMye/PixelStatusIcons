package dev.saanmyetf.pixelstatusrev;

final class StatusMetrics {
    // The 15 dp frame includes the vertical bearings around the 11.25 dp drawing.
    // The handheld G84 BatteryFrame height, kept independent of text scaling.
    private static final float BATTERY_HEIGHT_DP = BatteryVectors.BODY_HEIGHT;

    private StatusMetrics() {}
    static volatile int iconDp;
    static volatile boolean outside;

    /** Ícones em fundo claro: 0 preto suave, 1 preto sólido, 2 como o sistema. */
    static volatile int lightMode;
    private static final int SOFT_ALPHA = 0xb3;

    static int darkAlpha(int alpha) {
        return lightMode == 0 ? Math.min(alpha, SOFT_ALPHA) : alpha;
    }

    /** Ajusta só tints escuros, que a System UI usa sobre fundo claro. */
    static int onLightBackground(int tint) {
        if (lightMode == 2 || (monochrome(tint) & 0x00ffffff) != 0) return tint;
        return lightMode == 1 ? 0xff000000 : darkAlpha(tint >>> 24) << 24;
    }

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
        if (iconDp > 0) return Math.round(Math.max(10, Math.min(iconDp, 20)) * density);
        return Math.min(availablePx, Math.round(BATTERY_HEIGHT_DP * density));
    }

    static int batteryWidth(int heightPx) {
        int icon = (int) Math.ceil(heightPx * BatteryVectors.SLOT_WIDTH / BatteryVectors.BODY_HEIGHT);
        // Reserva fixa para "100" quando a porcentagem fica fora.
        return outside ? icon + Math.round(heightPx * 1.9f) : icon;
    }
}
