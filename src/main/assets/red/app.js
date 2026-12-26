(() => {
  const bridge = window.PixelSettings;
  const battery = window.LabBattery;
  const panel = window.LabPanel;
  const sheets = window.LabSheets;
  const languages = window.LabLanguage;
  const compatiblePlatform = !panel?.supportedPlatform || panel.supportedPlatform();
  const get = id => document.getElementById(id);
  const query = selector => Array.from(document.querySelectorAll(selector));
  const root = document.documentElement;
  const reduceMotion = matchMedia('(prefers-reduced-motion: reduce)');
  const darkMode = matchMedia('(prefers-color-scheme: dark)');
  const tabs = query('[role="tab"]');
  const order = query('[data-order]');
  const sims = query('[data-sim]');
  const badges = query('[data-rat]');
  const previewModes = query('[data-preview]');
  const previewStates = query('[data-preview-state]');
  const simulated = new Set();
  const modes = query('[data-mode]');
  const palettes = query('[data-palette]');
  const effects = new WeakMap();
  let chargeEffects = [];
  const authorization = {
    UNCHECKED: 'Aguardando autorização', GRANTED: 'Autorizado', DENIED: 'Autorização negada',
    MISSING: 'su indisponível', TIMEOUT: 'Tempo esgotado', ERROR: 'Falha na verificação'
  };
  const defaults = { language: 'system', mode: 'system', palette: 'monet', color: '#cc385d', previewLight: false };
  const validHex = /^#[0-9a-f]{6}$/i;
  const appVersion = sheets?.versionName?.() || '';
  let state = readState({ supported: !bridge, root: 'UNCHECKED' });
  let hidePercent = !!battery?.getHidden();
  let theme = loadTheme();
  const textNodes = [];
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    if (node.nodeValue.trim() && !node.parentElement.closest('svg')) textNodes.push([node, node.nodeValue]);
  }
  const labels = query('[aria-label]').map(element => [element, element.getAttribute('aria-label')]);
  let language;
  let monet = detectMonet();
  let activeTab = 0;
  let badge = '5g-plus';
  let wifiScene = 'connected';
  let wifiTimer;
  let previewMode = 'bar';
  let lightPreview = theme.previewLight;
  let job = '';
  let feedback = "";
  let userJob = false;
  let windowColor;

  const channels = color => color.match(/[0-9a-f]{2}/gi).map(n => parseInt(n, 16));
  const mix = (a, b, ratio) => '#' + channels(a).map((n, i) =>
    Math.round(n * (1 - ratio) + channels(b)[i] * ratio).toString(16).padStart(2, '0')).join('');
  function luminance(color) {
    const weights = [.2126, .7152, .0722];
    return channels(color).reduce((sum, n, i) => {
      const value = n / 255;
      return sum + weights[i] * (value <= .04045 ? value / 12.92 : ((value + .055) / 1.055) ** 2.4);
    }, 0);
  }

  function legible(color, ...backgrounds) {
    const target = backgrounds.every(bg => luminance(bg) > .179) ? '#000000' : '#ffffff';
    for (let step = 0; step <= 10; step++) {
      const found = mix(color, target, step / 10);
      const ink = luminance(found) + .05;
      if (backgrounds.every(bg => {
        const lumin = luminance(bg) + .05;
        return Math.max(ink, lumin) / Math.min(ink, lumin) >= 4.5;
      })) return found;
    }
    return target;
  }

  function readState(fallback) {
    try {
      const current = JSON.parse(bridge?.state());
      return current && typeof current === 'object' && !Array.isArray(current) ? current : fallback;
    } catch { return fallback; }
  }

  function loadTheme() {
    try {
      const saved = JSON.parse(panel?.getTheme() || '{}');
      return {
        language: ['system', 'pt', 'en', 'es'].includes(saved.language) ? saved.language : defaults.language,
        mode: modes.some(button => button.dataset.mode === saved.mode) ? saved.mode : defaults.mode,
        palette: palettes.some(button => button.dataset.palette === saved.palette) ? saved.palette : defaults.palette,
        color: validHex.test(saved.color) ? saved.color : defaults.color,
        previewLight: saved.previewLight === true,
        dock: saved.dock === true,
        glass: ['soft', 'strong', 'off'].includes(saved.glass) ? saved.glass : 'soft',
        motion: saved.motion === 'calm' ? 'calm' : 'expressive',
        tab: [0, 1, 2].includes(saved.tab) ? saved.tab : 0
      };
    } catch { return { ...defaults }; }
  }

  const t = value => languages.translate(value, language);

  function renderLanguage() {
    let deviceLanguage = navigator.language;
    try { deviceLanguage = panel?.systemLanguage?.() || deviceLanguage; } catch {}
    language = languages.resolve(theme.language, deviceLanguage);
    root.lang = language;
    for (const [node, value] of textNodes) {
      if (node.isConnected) node.nodeValue = value.replace(value.trim(), t(value.trim()));
    }
    for (const [element, label] of labels) element.setAttribute('aria-label', t(label));
    get('language-current').textContent = {
      system: t('Sistema'), pt: 'Português', en: 'English', es: 'Español'
    }[theme.language];
    render();
    renderTheme();
  }

  function detectMonet() {
    if (!panel) return null;
    try {
      const names = ['accent1_100', 'accent1_200', 'accent1_600', 'accent1_800', 'accent2_200', 'neutral1_10', 'neutral1_900'];
      const colors = {};
      for (const name of names) {
        const argb = panel.systemColor('system_' + name) >>> 0;
        if (!(argb >>> 24)) return null;
        colors[name] = '#' + (argb & 0xffffff).toString(16).padStart(6, '0');
      }
      return colors;
    } catch { return null; }
  }

  function renderTheme() {
    const amoled = theme.mode === 'amoled';
    const dark = theme.mode === 'system' ? (state.dark ?? darkMode.matches) : theme.mode !== 'light';
    const system = theme.palette === 'monet' ? monet : null;
    const custom = theme.palette === 'custom';
    root.dataset.scheme = dark ? 'dark' : 'light';
    root.dataset.amoled = String(amoled);
    const tokens = {};
    if (system || custom) {
      const seed = system ? system.accent1_600 : theme.color;
      const neutral = dark ? '#181519' : '#fffafa';
      tokens.bg = amoled ? '#000000' : system ? system[dark ? 'neutral1_900' : 'neutral1_10']
        : mix(neutral, seed, dark ? .06 : .04);
      const blend = dark ? '#ffffff' : seed;
      tokens.surface = mix(tokens.bg, blend, .065);
      tokens.tile = mix(tokens.surface, blend, .08);
      tokens.tonal = mix(tokens.tile, blend, .08);
      tokens.ink = legible(dark ? '#fff8fb' : '#241921', tokens.surface, tokens.tile);
      tokens.muted = legible(mix(tokens.ink, tokens.tile, .28), tokens.bg, tokens.surface, tokens.tile);
      tokens.primary = legible(system ? system[dark ? 'accent1_200' : 'accent1_800']
        : mix(seed, dark ? '#ffffff' : '#000000', .35), tokens.bg, tokens.tonal);
      tokens['on-primary'] = legible(dark ? '#20121b' : '#ffffff', tokens.primary);
      tokens.accent = system ? system.accent2_200 : mix(seed, '#ffffff', .64);
      tokens['accent-ink'] = legible('#2a1424', tokens.accent);
      tokens.hero = system ? system.accent1_100 : mix(seed, '#ffffff', .59);
      tokens['hero-ink'] = legible('#291322', tokens.hero);
      tokens['hero-alt'] = legible(mix(tokens['hero-ink'], seed, .45), tokens.hero);
    }
    for (const key of ['bg','surface','tile','tonal','ink','muted','primary','on-primary','accent','accent-ink','hero','hero-ink','hero-alt']) {
      if (tokens[key]) root.style.setProperty('--' + key, tokens[key]);
      else root.style.removeProperty('--' + key);
    }
    const bg = tokens.bg || (amoled ? '#000000' : dark ? '#1a1114' : '#fff7f8');
    if (bg !== windowColor) {
      windowColor = bg;
      panel?.setPanelColors((0xff000000 | parseInt(bg.slice(1), 16)), luminance(bg) > .179);
    }
    modes.forEach(button => button.setAttribute('aria-pressed', String(theme.mode === button.dataset.mode)));
    palettes.forEach(button => button.setAttribute('aria-pressed', String(theme.palette === button.dataset.palette)));
    get('monet-status').textContent = t(monet ? 'Monet acompanha a paleta configurada no Android.'
      : 'Paleta do Android indisponível. Monet usa Vermelho Lab como alternativa.');
    get('color-setting').hidden = !custom;
    get('color-label').textContent = theme.color.toUpperCase();
    get('theme-color').value = theme.color;
  }

  function setTheme(change) {
    const updated = { ...theme, ...change };
    try {
      if (panel && !panel.saveTheme(JSON.stringify(updated))) throw new Error('theme');
    } catch {
      showFeedback(change.language ? 'Falha ao salvar o idioma' : 'Falha ao salvar o tema');
      renderTheme();
      return false;
    }
    theme = updated;
    renderTheme();
    return true;
  }

  function animate(element, frames, duration = 230) {
    if (reduceMotion.matches || !element.animate) return;
    effects.get(element)?.cancel();
    effects.set(element, element.animate(frames, { duration, easing: 'cubic-bezier(.21,.71,.28,1)' }));
  }

  function bounce(element) {
    animate(element, [{ transform: 'scale(.984)' }, { transform: 'none' }], 180);
  }

  function selectTab(index, focus = false) {
    const direction = Math.sign(index - activeTab);
    if (focus) tabs[index].focus({ preventScroll: true });
    if (!direction) return;
    activeTab = index;
    tabs[0].parentElement.dataset.selected = index;
    if (theme.motion !== 'calm') {
      animate(tabs[0].parentElement.querySelector('.tab-indicator'),
        [{ scale: '1 1' }, { scale: '1.2 .84' }, { scale: '.94 1.08' }, { scale: '1 1' }], 420);
      const icon = tabs[index].querySelector('.icon');
      if (icon) animate(icon, [{ scale: 1, rotate: '0deg' }, { scale: 1.35, rotate: '-10deg' }, { scale: 1, rotate: '0deg' }], 380);
    }
    window.LabBattery?.haptic?.();
    tabs.forEach((tab, i) => {
      const selected = index === i;
      tab.setAttribute('aria-selected', String(selected));
      tab.tabIndex = selected ? 0 : -1;
      const target = get(tab.getAttribute('aria-controls'));
      target.hidden = !selected;
      if (!selected) effects.get(target)?.cancel();
    });
    window.scrollTo(0, 0);
    const target = get(tabs[index].getAttribute('aria-controls'));
    animate(target, [
      { opacity: .55, transform: `translateX(${direction * 10}px)` },
      { opacity: 1, transform: 'none' }
    ], 210);
  }

  function renderPreview() {
    const selected = badges.find(button => button.dataset.rat === badge);
    const warning = simulated.has('warning');
    const connecting = wifiScene === 'connecting';
    const simMode = state.simMode || (state.singleSim ? 'ONE' : 'TWO');
    const simCount = simulated.has('oneSim') ? 1 : simulated.has('twoSims') ? 2 : (state.simCount > 0 ? state.simCount : 1);
    const previewSingle = simMode === 'ONE' || (simMode === 'AUTO' && simCount < 2);
    const charging = simulated.has('charging');
    const secondary = simulated.has('secondary');
    const signal = t(previewSingle ? 'sinal de um SIM' : 'sinal com duas linhas');
    const mobile = warning ? signal + ', ' + t('Sem dados') :
      badge === 'none' ? signal : selected.textContent + t(' e ') + signal;
    const wifi = t({
      connecting: 'Wi-Fi conectando', connected: 'Wi-Fi conectado', error: 'Wi-Fi sem internet'
    }[wifiScene]);
    const charge = t(hidePercent ? 'bateria sem porcentagem' : 'bateria com porcentagem')
      + (charging ? ', ' + t('Carregando') : '');
    const preview = get('preview-signal');
    preview.dataset.surface = previewMode;
    preview.dataset.light = String(lightPreview);
    preview.dataset.network = badge;
    preview.dataset.singleSim = String(previewSingle);
    preview.dataset.connecting = String(connecting);
    preview.classList.toggle('reversed', !!state.wifiFirst);
    get('preview-time').textContent = previewMode === 'bar' ? '12:29' : t(previewMode === 'qs' ? 'Rede móvel' : 'Notificações');
    get('preview-tiles').hidden = previewMode !== 'qs';
    get('preview-light').setAttribute('aria-pressed', String(lightPreview));
    get('preview-light').querySelector('use').setAttribute('href', lightPreview ? '#i-moon' : '#i-sun');
    previewModes.forEach(button => button.setAttribute('aria-pressed', String(button.dataset.preview === previewMode)));
    const mobileArt = previewSingle ? '#i-mobile' : '#i-dual';
    get('preview-mobile').setAttribute('href', mobileArt + (secondary ? '-secondary' : '') + (warning ? '-warning' : ''));
    get('preview-wifi').setAttribute('href',
      connecting ? '#i-wifi-connecting' : wifiScene === 'error' ? '#i-wifi-error' : '#i-wifi');
    get('preview-wifi-state').textContent = wifi;
    previewStates.forEach(button => button.setAttribute('aria-pressed', String(simulated.has(button.dataset.previewState))));
    get('preview-badge').setAttribute('href', '#rat-' + badge);
    get('preview-badge').parentElement.toggleAttribute('hidden', badge === 'none' || warning);
    const batteryArt = hidePercent ? '#i-battery' : '#i-battery-percent';
    get('preview-battery').setAttribute('href', batteryArt + (charging ? '-charging' : ''));
    get('preview-charge-art').setAttribute('href', batteryArt + '-charging');
    get('preview-description').setAttribute('aria-label',
      state.wifiFirst ? wifi + ', ' + mobile + t(' e ') + charge : mobile + ', ' + wifi + t(' e ') + charge);
    badges.forEach(button => button.setAttribute('aria-pressed', String(button === selected)));
    fitPreview();
  }

  function previewChargingMotion(play) {
    chargeEffects.forEach(animation => animation.cancel());
    chargeEffects = [];
    if (!play || reduceMotion.matches || !get('preview-charge').animate) return;
    const chip = get('preview-charge');
    const content = chip.querySelector('svg');
    const pill = chip.querySelector('.charge-pill');
    const meter = get('preview-battery').parentElement;
    const run = (element, keyframes) => element.animate(keyframes, { duration: 3883 });
    const at = ms => ms / 3883;
    const hidden = 'inset(0 0 0 calc(100% - 10px) round 99px)';
    const full = 'inset(0 round 99px)';
    chargeEffects = [
      run(chip, [{ clipPath: hidden }, { clipPath: hidden, offset: at(117), easing: 'cubic-bezier(0,0,0,1)' },
        { clipPath: full, offset: at(500) }, { clipPath: full, offset: at(3500), easing: 'cubic-bezier(.33,0,0,1)' },
        { clipPath: hidden }]),
      run(pill, [{ opacity: 0 }, { opacity: 0, offset: at(117) }, { opacity: 1, offset: at(200) },
        { opacity: 1, offset: at(3600) }, { opacity: 0, offset: at(3700) }, { opacity: 0 }]),
      run(content, [{ opacity: 0 }, { opacity: 0, offset: at(167) }, { opacity: 1, offset: at(333) },
        { opacity: 1, offset: at(3500) }, { opacity: 0, offset: at(3583) }, { opacity: 0 }]),
      run(meter, [{ opacity: 1 }, { opacity: 1, offset: at(167) }, { opacity: 0, offset: at(333) },
        { opacity: 0, offset: at(3500) }, { opacity: 1, offset: at(3583) }, { opacity: 1 }])
    ];
  }

  function fitPreview() {
    const preview = get('preview-signal');
    const group = get('preview-description');
    const selectedArtwork = Array.from(group.querySelectorAll('svg')).filter(icon => !icon.hidden
      && !icon.hasAttribute('hidden') && getComputedStyle(icon).display !== 'none');
    const artWidth = selectedArtwork.reduce((sum, icon) => sum
      + Number(getComputedStyle(icon).getPropertyValue('--art-width') || 0), 0);
    const available = get('preview-device').clientWidth - get('preview-time').getBoundingClientRect().width - 38;
    preview.style.setProperty('--preview-scale', String(Math.min(1, Math.max(.66, available / (artWidth + 8)))));
  }

  function showCoverage() {
    const coverage = String(state.coverage || '').split('/');
    query('[data-coverage]').forEach(row => {
      const marks = coverage[Number(row.dataset.coverage)] || '';
      Array.from(row.querySelectorAll('td')).forEach((cell, index) => {
        const mark = marks[index];
        cell.textContent = t(mark === 'L' ? 'Lab' : mark === 'N' ? 'Nativo' : '—');
        cell.dataset.custom = String(mark === 'L');
      });
    });
  }

  function stackState() {
    if (!state.active) return 'Aguardando o módulo';
    if (state.signalHook === false) return 'Hook indisponível';
    if (state.activeMode === 'single') return 'Modo 1 SIM';
    if (!state.hasBinding) return 'Aguardando a barra';
    if (state.simCount < 0) return 'Aguardando os SIMs';
    if (state.stacked && state.signalCount < 2) return 'Segunda linha atenuada';
    if (state.simCount > 2) return 'Mais de dois SIMs ativos';
    return state.stacked ? 'Duas linhas registradas' : 'Aguardando sinal na barra';
  }

  function render() {
    const granted = state.root === 'GRANTED';
    const supportsIcons = compatiblePlatform && state.supported;
    const disabled = state.busy || !!(bridge && (!supportsIcons || !panel));
    get('device').textContent = state.device || 'Pixel Status Icons Lab';
    get('firmware').textContent = state.firmware || '';
    get('app-version').textContent = appVersion || state.appVersion || '';
    get('device-status').dataset.active = String(!!state.active);
    get('device-status-label').textContent = t(state.active ? 'Módulo ativo' : granted ? 'Root ativo' : job === 'requestRoot' ? 'Verificando' : 'Configurar');
    get('ui-pid').textContent = state.systemUiPid > 0 ? 'PID ' + state.systemUiPid : t('Aguardando leitura');
    get('active-sims').textContent = state.simCount >= 0 ? String(state.simCount) : t('Aguardando leitura');
    get('stack-state').textContent = t(stackState());
    showCoverage();
    get('runtime-note').textContent = t(state.runtimeNote || 'Aguardando leitura');
    get('restart-note').textContent = t(state.restartNote || 'Sem tentativa');
    get('root-state').textContent = t(job === 'requestRoot' ? 'Verificando acesso…' : authorization[state.root] || authorization.UNCHECKED);
    get('platform-state').textContent = supportsIcons ? 'Samsung · One UI 9' : t('Requer Samsung com One UI 9');
    get('scope-state').textContent = t(!supportsIcons ? 'Plataforma incompatível' : state.active ? 'Módulo carregado' : state.prefs ? 'Aguardando resposta da System UI' : 'Ative no LSPosed');
    get('root-state').dataset.ok = String(granted);
    get('scope-state').dataset.ok = String(!!state.active);
    get('root-button').hidden = granted || job === 'requestRoot';
    get('language').disabled = !sheets;
    get('credits').disabled = !sheets;
    get('root-button').textContent = t(state.root === 'UNCHECKED' ? 'Autorizar' : 'Tentar de novo');
    get('root-button').disabled = state.busy || !bridge || !supportsIcons;
    for (const id of ['refresh','diagnostic']) get(id).disabled = state.busy || !supportsIcons;
    get('restart').disabled = state.busy || !granted || !supportsIcons || !state.remoteSaved;
    renderPending(granted);
    get('share-diagnostics').dataset.text = state.diagnostic || '';
    const missing = /missing=(\S*) chip=/.exec(state.diagnostic || '')?.[1];
    get('hook-status').textContent = missing === undefined ? ''
      : missing ? `${t('Falhas neste firmware')}: ${missing.split(',').join(', ')}` : t('Todos os recursos carregaram.');
    get('hide-percent').checked = hidePercent;
    get('native-chip').checked = !!battery?.getNativeChip?.();
    get('native-chip').disabled = disabled || !battery?.chipReady?.();
    get('hide-percent').disabled = disabled || !!(bridge && !battery);
    order.forEach(button => {
      button.disabled = disabled;
      button.setAttribute('aria-pressed', String((button.dataset.order === 'wifi') === !!state.wifiFirst));
    });
    const simMode = state.simMode || (state.singleSim ? 'ONE' : 'TWO');
    sims.forEach(button => {
      button.disabled = disabled;
      button.setAttribute('aria-pressed', String(button.dataset.sim.toUpperCase() === simMode));
    });
    get('sim-note').textContent = t(simMode === 'AUTO' ? 'Uma linha com um SIM, duas com dois.'
      : simMode === 'ONE' ? 'Mostra o sinal do SIM usado para dados.' : 'Com um SIM, a segunda linha fica atenuada.');
    const reloading = job === 'restartSystemUi';
    const showReload = !!state.reloadRequired || reloading;
    get('layout-apply').hidden = !supportsIcons || (!state.pending && !reloading);
    get('layout-note').textContent = t(reloading ? 'Recarregando a barra…'
      : !state.remoteSaved ? 'Os ajustes serão enviados assim que o LSPosed estiver conectado.'
      : showReload ? 'Recarregue uma vez para carregar a versão nova.'
      : state.applyIssue && state.applyIssue !== 'none' ? 'Aguardando os ícones deste painel.'
      : granted ? 'Aguardando a System UI confirmar o ajuste.' : 'Ajustes enviados ao LSPosed.');
    get('apply-layout').textContent = t(granted ? 'Recarregar módulo' : 'Autorizar');
    get('apply-layout').hidden = !showReload;
    get('apply-layout').disabled = disabled || !state.remoteSaved;
    renderPreview();
  }

  function renderPending(granted) {
    const items = [];
    if (bridge && compatiblePlatform && state.supported) {
      if (!state.remoteSaved) items.push('Confira a API 102 e o escopo System UI no LSPosed.');
      else if (state.reloadRequired) items.push(granted ? 'A System UI precisa recarregar este ajuste.'
        : 'Autorize root para recarregar o módulo.');
    }
    if (feedback) items.push(feedback);
    const list = get('pending-list');
    const translated = items.map(t);
    if (Array.from(list.children, item => item.textContent).join('\n') !== translated.join('\n')) {
      list.replaceChildren(...translated.map(message => {
        const item = document.createElement('li');
        item.textContent = message;
        return item;
      }));
    }
    get('pending-card').hidden = items.length === 0;
    get('setup-dot').hidden = !bridge || (granted && !!state.active && items.length === 0);
  }

  function showFeedback(message) {
    feedback = message;
    renderPending(state.root === 'GRANTED');
  }

  function sheetPalette() {
    const colors = getComputedStyle(root);
    const tokens = {};
    for (const key of ['surface', 'tile', 'tonal', 'ink', 'muted', 'primary', 'on-primary']) {
      tokens[key] = colors.getPropertyValue('--' + key).trim();
    }
    return JSON.stringify(tokens);
  }

  function run(name, manual = false) {
    if (!bridge || !compatiblePlatform || !state.supported || state.busy || readState(state).busy) return;
    job = name;
    userJob = manual;
    if (manual) feedback = '';
    state.busy = true;
    render();
    try {
      bridge[name]();
    } catch {
      job = '';
      userJob = false;
      state.busy = false;
      render();
      showFeedback('A operação falhou');
    }
  }

  function choose(key, value, button) {
    if (value === state[key]) return;
    const next = { ...state, [key]: value, pending: true, applied: false, remoteSaved: false };
    if (panel && !panel.saveLayout(!!next.wifiFirst, next.simMode || (next.singleSim ? 'ONE' : 'TWO'))) {
      showFeedback('Falha ao salvar os ícones');
      return;
    }
    const indicators = query('.preview-bar .indicator');
    const positions = indicators.map(item => item.getBoundingClientRect().left);
    state = next;
    render();
    bounce(button);
    if (key === 'wifiFirst') indicators.forEach((item, i) => {
      const distance = positions[i] - item.getBoundingClientRect().left;
      if (distance) animate(item, [{ transform: 'translateX(' + distance + 'px)' }, { transform: 'none' }], 400);
    });
    else bounce(get('preview-mobile').closest('svg'));
  }

  tabs.forEach((tab, i) => {
    tab.addEventListener('click', () => selectTab(i));
    tab.addEventListener('keydown', event => {
      const target = { ArrowLeft: (i + tabs.length - 1) % tabs.length, ArrowRight: (i + 1) % tabs.length,
        Home: 0, End: tabs.length - 1 }[event.key];
      if (target === undefined) return;
      event.preventDefault();
      selectTab(target, true);
    });
  });
  get('device-status').onclick = () => selectTab(2, true);
  previewModes.forEach(button => button.onclick = () => {
    if (previewMode === button.dataset.preview) return;
    previewMode = button.dataset.preview;
    renderPreview();
    bounce(button);
    bounce(get('preview-device'));
  });
  get('preview-light').onclick = () => {
    if (!setTheme({ previewLight: !lightPreview })) return;
    lightPreview = theme.previewLight;
    renderPreview();
    bounce(get('preview-light'));
  };
  get('preview-wifi-cycle').onclick = () => {
    clearTimeout(wifiTimer);
    wifiScene = 'connecting';
    renderPreview();
    wifiTimer = setTimeout(() => {
      wifiScene = 'connected';
      renderPreview();
      wifiTimer = setTimeout(() => {
        wifiScene = 'error';
        renderPreview();
      }, 1250);
    }, 1000);
  };
  window.addEventListener('resize', fitPreview);
  previewStates.forEach(button => button.onclick = () => {
    const key = button.dataset.previewState;
    if (!simulated.delete(key)) simulated.add(key);
    if (key === 'charging') previewChargingMotion(simulated.has('charging'));
    if (key === 'secondary' && simulated.has('secondary')) {
      simulated.delete('oneSim');
      simulated.add('twoSims');
    }
    if (key === 'twoSims' && simulated.has('twoSims')) simulated.delete('oneSim');
    if (key === 'twoSims' && !simulated.has('twoSims')) simulated.delete('secondary');
    if (key === 'oneSim' && simulated.has('oneSim')) {
      simulated.delete('twoSims');
      simulated.delete('secondary');
    }
    renderPreview();
    bounce(button);
  });
  order.forEach(button => button.onclick = () => choose('wifiFirst', button.dataset.order === 'wifi', button));
  sims.forEach(button => button.onclick = () => choose('simMode', button.dataset.sim.toUpperCase(), button));
  badges.forEach(button => button.onclick = () => { badge = button.dataset.rat; renderPreview(); bounce(button); });
  modes.forEach(button => button.onclick = () => { setTheme({ mode: button.dataset.mode }); bounce(button); bounce(document.querySelector('.swatches')); });
  palettes.forEach(button => button.onclick = () => { setTheme({ palette: button.dataset.palette }); bounce(button); bounce(document.querySelector('.swatches')); });
  get('theme-color').oninput = event => setTheme({ color: event.target.value });
  get('native-chip').onchange = event => {
    if (battery && !battery.saveNativeChip(event.target.checked)) {
      event.target.checked = !event.target.checked;
      showFeedback('Falha ao salvar a bateria');
    }
  };
  get('export-settings').onclick = () => { battery?.exportSettings(); showFeedback('Ajustes copiados'); };
  get('import-settings').onclick = () => {
    if (battery?.importSettings()) location.reload();
    else showFeedback('Nada válido para importar');
  };
  // Lista que abre abaixo do próprio cartão, no lugar do diálogo do Android.
  const toggleMenu = (anchor, choices, current, pick) => {
    const wasOpen = anchor.nextElementSibling?.classList.contains('menu');
    document.querySelectorAll('.menu').forEach(node => node.remove());
    if (wasOpen) return;
    const list = document.createElement('div');
    list.className = 'menu';
    list.setAttribute('role', 'listbox');
    list.setAttribute('data-i18n-ignore', '');
    list.append(...choices.map(([value, label]) => {
      const item = document.createElement('button');
      item.type = 'button';
      item.setAttribute('role', 'option');
      item.setAttribute('aria-selected', String(value === current));
      item.textContent = label;
      item.onclick = () => { list.remove(); pick(value); };
      return item;
    }));
    anchor.after(list);
  };

  const enhanceSelect = select => {
    const row = select.closest('label');
    const value = document.createElement('button');
    value.type = 'button';
    value.className = 'option';
    value.setAttribute('aria-haspopup', 'listbox');
    select.hidden = true;
    select.after(value);
    const sync = () => { value.textContent = `${select.selectedOptions[0]?.textContent ?? ''} ▾`; };
    new MutationObserver(sync).observe(select, { subtree: true, childList: true, characterData: true });
    select.addEventListener('sync', sync);
    row.onclick = event => {
      event.preventDefault();
      toggleMenu(row, [...select.options].map(option => [option.value, option.textContent]), select.value, choice => {
        select.value = choice;
        sync();
        select.dispatchEvent(new Event('change'));
      });
    };
    sync();
  };
  document.querySelectorAll('select.option').forEach(enhanceSelect);

  const options = [['opt-icons', 'icons_off'], ['opt-battery', 'battery_off'], ['opt-chip-ms', 'chip_ms'], ['opt-chip-dark', 'chip_dark'], ['opt-digit', 'digit_size'], ['opt-mono', 'mono'], ['opt-out', 'percent_out'], ['opt-light', 'light_icons']];
  options.forEach(([id, key]) => {
    const field = get(id);
    const toggle = field.type === 'checkbox';
    const load = () => {
      const value = battery?.getOption?.(key) ?? 0;
      if (toggle) field.checked = value === 0;
      else {
        field.value = String(value);
        field.dispatchEvent(new Event('sync'));
      }
    };
    load();
    setTimeout(load, 1500);
    field.onchange = () => {
      if (!battery?.setOption?.(key, toggle ? (field.checked ? 0 : 1) : Number(field.value))) {
        load();
        showFeedback('Falha ao salvar a bateria');
      }
    };
  });
  get('export-file').onclick = () => battery?.exportFile();
  get('import-file').onclick = () => battery?.importFile();
  window.importText = text => {
    if (battery?.applySettings(text)) location.reload();
    else showFeedback('Nada válido para importar');
  };
  get('chip-preview').onclick = () => {
    const chip = get('chip-preview');
    const dark = get('opt-chip-dark').value === '1';
    chip.style.setProperty('--chip', dark ? '#162100' : 'var(--primary)');
    chip.style.setProperty('--chip-text', dark ? '#fff' : 'var(--on-primary)');
    chip.animate([{ clipPath: 'inset(0 0 0 78% round 30px)' }, { clipPath: 'inset(0 0 0 0 round 30px)' }],
      { duration: Number(get('opt-chip-ms').value) || 500, easing: 'cubic-bezier(0, 0, 0, 1)' });
  };
  const size = get('opt-dp');
  const loadSize = () => {
    const value = battery?.getOption?.('icon_dp') ?? 0;
    size.value = String(value || 11);
    get('dp-label').textContent = value ? `${value} dp` : 'Auto';
  };
  loadSize();
  setTimeout(loadSize, 1500);
  size.oninput = () => { get('dp-label').textContent = `${size.value} dp`; };
  size.onchange = () => { battery?.setOption?.('icon_dp', Number(size.value)); loadSize(); };
  const rowOf = id => get(id).closest('label') || get(id);
  // Esmaece o que não tem efeito com as escolhas atuais.
  const syncDependencies = () => {
    const batteryOff = !get('opt-battery').checked;
    const hidden = get('hide-percent').checked;
    const stock = get('native-chip').checked;
    const set = (ids, inactive) => ids.forEach(id => {
      rowOf(id).classList.toggle('inactive', inactive);
      rowOf(id).setAttribute('aria-disabled', String(inactive));
    });
    set(['hide-percent', 'opt-mono', 'opt-dp'], batteryOff);
    set(['opt-out', 'opt-digit'], batteryOff || hidden);
    set(['native-chip'], batteryOff);
    set(['opt-chip-ms', 'opt-chip-dark', 'chip-preview'], batteryOff || stock);
  };
  document.addEventListener('change', event => {
    syncDependencies();
    if (['opt-icons', 'opt-battery', 'opt-out', 'opt-dp'].includes(event.target.id)) get('restart-banner').hidden = false;
  });
  setTimeout(syncDependencies, 100);
  setTimeout(syncDependencies, 1800);
  // Preferências visuais: dock, vidro e movimento.
  const applyLook = () => {
    const root = document.documentElement.dataset;
    root.dock = String(theme.dock === true);
    root.glass = theme.glass || 'soft';
    root.motion = theme.motion || 'expressive';
    get('look-dock').checked = theme.dock === true;
    ['glass', 'motion'].forEach(name => {
      get(`look-${name}`).value = root[name];
      get(`look-${name}`).dispatchEvent(new Event('sync'));
    });
  };
  get('look-dock').onchange = event => { setTheme({ dock: event.target.checked }); applyLook(); };
  get('look-glass').onchange = event => { setTheme({ glass: event.target.value }); applyLook(); };
  get('look-motion').onchange = event => { setTheme({ motion: event.target.value }); applyLook(); };
  applyLook();

  // Cápsula de reinício: toque reinicia, arrasto em qualquer direção dispensa.
  const capsule = get('restart-banner');
  let start = null;
  const settle = () => { capsule.style.transform = ''; capsule.style.opacity = ''; start = null; };
  const restartNow = () => {
    if (get('restart').disabled) {
      showFeedback('Reinício indisponível sem root');
      return;
    }
    capsule.hidden = true;
    get('restart').click();
  };
  capsule.onpointerdown = event => {
    start = { x: event.clientX, y: event.clientY };
    capsule.setPointerCapture(event.pointerId);
  };
  capsule.onpointermove = event => {
    if (!start) return;
    const x = event.clientX - start.x, y = event.clientY - start.y;
    capsule.style.transform = `translate(${x}px, ${y}px)`;
    capsule.style.opacity = String(Math.max(.25, 1 - Math.hypot(x, y) / 220));
  };
  capsule.onpointercancel = settle;
  capsule.onpointerup = event => {
    if (!start) return;
    const x = event.clientX - start.x, y = event.clientY - start.y;
    const distance = Math.hypot(x, y);
    if (distance < 8) { settle(); restartNow(); return; }
    if (distance < 70) { settle(); return; }
    const gone = capsule.animate([{ transform: capsule.style.transform },
      { transform: `translate(${x * 4}px, ${y * 4}px)`, opacity: 0 }], { duration: 220, easing: 'ease-in' });
    gone.onfinish = () => { capsule.hidden = true; settle(); };
  };
  capsule.onkeydown = event => {
    if (event.key === 'Enter' || event.key === ' ') restartNow();
    if (event.key === 'Escape') capsule.hidden = true;
  };
  // Três perfis, gerados a partir da mesma lista.
  get('profiles').append(...[1, 2, 3].map(slot => {
    const row = document.createElement('div');
    row.className = 'list-item battery-setting';
    const name = document.createElement('strong');
    name.setAttribute('data-i18n-ignore', '');
    const actions = document.createElement('span');
    actions.className = 'profile-actions';
    const button = (label, run) => {
      const item = document.createElement('button');
      item.type = 'button';
      item.className = 'option';
      item.textContent = label;
      item.onclick = run;
      actions.append(item);
      return item;
    };
    button('Salvar', () => {
      showFeedback(battery?.saveProfile(slot) ? 'Perfil salvo' : 'Nada válido para importar');
      refresh();
    });
    const apply = button('Aplicar', () => {
      if (battery?.loadProfile(slot)) location.reload();
      else showFeedback('Nada válido para importar');
    });
    const refresh = () => {
      name.textContent = `${t('Perfil')} ${slot}`;
      apply.disabled = !battery?.hasProfile?.(slot);
    };
    refresh();
    setTimeout(refresh, 1000);
    row.append(name, actions);
    return row;
  }));
  // Liquid glass: um mapa de deslocamento curva o fundo perto da borda (só Chromium).
  const SVG = 'http://www.w3.org/2000/svg';
  const lens = (element, id) => {
    const host = document.createElementNS(SVG, 'svg');
    host.setAttribute('width', '0');
    host.setAttribute('height', '0');
    host.style.position = 'absolute';
    document.body.append(host);
    new ResizeObserver(() => {
      const w = element.offsetWidth, h = element.offsetHeight, edge = 14;
      if (!w || !h) return;
      const map = `<svg xmlns="${SVG}" width="${w}" height="${h}"><linearGradient id="x"><stop stop-color="#000"/><stop offset="1" stop-color="#f00"/></linearGradient><linearGradient id="y" x2="0" y2="1"><stop stop-color="#000"/><stop offset="1" stop-color="#00f"/></linearGradient><rect width="${w}" height="${h}" fill="url(#x)"/><rect width="${w}" height="${h}" fill="url(#y)" style="mix-blend-mode:difference"/><rect x="${edge}" y="${edge}" width="${w - edge * 2}" height="${h - edge * 2}" rx="${h / 2 - edge}" fill="#808080" style="filter:blur(${edge / 2}px)"/></svg>`;
      host.innerHTML = `<filter id="${id}" color-interpolation-filters="sRGB" x="0" y="0" width="100%" height="100%"><feImage href="data:image/svg+xml,${encodeURIComponent(map)}" width="${w}" height="${h}" result="map"/><feDisplacementMap in="SourceGraphic" in2="map" scale="-48" xChannelSelector="R" yChannelSelector="B"/></filter>`;
      element.style.setProperty('--lens', `url(#${id})`);
    }).observe(element);
  };
  const dock = tabs[0].parentElement;
  lens(dock, 'lens-dock');
  lens(get('restart-banner'), 'lens-capsule');

  // O marcador segue o dedo; a aba muda ao cruzar cada terço e encaixa ao soltar.
  const marker = dock.querySelector('.tab-indicator');
  let press = null;
  dock.addEventListener('pointerdown', event => {
    if (theme.dock) press = { x: event.clientX, moved: false, frame: 0 };
  });
  dock.addEventListener('pointermove', event => {
    if (!press) return;
    if (!press.moved) {
      if (Math.abs(event.clientX - press.x) < 6) return;
      press.moved = true;
      dock.setPointerCapture(event.pointerId);
      dock.classList.add('dragging');
    }
    press.last = event.clientX;
    press.frame ||= requestAnimationFrame(() => {
      if (!press) return;
      press.frame = 0;
      const box = dock.getBoundingClientRect();
      const width = marker.offsetWidth;
      const offset = Math.max(0, Math.min(box.width - width - 8, press.last - box.left - width / 2 - 4));
      marker.style.translate = `${offset}px 0`;
      selectTab(Math.round(offset / (box.width - width - 8) * (tabs.length - 1)));
    });
  });
  const release = () => {
    if (press?.frame) cancelAnimationFrame(press.frame);
    const moved = press?.moved;
    press = null;
    dock.classList.remove('dragging');
    marker.style.translate = '';
    if (moved) setTheme({ tab: activeTab });
  };
  dock.addEventListener('pointerup', release);
  dock.addEventListener('pointercancel', release);
  tabs.forEach((tab, i) => tab.addEventListener('click', () => setTheme({ tab: i })));
  if (theme.tab) selectTab(theme.tab);
  get('share-diagnostics').onclick = event => {
    const text = event.currentTarget.dataset.text;
    if (text) battery?.shareText(text);
    else showFeedback('Aguardando status');
  };
  get('open-releases').onclick = () => battery?.openReleases();
  setTimeout(() => {
    const latest = battery?.latestVersion?.();
    if (latest && appVersion && latest.localeCompare(appVersion, undefined, { numeric: true }) > 0) {
      get('open-releases').textContent = `${t('Nova versão disponível')}: ${latest}`;
    }
  }, 4000);
  let armed = 0;
  get('reset-defaults').onclick = () => {
    const button = get('reset-defaults');
    if (!armed) {
      button.textContent = t('Toque de novo para restaurar');
      armed = setTimeout(() => { armed = 0; button.textContent = t('Restaurar padrões'); }, 3000);
      return;
    }
    if (battery?.resetDefaults()) location.reload();
    else showFeedback('Falha ao salvar a bateria');
  };
  get('hide-percent').onchange = event => {
    hidePercent = event.target.checked;
    try { if (!battery?.saveHidden(hidePercent)) throw new Error(); } catch {
      hidePercent = !!battery?.getHidden();
      render();
      showFeedback('Falha ao salvar a bateria');
      return;
    }
    state = readState(state);
    render();
    bounce(event.target.parentElement);
  };
  get('root-button').onclick = () => run('requestRoot', true);
  function applyLayout() {
    if (state.root !== 'GRANTED') run('requestRoot', true);
    else if (state.remoteSaved) run('restartSystemUi', true);
  }
  get('apply-layout').onclick = applyLayout;
  get('restart').onclick = applyLayout;
  get('refresh').onclick = () => run('refreshStatus', true);
  get('diagnostic').onclick = () => run('copyDiagnostic', true);
  get('reload-panel').onclick = () => location.reload();
  get('language').onclick = () => toggleMenu(get('language'),
    [['system', t('Sistema')], ['pt', 'Português'], ['en', 'English'], ['es', 'Español']],
    theme.language, value => window.applyNativeLanguage(value));
  get('credits').onclick = () => sheets?.showCredits(language, sheetPalette());
  window.applyNativeLanguage = selected => {
    if (!['system', 'pt', 'en', 'es'].includes(selected) || selected === theme.language) return;
    if (setTheme({ language: selected })) renderLanguage();
  };
  darkMode.addEventListener('change', renderTheme);

  window.receiveStatus = (current, message) => {
    const completed = !current.busy && job;
    state = current;
    if (completed) {
      if (userJob && message && completed !== 'requestRoot') feedback = message;
      job = '';
      userJob = false;
    }
    hidePercent = !!battery?.getHidden();
    render();
    renderTheme();
  };

  renderLanguage();
  if (bridge) {
    if (state.root === 'UNCHECKED') run('requestRoot');
    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState !== 'visible') return;
      if (!state.busy) state = readState(state);
      monet = detectMonet();
      renderLanguage();
      if (state.root === 'GRANTED') run('refreshStatus');
      else if (state.root === 'UNCHECKED') run('requestRoot');
    });
  }
})();
