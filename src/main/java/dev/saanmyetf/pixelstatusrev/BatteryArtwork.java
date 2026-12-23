package dev.saanmyetf.pixelstatusrev;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.PowerManager;
import android.os.BatteryManager;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

final class BatteryArtwork {
    private static final String BATTERY = StatusIconModule.SYSTEM_UI + ".battery.";
    private static final String COMPOSE = "androidx.compose.ui.graphics.";
    private static final int BATTERY_PROTECTION_ACTIVE = 0x01000000;
    private final StatusIconModule module;
    private final ThreadLocal<BatteryPainter> painters = ThreadLocal.withInitial(BatteryPainter::new);
    private final Map<Drawable, Integer> viewTints = new WeakHashMap<>();
    private final Map<Canvas, Integer> composeTints = new WeakHashMap<>();
    private final Set<Drawable> faces = Collections.newSetFromMap(new WeakHashMap<>());
    private Object percentState;
    private Method readPercent;
    private Method writePercent;
    private boolean composeHook;
    private boolean viewHook;
    private volatile Context systemUi;
    private volatile boolean powerSaver;
    private volatile boolean protecting;
    private volatile boolean plugged;
    private volatile int batteryLevel = -1;

    BatteryArtwork(StatusIconModule module) {
        this.module = module;
    }

    void attach(Context context) {
        systemUi = context;
        try {
            PowerManager power = context.getSystemService(PowerManager.class);
            if (power == null) return;
            powerSaver = power.isPowerSaveMode();
            IntentFilter changes = new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            changes.addAction(Intent.ACTION_BATTERY_CHANGED);
            Intent sticky = context.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context receiverContext, Intent intent) {
                    if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                        updateProtection(intent);
                    } else {
                        powerSaver = power.isPowerSaveMode();
                    }
                }
            }, changes, Context.RECEIVER_NOT_EXPORTED);
            if (sticky != null && Intent.ACTION_BATTERY_CHANGED.equals(sticky.getAction())) updateProtection(sticky);
        } catch (RuntimeException e) {
            module.warn("battery-power-mode", e);
        }
    }

    private void updateProtection(Intent battery) {
        int value = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (value >= 0 && scale > 0) batteryLevel = Math.min(100, Math.round(value * 100f / scale));
        int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
        plugged = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        protecting = battery.getIntExtra("protection", 0) != 0
                || (battery.getIntExtra("misc_event", 0) & BATTERY_PROTECTION_ACTIVE) != 0;
    }

    void install() {
        viewHook = module.install("battery-view", this::installView);
        if (viewHook) {
            module.install("battery-view-size", this::installViewSize);
        }
        module.install("live-battery-state", this::installPercentState);
        composeHook = module.install("battery-compose", this::installCompose);
        if (composeHook) {
            module.install("battery-compose-size", this::installComposeSize);
            module.install("surface-battery", this::installComposeReport);
        }
        module.install("battery-charging-chip", () -> new ChargingChipArtwork(module, this).install());
    }

    private void installPercentState() throws ReflectiveOperationException {
        String runtime = "androidx.compose.runtime.";
        Class<?> mutable = module.type(runtime + "MutableState");
        Method read = module.type(runtime + "State").getMethod("getValue");
        Method write = mutable.getMethod("setValue", Object.class);
        Object state = module.method(runtime + "SnapshotStateKt", "mutableStateOf$default", Object.class)
                .invoke(null, module.config().hidePercent());
        if (!mutable.isInstance(state)) throw new NoSuchMethodException("battery snapshot state");
        readPercent = read;
        writePercent = write;
        percentState = state;
    }

    boolean live() {
        return composeHook ? percentState != null : viewHook;
    }

    boolean charging() { return plugged; }
    boolean saver() { return powerSaver; }
    boolean protection() { return protecting; }

    void track(Drawable drawable) {
        synchronized (faces) {
            faces.add(drawable);
        }
    }

    boolean updatePercent(boolean hide) {
        if (!live()) return false;
        try {
            if (percentState != null) writePercent.invoke(percentState, hide);
        } catch (ReflectiveOperationException | RuntimeException error) {
            module.warn("apply-battery", error);
            return false;
        }
        ArrayList<Drawable> redraw;
        synchronized (faces) {
            redraw = new ArrayList<>(faces);
        }
        for (Drawable drawable : redraw) if (drawable != null) drawable.invalidateSelf();
        return true;
    }

    private void installComposeReport() throws ReflectiveOperationException {
        String owner = BATTERY + "view.SamsungBatteryComposeViewKt";
        var draw = module.method(owner, "SamsungBatteryComposeView", module.type(BATTERY + "BatteryLayoutState"),
                module.type(BATTERY + "SamsungBatteryViewModel"), module.type("androidx.compose.ui.Modifier"),
                module.type("androidx.compose.runtime.Composer"), int.class);
        module.hookSite(draw, "surface-battery-compose", chain -> {
            Object result = chain.proceed();
            var view = module.report().compositionView(chain.getArg(3));
            module.report().icon(view, SurfaceReport.Icon.BATTERY, true);
            return result;
        });
    }

    private void installView() throws ReflectiveOperationException {
        String name = BATTERY + "SamsungBatteryMeterDrawable";
        Class<?> owner = module.type(name);
        Field saver = StatusIconModule.field(owner, "powerSaveEnabled");
        Field tint = StatusIconModule.field(owner, "iconTint");
        Field levelTint = StatusIconModule.field(owner, "batteryLevelColor");
        Method charging = module.method(name, "shouldShowChargingIcon");
        Method level = module.method(name, "getBatteryLevel");
        charging.setAccessible(true);
        level.setAccessible(true);
        module.hookSite(module.method(name, "draw", Canvas.class), "battery-view", chain -> {
            Drawable drawable = (Drawable) chain.getThisObject();
            Rect bounds = drawable.getBounds();
            int color = tint.getInt(drawable);
            color = stableTint(viewTints, drawable, color, levelTint.getInt(drawable));
            boolean drawn = draw((Canvas) chain.getArg(0), bounds.left, bounds.top, bounds.width(),
                    bounds.height(), currentLevel((int) level.invoke(drawable)), charging((boolean) charging.invoke(drawable)),
                    saver.getBoolean(drawable), color, drawable.getAlpha(),
                    drawable.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL, module.config().hidePercent());
            if (drawn) track(drawable);
            if (drawable.getCallback() instanceof View view) {
                module.report().icon(view, SurfaceReport.Icon.BATTERY, drawn);
            }
            return drawn ? null : chain.proceed();
        });
    }

    private void installViewSize() throws ReflectiveOperationException {
        String name = BATTERY + "BatteryMeterView";
        Class<?> owner = module.type(name);
        Field image = StatusIconModule.field(owner, "mBatteryIconView");
        Field battery = StatusIconModule.field(owner, "mSamsungDrawable");
        Class<?> meter = battery.getType();
        Field intrinsicWidth = StatusIconModule.field(meter, "intrinsicWidth");
        Field intrinsicHeight = StatusIconModule.field(meter, "intrinsicHeight");
        Map<Drawable, MeterSize> sizes = Collections.synchronizedMap(new WeakHashMap<>());
        module.hookSite(module.method(name, "scaleBatteryMeterViewsLegacy"), "battery-view-size", chain -> {
            Object result = chain.proceed();
            ImageView target = (ImageView) image.get(chain.getThisObject());
            if (target == null || !(battery.get(chain.getThisObject()) instanceof Drawable drawable)) return result;
            var params = target.getLayoutParams();
            if (params == null || params.height <= 0 || params.width <= 0) return result;
            int height = StatusMetrics.batteryHeight(params.height, target.getResources().getDisplayMetrics().density);
            if (height <= 0) return result;
            int width = StatusMetrics.batteryWidth(height);
            boolean realign = params instanceof LinearLayout.LayoutParams lp && lp.topMargin != lp.bottomMargin;
            if (realign) {
                // Samsung offsets the tall protection shield. The G84 badge is centered in the capsule.
                var lp = (LinearLayout.LayoutParams) params;
                lp.topMargin = lp.bottomMargin = 0;
                lp.gravity = lp.gravity < 0 ? Gravity.CENTER_VERTICAL
                        : (lp.gravity & ~Gravity.VERTICAL_GRAVITY_MASK) | Gravity.CENTER_VERTICAL;
            }
            if (params.width != width || params.height != height || realign) {
                params.width = width;
                params.height = height;
                target.setLayoutParams(params);
            }
            MeterSize size = new MeterSize(width, height);
            sizes.put(drawable, size);
            applyMeterSize(drawable, size, intrinsicWidth, intrinsicHeight);
            return result;
        });
        module.install("battery-view-bounds", () -> module.hookSite(meter.getDeclaredMethod("resizeDrawable"),
                "battery-view-bounds", chain -> {
            Object result = chain.proceed();
            Drawable drawable = (Drawable) chain.getThisObject();
            MeterSize size = sizes.get(drawable);
            if (size != null) applyMeterSize(drawable, size, intrinsicWidth, intrinsicHeight);
            return result;
        }));
    }

    private static void applyMeterSize(Drawable drawable, MeterSize size, Field width, Field height)
            throws IllegalAccessException {
        // CZIF recalculates both the intrinsic size and bounds from the Samsung artwork on each update.
        Rect bounds = drawable.getBounds();
        if (width.getInt(drawable) == size.width() && height.getInt(drawable) == size.height()
                && bounds.left == 0 && bounds.top == 0
                && bounds.right == size.width() && bounds.bottom == size.height()) return;
        width.setInt(drawable, size.width());
        height.setInt(drawable, size.height());
        drawable.setBounds(0, 0, size.width(), size.height());
        drawable.invalidateSelf();
    }

    private record MeterSize(int width, int height) {}

    private void installCompose() throws ReflectiveOperationException {
        String name = BATTERY + "view.SamsungBatteryComposeViewKt$$ExternalSyntheticLambda0";
        Class<?> owner = module.type(name);
        Field layout = StatusIconModule.field(owner, "f$1");
        if (!layout.getType().getName().equals(BATTERY + "BatteryLayoutState")) {
            throw new NoSuchFieldException("battery layout");
        }
        Field level = StatusIconModule.field(layout.getType(), "displayLevel");
        Field charging = StatusIconModule.field(layout.getType(), "isCharging");
        Field tint = StatusIconModule.field(layout.getType(), "frameColor");
        Field gauge = StatusIconModule.field(layout.getType(), "gaugeColor");
        Field rtl = StatusIconModule.field(layout.getType(), "isRtl");
        Method size = module.type(COMPOSE + "drawscope.DrawScope").getMethod("getSize-NH-jbRc");
        Method context = module.type(COMPOSE + "drawscope.DrawScope").getMethod("getDrawContext");
        Method canvas = context.getReturnType().getDeclaredMethod("getCanvas");
        canvas.setAccessible(true);
        Field nativeCanvas = StatusIconModule.field(module.type(COMPOSE + "AndroidCanvas"), "internalCanvas");
        Object unit = module.type("kotlin.Unit").getField("INSTANCE").get(null);
        module.hookSite(module.method(name, "invoke", Object.class), "battery-compose", chain -> {
            Object scope = chain.getArg(0);
            Object state = layout.get(chain.getThisObject());
            if (scope == null || state == null) return chain.proceed();
            Object composeCanvas = canvas.invoke(context.invoke(scope));
            if (!nativeCanvas.getDeclaringClass().isInstance(composeCanvas)) return chain.proceed();
            long packedSize = (long) size.invoke(scope);
            float width = Float.intBitsToFloat((int) (packedSize >>> 32));
            float height = Float.intBitsToFloat((int) packedSize);
            int color = tint.getInt(state);
            Canvas target = (Canvas) nativeCanvas.get(composeCanvas);
            color = stableTint(composeTints, target, color, gauge.getInt(state));
            // Reading a snapshot state from the draw observes it even when the composition is unchanged.
            boolean hidden = percentState != null ? Boolean.TRUE.equals(readPercent.invoke(percentState))
                    : module.config().hidePercent();
            boolean drawn = draw(target, 0, 0, width, height, currentLevel(level.getInt(state)),
                    charging(charging.getBoolean(state)), powerSaver, color, 255, rtl.getBoolean(state), hidden);
            return drawn ? unit : chain.proceed();
        });
    }

    private void installComposeSize() throws ReflectiveOperationException {
        var constructor = module.type(BATTERY + "BatteryLayoutState").getDeclaredConstructor(
                int.class, boolean.class, boolean.class, boolean.class, boolean.class, boolean.class,
                int.class, int.class, int.class, int.class, Integer.class, Integer.class,
                int.class, int.class, int.class, int.class, float.class, int.class, int.class, int.class,
                float.class, boolean.class, boolean.class, boolean.class, boolean.class, boolean.class);
        module.hookSite(constructor, "battery-compose-size", chain -> {
            int nativeHeight = (int) chain.getArg(13);
            int nativeWidth = (int) chain.getArg(12);
            Context context = systemUi;
            if (nativeWidth <= 0 || context == null) return chain.proceed();
            int height = StatusMetrics.batteryHeight(nativeHeight, context.getResources().getDisplayMetrics().density);
            if (height <= 0) return chain.proceed();
            Object[] args = chain.getArgs().toArray();
            args[13] = height;
            args[12] = StatusMetrics.batteryWidth(height);
            return chain.proceed(args);
        });
    }

    private int currentLevel(int level) {
        return level >= 0 && level <= 100 ? level : batteryLevel;
    }

    private boolean charging(boolean nativeValue) {
        return batteryLevel >= 0 ? plugged : nativeValue;
    }

    private static <T> int stableTint(Map<T, Integer> cache, T key, int preferred, int alternate) {
        synchronized (cache) {
            int color = Color.alpha(preferred) != 0 ? preferred : alternate;
            if (Color.alpha(color) != 0) {
                cache.put(key, color);
                return color;
            }
            // A transient zero tint during a redraw must not switch to Samsung artwork.
            return cache.getOrDefault(key, Color.WHITE);
        }
    }

    private boolean draw(Canvas canvas, float x, float y, float width, float height, int level,
            boolean charging, boolean saver, int tint, int alpha, boolean rtl, boolean hidden) {
        return painters.get().draw(canvas, x, y, width, height, level, charging, saver, protecting,
                tint, alpha, rtl, !hidden);
    }
}
