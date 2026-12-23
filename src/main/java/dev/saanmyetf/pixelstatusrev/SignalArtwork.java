package dev.saanmyetf.pixelstatusrev;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SignalArtwork {
    private static final Pattern DUAL = Pattern.compile("stat_sys_signal_(?:(5bar)_)?dual([12])_(\\d|null)");
    private static final Pattern ORDINARY = Pattern.compile("stat_sys_signal_(?:(5level|sprint)_)?(\\d)");
    private static final Pattern NO_SERVICE = Pattern.compile("stat_sys_signal_(?:null_([45])|([45])bar_dual_null)");

    private SignalArtwork() {}

    static State parse(String name) {
        Matcher dual = DUAL.matcher(name);
        if (dual.matches()) {
            int bars = dual.group(1) == null ? 4 : 5;
            String value = dual.group(3);
            boolean noService = "null".equals(value);
            int level = noService ? 0 : Integer.parseInt(value);
            return level <= bars ? new State(bars, level, Integer.parseInt(dual.group(2)), noService) : null;
        }
        Matcher ordinary = ORDINARY.matcher(name);
        if (ordinary.matches()) {
            int bars = ordinary.group(1) == null ? 4 : 5;
            int level = Integer.parseInt(ordinary.group(2));
            return level <= bars ? new State(bars, level, 0, false) : null;
        }
        if ("stat_sys_signal_voice_no_service_jp".equals(name)) return new State(4, 0, 0, true);
        Matcher missing = NO_SERVICE.matcher(name);
        if (!missing.matches()) return null;
        return new State(Integer.parseInt(missing.group(1) == null ? missing.group(2) : missing.group(1)), 0, 0, true);
    }

    static int stackBars(State primary, State secondary) {
        return secondary == null ? primary.bars : Math.max(primary.bars, secondary.bars);
    }

    record State(int bars, int level, int row, boolean noService) {
        boolean warning(boolean visible, boolean showExclamation) {
            return noService || (visible && showExclamation);
        }

        String single(boolean noData) {
            return "px_ic_mobile_" + level + "_" + bars + "_bar" + (noData ? "_error" : "");
        }

        String stackLayer() {
            return "lab_dual_" + bars + "_" + row + "_" + level;
        }

        String stackSingle(boolean noData) {
            return "lab_dual_" + bars + "_" + (noData ? "error_" : "full_") + level;
        }
    }
}
