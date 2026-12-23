package dev.saanmyetf.pixelstatusrev;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.LinkedHashMap;

final class StatusLayout {
    private StatusLayout() {}

    static String[] slots(String[] original, boolean wifiFirst, List<String> mobileSlots) {
        List<String> slots = Arrays.asList(original);
        if (!slots.contains("wifi") || slots.stream().noneMatch(mobileSlots::contains)) {
            return original;
        }
        List<String> group = new ArrayList<>();
        if (wifiFirst) group.add("wifi");
        for (String slot : slots) {
            if (mobileSlots.contains(slot)) group.add(slot);
        }
        if (!wifiFirst) group.add("wifi");

        List<String> result = new ArrayList<>(original.length);
        for (String slot : slots) {
            if (!group.contains(slot)) result.add(slot);
        }
        // The shade header and phone bar place their BatteryMeterView after the icon container.
        // A battery slot, when present, provides the same anchor. Later slots added by
        // System UI at index zero stay outside the group.
        int batteryIndex = result.indexOf("battery");
        result.addAll(batteryIndex >= 0 ? batteryIndex : result.size(), group);
        return result.toArray(new String[0]);
    }

    static <T> List<T> reorder(List<T> original, Function<T, String> name, boolean wifiFirst,
            List<String> mobileSlots) {
        var order = new LinkedHashMap<String, T>();
        for (T item : original) {
            if (order.putIfAbsent(name.apply(item), item) != null) return original;
        }
        String[] names = order.keySet().toArray(new String[0]);
        return Arrays.stream(slots(names, wifiFirst, mobileSlots)).map(order::get).toList();
    }

    static List<?> subscriptions(List<?> ids, int data, int defaultData) {
        for (int candidate : new int[]{data, defaultData}) {
            if (candidate >= 0 && candidate < Integer.MAX_VALUE && ids.contains(candidate)) {
                return List.of(candidate);
            }
        }
        for (Object id : ids) {
            if (id instanceof Integer value && value >= 0 && value < Integer.MAX_VALUE) return List.of(value);
        }
        return ids;
    }

    static int[] fit(float widthDp, float heightDp, float density, int maxWidth, int maxHeight) {
        if (!Float.isFinite(density) || density <= 0 || maxWidth <= 0 || maxHeight <= 0) {
            return null;
        }
        float widthPx = widthDp * density;
        float heightPx = heightDp * density;
        if (!Float.isFinite(widthPx) || !Float.isFinite(heightPx) || widthPx < 1 || heightPx < 1) {
            return null;
        }
        float scale = Math.min(1f, Math.min(maxWidth / widthPx, maxHeight / heightPx));
        int width = Math.round(widthPx * scale);
        int height = Math.round(heightPx * scale);
        return width > 0 && height > 0 ? new int[]{width, height} : null;
    }
}
