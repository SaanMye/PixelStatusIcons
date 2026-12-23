package dev.saanmyetf.pixelstatusrev;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.Properties;
import java.util.WeakHashMap;

final class IconArtwork {
    private static final String UI = StatusIconModule.SYSTEM_UI;
    private static final String MOBILE = StatusIconModule.MOBILE;
    private static final String WIFI = UI + ".statusbar.pipeline.wifi.ui.";
    private static final String STACK = UI + ".statusbar.pipeline.shared.ui.composable.StackedMobileIconKt";
    private final StatusIconModule module;
    private final ThreadLocal<StackLayers> activeStack = new ThreadLocal<>();
    private final ThreadLocal<StackRat> activeStackRat = new ThreadLocal<>();
    private final ThreadLocal<SlotLoad> slotLoad = new ThreadLocal<>();
    private final Set<View> monochromeSlots = Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<Integer, Long> unavailableArt = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile Catalog catalog;

    IconArtwork(StatusIconModule module) {
        this.module = module;
    }

    void load(Context systemUi) {
        if (catalog != null) return;
        try {
            Resources art = systemUi.getPackageManager().getResourcesForApplication(module.getModuleApplicationInfo());
            Properties aliases = new Properties();
            try (InputStream stream = art.getAssets().open("status-icons.properties")) {
                aliases.load(stream);
            }
            Map<Integer, Entry> byId = new HashMap<>();
            Map<Integer, Integer> modeArt = new HashMap<>();
            Resources host = systemUi.getResources();
            for (String name : aliases.stringPropertyNames()) {
                String replacement = aliases.getProperty(name);
                int nativeId = host.getIdentifier(name, "drawable", UI);
                int artworkId = art.getIdentifier(replacement, "drawable", StatusIconModule.APP);
                if (artworkId != 0 && name.startsWith("ic_zen_mode_")) {
                    int frameworkId = host.getIdentifier(name, "drawable", "android");
                    if (frameworkId != 0) modeArt.put(frameworkId, artworkId);
                }
                if (nativeId == 0 || artworkId == 0) continue;
                SignalArtwork.State signal = SignalArtwork.parse(name);
                SignalIcons icons = signal == null ? null : new SignalIcons(
                        drawableId(art, signal.single(false)), drawableId(art, signal.single(true)),
                        signal.row() == 0 ? 0 : drawableId(art, signal.stackLayer()),
                        drawableId(art, signal.stackSingle(false)), drawableId(art, signal.stackSingle(true)));
                boolean wifi = replacement.startsWith("px_ic_wifi_") || replacement.startsWith("px_wifi_");
                int portalArt = replacement.matches("px_ic_wifi_[0-3]_error")
                        ? drawableId(art, "px_wifi_portal_" + replacement.charAt(11)) : 0;
                byId.put(nativeId, new Entry(artworkId, replacement.contains("_mobiledata_"),
                        NetworkVectors.size(replacement), icons, signal, wifi, portalArt,
                        !replacement.startsWith("px_ic_privacy_")));
            }
            int rowHeight = host.getIdentifier("status_bar_mobile_type_size_updated", "dimen", UI);
            StackIcons[] four = stackIcons(art, 4);
            StackIcons[] five = stackIcons(art, 5);
            catalog = new Catalog(art, Map.copyOf(byId), rowHeight, drawableId(art, "px_nfc_status"),
                    Map.copyOf(modeArt), four, five);
        } catch (android.content.pm.PackageManager.NameNotFoundException | IOException | RuntimeException | LinkageError e) {
            module.warn("artwork", e);
        }
    }

    private static int drawableId(Resources art, String name) {
        return art.getIdentifier(name, "drawable", StatusIconModule.APP);
    }

    private static StackIcons[] stackIcons(Resources art, int bars) {
        StackIcons[] icons = new StackIcons[bars + 1];
        String prefix = "lab_dual_" + bars + "_";
        for (int level = 0; level <= bars; level++) {
            icons[level] = new StackIcons(
                    drawableId(art, prefix + "1_" + level), drawableId(art, prefix + "2_" + level),
                    drawableId(art, prefix + "top_error_" + level), drawableId(art, prefix + "bottom_error_" + level),
                    drawableId(art, prefix + "full_" + level), drawableId(art, prefix + "error_" + level));
        }
        return icons;
    }

    int size() {
        Catalog c = catalog;
        return c == null ? 0 : c.byId.size();
    }

    boolean install() {
        module.install("drawable-density", () -> module.hookSite(Resources.class.getDeclaredMethod(
                "getDrawableForDensity", int.class, int.class, Resources.Theme.class), "drawable-density", chain -> {
            Drawable d = replacement((Resources) chain.getThisObject(), (int) chain.getArg(0), (int) chain.getArg(1));
            return d == null ? chain.proceed() : d;
        }));
        module.install("drawable", () -> module.hookSite(Resources.class.getDeclaredMethod(
                "getDrawable", int.class, Resources.Theme.class), "drawable", chain -> {
            Drawable d = replacement((Resources) chain.getThisObject(), (int) chain.getArg(0), 0);
            return d == null ? chain.proceed() : d;
        }));
        module.install("stacked-vector", () -> module.hookSite(Resources.class.getDeclaredMethod("getXml", int.class),
                "stacked-vector", chain -> {
            XmlResourceParser vector = stackedVector((Resources) chain.getThisObject(), (int) chain.getArg(0));
            return vector == null ? chain.proceed() : vector;
        }));
        installRat();
        installShadow(MOBILE + "viewmodel.CellularIconViewModel", "mobile-shadow", false);
        installShadow(WIFI + "viewmodel.LocationBasedWifiViewModel", "wifi-shadow", true);
        installWifi();
        installSignalState();
        boolean painter = module.install("stack-painter", this::installStackPainter);
        boolean stack = painter && installStack();
        if (painter && module.install("stack-radio", this::installStackRat)) {
            module.install("stack-radio-overlay", () -> installStackActivityIcon("Impl"));
            module.install("stack-radio-overlay-kairos", () -> installStackActivityIcon("Kairos"));
        }
        installSlotIcons();
        installTint();
        return stack;
    }

    private Drawable replacement(Resources host, int id, int density) {
        Catalog c = catalog;
        if (c == null || host == c.art) return null;
        Integer modeId = c.modeArt.get(id);
        if (modeId != null && "android".equals(host.getResourcePackageName(id))) {
            int targetDensity = density == 0 ? host.getDisplayMetrics().densityDpi : density;
            return slotArtwork(c, modeId, targetDensity, true);
        }
        Entry entry = c.byId.get(id);
        if (entry == null || entry.rat || !UI.equals(host.getResourcePackageName(id))) return null;
        int artId = displayedArtwork(entry);
        if (artId == 0) return null;
        int targetDensity = density == 0 ? host.getDisplayMetrics().densityDpi : density;
        return slotArtwork(c, artId, targetDensity, entry.monochrome);
    }

    private Drawable slotArtwork(Catalog c, int id, int density, boolean monochrome) {
        Drawable drawable = loadDrawable(c, id, density);
        SlotLoad load = slotLoad.get();
        if (load != null && monochrome && drawable != null) load.replaced = true;
        return drawable;
    }

    private Drawable loadDrawable(Catalog c, int id, int density) {
        if (id == 0 || artTemporarilyUnavailable(id)) return null;
        try {
            return c.art.getDrawableForDensity(id, density, null);
        } catch (RuntimeException | LinkageError error) {
            markUnavailable(id, "icon-artwork", error);
            return null;
        }
    }

    private boolean artTemporarilyUnavailable(int id) {
        Long retry = unavailableArt.get(id);
        return retry != null && android.os.SystemClock.uptimeMillis() < retry;
    }

    private void markUnavailable(int id, String site, Throwable error) {
        Long previous = unavailableArt.put(id, android.os.SystemClock.uptimeMillis() + 2000);
        if (previous == null) module.warn(site, error);
    }

    private int displayedArtwork(Entry entry) {
        SignalIcons signal = entry.signal;
        if (signal == null) return entry.artId;
        if (module.singleSim()) return signal.single;
        if (signal.layer != 0) return signal.layer;
        return module.simCount() == 1 ? signal.stackSingle : entry.artId;
    }

    // Compose parses vectors without going through Resources.getDrawable.
    private XmlResourceParser stackedVector(Resources host, int id) {
        Catalog c = catalog;
        if (c == null || host == c.art) return null;
        Entry entry = c.byId.get(id);
        if (entry == null || !UI.equals(host.getResourcePackageName(id))) return null;
        if (entry.rat) return null;
        SignalIcons signal = entry.signal;
        if (signal == null) return null;
        int drawable = module.singleSim() ? signal.single : signal.layer;
        if (drawable == 0 && module.simCount() == 1) drawable = signal.stackSingle;
        return drawable == 0 ? null : c.art.getXml(drawable);
    }

    private void installShadow(String owner, String site, boolean wifi) {
        module.install(site, () -> {
            Class<?> wrapper = module.type(UI + ".statusbar.phone.DoubleShadowStatusBarIconDrawable");
            Constructor<?> shadow = wrapper.getDeclaredConstructor(Drawable.class, Context.class, int.class, int.class);
            shadow.setAccessible(true);
            var method = module.method(owner, "getShadowDrawable", View.class, int.class);
            if (method.getReturnType() != wrapper) throw new NoSuchMethodException("status icon shadow return type");
            module.hookSite(method, site, chain -> {
                View slot = (View) chain.getArg(0);
                int id = (int) chain.getArg(1);
                Catalog c = catalog;
                if (c == null || slot == null) return chain.proceed();
                Entry entry = c.byId.get(id);
                if (entry == null || (wifi ? !entry.wifi : entry.signal == null)) return chain.proceed();
                Drawable drawable = replacement(slot.getResources(), id, 0);
                if (drawable == null) return chain.proceed();
                // The native Wi-Fi binder uses the regular image binder when a shadow is absent.
                if (wifi && drawable instanceof Animatable) return null;
                int width = drawable.getIntrinsicWidth();
                int height = drawable.getIntrinsicHeight();
                if (width <= 0 || height <= 0) return chain.proceed();
                // Samsung normally sizes this drawable from the height of the entire group.
                return shadow.newInstance(drawable, slot.getContext(), width, height);
            });
        });
    }

    private void installRat() {
        module.install("radio-view", () -> {
            String owner = MOBILE + "binder.MobileIconBinder$bind$1$2$1$4$1";
            Class<?> resourceIcon = module.type(UI + ".common.shared.model.Icon$Resource");
            Class<?> shadow = module.type(UI + ".statusbar.phone.DoubleShadowStatusBarIconDrawable");
            var wrap = shadow.getDeclaredConstructor(Drawable.class, Context.class, int.class, int.class);
            wrap.setAccessible(true);
            Field resId = StatusIconModule.field(resourceIcon, "resId");
            Field target = StatusIconModule.field(module.type(owner), "$networkTypeView");
            module.hookSite(module.method(owner, "emit", Object.class, module.type("kotlin.coroutines.Continuation")),
                    "radio-view", chain -> {
                Object result = chain.proceed();
                Object icon = chain.getArg(0);
                if (!resourceIcon.isInstance(icon)) return result;
                ImageView view = (ImageView) target.get(chain.getThisObject());
                if (view == null || view.getDrawable() == null) return result;
                Drawable drawable = rat(view, resId.getInt(icon));
                if (drawable == null) {
                    module.report().icon(view, SurfaceReport.Icon.TECHNOLOGY, false);
                    return result;
                }
                if (shadow.isInstance(view.getDrawable())) {
                    drawable = (Drawable) wrap.newInstance(drawable, view.getContext(),
                            drawable.getIntrinsicWidth(), drawable.getIntrinsicHeight());
                }
                view.setImageDrawable(drawable);
                module.report().icon(view, SurfaceReport.Icon.TECHNOLOGY, true);
                return result;
            });
        });
    }

    private Drawable rat(ImageView slot, int id) {
        Catalog c = catalog;
        if (c == null || slot == null) return null;
        Entry entry = c.byId.get(id);
        if (entry == null || !entry.rat) return null;
        Resources host = slot.getResources();
        ViewGroup.LayoutParams params = slot.getLayoutParams();
        int maxHeight = params != null && params.height > 0
                ? params.height - slot.getPaddingTop() - slot.getPaddingBottom() : 0;
        if (c.rowHeight != 0) maxHeight = minPositive(maxHeight, host.getDimensionPixelSize(c.rowHeight));
        // A group's measured width includes its previous RAT icon and changes when the type changes.
        int maxWidth = params != null && params.width > 0
                ? params.width - slot.getPaddingLeft() - slot.getPaddingRight() : Integer.MAX_VALUE;
        var metrics = host.getDisplayMetrics();
        NetworkVectors.Size size = entry.ratSize;
        if (size == null) return null;
        Drawable d = loadDrawable(c, entry.artId, metrics.densityDpi);
        if (d == null) return null;
        int[] fit = StatusLayout.fit(size.width(), size.height(), metrics.density, maxWidth, maxHeight);
        if (fit == null) return null;
        return new SizedArtwork(d, fit[0], fit[1]);
    }

    private static int minPositive(int a, int b) {
        if (a <= 0) return b;
        return b <= 0 ? a : Math.min(a, b);
    }

    private void installWifi() {
        module.install("wifi-states", () -> {
            String owner = WIFI + "binder.WifiViewBinder$bind$1$1$2$1";
            Class<?> visible = module.type(WIFI + "model.WifiIcon$Visible");
            Class<?> icon = module.type(UI + ".common.shared.model.Icon$Resource");
            Field image = StatusIconModule.field(module.type(owner), "$iconView");
            Field resource = StatusIconModule.field(visible, "icon");
            Field id = StatusIconModule.field(icon, "resId");
            Class<?> shadow = module.type(UI + ".statusbar.phone.DoubleShadowStatusBarIconDrawable");
            var wrap = shadow.getDeclaredConstructor(Drawable.class, Context.class, int.class, int.class);
            wrap.setAccessible(true);
            module.hookSite(module.method(owner, "emit", Object.class, module.type("kotlin.coroutines.Continuation")),
                    "wifi-states", chain -> {
                ImageView view = (ImageView) image.get(chain.getThisObject());
                if (view == null) return chain.proceed();
                Drawable previous = view.getDrawable();
                Object result = chain.proceed();
                Drawable current = view.getDrawable();
                Object model = chain.getArg(0);
                boolean shown = visible.isInstance(model);
                if ((previous != current || !shown) && previous instanceof Animatable animation) animation.stop();
                if (!shown) return result;
                if (current instanceof Animatable animation) {
                    if (!animation.isRunning()) animation.start();
                }
                Catalog c = catalog;
                Object resourceIcon = resource.get(model);
                if (c == null || !icon.isInstance(resourceIcon)) return result;
                Entry entry = c.byId.get(id.getInt(resourceIcon));
                module.report().icon(view, SurfaceReport.Icon.WIFI,
                        entry != null && entry.wifi && !artTemporarilyUnavailable(entry.artId));
                if (entry == null || !entry.wifi) return result;
                boolean portal = entry.portalArt != 0 && wifiHasPortal(view.getContext());
                if (!portal && current != null) return result;
                Drawable art = loadDrawable(c, portal ? entry.portalArt : entry.artId,
                        view.getResources().getDisplayMetrics().densityDpi);
                if (art == null) return result;
                if (shadow.isInstance(current)) {
                    art = (Drawable) wrap.newInstance(art, view.getContext(), art.getIntrinsicWidth(), art.getIntrinsicHeight());
                }
                view.setImageDrawable(art);
                if (art instanceof Animatable animation) animation.start();
                return result;
            });
        });
    }

    @SuppressWarnings("deprecation")
    private static boolean wifiHasPortal(Context context) {
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        if (connectivity == null) return false;
        // An unvalidated Wi-Fi connection can sit beside the active cellular default route.
        NetworkCapabilities wifi = null;
        for (Network network : connectivity.getAllNetworks()) {
            NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            if (wifi != null) return false;
            wifi = caps;
        }
        return wifi != null && wifi.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
    }

    private void installSignalState() {
        module.install("signal-state", () -> {
            String owner = MOBILE + "binder.MobileIconBinder$bind$1$2$1$2$2";
            Class<?> model = module.type(UI + ".statusbar.pipeline.mobile.domain.model.SignalIconModel"
                    + "$CellularTypeIconModel$Cellular");
            Field visible = StatusIconModule.field(model, "showSignal");
            Field exclamation = StatusIconModule.field(model, "showExclamationMark");
            Field nativeId = StatusIconModule.field(model, "iconId");
            Field target = StatusIconModule.field(module.type(owner), "$iconView");
            var second = module.type("kotlin.Pair").getMethod("getSecond");
            Class<?> shadow = module.type(UI + ".statusbar.phone.DoubleShadowStatusBarIconDrawable");
            var wrap = shadow.getDeclaredConstructor(Drawable.class, Context.class, int.class, int.class);
            wrap.setAccessible(true);
            module.hookSite(module.method(owner, "emit", Object.class, module.type("kotlin.coroutines.Continuation")),
                    "signal-state", chain -> {
                Object result = chain.proceed();
                Object pair = chain.getArg(0);
                Catalog c = catalog;
                if (c == null || !second.getDeclaringClass().isInstance(pair)) return result;
                Object icon = second.invoke(pair);
                if (!model.isInstance(icon)) return result;
                Entry entry = c.byId.get(nativeId.getInt(icon));
                ImageView view = (ImageView) target.get(chain.getThisObject());
                if (view == null || view.getDrawable() == null) return result;
                boolean custom = entry != null && entry.signal != null && !artTemporarilyUnavailable(displayedArtwork(entry));
                module.report().icon(view, SurfaceReport.Icon.SIGNAL, custom);
                if (!custom) return result;
                SignalIcons signal = entry.signal;
                if (!entry.state.warning(visible.getBoolean(icon), exclamation.getBoolean(icon))) return result;
                int id = !module.singleSim() && module.simCount() == 1
                        ? signal.stackError : signal.singleError;
                if (id != 0) {
                    Drawable art = loadDrawable(c, id, view.getResources().getDisplayMetrics().densityDpi);
                    if (art == null) return result;
                    if (shadow.isInstance(view.getDrawable())) {
                        art = (Drawable) wrap.newInstance(art, view.getContext(), art.getIntrinsicWidth(), art.getIntrinsicHeight());
                    }
                    view.setImageDrawable(art);
                }
                return result;
            });
        });
    }

    private boolean installStack() {
        return module.install("stack-state", () -> {
            var dual = module.type(MOBILE + "model.DualSim");
            var cellular = module.type(UI + ".statusbar.pipeline.mobile.domain.model.SignalIconModel$CellularTypeIconModel$Cellular");
            Field primary = StatusIconModule.field(dual, "primary");
            Field secondary = StatusIconModule.field(dual, "secondary");
            Field primaryId = StatusIconModule.field(cellular, "primaryIconId");
            Field secondaryId = StatusIconModule.field(cellular, "secondaryIconId");
            Field visible = StatusIconModule.field(cellular, "showSignal");
            Field exclamation = StatusIconModule.field(cellular, "showExclamationMark");
            var method = module.method(STACK, "StackedMobileIcon-YKxb1Os",
                    dual, long.class, String.class,
                    module.type("androidx.compose.ui.Modifier"),
                    module.type(MOBILE + "util.MobileSignalIconResource"), boolean.class,
                    module.type(UI + ".common.shared.model.Icon$Resource"), Integer.class, float.class, float.class,
                    module.type("androidx.compose.runtime.Composer"), int.class);
            module.hookSite(method, "stack-state", chain -> {
                Catalog c = catalog;
                Object original = chain.getArg(0);
                if (c == null || original == null || module.singleSim()) return chain.proceed();
                Object top = primary.get(original);
                Object bottom = secondary.get(original);
                if (top == null || bottom == null) return chain.proceed();
                int nativeTopId = primaryId.getInt(top);
                Entry topEntry = c.byId.get(nativeTopId);
                int nativeBottomId = secondaryId.getInt(bottom);
                Entry bottomEntry = c.byId.get(nativeBottomId);
                SignalArtwork.State a = topEntry == null ? null : topEntry.state;
                SignalArtwork.State b = bottomEntry == null ? null : bottomEntry.state;
                // Leave carrier-specific overlays and unknown drawables to the firmware.
                if (a == null || (b == null && nativeBottomId != 0)) return chain.proceed();
                StackIcons[] icons = SignalArtwork.stackBars(a, b) == 5 ? c.five : c.four;
                boolean warning = a.warning(visible.getBoolean(top), exclamation.getBoolean(top));
                StackIcons topArt = icons[a.level()];
                int topId;
                int bottomId = 0;
                if (b == null) {
                    topId = warning ? topArt.fullWarning : topArt.full;
                } else {
                    topId = warning ? topArt.warningTop : topArt.top;
                    StackIcons bottomArt = icons[b.level()];
                    bottomId = warning ? bottomArt.warningBottom : bottomArt.bottom;
                    if (bottomId == 0) return chain.proceed();
                }
                if (topId == 0) return chain.proceed();
                float nativeHeight = (float) chain.getArg(8);
                float height = StatusMetrics.stackHeight(nativeHeight);
                Object[] arguments = chain.getArgs().toArray();
                arguments[8] = height;
                StackLayers previous = activeStack.get();
                activeStack.set(new StackLayers(nativeTopId, nativeBottomId, topId, bottomId));
                try {
                    return chain.proceed(arguments);
                } finally {
                    if (previous == null) activeStack.remove();
                    else activeStack.set(previous);
                }
            });
        });
    }

    private void installStackRat() throws ReflectiveOperationException {
        Class<?> painter = module.type("androidx.compose.ui.graphics.painter.Painter");
        Class<?> composer = module.type("androidx.compose.runtime.Composer");
        Class<?> contentScale = module.type("androidx.compose.ui.layout.ContentScale");
        Object inside = StatusIconModule.field(module.type(contentScale.getName() + "$Companion"), "Inside").get(null);
        if (!contentScale.isInstance(inside)) throw new NoSuchFieldException("ContentScale.Inside");
        var image = module.method("androidx.compose.foundation.ImageKt", "Image",
                painter, String.class, module.type("androidx.compose.ui.Modifier"),
                module.type("androidx.compose.ui.Alignment"), contentScale, float.class,
                module.type("androidx.compose.ui.graphics.ColorFilter"), composer, int.class, int.class);
        var ratContent = module.method(STACK + "$$ExternalSyntheticLambda1", "invoke", Object.class, Object.class);
        Field networkIcon = StatusIconModule.field(ratContent.getDeclaringClass(), "f$0");
        Field resource = StatusIconModule.field(networkIcon.getType(), "resId");
        module.hookSite(image, "stack-radio-fit", chain -> {
            StackRat rat = activeStackRat.get();
            if (rat == null || rat.painter == null || rat.painter != chain.getArg(0)) return chain.proceed();
            Object[] args = chain.getArgs().toArray();
            // Center the artwork in Samsung's slot and scale it down only when space is limited.
            args[4] = inside;
            return chain.proceed(args);
        });
        module.hookSite(ratContent, "stack-radio-content", chain -> {
            Catalog c = catalog;
            Object icon = networkIcon.get(chain.getThisObject());
            if (c == null || icon == null) return chain.proceed();
            int id = resource.getInt(icon);
            Entry entry = c.byId.get(id);
            if (entry == null || !entry.rat) return chain.proceed();
            StackRat previous = activeStackRat.get();
            activeStackRat.set(new StackRat(id, entry.artId));
            try {
                return chain.proceed();
            } finally {
                if (previous == null) activeStackRat.remove();
                else activeStackRat.set(previous);
            }
        });
    }

    private void installStackActivityIcon(String implementation) throws ReflectiveOperationException {
        String owner = MOBILE + "viewmodel.StackedMobileIconViewModel" + implementation;
        var typeIcon = module.method(owner, "getNetworkTypeIcon");
        var activityIcon = module.method(owner, "getActivityIcon");
        if (activityIcon.getReturnType() != typeIcon.getReturnType()) {
            throw new NoSuchMethodException("stacked mobile activity resource");
        }
        Field resource = StatusIconModule.field(typeIcon.getReturnType(), "resId");
        module.hookSite(activityIcon, "stack-radio-overlay-" + implementation, chain -> {
            Catalog c = catalog;
            if (c != null) {
                Object network = typeIcon.invoke(chain.getThisObject());
                if (network != null) {
                    Entry entry = c.byId.get(resource.getInt(network));
                    // This is the traffic graphic drawn over the carrier's own RAT artwork.
                    if (entry != null && entry.rat && !artTemporarilyUnavailable(entry.artId)) return null;
                }
            }
            return chain.proceed();
        });
    }

    private void installStackPainter() throws ReflectiveOperationException {
        Class<?> composer = module.type("androidx.compose.runtime.Composer");
        var start = composer.getMethod("startReplaceGroup", int.class);
        var end = composer.getMethod("endReplaceGroup");
        var loadVector = module.method("androidx.compose.ui.res.VectorResources_androidKt", "loadVectorResourceInner",
                Resources.Theme.class, Resources.class, XmlResourceParser.class, int.class);
        loadVector.setAccessible(true);
        Field imageVector = StatusIconModule.field(loadVector.getReturnType(), "imageVector");
        var remember = module.method("androidx.compose.ui.graphics.vector.VectorPainterKt", "rememberVectorPainter",
                imageVector.getType(), composer);
        remember.setAccessible(true);
        var nativePainter = module.method("androidx.compose.ui.res.PainterResources_androidKt", "painterResource",
                int.class, composer, int.class);
        if (!nativePainter.getReturnType().isAssignableFrom(remember.getReturnType())) {
            throw new NoSuchMethodException("stacked vector painter");
        }
        Map<Integer, Object> vectors = new java.util.concurrent.ConcurrentHashMap<>();
        module.hookSite(nativePainter, "stack-painter", chain -> {
            StackLayers layers = activeStack.get();
            Catalog c = catalog;
            if (c == null) return chain.proceed();
            int nativeId = (int) chain.getArg(0);
            StackRat rat = activeStackRat.get();
            boolean radio = rat != null && rat.nativeId == nativeId;
            int id = radio ? rat.artId : layers == null ? 0 : layers.artFor(nativeId);
            if (id == 0 || artTemporarilyUnavailable(id)) return chain.proceed();
            Object scope = chain.getArg(1);
            var origin = module.report().compositionView(scope);
            var kind = radio ? SurfaceReport.Icon.TECHNOLOGY : SurfaceReport.Icon.SIGNAL;
            Object vector = vectors.get(id);
            if (vector == null) {
                try (XmlResourceParser parser = c.art.getXml(id)) {
                    int event;
                    do {
                        event = parser.next();
                    } while (event != XmlResourceParser.START_TAG && event != XmlResourceParser.END_DOCUMENT);
                    if (event == XmlResourceParser.END_DOCUMENT || !"vector".equals(parser.getName())) {
                        return chain.proceed();
                    }
                    vector = imageVector.get(loadVector.invoke(null, c.art.newTheme(), c.art, parser, 0));
                } catch (Exception | LinkageError invalid) {
                    markUnavailable(id, "compose-icon-artwork", invalid);
                    module.report().icon(origin, kind, false);
                    return chain.proceed();
                }
                if (vector == null) return chain.proceed();
                vectors.putIfAbsent(id, vector);
            }
            // Match the framework's vector branch. The remembered painter sees each artwork variant.
            start.invoke(scope, -1771798434);
            try {
                Object result = remember.invoke(null, vector, scope);
                if (radio) rat.painter = result;
                module.report().icon(origin, kind, result != null);
                return result;
            } finally {
                end.invoke(scope);
            }
        });
    }

    private void installSlotIcons() {
        module.install("slot-artwork", () -> {
            String owner = UI + ".statusbar.StatusBarIconView";
            var slotName = module.method(owner, "getSlot");
            module.hookSite(module.method(owner, "getIcon", module.type("com.android.internal.statusbar.StatusBarIcon")),
                    "slot-artwork", chain -> {
                View view = (View) chain.getThisObject();
                Catalog c = catalog;
                if (c == null) return chain.proceed();
                SlotLoad previous = slotLoad.get();
                SlotLoad load = new SlotLoad();
                slotLoad.set(load);
                try {
                    Drawable original = (Drawable) chain.proceed();
                    String slot = (String) slotName.invoke(view);
                    if (original != null && "nfc".equals(slot) && c.nfc != 0) {
                        original = slotArtwork(c, c.nfc, view.getResources().getDisplayMetrics().densityDpi, true);
                    }
                    synchronized (monochromeSlots) {
                        if (original != null && load.replaced) monochromeSlots.add(view);
                        else monochromeSlots.remove(view);
                    }
                    return original;
                } finally {
                    if (previous == null) slotLoad.remove();
                    else slotLoad.set(previous);
                }
            });
        });
    }

    private void installTint() {
        module.install("artwork-tint", () -> {
            String owner = UI + ".statusbar.StatusBarIconView";
            module.hookSite(module.method(owner, "onDarkChanged", ArrayList.class, float.class, int.class),
                    "artwork-tint", chain -> {
                boolean monochrome;
                synchronized (monochromeSlots) {
                    monochrome = monochromeSlots.contains(chain.getThisObject());
                }
                float intensity = (float) chain.getArg(1);
                if (!monochrome || !(intensity <= 0f || intensity >= 1f)) return chain.proceed();
                int tint = StatusMetrics.monochrome((int) chain.getArg(2));
                // Let StatusBarIconView resolve whether its view lies inside the tint region.
                return chain.proceed(new Object[]{chain.getArg(0), intensity, tint});
            });
        });
    }

    private static final class SlotLoad {
        boolean replaced;
    }

    private record SignalIcons(int single, int singleError, int layer, int stackSingle, int stackError) {}
    private record StackIcons(int top, int bottom, int warningTop, int warningBottom, int full, int fullWarning) {}
    private record Entry(int artId, boolean rat, NetworkVectors.Size ratSize, SignalIcons signal,
                         SignalArtwork.State state, boolean wifi, int portalArt, boolean monochrome) {}
    private record Catalog(Resources art, Map<Integer, Entry> byId, int rowHeight, int nfc,
                           Map<Integer, Integer> modeArt, StackIcons[] four, StackIcons[] five) {}

    private static final class StackRat {
        final int nativeId;
        final int artId;
        Object painter;

        StackRat(int nativeId, int artId) {
            this.nativeId = nativeId;
            this.artId = artId;
        }
    }

    private static final class StackLayers {
        private final int nativeTopId, nativeBottomId, topArt, bottomArt;
        private boolean topDrawn;

        StackLayers(int nativeTopId, int nativeBottomId, int topArt, int bottomArt) {
            this.nativeTopId = nativeTopId;
            this.nativeBottomId = nativeBottomId;
            this.topArt = topArt;
            this.bottomArt = bottomArt;
        }

        int artFor(int id) {
            if (id == nativeTopId && !topDrawn) {
                topDrawn = true;
                return topArt;
            }
            return id == nativeBottomId ? bottomArt : 0;
        }
    }
}
