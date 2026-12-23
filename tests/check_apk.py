"""Static checks for the signed module and the inspected Samsung/G84 firmware."""
import json
from html import unescape
from pathlib import Path
from re import findall
from sys import argv
from zipfile import ZipFile

from androguard.core.apk import APK
from androguard.core.axml import AXMLPrinter
from androguard.core.dex import DEX
from loguru import logger

logger.remove()
apk, samsung, g84 = map(Path, argv[1:])
NS = '{http://schemas.android.com/apk/res/android}'
MODULE = 'Ldev/saanmyetf/pixelstatusrev/StatusIconModule;'
UI = 'Lcom/android/systemui/'
MOBILE = UI + 'statusbar/pipeline/mobile/'
PHONE = UI + 'statusbar/phone/'
BATT = UI + 'battery/'
STACK = UI + 'statusbar/pipeline/shared/ui/composable/StackedMobileIconKt'
STACK_BINDER = MOBILE + 'ui/binder/StackedMobileIconBinder$bind$$inlined$map$1'
VISIBILITY_BINDER = MOBILE + 'ui/binder/MobileIconBinder$bind$1$1$1$1$4;'
MEASUREMENT_BINDER = MOBILE + 'ui/binder/MobileIconBinder$bind$3;'
ICON_CONTAINER = PHONE + 'StatusIconContainer;'
ICON_VIEW = UI + 'statusbar/pipeline/shared/ui/view/ModernStatusBarView;'
COMPOSE_ICON_MODEL = MOBILE + 'ui/viewmodel/StackedMobileIconViewModel'
ICON_RESOURCE = UI + 'common/shared/model/Icon$Resource;'
LOCATION = PHONE + 'StatusBarLocation;'
EVENTS = UI + 'statusbar/events/'
CHIP = EVENTS + 'SamsungBatteryStatusChip;'
ANIMATOR = EVENTS + 'SpringAnimatorSet;'
CORE_ANIM = 'Landroidx/core/animation/'
COMPOSER = 'Landroidx/compose/runtime/Composer;'
CONTINUATION = 'Lkotlin/coroutines/Continuation;'
COMPOSE = 'Landroidx/compose/'
XPOSED = 'META-INF/xposed/'
FLOW = 'Lkotlinx/coroutines/flow/'
MOBILE_VM = MOBILE + 'ui/viewmodel/MobileIconsViewModel;'
CONTROLLER = PHONE + 'ui/StatusBarIconControllerImpl;'
SLOT_LIST = PHONE + 'ui/StatusBarIconList;'
HEADER = UI + 'shade/ShadeHeaderController;'


def classes(zip_file):
    for name in zip_file.namelist():
        if name.startswith('classes') and name.endswith('.dex'):
            yield from DEX(zip_file.read(name)).get_classes()


def vectors(file, name):
    xml = AXMLPrinter(file.read(f'res/drawable/{name}.xml')).get_xml_obj()
    return [(e.tag, dict(e.attrib)) for e in xml.iter()]


def dimensions(xml):
    return [round(float(xml[0][1][NS + key].removesuffix('dip')), 4) for key in ('width', 'height')]


package = APK(str(apk))
assert package.get_package() == 'dev.saanmyetf.pixelstatusrev'
assert package.get_androidversion_code() == '39'
assert package.get_androidversion_name() == '3.1.0'
assert package.get_main_activity() == 'dev.saanmyetf.pixelstatusrev.SettingsActivity'
assert not package.get_permissions()

with ZipFile(apk) as built, ZipFile(g84) as donor:
    assert built.testzip() is None
    assert built.read(XPOSED + 'java_init.list').decode().splitlines() == [MODULE[1:-1].replace('/', '.')]
    assert built.read(XPOSED + 'scope.list').decode().splitlines() == ['com.android.systemui']
    assert set(built.read(XPOSED + 'module.prop').decode().splitlines()) == {
        'minApiVersion=102', 'targetApiVersion=102', 'staticScope=true'}
    assert not any('xposed_init' in name for name in built.namelist())
    bytecode = built.read('classes.dex')
    assert b'de/robv/android/xposed' not in bytecode
    assert b'pixel_status_icons_lab_layout' not in bytecode
    assert b'pixel_status_icons_lab_hide_battery_percent' not in bytecode
    assert all(hook in bytecode for hook in (b'charging-chip-level', b'charging-chip-tint', b'battery-view-bounds',
                                             b'charging-chip-enter', b'charging-chip-exit', b'charging-chip-detach'))
    assert b'artwork-tint' in bytecode
    assert all(hook in bytecode for hook in (b'configuration_v3', b'live-sim-flow', b'live-icon-group',
                                             b'mutableStateOf$default', b'surface-header-transition'))
    assert b'Landroid/telephony/TelephonyCallback$ActiveDataSubscriptionIdListener;' in bytecode
    assert all(hook in bytecode for hook in (b'shade-show-stack', b'shade-hide-individual',
                                             b'shade-measure-stack', b'stack-radio-fit',
                                             b'stack-radio-content', b'stack-radio-overlay-'))
    assert b'mDarkModeIconColorSingleTone' not in bytecode and b'mLightModeIconColorSingleTone' not in bytecode
    assert all(name not in bytecode for name in (b'mIconSpacing', b'FIT_CENTER', b'battery-gap'))
    definitions = {c.get_name(): c for c in classes(built)}
    assert definitions[MODULE].get_superclassname() == 'Lio/github/libxposed/api/XposedModule;'
    assert not any(c.startswith('Lio/github/libxposed/api/') for c in definitions)
    assert 'Lio/github/libxposed/service/XposedProvider;' in definitions
    art = dict(line.split('=', 1) for line in
               built.read('assets/status-icons.properties').decode().splitlines())
    assert len(art) >= 300
    assert all(f'res/drawable/{replacement}.xml' in built.namelist() for replacement in art.values())
    assert art['stat_sys_wifi_signal_flashing'] == 'px_wifi_flashing'
    assert art['stat_sys_nfc'] == art['sec_stat_sys_nfc'] == 'px_nfc_status'
    assert not any(name.startswith('stat_sys_data_disabled_') or
                   (name.startswith('stat_sys_data_') and name.endswith('_na')) for name in art)
    for level, px_level in enumerate((0, 1, 1, 2, 3)):
        for pattern in ('stat_sys_wifi_captive_{}', 'ic_no_internet_wifi_signal_{}', 'ic_show_x_wifi_signal_{}'):
            assert art[pattern.format(level)] == f'px_ic_wifi_{px_level}_error'
        normal = vectors(built, f'px_ic_wifi_{px_level}')
        error = vectors(built, f'px_ic_wifi_{px_level}_error')
        portal = vectors(built, f'px_wifi_portal_{px_level}')
        assert dimensions(normal) == dimensions(error) == dimensions(portal)
        assert all(x[1][1][NS + 'translateY'] == normal[1][1][NS + 'translateY'] for x in (error, portal))
    for source, donor_name in {
        'stat_sys_privacy_camera': 'ic_privacy_camera',
        'stat_sys_privacy_location': 'ic_privacy_location',
        'stat_sys_privacy_voicerecorder': 'ic_privacy_mic',
    }.items():
        imported, original = vectors(built, art[source]), vectors(donor, donor_name)
        assert dimensions(imported)[1] == 15
        assert [attrs.get(NS + 'pathData') for _, attrs in imported] == [
            attrs.get(NS + 'pathData') for _, attrs in original], source
    for bars in (4, 5):
        for level in range(bars + 1):
            for row in (1, 2):
                vector = vectors(built, f'lab_dual_{bars}_{row}_{level}')
                w, h = dimensions(vector)
                assert h == 15 and abs(w - (16 if bars == 4 else 18.5) * 11.25 / 12 - 3) < .001
                assert float(vector[1][1][NS + 'translateY']) == 1.875
                assert len(vector[2:]) == bars
                assert sum(float(path[NS + 'fillAlpha']) == 1 for _, path in vector[2:]) == level
            for state, paths in (('top_error', bars + 2), ('bottom_error', bars), ('error', 2 * bars + 2)):
                warned = vectors(built, f'lab_dual_{bars}_{state}_{level}')
                assert dimensions(warned) == dimensions(vector)
                assert sum(tag == 'clip-path' for tag, _ in warned) == 1
                assert sum(tag == 'path' for tag, _ in warned) == paths
            for suffix in ('', '_error'):
                signal = vectors(built, f'px_ic_mobile_{level}_{bars}_bar{suffix}')
                viewport = signal[0][1]
                assert dimensions(signal)[1] == 15
                assert float(signal[1][1][NS + 'translateY']) == 1.875
                assert float(viewport[NS + 'viewportHeight']) == 15
    resources = package.get_android_resources()
    signal_icon = resources.get_res_id_by_key(package.get_package(), 'drawable', 'lab_signal_icon')
    application = package.get_android_manifest_xml().find('application')
    for attr in ('icon', 'roundIcon'):
        assert int(application.get(NS + attr).removeprefix('@'), 16) == signal_icon
    assert int(application.find('activity').get(NS + 'icon').removeprefix('@'), 16) == signal_icon
    icon = vectors(built, 'lab_signal_icon')
    assert [tag for tag, _ in icon] == ['vector', 'group', 'path']
    assert dimensions(icon) == [48, 48]
    assert icon[-1][1][NS + 'pathData'].count('M') == 4
    assert 'res/mipmap-anydpi-v26/ic_launcher.xml' not in built.namelist()
    specs = Path(__file__).resolve().parents[1] / 'art'
    provenance = json.loads((specs / 'g84-drawables.json').read_text())
    for path, donor_name in provenance.items():
        if not path.startswith('src/main/res/drawable/') or 'wifi_flash' in path:
            continue
        name = Path(path).stem
        a = vectors(built, name)
        b = vectors(donor, Path(donor_name).stem)
        if name.startswith(('px_ic_wifi_', 'px_wifi_checking', 'px_wifi_portal_', 'px_wifi_connect_art')):
            w, h = dimensions(a)
            assert abs(w - 18.543) < .001 and h == 15, name
            group = a[1][1]
            assert a[1][0] == 'group' and group[NS + 'scaleX'] == group[NS + 'scaleY']
            a = a[:1] + a[2:]
        elif name.startswith('px_ic_mobile_') and '_bar' in name:
            w, h = dimensions(a)
            viewport = b[0][1]
            aspect = float(viewport[NS + 'viewportWidth']) / float(viewport[NS + 'viewportHeight'])
            assert h == 15 and abs((w - 3) / 11.25 - aspect) < .001, name
            a = a[:1] + a[2:]
        else:
            assert dimensions(a) == dimensions(b), donor_name
        assert [(tag, attrs.get(NS + 'pathData')) for tag, attrs in a] == [
            (tag, attrs.get(NS + 'pathData')) for tag, attrs in b], donor_name
    print('Compared', len(provenance), 'source artwork entries')

    panel = built.read('assets/red/index.html').decode()
    expected = {'i-mobile': ['px_ic_mobile_3_4_bar'], 'i-dual': ['lab_dual_4_1_3', 'lab_dual_4_2_1'],
                'i-wifi': ['px_ic_wifi_3'], 'rat-4g': ['px_ic_4g_mobiledata_updated'],
                'rat-4g-plus': ['px_ic_4g_plus_mobiledata_updated'],
                'rat-lte': ['px_ic_lte_mobiledata_updated'], 'rat-5g': ['px_ic_5g_mobiledata_updated'],
                'rat-5g-plus': ['px_ic_5g_plus_mobiledata_updated']}
    for symbol, drawables in expected.items():
        svg = panel.split(f'<symbol id="{symbol}"', 1)[1].split('</symbol>', 1)[0]
        assert [unescape(d) for d in findall(r'<path d="([^"]+)"', svg)] == [
            p[NS + 'pathData'] for name in drawables for tag, p in vectors(built, name) if tag == 'path'], symbol

    battery = json.loads((specs / 'g84-battery.json').read_text())
    percent = panel.split('<symbol id="i-battery-percent"', 1)[1].split('</symbol>', 1)[0]
    assert percent.count(battery['6']['path']) == 2 and battery['cap']['path'] in percent
    charging = panel.split('<symbol id="i-battery-percent-charging"', 1)[1].split('</symbol>', 1)[0]
    assert battery['bolt']['path'] in charging and battery['cap']['path'] not in charging
    assert '#18cc47' in charging and '<text' not in percent
    for symbol in ('i-dual-warning', 'i-dual-secondary-warning', 'i-mobile-secondary-warning', 'i-wifi-connecting'):
        assert f'id="{symbol}"' in panel
    wifi_anim = AXMLPrinter(built.read('res/drawable/px_wifi_flashing.xml')).get_xml_obj()
    assert wifi_anim.tag == 'animated-vector'
    assert [x.get(NS + 'name') for x in wifi_anim] == [
        'line1_path', 'line2_path', 'line2_offset', 'line1_offset']
    for index in range(4):
        dest = AXMLPrinter(built.read(f'res/animator/px_wifi_connect_{index}.xml')).get_xml_obj()
        src = AXMLPrinter(donor.read(f'res/drawable/$ic_wifi_connecting__{index}.xml')).get_xml_obj()
        for a, b in zip(dest, src, strict=True):
            for key in ('duration', 'startOffset', 'repeatCount', 'repeatMode', 'valueFrom', 'valueTo', 'propertyName'):
                assert a.get(NS + key) == b.get(NS + key), (index, key)

    glyphs = {}
    for clazz in classes(donor):
        name = clazz.get_name()
        if not ('/BatteryGlyph$' in name or name.endswith('/BatteryFrame;')):
            continue
        clinit = next(m for m in clazz.get_methods() if m.get_name() == '<clinit>')
        glyphs[name.rsplit('$', 1)[-1].removesuffix(';').lower()] = {
            op.get_output().split('"')[1] for op in clinit.get_instructions()
            if op.get_name().startswith('const-string') and '"M' in op.get_output()
        }
    for index, name in enumerate('Zero One Two Three Four Five Six Seven Eight Nine Bolt Plus Defend Question'.lower().split()):
        key = str(index) if index < 10 else name
        assert battery[key]['path'] in glyphs[name], key
    assert any(battery['cap']['path'] in paths for name, paths in glyphs.items() if name.endswith('/batteryframe'))

checks = {
    UI + 'statusbar/StatusBarIconView;': {
        'getSlot': '()Ljava/lang/String;',
        'onDarkChanged': '(Ljava/util/ArrayList; F I)V',
        'getIcon': '(Lcom/android/internal/statusbar/StatusBarIcon;)Landroid/graphics/drawable/Drawable;'},
    PHONE + 'ui/StatusBarIconList;': {'<init>': '([Ljava/lang/String;)V'},
    CONTROLLER: {'setNewMobileIconSubIds': '(Ljava/util/List;)V',
                 'addIconGroup': '(' + PHONE + 'ui/IconManager;)V'},
    MOBILE_VM: {'createViewModel': '(I Ljava/lang/String;)Lkotlin/Pair;'},
    FLOW + 'StateFlowKt;': {'MutableStateFlow': '(Ljava/lang/Object;)' + FLOW + 'StateFlowImpl;'},
    FLOW + 'StateFlowImpl;': {'setValue': '(Ljava/lang/Object;)V'},
    FLOW + 'FlowKt__ZipKt$combine$$inlined$unsafeFlow$1;': {
        '<init>': '(' + FLOW + 'Flow; ' + FLOW + 'Flow; Lkotlin/jvm/functions/Function3;)V'},
    FLOW + 'FlowKt;': {'stateIn': '(' + FLOW + 'Flow; Lkotlinx/coroutines/CoroutineScope; '
                      + FLOW + 'SharingStarted; Ljava/lang/Object;)' + FLOW + 'ReadonlyStateFlow;'},
    COMPOSE + 'runtime/SnapshotStateKt;': {
        'mutableStateOf$default': '(Ljava/lang/Object;)' + COMPOSE + 'runtime/MutableState;'},
    COMPOSE + 'runtime/MutableState;': {'setValue': '(Ljava/lang/Object;)V'},
    HEADER: {'onViewAttached': '()V', 'updateTransition$1': '()V', 'updateVisibility$7': '()V'},
    MOBILE + 'ui/viewmodel/MobileIconsViewModel$isStackable$1;': {
        'invoke': '(Ljava/lang/Object; Ljava/lang/Object; Ljava/lang/Object;)Ljava/lang/Object;'},
    MOBILE + 'ui/viewmodel/CellularIconViewModel;': {
        'getShadowDrawable': '(Landroid/view/View; I)' + PHONE + 'DoubleShadowStatusBarIconDrawable;'},
    UI + 'statusbar/pipeline/wifi/ui/viewmodel/LocationBasedWifiViewModel;': {
        'getShadowDrawable': '(Landroid/view/View; I)' + PHONE + 'DoubleShadowStatusBarIconDrawable;'},
    PHONE + 'DoubleShadowStatusBarIconDrawable;': {
        '<init>': '(Landroid/graphics/drawable/Drawable; Landroid/content/Context; I I)V'},
    MOBILE + 'ui/binder/MobileIconBinder$bind$1$2$1$4$1;': {
        'emit': '(Ljava/lang/Object; Lkotlin/coroutines/Continuation;)Ljava/lang/Object;'},
    MOBILE + 'ui/binder/MobileIconBinder$bind$1$2$1$2$2;': {
        'emit': '(Ljava/lang/Object; Lkotlin/coroutines/Continuation;)Ljava/lang/Object;'},
    UI + 'statusbar/pipeline/wifi/ui/binder/WifiViewBinder$bind$1$1$2$1;': {
        'emit': '(Ljava/lang/Object; Lkotlin/coroutines/Continuation;)Ljava/lang/Object;'},
    BATT + 'SamsungBatteryMeterDrawable;': {
        'draw': '(Landroid/graphics/Canvas;)V', 'getBatteryLevel': '()I',
        'shouldShowChargingIcon': '()Z', 'resizeDrawable': '()V'},
    BATT + 'BatteryMeterView;': {'scaleBatteryMeterViewsLegacy': '()V'},
    CHIP: {
        'setBatteryLevel': '(I I)V', 'onDarkChanged': '(Ljava/util/ArrayList; F I)V',
        'getBatteryMeterView': '()' + BATT + 'BatteryMeterView;',
        'getAnimatorOut': '(Landroid/graphics/Rect; F Z)' + ANIMATOR,
        'onDetachedFromWindow': '()V', 'playProgressLottieAnimation': '(Z)V'},
    UI + 'statusbar/pipeline/shared/ui/composable/ChargingVIKt;': {
        'access$createMoveInAnimationForBattery': '(' + CHIP + ' Landroid/graphics/Rect;)' + ANIMATOR},
    ANIMATOR: {'playTogether': '([Ljava/lang/Object;)V'},
    CORE_ANIM + 'ValueAnimator;': {
        'ofFloat': '([F)' + CORE_ANIM + 'ValueAnimator;',
        'getAnimatedValue': '()Ljava/lang/Object;',
        'setInterpolator': '(' + CORE_ANIM + 'Interpolator;)V'},
    CORE_ANIM + 'Animator;': {
        'addUpdateListener': '(' + CORE_ANIM + 'Animator$AnimatorUpdateListener;)V'},
    UI + 'statusbar/StatusIconDisplayable;': {'getSlot': '()Ljava/lang/String;'},
    UI + 'statusbar/events/BatteryEvent$$ExternalSyntheticLambda0;': {
        'invoke': '(Ljava/lang/Object;)Ljava/lang/Object;'},
    BATT + 'BatteryLayoutState;': {'<init>': '(I Z Z Z Z Z I I I I Ljava/lang/Integer; Ljava/lang/Integer;'
                                           ' I I I I F I I I F Z Z Z Z Z)V'},
    BATT + 'view/SamsungBatteryComposeViewKt$$ExternalSyntheticLambda0;': {'invoke': '(Ljava/lang/Object;)Ljava/lang/Object;'},
    STACK_BINDER + ';': {'<init>': '(Lkotlinx/coroutines/flow/Flow; ' + LOCATION + ')V'},
    STACK_BINDER + '$2;': {'emit': '(Ljava/lang/Object; ' + CONTINUATION + ')Ljava/lang/Object;'},
    VISIBILITY_BINDER: {'emit': '(Ljava/lang/Object; ' + CONTINUATION + ')Ljava/lang/Object;'},
    MEASUREMENT_BINDER: {'getShouldIconBeVisible': '()Z'},
    ICON_VIEW: {'isIconVisible': '()Z'},
    ICON_CONTAINER: {'onMeasure': '(I I)V', 'onLayout': '(Z I I I I)V'},
    STACK + ';': {
        'StackedMobileIcon-YKxb1Os': '(' + MOBILE + 'ui/model/DualSim; J Ljava/lang/String;'
        ' Landroidx/compose/ui/Modifier; ' + MOBILE + 'ui/util/MobileSignalIconResource; Z '
        + ICON_RESOURCE + ' Ljava/lang/Integer; F F ' + COMPOSER + ' I)V',
        'StackedMobileIcon': '(' + COMPOSE_ICON_MODEL + '; ' + MOBILE + 'ui/util/MobileSignalIconResource; '
        + PHONE + 'IndicatorScaleGardener; ' + COMPOSE + 'ui/Modifier; ' + COMPOSER + ' I)V'},
    **{COMPOSE_ICON_MODEL + kind + ';': {'getNetworkTypeIcon': '()' + ICON_RESOURCE,
                                        'getActivityIcon': '()' + ICON_RESOURCE}
       for kind in ('Impl', 'Kairos')},
    STACK + '$$ExternalSyntheticLambda1;': {
        'invoke': '(Ljava/lang/Object; Ljava/lang/Object;)Ljava/lang/Object;'},
    COMPOSE + 'foundation/ImageKt;': {
        'Image': '(' + COMPOSE + 'ui/graphics/painter/Painter; Ljava/lang/String; '
        + COMPOSE + 'ui/Modifier; ' + COMPOSE + 'ui/Alignment; ' + COMPOSE + 'ui/layout/ContentScale; F '
        + COMPOSE + 'ui/graphics/ColorFilter; ' + COMPOSER + ' I I)V'},
    UI + 'SystemUIService;': {'dump': '(Ljava/io/FileDescriptor; Ljava/io/PrintWriter; [Ljava/lang/String;)V'},
}
fields = {
    CONTROLLER: {'mStatusBarIconList', 'mIconGroups'},
    SLOT_LIST: {'mSlots', 'mViewOnlySlots'},
    PHONE + 'ui/StatusBarIconList$Slot;': {'mName'},
    PHONE + 'ui/IconManager;': {'mGroup', 'mLocation'},
    MOBILE_VM: {'isStackable', 'scope'},
    FLOW + 'SharingStarted$Companion;': {'Lazily'},
    HEADER: {'header', 'qsExpandedFraction'},
    COMPOSE + 'ui/platform/AndroidCompositionLocals_androidKt;': {'LocalView'},
    BATT + 'SamsungBatteryMeterDrawable;': {
        'batteryState', 'iconTint', 'batteryLevelColor', 'powerSaveEnabled', 'intrinsicWidth', 'intrinsicHeight'},
    BATT + 'SamsungBatteryState;': {'charging'},
    UI + 'statusbar/events/SamsungBatteryStatusChip;': {
        'background', 'batteryChipContainer', 'batteryContent', 'batteryLevelProgress', 'batteryLevelProgressBg'},
    BATT + 'BatteryLayoutState;': {'frameColor', 'displayLevel', 'isCharging', 'gaugeColor', 'isRtl'},
    MOBILE + 'domain/model/SignalIconModel$CellularTypeIconModel$Cellular;': {
        'showSignal', 'showExclamationMark', 'iconId', 'primaryIconId', 'secondaryIconId'},
    MOBILE + 'ui/model/DualSim;': {'primary', 'secondary'},
    MOBILE + 'ui/viewmodel/LocationBasedMobileViewModel;': {'location', 'commonImpl'},
    VISIBILITY_BINDER: {'$viewModel'},
    MEASUREMENT_BINDER: {'$viewModel'},
    ICON_RESOURCE: {'resId'},
    STACK + '$$ExternalSyntheticLambda1;': {'f$0', 'f$1', 'f$2', 'f$3'},
    COMPOSE + 'ui/layout/ContentScale$Companion;': {'Inside', 'FillHeight'},
    UI + 'statusbar/pipeline/wifi/ui/model/WifiIcon$Visible;': {'icon'},
    'Landroidx/compose/ui/res/ImageVectorCache$ImageVectorEntry;': {'imageVector'},
    'Landroidx/compose/ui/graphics/AndroidCanvas;': {'internalCanvas'},
}
checks.update({
    'Landroidx/compose/ui/res/PainterResources_androidKt;': {
        'painterResource': '(I Landroidx/compose/runtime/Composer; I)Landroidx/compose/ui/graphics/painter/Painter;'},
    'Landroidx/compose/ui/res/VectorResources_androidKt;': {
        'loadVectorResourceInner': '(Landroid/content/res/Resources$Theme; Landroid/content/res/Resources;'
        ' Landroid/content/res/XmlResourceParser; I)Landroidx/compose/ui/res/ImageVectorCache$ImageVectorEntry;'},
    'Landroidx/compose/ui/graphics/vector/VectorPainterKt;': {
        'rememberVectorPainter': '(Landroidx/compose/ui/graphics/vector/ImageVector;'
        ' Landroidx/compose/runtime/Composer;)Landroidx/compose/ui/graphics/vector/VectorPainter;'},
})
with ZipFile(samsung) as systemui:
    for c in classes(systemui):
        name = c.get_name()
        if name in fields:
            assert fields.pop(name) <= {f.get_name() for f in c.get_fields()}, name
        if name not in checks:
            continue
        signatures = {(m.get_name(), m.get_descriptor()) for m in c.get_methods()}
        assert set(checks.pop(name).items()) <= signatures, name
        if name in (MEASUREMENT_BINDER, ICON_VIEW, ICON_CONTAINER, STACK + ';'):
            methods = {method.get_name(): method for method in c.get_methods()}
            if name == MEASUREMENT_BINDER:
                body = '\n'.join(op.get_output() for op in methods['getShouldIconBeVisible'].get_instructions())
                assert 'MobileIconViewModelCommon;->isStackable()' in body and 'StateFlow;->getValue()' in body
            elif name == ICON_VIEW:
                assert any('ModernStatusBarViewBinding;->getShouldIconBeVisible()Z' in op.get_output()
                           for op in methods['isIconVisible'].get_instructions())
            elif name == ICON_CONTAINER:
                for method in ('onMeasure', 'onLayout'):
                    assert any('StatusIconDisplayable;->isIconVisible()Z' in op.get_output()
                               for op in methods[method].get_instructions())
            else:
                body = [op.get_output() for op in methods['StackedMobileIcon'].get_instructions()]
                getters = [next(i for i, op in enumerate(body) if COMPOSE_ICON_MODEL + ';->' + getter in op)
                           for getter in ('getNetworkTypeIcon', 'getActivityIcon')]
                assert getters[0] < getters[1]
                assert any('ImageKt;->Image(' in op for op in body[getters[1]:])
        if name in (STACK_BINDER + '$2;', VISIBILITY_BINDER, STACK + '$$ExternalSyntheticLambda1;'):
            hook = next(m for m in c.get_methods() if m.get_name() in ('invoke', 'emit'))
            body = '\n'.join(op.get_output() for op in hook.get_instructions())
            if name == STACK_BINDER + '$2;':
                assert LOCATION + '->QS ' in body and LOCATION + '->SUB_SCREEN_QUICK_PANEL ' in body
                assert 'FlowCollector;->emit(' in body
            elif name == VISIBILITY_BINDER:
                assert LOCATION + '->HOME ' in body and LOCATION + '->KEYGUARD ' in body
                assert 'Pair;->component1()' in body and 'Pair;->component2()' in body
                assert '->setVisibility(I)V' in body
            else:
                assert 'PainterResources_androidKt;->painterResource(' in body
                assert 'ContentScale$Companion;->FillHeight ' in body and 'ImageKt;->Image(' in body
        if name.endswith('MobileIconBinder$bind$1$2$1$2$2;'):
            hook = next(m for m in c.get_methods() if m.get_name() == 'emit')
            assert any('Lkotlin/Pair;->component2()' in op.get_output() for op in hook.get_instructions())
            assert b'getSecond' in bytecode
        if name == MOBILE_VM:
            assert any('->isStackable Lkotlinx/coroutines/flow/ReadonlyStateFlow;' in ins.get_output()
                       for method in c.get_methods() if method.get_name() == 'createViewModel'
                       for ins in method.get_instructions())
        if name == CONTROLLER:
            rebuild = next(method for method in c.get_methods() if method.get_name() == 'refreshIconGroups')
            body = '\n'.join(ins.get_output() for ins in rebuild.get_instructions())
            assert '->destroy()V' in body and '->addIconGroup(' in body
        if name.endswith('StatusBarIconControllerImpl;'):
            hook = next(m for m in c.get_methods() if m.get_name() == 'hideByStackedMobileIcon')
            names = {op.get_output().split('"')[1] for op in hook.get_instructions()
                     if op.get_name() == 'const-string' and '"ims_volte' in op.get_output()}
            assert names == {'ims_volte', 'ims_volte2'}
        if name.endswith('BatteryEvent$$ExternalSyntheticLambda0;'):
            create = next(m for m in c.get_methods() if m.get_name() == 'invoke')
            assert any('SamsungBatteryStatusChip;->setBatteryLevel(I I)' in op.get_output()
                       for op in create.get_instructions())
        if not checks and not fields:
            break
assert not checks and not fields, (checks, fields)
print('Modern API metadata/DEX, aliases, Moto G84 vector geometry and Samsung CZIF hook descriptors passed')
