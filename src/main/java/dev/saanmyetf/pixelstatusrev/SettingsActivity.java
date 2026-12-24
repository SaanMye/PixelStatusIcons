package dev.saanmyetf.pixelstatusrev;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public final class SettingsActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String PREFIX = "/assets/red/";
    private static final String START = "https://" + HOST + PREFIX + "index.html";
    private static final Map<String, String> ASSETS = Map.of("index.html", "text/html", "app.css", "text/css",
            "app.js", "application/javascript", "i18n.js", "application/javascript");
    private static final Set<String> THEME_COLORS = Set.of(
            "system_accent1_100", "system_accent1_200", "system_accent1_600", "system_accent1_800",
            "system_accent2_100", "system_accent2_200", "system_accent2_700", "system_accent2_800",
            "system_neutral1_10", "system_neutral1_50", "system_neutral1_900", "system_neutral1_950",
            "system_neutral1_100", "system_neutral1_800", "system_neutral2_100", "system_neutral2_800");
    private final ScheduledExecutorService jobs = Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> observation;
    private SharedPreferences prefs;
    private SystemUiSession system;
    private WebView web;
    private FrameLayout content;
    private volatile boolean busy;

    private volatile String restartNote = "Sem tentativa";

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        prefs = getSharedPreferences("ui_config", MODE_PRIVATE);
        system = new SystemUiSession(getApplicationContext());
        migrateSettings();
        content = new FrameLayout(this);
        web = new WebView(this);
        web.setBackgroundColor(Color.TRANSPARENT);
        content.setBackgroundColor(Color.BLACK);
        content.addView(web, new FrameLayout.LayoutParams(-1, -1));
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarContrastEnforced(false);
        content.setOnApplyWindowInsetsListener((view, insets) -> {
            var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(content);

        var settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportMultipleWindows(false);
        web.setWebViewClient(new LocalPanel());
        Bridge bridge = new Bridge();
        web.addJavascriptInterface(bridge, "PixelSettings");
        web.addJavascriptInterface(bridge, "LabPanel");
        web.addJavascriptInterface(bridge, "LabBattery");
        web.addJavascriptInterface(new LabSheets(this, web), "LabSheets");
        checkLatest();
        web.loadUrl(START);
        if (StatusConfig.supported()) ModuleConnection.attach(this);
    }

    private void migrateSettings() {
        if (prefs.contains(StatusConfig.KEY)) return;
        var previous = StatusConfig.read(prefs);
        boolean olderSettings = !prefs.contains(StatusConfig.LEGACY_KEY) && prefs.contains("single_sim");
        StatusConfig config = new StatusConfig(System.currentTimeMillis(),
                previous.wifiFirst() || (olderSettings && prefs.getBoolean("wifi_first", false)),
                olderSettings ? (prefs.getBoolean("single_sim", false)
                        ? StatusConfig.SimMode.ONE : StatusConfig.SimMode.TWO) : previous.simMode(),
                previous.hidePercent() || (olderSettings && prefs.getBoolean("hide_battery_percent", false)));
        prefs.edit().putLong(StatusConfig.KEY, config.pack()).apply();
    }

    StatusConfig desired() {
        return StatusConfig.read(prefs);
    }

    private volatile String latest = "";

    // Só responde com o repositório público; sem rede ou com 404, nada muda na tela.
    private void checkLatest() {
        new Thread(() -> {
            java.net.HttpURLConnection connection = null;
            try {
                connection = (java.net.HttpURLConnection) new java.net.URL(
                        "https://api.github.com/repos/SaanMye/PixelStatusIcons/releases/latest").openConnection();
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                if (connection.getResponseCode() != 200) return;
                try (var in = connection.getInputStream()) {
                    var body = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    latest = new JSONObject(body).optString("tag_name").replaceFirst("^v", "");
                }
            } catch (java.io.IOException | org.json.JSONException unavailable) {
                latest = "";
            } finally {
                if (connection != null) connection.disconnect();
            }
        }).start();
    }

    private void sendToSystemUi(android.content.Intent intent) {
        sendBroadcast(intent.setAction(StatusConfig.ACTION_APPLY).setPackage(StatusIconModule.SYSTEM_UI), null,
                android.app.BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
    }

    private synchronized boolean save(boolean wifi, StatusConfig.SimMode mode, boolean hide) {
        StatusConfig previous = desired();
        if (previous.wifiFirst() == wifi && previous.simMode() == mode && previous.hidePercent() == hide) return true;
        long revision = Math.max(previous.revision() + 1, System.currentTimeMillis());
        boolean saved = prefs.edit().putLong(StatusConfig.KEY, new StatusConfig(revision, wifi, mode, hide).pack()).commit();
        if (saved) {
            ModuleConnection.submit(desired());
            sendToSystemUi(new android.content.Intent().putExtra(StatusConfig.KEY, desired().pack()));
        }
        return saved;
    }

    void connectionChanged() {
        emit("");
        enqueue(() -> {
            if (observation != null) observation.cancel(false);
            StatusConfig config = desired();
            if (ModuleConnection.synced(config) && system.root().equals("GRANTED")) observe(config.revision(), 0);
        });
    }

    private void observe(long revision, int attempt) {
        observation = jobs.schedule(() -> {
            if (desired().revision() != revision) return;
            system.refresh();
            emit("");
            var snapshot = system.snapshot();
            if (attempt < 2 && snapshot.runtime() >= 3
                    && (snapshot.revision() != revision || !snapshot.applied() && snapshot.issue().equals("none"))) {
                observe(revision, attempt + 1);
            }
        }, attempt == 0 ? 180 : 400, TimeUnit.MILLISECONDS);
    }

    private void enqueue(Runnable job) {
        try {
            jobs.execute(job);
        } catch (RejectedExecutionException ignored) { }
    }

    private synchronized void runAction(String name) {
        if (busy || !StatusConfig.supported()) return;
        busy = true;
        enqueue(() -> {
            String message = "";
            try {
                switch (name) {
                    case "root" -> {
                        system.checkRoot();
                        system.refresh();
                    }
                    case "refresh" -> {
                        ModuleConnection.submit(desired());
                        system.refresh();
                    }
                    case "restart" -> {
                        boolean saved = ModuleConnection.synced(desired());
                        if (!saved) {
                            message = "Confira o escopo System UI no LSPosed.";
                        } else {
                            restartNote = switch (system.restart(desired().revision())) {
                                case APPLIED -> "Ajustes ativos no novo processo do System UI.";
                                case UNCONFIRMED -> "System UI reiniciado. O módulo ainda não respondeu.";
                                case NO_NEW_PID -> "Serviço do System UI ainda indisponível";
                                case NOT_SENT -> "System UI indisponível. Tente novamente.";
                            };
                            message = restartNote;
                        }
                    }
                    case "copy" -> {
                        system.refresh();
                        String report = "Pixel Status Icons Lab\n" + Build.MODEL + " · " + Build.VERSION.INCREMENTAL
                                + "\nXposed API " + ModuleConnection.api() + " · root " + system.root() + "\n"
                                + system.snapshot().diagnostic();
                        runOnUiThread(() -> getSystemService(ClipboardManager.class)
                                .setPrimaryClip(ClipData.newPlainText("Pixel Status Icons Lab", report)));
                        message = "Diagnóstico do System UI copiado.";
                    }
                }
            } catch (RuntimeException e) {
                message = "A operação falhou";
            } finally {
                busy = false;
                emit(message);
            }
        });
    }

    private void emit(String message) {
        runOnUiThread(() -> {
            if (!isDestroyed() && web != null) web.evaluateJavascript(
                    "window.receiveStatus?.(" + state() + "," + JSONObject.quote(message) + ")", null);
        });
    }

    private JSONObject state() {
        SystemUiSession.Snapshot snapshot = system.snapshot();
        StatusConfig config = desired();
        boolean applied = snapshot.runtime() >= 3 && snapshot.active() && snapshot.applied()
                && snapshot.revision() == config.revision();
        boolean preferencesSaved = ModuleConnection.synced(config);
        boolean reload = preferencesSaved && snapshot.active() && snapshot.runtime() < 4;
        boolean single = config.simMode().single(snapshot.sims());
        try {
            return new JSONObject().put("supported", StatusConfig.supported()).put("root", system.root())
                    .put("device", Build.MODEL).put("firmware", Build.VERSION.INCREMENTAL).put("busy", busy)
                    .put("active", snapshot.active()).put("applied", applied).put("prefs", ModuleConnection.scoped())
                    .put("remoteSaved", preferencesSaved).put("xposedApi", ModuleConnection.api())
                    .put("pending", !preferencesSaved || snapshot.active() && !applied).put("wifiFirst", config.wifiFirst()).put("singleSim", single)
                    .put("simMode", config.simMode().name()).put("reloadRequired", reload)
                    .put("liveOrder", snapshot.liveOrder()).put("liveSim", snapshot.liveSim())
                    .put("liveBattery", snapshot.liveBattery()).put("coverage", snapshot.coverage())
                    .put("systemUiPid", snapshot.pid()).put("simCount", snapshot.sims()).put("signalCount", snapshot.signals())
                    .put("signalHook", snapshot.stackHook()).put("hasBinding", snapshot.signals() >= 0)
                    .put("stacked", !snapshot.single() && snapshot.signals() > 0)
                    .put("activeMode", snapshot.single() ? "single" : "dual")
                    .put("runtimeNote", snapshot.active() ? "Módulo carregado" : "Aguardando leitura")
                    .put("applyIssue", snapshot.active() ? snapshot.issue() : "none")
                    .put("restartNote", restartNote);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override protected void onDestroy() {
        jobs.shutdownNow();
        if (web != null) {
            content.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    public final class Bridge {
        @JavascriptInterface public String state() { return SettingsActivity.this.state().toString(); }
        @JavascriptInterface public void requestRoot() { runAction("root"); }
        @JavascriptInterface public void refreshStatus() { runAction("refresh"); }
        @JavascriptInterface public void restartSystemUi() { runAction("restart"); }
        @JavascriptInterface public void copyDiagnostic() { runAction("copy"); }
        @JavascriptInterface public boolean supportedPlatform() { return StatusConfig.supported(); }
        @JavascriptInterface public synchronized boolean saveLayout(boolean wifi, String mode) {
            try {
                return save(wifi, StatusConfig.SimMode.valueOf(mode), desired().hidePercent());
            } catch (IllegalArgumentException | NullPointerException invalid) {
                return false;
            }
        }
        @JavascriptInterface public boolean getHidden() { return desired().hidePercent(); }
        @JavascriptInterface public synchronized boolean saveHidden(boolean hidden) {
            StatusConfig config = desired();
            return save(config.wifiFirst(), config.simMode(), hidden);
        }
        @JavascriptInterface public synchronized boolean resetDefaults() {
            StatusConfig defaults = StatusConfig.DEFAULT;
            boolean saved = save(defaults.wifiFirst(), defaults.simMode(), defaults.hidePercent());
            return saved && (!getNativeChip() || saveNativeChip(false));
        }
        @JavascriptInterface public void exportSettings() {
            String data = "PSI1:" + desired().pack() + ":" + (getNativeChip() ? 1 : 0) + ":" + getTheme();
            runOnUiThread(() -> getSystemService(ClipboardManager.class)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Pixel Status Icons", data)));
        }
        @JavascriptInterface public synchronized boolean importSettings() {
            try {
                var clip = getSystemService(ClipboardManager.class).getPrimaryClip();
                String[] part = clip.getItemAt(0).getText().toString().trim().split(":", 4);
                if (part.length != 4 || !part[0].equals("PSI1")) return false;
                StatusConfig config = StatusConfig.unpack(Long.parseLong(part[1]));
                boolean saved = save(config.wifiFirst(), config.simMode(), config.hidePercent());
                if (!part[3].isEmpty()) saved &= saveTheme(part[3]);
                if (chipReady()) saved &= saveNativeChip(part[2].equals("1"));
                return saved;
            } catch (RuntimeException invalid) {
                return false;
            }
        }
        @JavascriptInterface public String latestVersion() { return latest; }
        @JavascriptInterface public void openReleases() {
            runOnUiThread(() -> {
                try {
                    startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://github.com/SaanMye/PixelStatusIcons/releases")));
                } catch (android.content.ActivityNotFoundException noBrowser) {
                    // Sem navegador, o botão não faz nada.
                }
            });
        }
        @JavascriptInterface public boolean chipReady() {
            return ModuleConnection.service() != null;
        }
        @JavascriptInterface public boolean getNativeChip() {
            try {
                var service = ModuleConnection.service();
                return service != null && service.getRemotePreferences(StatusConfig.GROUP)
                        .getBoolean(ChargingChipArtwork.NATIVE_KEY, false);
            } catch (RuntimeException unavailable) {
                return false;
            }
        }
        @JavascriptInterface public boolean saveNativeChip(boolean stock) {
            try {
                var service = ModuleConnection.service();
                boolean saved = service != null && service.getRemotePreferences(StatusConfig.GROUP).edit()
                        .putBoolean(ChargingChipArtwork.NATIVE_KEY, stock).commit();
                if (saved) sendToSystemUi(new android.content.Intent()
                        .putExtra(ChargingChipArtwork.NATIVE_KEY, stock));
                return saved;
            } catch (RuntimeException unavailable) {
                return false;
            }
        }
        @JavascriptInterface public String getTheme() { return prefs.getString("panel_theme", ""); }
        @JavascriptInterface public boolean saveTheme(String theme) {
            return theme != null && theme.length() < 1200
                    && prefs.edit().putString("panel_theme", theme).commit();
        }
        @JavascriptInterface public String systemLanguage() {
            return getResources().getConfiguration().getLocales().get(0).getLanguage();
        }
        @JavascriptInterface public int systemColor(String name) {
            if (!THEME_COLORS.contains(name)) return 0;
            int color = getResources().getIdentifier(name, "color", "android");
            return color == 0 ? 0 : getColor(color);
        }
        @JavascriptInterface public void setPanelColors(int color, boolean light) {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                content.setBackgroundColor(color);
                WindowInsetsController controller = getWindow().getInsetsController();
                int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                if (controller != null) controller.setSystemBarsAppearance(light ? flags : 0, flags);
            });
        }
    }

    private final class LocalPanel extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return !START.equals(request.getUrl().toString());
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            String path = uri.getPath();
            if ("https".equals(uri.getScheme()) && HOST.equals(uri.getHost()) && path != null
                    && path.startsWith(PREFIX)) {
                String name = path.substring(PREFIX.length());
                String mime = ASSETS.get(name);
                if (mime != null) {
                    try {
                        return new WebResourceResponse(mime, "UTF-8", 200, "OK",
                                Map.of("Content-Security-Policy", "default-src 'none'; script-src 'self'; "
                                        + "style-src 'self' 'unsafe-inline'; img-src 'self' data:"),
                                getAssets().open("red/" + name));
                    } catch (IOException ignored) { }
                }
            }
            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", null,
                    new ByteArrayInputStream(new byte[0]));
        }
    }
}
