package dev.saanmyetf.pixelstatusrev;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicIntegerArray;

final class SurfaceReport {
    enum Icon { SIGNAL, TECHNOLOGY, WIFI, BATTERY }

    private static final String NO_DATA = "----";
    private static final String MARKS = "-LN";
    private static final int BAR = 0;
    private static final int NOTIFICATIONS = 1;
    private static final int QS = 2;
    private final StatusIconModule module;
    private final Map<View, String> groups = new WeakHashMap<>();
    private final Map<View, int[]> marks = new WeakHashMap<>();
    private final AtomicIntegerArray surfaces = new AtomicIntegerArray(3 * Icon.values().length);
    private WeakReference<View> header = new WeakReference<>(null);
    private volatile boolean qsExpanded;
    private Method localValue;
    private Object localView;

    SurfaceReport(StatusIconModule module) {
        this.module = module;
    }

    void install() {
        module.install("surface-header", () -> {
            String owner = StatusIconModule.SYSTEM_UI + ".shade.ShadeHeaderController";
            Class<?> controller = module.type(owner);
            Field view = StatusIconModule.field(controller, "header");
            Field progress = StatusIconModule.field(controller, "qsExpandedFraction");
            var update = module.method(owner, "updateVisibility$7");
            var transition = module.method(owner, "updateTransition$1");
            var attached = module.method(owner, "onViewAttached");
            module.hookSite(update, "surface-header-visibility", chain -> {
                Object result = chain.proceed();
                observeHeader(view, progress, chain.getThisObject());
                return result;
            });
            module.hookSite(transition, "surface-header-transition", chain -> {
                Object result = chain.proceed();
                observeHeader(view, progress, chain.getThisObject());
                return result;
            });
            module.hookSite(attached, "surface-header-attached", chain -> {
                Object result = chain.proceed();
                observeHeader(view, progress, chain.getThisObject());
                return result;
            });
        });
        module.install("surface-compose-view", () -> {
            Class<?> composer = module.type("androidx.compose.runtime.Composer");
            localView = StatusIconModule.field(
                    module.type("androidx.compose.ui.platform.AndroidCompositionLocals_androidKt"), "LocalView").get(null);
            localValue = composer.getMethod("consume", module.type("androidx.compose.runtime.CompositionLocal"));
        });
    }

    private synchronized void observeHeader(Field view, Field progress, Object controller) throws IllegalAccessException {
        if (!(view.get(controller) instanceof View root)) return;
        boolean expanded = progress.getFloat(controller) >= .5f;
        if (root == header.get() && expanded == qsExpanded) return;
        header = new WeakReference<>(root);
        qsExpanded = expanded;
        // The two shade states share attached views, which may keep their display lists.
        for (var entry : marks.entrySet()) {
            View marked = entry.getKey();
            if (marked == null || !marked.isShown() || !isInside(marked, root)) continue;
            int[] evidence = entry.getValue();
            for (int i = 0; i < evidence.length; i++) {
                if (evidence[i] != 0) surfaces.set((expanded ? QS : NOTIFICATIONS) * evidence.length + i, evidence[i]);
            }
        }
    }

    synchronized void group(ViewGroup view, String location) {
        if ("HOME".equals(location) || "QS".equals(location)) groups.put(view, location);
    }

    View compositionView(Object composer) {
        if (localValue == null || composer == null) return null;
        try {
            Object view = localValue.invoke(composer, localView);
            return view instanceof View node ? node : null;
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return null;
        }
    }

    synchronized void icon(View view, Icon icon, boolean custom) {
        if (view == null) return;
        int surface = surface(view);
        if (surface < 0) return;
        int value = custom ? 1 : 2;
        int index = icon.ordinal();
        int[] evidence = marks.computeIfAbsent(view, ignored -> new int[NO_DATA.length()]);
        evidence[index] = value;
        surfaces.set(surface * evidence.length + index, value);
    }

    private int surface(View view) {
        View shade = header.get();
        for (View node = view; node != null; node = parent(node)) {
            String location = groups.get(node);
            if ("HOME".equals(location) || node.getClass().getName().endsWith(".PhoneStatusBarView")) return BAR;
            if ("QS".equals(location) || node == shade) return qsExpanded ? QS : NOTIFICATIONS;
        }
        return -1;
    }

    private static View parent(View view) {
        ViewParent parent = view.getParent();
        return parent instanceof View node ? node : null;
    }

    private static boolean isInside(View view, View root) {
        for (View node = view; node != null; node = parent(node)) if (node == root) return true;
        return false;
    }

    String diagnostic() {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < surfaces.length(); i++) {
            if (i != 0 && i % NO_DATA.length() == 0) result.append('/');
            result.append(MARKS.charAt(surfaces.get(i)));
        }
        return result.toString();
    }
}
