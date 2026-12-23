"""Generate the System UI drawables and the matching app preview from the G84 art."""
import json
import math
from pathlib import Path
import re
import shutil
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / 'src/main'
ART = ROOT / 'art'
ANDROID = 'http://schemas.android.com/apk/res/android'
NS = '{' + ANDROID + '}'
ET.register_namespace('android', ANDROID)
# Keep the signal height in sync with StatusMetrics on the Compose path.
SIGNAL_HEIGHT = 11.25
SIGNAL_FRAME_HEIGHT = 15
# Per-side horizontal bearing of the compact icons in the 1.1.3 Lab.
SIGNAL_SIDE = 1.5
WIFI_WIDTH, WIFI_HEIGHT = 18.543, 15


def android(**attrs):
    return {NS + name: str(value) for name, value in attrs.items()}


def rounded(x, y, w, h, radius):
    r = min(radius, w / 2, h / 2)
    return (f'M{x+r:g},{y:g}H{x+w-r:g}A{r:g},{r:g} 0 0 1 {x+w:g},{y+r:g}'
            f'V{y+h-r:g}A{r:g},{r:g} 0 0 1 {x+w-r:g},{y+h:g}H{x+r:g}'
            f'A{r:g},{r:g} 0 0 1 {x:g},{y+h-r:g}V{y+r:g}A{r:g},{r:g} 0 0 1 {x+r:g},{y:g}Z')


def stacked(profile, bars, layers, no_data=False, draw_mark=True):
    spec = profile['fourBars' if bars == 4 else 'fiveBars']
    w, h, gap = spec['width'], profile['height'], spec['gap']
    bw = (w - (bars - 1) * gap) / bars
    icon = ET.Element('vector', android(viewportWidth=w, viewportHeight=h, autoMirrored='true'))
    layer = icon
    if no_data:
        mark = profile['exclamation']
        x = w - mark['rightInset']
        diameter = mark['diameter']
        top = h - diameter - mark['gap'] - mark['height']
        center = (h + top) / 2
        r = mark['cutoutRadius']
        clip = (f'M0,0H{w:g}V{h:g}H0Z M{x-r:g},{center:g}'
                f'A{r:g},{r:g} 0 1 0 {x+r:g},{center:g}A{r:g},{r:g} 0 1 0 {x-r:g},{center:g}Z')
        layer = ET.SubElement(icon, 'group')
        ET.SubElement(layer, 'clip-path', android(pathData=clip, fillType='evenOdd'))

    for row, level in layers:
        bottom = h if row == 2 else h - profile['secondaryHeight'] - profile['verticalGap']
        for i in range(bars):
            height = profile['secondaryHeight'] if row == 2 else spec['baseHeight'] + i * profile['levelStep']
            path = rounded(i * (bw + gap), bottom - height, bw, height, bw / 2)
            ET.SubElement(layer, 'path', android(pathData=path, fillColor='#FF000000',
                                                  fillAlpha=1 if i < level else profile['inactiveAlpha']))
    if no_data and draw_mark:
        for y, height in ((top, mark['height']), (h - diameter, diameter)):
            path = rounded(x - diameter / 2, y, diameter, height, diameter / 2)
            ET.SubElement(icon, 'path', android(pathData=path, fillColor='#FF000000'))
    return icon


def generate_signals(root):
    profile = json.loads((ART / 'g84-stacked.json').read_text())
    for bars in (4, 5):
        for level in range(bars + 1):
            for mode, layers in (
                ('1', [(1, level)]), ('2', [(2, level)]),
                ('full', [(1, level), (2, 0)]), ('error', [(1, level), (2, 0)]),
                ('top_error', [(1, level)]), ('bottom_error', [(2, level)]),
            ):
                icon = stacked(profile, bars, layers, 'error' in mode, mode != 'bottom_error')
                frame_signal(icon)
                ET.indent(icon, space='    ')
                ET.ElementTree(icon).write(root / f'lab_dual_{bars}_{mode}_{level}.xml',
                                           encoding='utf-8', xml_declaration=True)
    for file in root.glob('px_ic_mobile_*_bar*.xml'):
        tree = ET.parse(file)
        icon = tree.getroot()
        frame_signal(icon)
        ET.indent(tree, space='    ')
        tree.write(file, encoding='utf-8', xml_declaration=True)


def viewbox(icon):
    return tuple(float(icon.get(NS + 'viewport' + axis)) for axis in ('Width', 'Height'))


def frame(icon, width, height, scale, x, y):
    content = list(icon)
    for child in content:
        icon.remove(child)
    icon.attrib.update(android(width=f'{width:g}dp', height=f'{height:g}dp',
                               viewportWidth=width, viewportHeight=height))
    group = ET.SubElement(icon, 'group', android(scaleX=f'{scale:.6f}', scaleY=f'{scale:.6f}',
                          translateX=f'{x:.6f}', translateY=f'{y:.6f}'))
    group.extend(content)


def frame_signal(icon):
    w, h = viewbox(icon)
    scale = SIGNAL_HEIGHT / h
    frame(icon, w * scale + 2 * SIGNAL_SIDE, SIGNAL_FRAME_HEIGHT, scale, SIGNAL_SIDE,
          (SIGNAL_FRAME_HEIGHT - SIGNAL_HEIGHT) / 2)


def frame_wifi(root):
    # Restore the 1.1.3 Wi-Fi envelope. All states remeasure to the same size.
    files = sorted(root.glob('px_ic_wifi_*.xml')) + sorted(root.glob('px_wifi_checking*.xml'))
    files += sorted(root.glob('px_wifi_portal_*.xml')) + [root / 'px_wifi_connect_art.xml']
    for file in files:
        tree = ET.parse(file)
        icon = tree.getroot()
        w, h = viewbox(icon)
        if file.stem.startswith('px_wifi_portal_'):
            # The portal resources already carry the old translation.
            icon.attrib.update(android(width=f'{WIFI_WIDTH:g}dp', height=f'{WIFI_HEIGHT:g}dp',
                                       viewportWidth=WIFI_WIDTH, viewportHeight=WIFI_HEIGHT))
            tree.write(file, encoding='utf-8', xml_declaration=True)
            continue
        if file.stem == 'px_wifi_connect_art':
            # Fit the 24-unit animated frame to the width of the normal glyph.
            scale = 16.21 * .992 / w
            x, y = (WIFI_WIDTH - w * scale) / 2, (WIFI_HEIGHT - h * scale) / 2
        else:
            scale, x, y = .992, 1.227, 1.78
        frame(icon, WIFI_WIDTH, WIFI_HEIGHT, scale, x, y)
        ET.indent(tree, space='    ')
        tree.write(file, encoding='utf-8', xml_declaration=True)


def java_path(data):
    tokens = re.findall(r'[A-Z]|[-+]?(?:\d+(?:\.\d*)?|\.\d+)', data)
    if ''.join(tokens) != re.sub(r'[\s,]+', '', data):
        raise ValueError('Unexpected battery path syntax')
    commands = {'M': ('moveTo', 2), 'L': ('lineTo', 2), 'C': ('cubicTo', 6)}
    x = y = '0'
    i = 0
    while i < len(tokens):
        command = tokens[i]
        i += 1
        if command == 'Z':
            yield '        path.close();'
            continue
        if command == 'H':
            x = tokens[i]
            i += 1
            method, coordinates = 'lineTo', (x, y)
        elif command == 'V':
            y = tokens[i]
            i += 1
            method, coordinates = 'lineTo', (x, y)
        else:
            method, count = commands[command]
            coordinates = tokens[i:i + count]
            i += count
            x, y = coordinates[-2:]
        yield f'        path.{method}({", ".join(value + "f" for value in coordinates)});'


BATTERY_CHARGING_COLOR = "#18cc47"
BATTERY_CAP_GAP = 1
BATTERY_ATTRIBUTION_SCALE = .8


def battery_side_width(data):
    return max(BATTERY_CAP_GAP + data['cap']['width'],
               *(data[key]['width'] * BATTERY_ATTRIBUTION_SCALE for key in ('bolt', 'plus', 'defend')))


def battery_java(data, out):
    names = [(f'digit{n}', str(n)) for n in range(10)]
    others = ('cap', 'bolt', 'plus', 'defend', 'question')
    lines = ['package dev.saanmyetf.pixelstatusrev;', '', 'import android.graphics.Path;', '',
             '// Generated from the G84 BatteryFrame and BatteryGlyph artwork.',
             'final class BatteryVectors {', '    private BatteryVectors() {}',
             '    record Glyph(float width, float height, Path path) {}']
    for key, value in data['body'].items():
        lines.append(f'    static final float BODY_{key.upper()} = {value}f;')
    lines.append(f'    static final int CHARGING_COLOR = 0xff{BATTERY_CHARGING_COLOR[1:]};')
    lines.extend([f'    static final float CAP_GAP = {BATTERY_CAP_GAP:g}f;', '    static final float GLYPH_SPACING = .8f;',
                  f'    static final float ATTRIBUTION_SCALE = {BATTERY_ATTRIBUTION_SCALE:g}f;',
                  f'    static final float SIDE_WIDTH = {battery_side_width(data):g}f;',
                  '    static final float SLOT_WIDTH = BODY_WIDTH + SIDE_WIDTH;', '',
                  '    static final Glyph[] DIGITS = { ' +
                  ', '.join(f'{name}()' for name, _ in names) + ' };'])
    for name in others:
        lines.append(f'    static final Glyph {name.upper()} = {name}();')
    for name, key in names + [(name, name) for name in others]:
        glyph = data[key]
        lines += ['', f'    private static Glyph {name}() {{', '        Path path = new Path();',
                  *java_path(glyph['path']),
                  f'        return new Glyph({glyph["width"]}f, {glyph["height"]}f, path);', '    }']
    out.write_text('\n'.join([*lines, '}', '']), encoding='utf-8')


def svg_children(children, ids):
    children = list(children)
    for i, child in enumerate(children):
        raw = {key.split('}', 1)[-1]: value for key, value in child.attrib.items()}
        if child.tag == 'group':
            tx, ty, x, y, r, sx, sy = (float(raw.get(key, default)) for key, default in
                (('translateX', 0), ('translateY', 0), ('pivotX', 0), ('pivotY', 0),
                 ('rotation', 0), ('scaleX', 1), ('scaleY', 1)))
            g = ET.Element('g', {'transform':
                f'translate({tx:g} {ty:g}) translate({x:g} {y:g}) rotate({r:g}) scale({sx:g} {sy:g}) translate({-x:g} {-y:g})'})
            g.extend(svg_children(child, ids))
            yield g
        elif child.tag == 'clip-path':
            clip_id = f'{ids[0]}-clip-{ids[1]}'
            ids[1] += 1
            clip = ET.Element('clipPath', {'id': clip_id})
            ET.SubElement(clip, 'path', {'d': raw['pathData'],
                'clip-rule': 'evenodd' if raw.get('fillType') == 'evenOdd' else 'nonzero'})
            yield clip
            rest = ET.Element('g', {'clip-path': f'url(#{clip_id})'})
            rest.extend(svg_children(children[i+1:], ids))
            yield rest
            break
        elif child.tag == 'path':
            attrs = {'d':raw['pathData'],
                     'fill':'none' if raw.get('fillColor') in (None, '#00000000') else 'currentColor'}
            for source, target in (('fillAlpha','fill-opacity'), ('strokeAlpha','stroke-opacity'),
                                   ('strokeWidth','stroke-width'), ('strokeLineCap','stroke-linecap'),
                                   ('strokeLineJoin','stroke-linejoin'), ('strokeMiterLimit','stroke-miterlimit')):
                if source in raw:
                    attrs[target] = raw[source]
            if raw.get('fillType') == 'evenOdd':
                attrs['fill-rule'] = 'evenodd'
            if raw.get('strokeColor', '#00000000') != '#00000000':
                attrs['stroke'] = 'currentColor'
            yield ET.Element('path', attrs)
        else:
            raise ValueError(f'Unsupported vector element {child.tag}')


def symbol(name, *files):
    roots = [ET.parse(path).getroot() for path in files]
    w, h = (roots[0].get(NS + 'viewport' + axis) for axis in ('Width','Height'))
    s = ET.Element('symbol', {'id':name, 'viewBox':f'0 0 {w} {h}'})
    ids = [name, 0]
    for root in roots:
        s.extend(svg_children(root, ids))
    return ET.tostring(s, encoding='unicode')


def battery_symbol(data, percent, charging=False):
    name = 'i-battery-percent' if percent else 'i-battery'
    if charging:
        name += '-charging'
    body, cap = data['body'], data['cap']
    w, h = body['width'], body['height']
    side = battery_side_width(data)
    shape = rounded(0, 0, w, h, body['radius'])
    alpha = ('var(--battery-charging-empty, .55)' if percent else 'var(--battery-without-glyph, .45)')
    if percent and not charging:
        alpha = '.55'
    fill = BATTERY_CHARGING_COLOR if charging else 'currentColor'
    markup = (f'<symbol id="{name}" viewBox="0 0 {w + side:g} {h:g}">'
              f'<clipPath id="{name}-fill"><rect width="{math.ceil(w * .66)}" height="{h}"/></clipPath>'
              f'<path d="{shape}" fill="currentColor" opacity="{alpha}"/>'
              f'<path d="{shape}" fill="{fill}" clip-path="url(#{name}-fill)"/>')
    if charging:
        bolt = data['bolt']
        scale = BATTERY_ATTRIBUTION_SCALE
        x, y = w + (side - bolt['width'] * scale) / 2, (h - bolt['height'] * scale) / 2
        markup += (f'<path d="{bolt["path"]}" transform="translate({x:g} {y:g}) scale({scale:g})" '
                   'fill="currentColor"/>')
    else:
        markup += (f'<path d="{cap["path"]}" transform="translate({w + BATTERY_CAP_GAP:g} {(h-cap["height"])/2:g})" '
                   'fill="currentColor" opacity="var(--battery-without-glyph, .45)"/>')
    if percent:
        digit = data['6']
        x = (w - 2 * digit['width'] - .8) / 2
        y = (h - digit['height']) / 2
        ink = 'fill="#000" opacity=".75"' if charging else (
            'fill="var(--battery-glyph, #000)" opacity="var(--battery-glyph-alpha, .75)"')
        for pos in (x, x + digit['width'] + .8):
            markup += f'<path d="{digit["path"]}" transform="translate({pos:g} {y:g})" {ink}/>'
    return markup + '</symbol>'


def preview_metrics(vectors, drawables, battery):
    metrics = {}
    for name, key in vectors.items():
        root = ET.parse(drawables / (key[0] + '.xml')).getroot()
        metrics[name] = tuple(float(root.get(NS + axis).removesuffix('dp')) for axis in ('width', 'height'))
    metrics['i-battery'] = (battery['body']['width'] + battery_side_width(battery), battery['body']['height'])
    rules = {
        '.preview-bar .wifi .icon': 'i-wifi',
        '.preview-bar .mobile .icon': 'i-dual',
        '.preview[data-single-sim="true"] .preview-bar .mobile .icon': 'i-mobile',
        '.preview-bar .battery .icon': 'i-battery',
        **{f'.preview[data-network="{name[4:]}"] .network': name for name in metrics if name.startswith('rat-')},
    }
    return '\n'.join(
        f'{selector} {{ --art-width: {metrics[name][0]:g}; --art-height: {metrics[name][1]:g} }}'
        for selector, name in rules.items()
    ) + '\n'


def network_java(drawables, target):
    cases = []
    for path in sorted(drawables.glob('px_ic_*_mobiledata_updated.xml')):
        root = ET.parse(path).getroot()
        width, height = [float(root.get(NS + axis).removesuffix('dp')) for axis in ('width', 'height')]
        cases.append(f'            case "{path.stem}" -> new Size({width:g}f, {height:g}f);')
    target.write_text("""package dev.saanmyetf.pixelstatusrev;

final class NetworkVectors {
    static final float SIGNAL_FRAME = """ + f'{SIGNAL_FRAME_HEIGHT:g}f;' + """

    private NetworkVectors() {}

    record Size(float width, float height) {}

    static Size size(String vector) {
        return switch (vector) {
""" + '\n'.join(cases) + """
            default -> null;
        };
    }
}
""", encoding='utf-8')


def main(work):
    resources, assets = work / 'res', work / 'assets'
    shutil.copytree(MAIN / 'res', resources)
    shutil.copytree(MAIN / 'assets', assets)
    drawables = resources / 'drawable'
    generate_signals(drawables)
    frame_wifi(drawables)
    battery = json.loads((ART / 'g84-battery.json').read_text())
    battery_java(battery, work / 'BatteryVectors.java')
    network_java(drawables, work / 'NetworkVectors.java')
    vectors = {'i-mobile':['px_ic_mobile_3_4_bar'], 'i-dual':['lab_dual_4_1_3','lab_dual_4_2_1'],
               'i-wifi':['px_ic_wifi_3'], 'i-wifi-connecting':['px_wifi_checking'],
               'i-wifi-error':['px_ic_wifi_3_error'], 'i-wifi-portal':['px_wifi_portal_3'],
               'i-mobile-warning':['px_ic_mobile_3_4_bar_error'], 'i-mobile-secondary':['px_ic_mobile_1_4_bar'],
               'i-mobile-secondary-warning':['px_ic_mobile_1_4_bar_error'],
               'i-dual-warning':['lab_dual_4_top_error_3','lab_dual_4_bottom_error_1'],
               'i-dual-secondary':['lab_dual_4_1_1','lab_dual_4_2_3'],
               'i-dual-secondary-warning':['lab_dual_4_top_error_1','lab_dual_4_bottom_error_3']}
    vectors.update({'rat-' + n.replace('_','-'): [f'px_ic_{n}_mobiledata_updated']
                    for n in ('4g','4g_plus','lte','5g','5g_plus')})
    symbols = [symbol(name, *(drawables / (key + '.xml') for key in keys)) for name, keys in vectors.items()]
    symbols += [symbol('i-' + p.stem, p) for p in sorted((ART / 'panel').glob('*.xml'))]
    symbols += [battery_symbol(battery, percent, charging)
                for percent in (False, True) for charging in (False, True)]
    css = assets / 'red/app.css'
    css.write_text(css.read_text(encoding='utf-8') + preview_metrics(vectors, drawables, battery), encoding='utf-8')
    page = assets / 'red/index.html'
    html = page.read_text(encoding='utf-8')
    marker = '<!-- G84_ART -->'
    if html.count(marker) != 1:
        raise ValueError('Expected a single artwork insertion point')
    page.write_text(html.replace(marker, '\n    '.join(symbols)), encoding='utf-8')


if __name__ == '__main__':
    main(Path(sys.argv[1]))
