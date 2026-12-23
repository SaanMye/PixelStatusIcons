package dev.saanmyetf.pixelstatusrev;

import android.content.Context;
import android.content.res.Resources;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import android.view.View;
import android.view.ViewGroup;


import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Comparator;
import java.util.List;

final class LiveLayout {
    private static final String PHONE = StatusIconModule.SYSTEM_UI + ".statusbar.phone.ui.";
    private static final String VIEW_MODEL = StatusIconModule.MOBILE + "viewmodel.MobileIconsViewModel";
    private static final String FLOW = "kotlinx.coroutines.flow.";
    private final StatusIconModule module;
    private volatile Object controller;
    private volatile List<?> subscriptions;
    private volatile int simCount = -1;
    private volatile int visibleSims = -1;
    private volatile boolean orderObserved;
    private volatile boolean reactiveInstalled;
    private Object singleGate;
    private Method setGate;
    private OrderAccess orderAccess;
    private Method setSubscriptions;
    private DataChanges dataChanges;

    LiveLayout(StatusIconModule module) {
        this.module = module;
    }

    void install() {
        module.install("slot-order", () -> module.hookSite(module.type(PHONE + "StatusBarIconList")
                .getDeclaredConstructor(String[].class), "slot-order", chain -> {
            String[] original = (String[]) chain.getArg(0);
            if (original == null) return chain.proceed();
            List<String> mobile = mobileSlots(original);
            orderObserved = orderObserved || (!mobile.isEmpty() && Arrays.asList(original).contains("wifi"));
            return chain.proceed(new Object[]{StatusLayout.slots(original, module.config().wifiFirst(), mobile)});
        }));
        module.install("live-order", this::installOrder);
        module.install("reactive-sim", this::installReactiveSim);
        module.install("subscriptions", this::installSubscriptions);
        module.install("native-stack", () -> module.hookSite(module.method(VIEW_MODEL + "$isStackable$1",
                "invoke", Object.class, Object.class, Object.class), "native-stack", chain -> {
            if (reactiveInstalled || !single() || !(chain.getArg(1) instanceof Boolean)) return chain.proceed();
            Object[] args = chain.getArgs().toArray();
            args[1] = false;
            return chain.proceed(args);
        }));
    }

    void attach(Context context) {
        TelephonyManager telephony = context.getSystemService(TelephonyManager.class);
        if (telephony == null) return;
        try {
            dataChanges = new DataChanges();
            telephony.registerTelephonyCallback(context.getMainExecutor(), dataChanges);
        } catch (RuntimeException error) {
            module.warn("live-data-sim", error);
        }
    }

    boolean single() {
        return module.config().simMode().single(simCount);
    }

    int simCount() { return simCount; }
    int visibleSims() { return visibleSims; }
    boolean hasOrder() { return controller != null && orderAccess != null && orderObserved; }
    boolean hasSim() { return reactiveInstalled && setSubscriptions != null && subscriptions != null; }

    private void installOrder() throws ReflectiveOperationException {
        Class<?> manager = module.type(PHONE + "IconManager");
        var add = module.method(PHONE + "StatusBarIconControllerImpl", "addIconGroup", manager);
        Class<?> icon = module.type(StatusIconModule.SYSTEM_UI + ".statusbar.StatusIconDisplayable");
        var getSlot = icon.getDeclaredMethod("getSlot");
        Class<?> owner = add.getDeclaringClass();
        Field statusList = StatusIconModule.field(owner, "mStatusBarIconList");
        Field slotList = StatusIconModule.field(statusList.getType(), "mSlots");
        Field name = StatusIconModule.field(module.type(PHONE + "StatusBarIconList$Slot"), "mName");
        Field groups = StatusIconModule.field(owner, "mIconGroups");
        Field groupView = StatusIconModule.field(manager, "mGroup");
        Field location = StatusIconModule.field(manager, "mLocation");
        module.hookSite(add, "live-icon-group", chain -> {
            Object result = chain.proceed();
            Object iconManager = chain.getArg(0);
            controller = chain.getThisObject();
            if (groupView.get(iconManager) instanceof ViewGroup view
                    && location.get(iconManager) instanceof Enum<?> area) {
                module.report().group(view, area.name());
            }
            module.scheduleApply();
            return result;
        });
        orderAccess = new OrderAccess(statusList, slotList, name, groups, groupView, getSlot);
    }

    private void installReactiveSim() throws ReflectiveOperationException {
        Class<?> flow = module.type(FLOW + "Flow");
        Class<?> transform = module.type("kotlin.jvm.functions.Function3");
        var combine = module.type(FLOW + "FlowKt__ZipKt$combine$$inlined$unsafeFlow$1")
                .getDeclaredConstructor(flow, flow, transform);
        var make = module.method(FLOW + "StateFlowKt", "MutableStateFlow", Object.class);
        var set = make.getReturnType().getMethod("setValue", Object.class);
        Class<?> owner = module.type(VIEW_MODEL);
        Field target = StatusIconModule.field(owner, "isStackable");
        Field scope = StatusIconModule.field(owner, "scope");
        Class<?> started = module.type(FLOW + "SharingStarted");
        Object lazily = StatusIconModule.field(module.type(FLOW + "SharingStarted$Companion"), "Lazily").get(null);
        var stateIn = module.method(FLOW + "FlowKt", "stateIn", flow, scope.getType(), started, Object.class);
        var constructors = owner.getDeclaredConstructors();
        if (constructors.length != 1 || !target.getType().isAssignableFrom(stateIn.getReturnType())) {
            throw new NoSuchMethodException("reactive mobile view model");
        }
        // Use a System UI-owned Flow and scope so changes go through the native collectors.
        Object gate = make.invoke(null, single());
        Object combineValues = Proxy.newProxyInstance(transform.getClassLoader(), new Class<?>[]{transform},
                (proxy, method, args) -> switch (method.getName()) {
                    case "invoke" -> Boolean.TRUE.equals(args[0]) && !Boolean.TRUE.equals(args[1]);
                    case "toString" -> "Lab SIM mode";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        module.hookSite(constructors[0], "live-sim-flow", chain -> {
            Object result = chain.proceed();
            Object model = chain.getThisObject();
            Object source = target.get(model);
            if (flow.isInstance(source)) {
                Object merged = combine.newInstance(source, gate, combineValues);
                Object state = stateIn.invoke(null, merged, scope.get(model), lazily, false);
                if (target.getType().isInstance(state)) {
                    target.set(model, state);
                    reactiveInstalled = true;
                    module.scheduleApply();
                }
            }
            return result;
        });
        setGate = set;
        singleGate = gate;
    }

    private void installSubscriptions() throws ReflectiveOperationException {
        var update = module.method(PHONE + "StatusBarIconControllerImpl", "setNewMobileIconSubIds", List.class);
        module.hookSite(update, "subscriptions", chain -> {
            if (!(chain.getArg(0) instanceof List<?> ids)) return chain.proceed();
            controller = chain.getThisObject();
            subscriptions = new ArrayList<>(ids);
            simCount = (int) ids.stream().filter(id -> id instanceof Integer n && n >= 0 && n < Integer.MAX_VALUE)
                    .distinct().count();
            updateGate();
            boolean single = single();
            visibleSims = single ? Math.min(1, simCount) : simCount;
            List<?> selected = single && ids.size() > 1
                    ? StatusLayout.subscriptions(ids, SubscriptionManager.getActiveDataSubscriptionId(),
                            SubscriptionManager.getDefaultDataSubscriptionId()) : ids;
            Object result = chain.proceed(new Object[]{new ArrayList<>(selected)});
            module.scheduleApply();
            return result;
        });
        setSubscriptions = update;
    }

    void refreshSubscriptions() throws ReflectiveOperationException {
        updateGate();
        List<?> last = subscriptions;
        if (last != null && setSubscriptions != null && controller != null) {
            setSubscriptions.invoke(controller, new ArrayList<>(last));
        }
    }

    private void updateGate() {
        if (singleGate == null) return;
        try {
            setGate.invoke(singleGate, single());
        } catch (ReflectiveOperationException | RuntimeException error) {
            reactiveInstalled = false;
            module.warn("update-sim-flow", error);
        }
    }

    boolean reorder(boolean wifiFirst) throws ReflectiveOperationException {
        Object host = controller;
        OrderAccess access = orderAccess;
        if (host == null || access == null || !orderObserved) return false;
        return access.apply(host, wifiFirst);
    }

    private static List<String> mobileSlots(String[] slots) {
        List<String> present = Arrays.asList(slots);
        List<String> mobile = new ArrayList<>();
        Resources framework = Resources.getSystem();
        for (String candidate : List.of("mobile", "mobile2", "mobile3", "stacked_mobile")) {
            if (present.contains(candidate)) mobile.add(candidate);
            int resource = framework.getIdentifier("status_bar_" + candidate, "string", "android");
            if (resource == 0) continue;
            String configured = framework.getString(resource);
            if (present.contains(configured) && !mobile.contains(configured)) mobile.add(configured);
        }
        return mobile;
    }

    private record OrderAccess(Field statusList, Field slotList, Field name, Field groups,
                               Field groupView, Method getSlot) {
        boolean apply(Object controller, boolean wifiFirst) throws ReflectiveOperationException {
            Object candidate = slotList.get(statusList.get(controller));
            Object managers = groups.get(controller);
            if (!(candidate instanceof ArrayList<?> list) || !(managers instanceof List<?> icons)) return false;
            return reorderSlots(list, icons, wifiFirst);
        }

        private <T> boolean reorderSlots(ArrayList<T> slots, List<?> managers, boolean wifiFirst)
                throws ReflectiveOperationException {
            var names = new java.util.IdentityHashMap<T, String>();
            for (T slot : slots) {
                if (!(name.get(slot) instanceof String key)) return false;
                names.put(slot, key);
            }
            String[] allSlots = slots.stream().map(names::get).toArray(String[]::new);
            List<T> after = StatusLayout.reorder(slots, names::get, wifiFirst, mobileSlots(allSlots));
            if (after == slots) return false;
            if (slots.equals(after)) return true;

            var ranks = new HashMap<String, Integer>();
            for (int i = 0; i < after.size(); i++) ranks.put(names.get(after.get(i)), i);
            var changes = new ArrayList<GroupOrder>();
            for (Object manager : managers) {
                if (!(groupView.get(manager) instanceof ViewGroup view)) return false;
                var sorted = new ArrayList<Child>();
                for (int index = 0; index < view.getChildCount(); index++) {
                    View child = view.getChildAt(index);
                    if (!getSlot.getDeclaringClass().isInstance(child)) return false;
                    Integer rank = ranks.get(getSlot.invoke(child));
                    if (rank == null) return false;
                    sorted.add(new Child(child, rank));
                }
                sorted.sort(Comparator.comparingInt(Child::rank));
                changes.add(new GroupOrder(view, sorted));
            }
            // Resolve all groups before moving children. No remove/add or collector restart is needed.
            slots.clear();
            slots.addAll(after);
            for (GroupOrder change : changes) {
                ViewGroup view = change.group();
                for (int i = 0; i < change.children().size(); i++) {
                    View child = change.children().get(i).view();
                    if (view.getChildAt(i) != child) {
                        for (int j = i; j < change.children().size(); j++) {
                            view.bringChildToFront(change.children().get(j).view());
                        }
                        break;
                    }
                }
            }
            return true;
        }
    }

    private record Child(View view, int rank) {}
    private record GroupOrder(ViewGroup group, List<Child> children) {}

    private final class DataChanges extends TelephonyCallback implements TelephonyCallback.ActiveDataSubscriptionIdListener {
        @Override public void onActiveDataSubscriptionIdChanged(int id) {
            if (module.config().simMode() != StatusConfig.SimMode.ONE || subscriptions == null) return;
            try {
                refreshSubscriptions();
            } catch (ReflectiveOperationException | RuntimeException error) {
                module.warn("data-sim", error);
            }
        }
    }
}
