package dev.saanmyetf.pixelstatusrev;

import android.app.Application;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;

import io.github.libxposed.api.XposedModule;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class StatusIconModule extends XposedModule {
    static final String SYSTEM_UI = "com.android.systemui";
    static final String APP = "dev.saanmyetf.pixelstatusrev";
    static final String DUMP_ARGUMENT = "--pixel-status-lab";
    static final String DUMP_PREFIX = "PixelStatusLab/102 ";
    private static final String PHONE = SYSTEM_UI + ".statusbar.phone.";
    static final String MOBILE = SYSTEM_UI + ".statusbar.pipeline.mobile.ui.";
    private static final String TAG = "PixelStatusLab";

    private final AtomicBoolean initialized = new AtomicBoolean();
    private final Set<String> unavailable = new ConcurrentSkipListSet<>();
    private final LiveLayout layout = new LiveLayout(this);
    private final SurfaceReport report = new SurfaceReport(this);
    private final IconArtwork artwork = new IconArtwork(this);
    private final BatteryArtwork battery = new BatteryArtwork(this);
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = (prefs, key) -> {
        if (StatusConfig.KEY.equals(key) || StatusConfig.LEGACY_KEY.equals(key) || key == null) {
            desired = StatusConfig.read(prefs);
            scheduleApply();
        }
    };
    private final Runnable apply = this::applyPending;
    private volatile Handler main;
    private String process;
    private ClassLoader loader;
    private volatile StatusConfig active = StatusConfig.DEFAULT;
    private volatile StatusConfig desired = StatusConfig.DEFAULT;
    private volatile String applyIssue = "none";
    private volatile boolean applying;
    private boolean pendingOrder;
    private boolean pendingSim;
    private boolean pendingPercent;
    private boolean shadeStackHook;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        process = param.getProcessName();
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (!SYSTEM_UI.equals(process) || !SYSTEM_UI.equals(param.getPackageName())
                || !StatusConfig.supported() || !initialized.compareAndSet(false, true)) return;
        loader = param.getClassLoader();
        try {
            SharedPreferences prefs = getRemotePreferences(StatusConfig.GROUP);
            prefs.registerOnSharedPreferenceChangeListener(preferenceListener);
            desired = StatusConfig.read(prefs);
        } catch (RuntimeException | LinkageError e) {
            warn("remote-preferences", e);
        }
        active = desired;
        main = new Handler(Looper.getMainLooper());
        install("application", () -> hookSite(Application.class.getDeclaredMethod("attach", Context.class), "application", chain -> {
            Context context = (Context) chain.getArg(0);
            if (SYSTEM_UI.equals(context.getPackageName())) {
                artwork.load(context);
                battery.attach(context);
                listenLive(context);
                layout.attach(context);
            }
            return chain.proceed();
        }));
        for (String key : StatusConfig.LIVE_KEYS) BatteryPainter.option(key, option(key));
        StatusMetrics.iconDp = option("icon_dp");
        StatusMetrics.outside = option("percent_out") == 1;
        boolean icons = option("icons_off") == 0;
        boolean stackArtwork = icons && artwork.install();
        if (icons) layout.install();
        report.install();
        if (stackArtwork) {
            shadeStackHook = install("shade-stack", this::installShadeStack);
        }
        if (option("battery_off") == 0) battery.install();
        install("dump", () -> hookSite(method(SYSTEM_UI + ".SystemUIService", "dump",
                FileDescriptor.class, PrintWriter.class, String[].class), "dump", chain -> {
            String[] args = (String[]) chain.getArg(2);
            if (args != null && args.length == 1 && DUMP_ARGUMENT.equals(args[0])) {
                ((PrintWriter) chain.getArg(1)).println(diagnostic());
                return null;
            }
            return chain.proceed();
        }));
    }

    // Segundo canal para aplicar na hora, caso o aviso das preferências remotas não chegue.
    private void listenLive(Context context) {
        try {
            context.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context ignored, Intent intent) {
                    if ("dev.saanmyetf.pixelstatusrev".equals(getSentFromPackage())) onAppMessage(intent);
                }
            }, new IntentFilter(StatusConfig.ACTION_APPLY), null, main, Context.RECEIVER_EXPORTED);
        } catch (RuntimeException error) {
            warn("live-apply", error);
        }
    }

    private void onAppMessage(Intent intent) {
        applyChipMessage(intent);
        applyBatteryMessage(intent);
        applyConfigMessage(intent);
    }

    private void applyChipMessage(Intent intent) {
        if (!intent.hasExtra(ChargingChipArtwork.NATIVE_KEY)) return;
        ChargingChipArtwork.nativeOverride = intent.getBooleanExtra(ChargingChipArtwork.NATIVE_KEY, false);
    }

    private void applyBatteryMessage(Intent intent) {
        for (String key : StatusConfig.LIVE_KEYS) {
            if (!intent.hasExtra(key)) continue;
            BatteryPainter.option(key, intent.getIntExtra(key, 0));
            battery.updatePercent(active.hidePercent());
        }
    }

    private void applyConfigMessage(Intent intent) {
        if (!intent.hasExtra(StatusConfig.KEY)) return;
        StatusConfig next = StatusConfig.unpack(intent.getLongExtra(StatusConfig.KEY, 0));
        if (next.revision() >= desired.revision()) {
            desired = next;
            scheduleApply();
        }
        // Redesenha mesmo se o aviso do LSPosed chegou antes.
        battery.updatePercent(active.hidePercent());
    }

    int option(String key) {
        try {
            return getRemotePreferences(StatusConfig.GROUP).getInt(key, 0);
        } catch (RuntimeException unavailable) {
            return 0;
        }
    }

    StatusConfig config() { return active; }
    int simCount() { return layout.simCount(); }
    boolean singleSim() { return layout.single(); }
    SurfaceReport report() { return report; }

    void scheduleApply() {
        Handler handler = main;
        if (handler == null || applying || desired.equals(active) && "none".equals(applyIssue)) return;
        handler.removeCallbacks(apply);
        handler.post(apply);
    }

    private void applyPending() {
        StatusConfig target = desired;
        if (target.equals(active) && "none".equals(applyIssue)) return;
        applying = true;
        try {
            applyConfig(target, active);
        } finally {
            applying = false;
            if (!desired.equals(target)) scheduleApply();
        }
    }

    private void applyConfig(StatusConfig target, StatusConfig previous) {
        // New bindings observe the same snapshot, even when the shade or SIM model is absent.
        active = target;
        if (previous.hidePercent() != target.hidePercent()) pendingPercent = true;
        if (pendingPercent) pendingPercent = !battery.updatePercent(target.hidePercent());
        if (previous.wifiFirst() != target.wifiFirst()) pendingOrder = true;
        if (pendingOrder && layout.hasOrder()) {
            try {
                pendingOrder = !layout.reorder(target.wifiFirst());
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                warn("apply-order", error);
            }
        }
        if (previous.simMode() != target.simMode()) pendingSim = true;
        if (pendingSim && layout.hasSim()) {
            try {
                layout.refreshSubscriptions();
                pendingSim = !layout.hasSim();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                warn("apply-sim", error);
            }
        }
        applyIssue = pendingOrder || pendingSim || pendingPercent
                ? (pendingOrder ? "order," : "") + (pendingSim ? "sim," : "") + (pendingPercent ? "battery" : "")
                : "none";
    }

    private void installShadeStack() throws ReflectiveOperationException {
        String binder = MOBILE + "binder.";
        Class<?> location = type(PHONE + "StatusBarLocation");
        Object qs = field(location, "QS").get(null);
        Object home = field(location, "HOME").get(null);
        Class<?> flow = type("kotlinx.coroutines.flow.Flow");
        var stackedVisibility = type(binder + "StackedMobileIconBinder$bind$$inlined$map$1")
                .getDeclaredConstructor(flow, location);
        String ordinaryBinder = binder + "MobileIconBinder$bind$1$1$1$1$4";
        var ordinaryVisibility = method(ordinaryBinder, "emit", Object.class, type("kotlin.coroutines.Continuation"));
        Field viewModel = field(ordinaryVisibility.getDeclaringClass(), "$viewModel");
        Field viewLocation = field(viewModel.getType(), "location");
        var shouldBeVisible = method(binder + "MobileIconBinder$bind$3", "getShouldIconBeVisible");
        Field measuredViewModel = field(shouldBeVisible.getDeclaringClass(), "$viewModel");
        Field common = field(viewModel.getType(), "commonImpl");
        var isStackable = common.getType().getMethod("isStackable");
        var flowValue = type("kotlinx.coroutines.flow.StateFlow").getMethod("getValue");
        Class<?> pair = type("kotlin.Pair");
        var visible = pair.getMethod("getFirst");
        var stackable = pair.getMethod("getSecond");
        Object hideIndividual = pair.getConstructor(Object.class, Object.class).newInstance(false, true);
        // Both binders collect the same stackability flow. Change only their QS visibility policy.
        hookSite(stackedVisibility, "shade-show-stack", chain -> {
            if (shadeStackHook && artwork.size() > 0 && chain.getArg(1) == qs) {
                return chain.proceed(new Object[]{chain.getArg(0), home});
            }
            return chain.proceed();
        });
        // StatusIconContainer measures and positions icons by the binding's visibility.
        hookSite(shouldBeVisible, "shade-measure-stack", chain -> {
            if (shadeStackHook && artwork.size() > 0) {
                Object model = measuredViewModel.get(chain.getThisObject());
                if (viewLocation.get(model) == qs
                        && Boolean.TRUE.equals(flowValue.invoke(isStackable.invoke(common.get(model))))) {
                    return false;
                }
            }
            return chain.proceed();
        });
        hookSite(ordinaryVisibility, "shade-hide-individual", chain -> {
            Object state = chain.getArg(0);
            if (shadeStackHook && artwork.size() > 0 && pair.isInstance(state)
                    && viewLocation.get(viewModel.get(chain.getThisObject())) == qs
                    && Boolean.TRUE.equals(visible.invoke(state)) && Boolean.TRUE.equals(stackable.invoke(state))) {
                return chain.proceed(new Object[]{hideIndividual, chain.getArg(1)});
            }
            return chain.proceed();
        });
    }

    String diagnostic() {
        StatusConfig request = desired;
        StatusConfig shown = active;
        return String.format(Locale.ROOT,
                "%sruntime=4 pid=%d revision=%d applied=%b single=%b sims=%d signals=%d "
                        + "liveOrder=%b liveSim=%b liveBattery=%b stack=%b shadeStack=%b aliases=%d "
                        + "issue=%s coverage=%s missing=%s chip=%s",
                DUMP_PREFIX, Process.myPid(), request.revision(), request.equals(shown) && "none".equals(applyIssue),
                singleSim(), layout.simCount(), layout.visibleSims(), layout.hasOrder(), layout.hasSim(),
                battery.live(), layout.hasSim() || !unavailable.contains("native-stack"), shadeStackHook,
                artwork.size(), applyIssue, report.diagnostic(), String.join(",", unavailable), ChargingChipArtwork.status);
    }

    Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    Method method(String owner, String name, Class<?>... args) throws ReflectiveOperationException {
        return type(owner).getDeclaredMethod(name, args);
    }

    static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    void hookSite(Executable executable, String name, Hooker hooker) {
        hook(executable).setId(name).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(hooker);
    }

    boolean install(String site, Site installer) {
        try {
            installer.install();
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            unavailable.add(site);
            warn(site, e);
            return false;
        }
    }

    void warn(String site, Throwable error) {
        log(Log.WARN, TAG, site, error);
    }

    interface Site {
        void install() throws ReflectiveOperationException;
    }
}
