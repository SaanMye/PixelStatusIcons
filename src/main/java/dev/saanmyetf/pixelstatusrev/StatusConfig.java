package dev.saanmyetf.pixelstatusrev;

import android.content.SharedPreferences;
import android.os.Build;

record StatusConfig(long revision, boolean wifiFirst, SimMode simMode, boolean hidePercent) {
    static final String GROUP = "status";
    static final String KEY = "configuration_v3";
    static final String LEGACY_KEY = "configuration";
    static final StatusConfig DEFAULT = new StatusConfig(0, false, SimMode.AUTO, false);

    enum SimMode {
        AUTO, ONE, TWO;

        boolean single(int activeSims) {
            return this == ONE || (this == AUTO && activeSims < 2);
        }
    }

    static final String ACTION_APPLY = "dev.saanmyetf.pixelstatusrev.APPLY";

    /** Opções avulsas guardadas nas preferências remotas, na ordem usada pelos backups. */
    static final String[] OPTION_KEYS =
            {"icons_off", "battery_off", "chip_ms", "chip_dark", "digit_size", "mono", "icon_dp", "percent_out", "light_icons"};
    /** Opções que o módulo aplica sem reiniciar a System UI. */
    static final String[] LIVE_KEYS = {"digit_size", "mono", "light_icons"};

    static boolean supported() {
        return "samsung".equalsIgnoreCase(Build.MANUFACTURER) && Build.VERSION.SDK_INT == 37;
    }

    static StatusConfig read(SharedPreferences prefs) {
        if (prefs.contains(KEY)) return unpack(prefs.getLong(KEY, 0));
        if (!prefs.contains(LEGACY_KEY)) return DEFAULT;
        return legacy(prefs.getLong(LEGACY_KEY, 0));
    }

    static StatusConfig legacy(long value) {
        return new StatusConfig(value >>> 3, (value & 1) != 0,
                (value & 2) != 0 ? SimMode.ONE : SimMode.TWO, (value & 4) != 0);
    }

    static StatusConfig unpack(long value) {
        SimMode mode = switch ((int) ((value >>> 2) & 3)) {
            case 1 -> SimMode.ONE;
            case 2 -> SimMode.TWO;
            default -> SimMode.AUTO;
        };
        return new StatusConfig(value >>> 4, (value & 1) != 0, mode, (value & 2) != 0);
    }

    long pack() {
        return (revision << 4) | (wifiFirst ? 1 : 0) | (hidePercent ? 2 : 0) | (simMode.ordinal() << 2);
    }
}
