package dev.saanmyetf.pixelstatusrev;

import java.util.Arrays;
import java.util.List;

public final class StatusLayoutTest {
    public static void main(String[] args) {
        float[][] vectors = {{19, 13.31f}, {23, 12.50f}, {20, 11.92f}, {17, 12.28f}, {22, 11.63f}};
        for (float dpi : new float[]{160, 240, 320, 420, 560, 640}) {
            float density = dpi / 160;
            for (float[] vector : vectors) {
                for (int availableDp : new int[]{10, 14, 17}) {
                    int maxHeight = Math.round(availableDp * density);
                    int maxWidth = Math.round(18 * density);
                    int[] size = StatusLayout.fit(vector[0], vector[1], density, maxWidth, maxHeight);
                    assert size != null && size[0] <= maxWidth && size[1] <= maxHeight;
                    assert size[0] <= Math.round(vector[0] * density)
                            && size[1] <= Math.round(vector[1] * density);
                    assert Math.abs(size[0] - size[1] * vector[0] / vector[1]) <= 1.7f;
                }
            }
        }
        assert StatusLayout.fit(19, 13.31f, Float.NaN, 20, 20) == null;
        assert StatusLayout.fit(19, 13.31f, 3f, 0, 20) == null;
        assert Arrays.equals(StatusLayout.fit(19, 13.31f, 2f, 200, 200), new int[]{38, 27});

        List<String> mobile = List.of("mobile", "mobile2");
        for (String[] input : new String[][]{
                {"alarm", "mobile", "ims_volte", "wifi", "battery"},
                {"alarm", "wifi", "ims_volte", "mobile", "battery"}}) {
            assert Arrays.equals(StatusLayout.slots(input, false, mobile),
                    new String[]{"alarm", "ims_volte", "mobile", "wifi", "battery"});
            assert Arrays.equals(StatusLayout.slots(input, true, mobile),
                    new String[]{"alarm", "ims_volte", "wifi", "mobile", "battery"});
        }
        String[] dual = {"dnd", "wifi", "ims_volte2", "mobile", "vowifi", "mobile2",
                "ims_volte", "battery", "privacy"};
        assert Arrays.equals(StatusLayout.slots(dual, false, mobile),
                new String[]{"dnd", "ims_volte2", "vowifi", "ims_volte",
                        "mobile", "mobile2", "wifi", "battery", "privacy"});
        assert Arrays.equals(StatusLayout.slots(dual, true, mobile),
                new String[]{"dnd", "ims_volte2", "vowifi", "ims_volte",
                        "wifi", "mobile", "mobile2", "battery", "privacy"});
        String[] stackedSlots = {"stacked_mobile", "ims_volte", "wifi", "mobile", "mobile2", "battery"};
        List<String> allMobile = List.of("mobile", "mobile2", "stacked_mobile");
        assert Arrays.equals(StatusLayout.slots(stackedSlots, false, allMobile),
                new String[]{"ims_volte", "stacked_mobile", "mobile", "mobile2", "wifi", "battery"});
        assert Arrays.equals(StatusLayout.slots(stackedSlots, true, allMobile),
                new String[]{"ims_volte", "wifi", "stacked_mobile", "mobile", "mobile2", "battery"});
        for (float density : new float[]{1f, 2f, 2.625f, 3.5f, 4f}) {
            int maxWidth = Math.round(25f * density);
            int[] phone = StatusLayout.fit(22f, 11.63f, density, maxWidth, Math.round(17f * density));
            int[] shade = StatusLayout.fit(22f, 11.63f, density, maxWidth, Math.round(15f * density));
            assert Arrays.equals(phone, shade);
            assert Arrays.equals(shade, new int[]{Math.round(22f * density), Math.round(11.63f * density)});
        }
        String[] separateBattery = {"wifi", "ims_volte", "mobile", "nfc", "carrier_aux"};
        assert Arrays.equals(StatusLayout.slots(separateBattery, false, mobile),
                new String[]{"ims_volte", "nfc", "carrier_aux", "mobile", "wifi"});
        assert Arrays.equals(StatusLayout.slots(separateBattery, true, mobile),
                new String[]{"ims_volte", "nfc", "carrier_aux", "wifi", "mobile"});
        assert StatusLayout.slots(new String[]{"wifi", "battery"}, false, mobile).length == 2;
        List<Integer> ids = List.of(12, 25);
        assert StatusLayout.subscriptions(ids, 25, 12).equals(List.of(25));
        assert StatusLayout.subscriptions(ids, -1, 25).equals(List.of(25));
        assert StatusLayout.subscriptions(ids, 99, 31).equals(List.of(12));
        assert StatusLayout.subscriptions(List.of(12), 25, 25).equals(List.of(12));
        assert StatusLayout.subscriptions(List.of(), 25, 25).isEmpty();
        assert ids.equals(List.of(12, 25));
        long revision = 1796300000000L;
        for (int bits = 0; bits < 8; bits++) {
            StatusConfig migrated = StatusConfig.legacy((revision << 3) | bits);
            assert migrated.revision() == revision;
            assert migrated.wifiFirst() == ((bits & 1) != 0);
            assert migrated.simMode() == ((bits & 2) != 0 ? StatusConfig.SimMode.ONE : StatusConfig.SimMode.TWO);
            assert migrated.hidePercent() == ((bits & 4) != 0);
        }
        for (var mode : StatusConfig.SimMode.values()) {
            for (boolean wifi : new boolean[]{true, false}) {
                for (boolean hide : new boolean[]{true, false}) {
                    StatusConfig config = new StatusConfig(revision, wifi, mode, hide);
                    assert StatusConfig.unpack(config.pack()).equals(config);
                }
            }
        }
        assert StatusConfig.DEFAULT.pack() == 0;
        assert StatusConfig.SimMode.AUTO.single(-1) && StatusConfig.SimMode.AUTO.single(0)
                && StatusConfig.SimMode.AUTO.single(1) && !StatusConfig.SimMode.AUTO.single(2);
        assert StatusConfig.SimMode.ONE.single(2) && !StatusConfig.SimMode.TWO.single(1);
        record Holder(String name) {}
        var travel = List.of(new Holder("wifi"), new Holder("mobile"),
                new Holder("new_native_slot"), new Holder("battery"), new Holder("privacy"));
        var wifiSwap = StatusLayout.reorder(travel, Holder::name, true, mobile);
        assert wifiSwap.get(0) == travel.get(2) && wifiSwap.get(1) == travel.get(0)
                && wifiSwap.get(2) == travel.get(1) && wifiSwap.get(4) == travel.get(4);
        var back = StatusLayout.reorder(wifiSwap, Holder::name, false, mobile);
        assert back.get(1) == travel.get(1) && back.get(2) == travel.get(0);
        var duplicates = List.of(new Holder("wifi"), new Holder("wifi"));
        assert StatusLayout.reorder(duplicates, Holder::name, true, mobile) == duplicates;
        assert Math.abs(NetworkVectors.size("px_ic_4g_mobiledata_updated").height() - 13.31f) < .01f;
        assert NetworkVectors.size("unknown") == null;
        for (float dpi : new float[]{160, 240, 320, 384, 420, 560, 640}) {
            float density = dpi / 160f;
            int compact = Math.round(13f * density);
            int normal = StatusMetrics.batteryHeight(Math.round(14f * density), density);
            int protectedMeter = StatusMetrics.batteryHeight(Math.round(18f * density), density);
            assert normal == compact && protectedMeter == compact;
            int width = StatusMetrics.batteryWidth(normal);
            assert width == StatusMetrics.batteryWidth(protectedMeter);
            assert width >= normal * BatteryVectors.SLOT_WIDTH / BatteryVectors.BODY_HEIGHT;
            assert width - 1 < normal * BatteryVectors.SLOT_WIDTH / BatteryVectors.BODY_HEIGHT;
            int shortSlot = Math.round(10f * density);
            assert StatusMetrics.batteryHeight(shortSlot, density) == shortSlot;
        }
        assert StatusMetrics.batteryHeight(0, 2f) == 0;
        assert StatusMetrics.batteryHeight(24, Float.NaN) == 0;
        assert StatusMetrics.stackHeight(16f) == 15f;
        assert StatusMetrics.stackHeight(10f) == 10f;
        assert Float.isNaN(StatusMetrics.stackHeight(Float.NaN));
        for (int bars : new int[]{4, 5}) {
            for (int level = 0; level <= bars; level++) {
                var single = SignalArtwork.parse("stat_sys_signal_" + (bars == 5 ? "5level_" : "") + level);
                assert single != null && single.bars() == bars && single.level() == level;
                assert !single.warning(true, false) && single.warning(true, true);
                assert !single.warning(false, true);
                assert single.single(true).equals("px_ic_mobile_" + level + "_" + bars + "_bar_error");
                for (int row = 1; row <= 2; row++) {
                    var stacked = SignalArtwork.parse("stat_sys_signal_" + (bars == 5 ? "5bar_" : "")
                            + "dual" + row + "_" + level);
                    assert stacked != null && stacked.row() == row && stacked.level() == level;
                    assert SignalArtwork.stackBars(stacked, single) == bars;
                    assert SignalArtwork.stackBars(stacked, null) == bars;
                }
            }
            var missing = SignalArtwork.parse("stat_sys_signal_null_" + bars);
            assert missing != null && missing.level() == 0 && missing.warning(false, false);
        }
        assert SignalArtwork.stackBars(SignalArtwork.parse("stat_sys_signal_2"),
                SignalArtwork.parse("stat_sys_signal_5bar_dual2_5")) == 5;
        assert SignalArtwork.parse("stat_sys_signal_9") == null;
        assert SignalArtwork.parse("stat_sys_signal_sprint_1").bars() == 5;
        System.out.println("RAT geometry, slot permutations, SIM selection, signal levels and warnings passed");
    }
}
