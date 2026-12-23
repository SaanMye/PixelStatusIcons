package dev.saanmyetf.pixelstatusrev;

import android.content.SharedPreferences;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

import java.lang.ref.WeakReference;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

final class ModuleConnection implements XposedServiceHelper.OnServiceListener {
    private static final ModuleConnection INSTANCE = new ModuleConnection();

    private volatile WeakReference<SettingsActivity> activity = new WeakReference<>(null);
    private final AtomicReference<XposedService> service = new AtomicReference<>();
    private final AtomicBoolean registered = new AtomicBoolean();
    private final AtomicReference<StatusConfig> latest = new AtomicReference<>();
    private final AtomicBoolean queued = new AtomicBoolean();
    private final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor();
    private volatile StatusConfig published;
    private volatile int api;
    private volatile boolean scoped;

    static void attach(SettingsActivity activity) {
        INSTANCE.activity = new WeakReference<>(activity);
        if (INSTANCE.registered.compareAndSet(false, true)) XposedServiceHelper.registerListener(INSTANCE);
        submit(activity.desired());
    }

    static XposedService service() {
        return INSTANCE.service.get();
    }

    static int api() { return INSTANCE.api; }
    static boolean scoped() { return INSTANCE.scoped; }
    static boolean synced(StatusConfig desired) { return desired.equals(INSTANCE.published); }

    static void submit(StatusConfig desired) {
        INSTANCE.latest.accumulateAndGet(desired,
                (previous, next) -> previous == null || previous.revision() <= next.revision() ? next : previous);
        INSTANCE.queue();
    }

    private void queue() {
        if (service.get() != null && queued.compareAndSet(false, true)) writer.execute(this::publish);
    }

    private void publish() {
        StatusConfig desired = latest.get();
        XposedService connection = service.get();
        try {
            if (connection == null || desired == null) return;
            api = connection.getApiVersion();
            var scope = connection.getScope();
            scoped = scope != null && scope.contains(StatusIconModule.SYSTEM_UI);
            if (!scoped || api < XposedService.API_102 || desired.equals(published)) return;
            SharedPreferences prefs = connection.getRemotePreferences(StatusConfig.GROUP);
            boolean saved = prefs.edit().putLong(StatusConfig.KEY, desired.pack()).commit();
            if (saved && service.get() == connection) published = desired;
        } catch (RuntimeException ignored) {
            // Local settings stay available if LSPosed reconnects.
        } finally {
            queued.set(false);
            notifyActivity();
            if (desired != latest.get() || connection != service.get()) queue();
        }
    }

    @Override public void onServiceBind(XposedService connection) {
        published = null;
        service.set(connection);
        queue();
        notifyActivity();
    }

    @Override public void onServiceDied(XposedService connection) {
        if (service.compareAndSet(connection, null)) {
            published = null;
            scoped = false;
            api = 0;
            notifyActivity();
        }
    }

    private void notifyActivity() {
        SettingsActivity settings = activity.get();
        if (settings != null) settings.connectionChanged();
    }
}
