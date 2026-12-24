const { execFileSync } = require('node:child_process');
const assert = require('node:assert/strict');
const { chromium } = require(process.env.LAB_PLAYWRIGHT || 'playwright');
const base = 'https://appassets.androidplatform.net/assets/red/';
const mime = { 'index.html': 'text/html', 'app.js': 'text/javascript', 'i18n.js': 'text/javascript', 'app.css': 'text/css' };
const apk = process.argv[2];

(async () => {
  const browser = await chromium.launch({ executablePath: process.env.LAB_CHROMIUM, args: ['--no-sandbox'] });
  try {
    for (const [width, scale, locale] of [[320, 3.5, 'pt-BR'], [430, 2, 'es-ES'], [393, 2.75, 'en-US']]) {
      const page = await browser.newPage({
        viewport: { width, height: 844 }, deviceScaleFactor: scale, isMobile: true, hasTouch: true, locale,
        colorScheme: 'dark'
      });
      const errors = [];
      page.on('pageerror', error => errors.push(error.message));
      await page.route('**/*', async route => {
        const url = route.request().url();
        const name = url.slice(base.length);
        if (!url.startsWith(base) || !mime[name]) return route.abort();
        const body = execFileSync('unzip', ['-p', apk, 'assets/red/' + name]);
        await route.fulfill({
          contentType: mime[name] + '; charset=utf-8', body,
          headers: { 'content-security-policy': "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:" }
        });
      });
      await page.addInitScript(() => {
        const status = { supported: true, root: 'GRANTED', active: true, applied: true, prefs: true, remoteSaved: true,
          simMode: 'AUTO', simCount: 2, coverage: 'LL-L/L--L/LLNL', systemUiPid: 75 };
        let restarts = 0;
        let hide = false;
        const feed = () => window.receiveStatus({ ...status }, '');
        const dirty = options => {
          Object.assign(status, options, { remoteSaved: false, pending: true, applied: false });
          setTimeout(feed, 0);
          return true;
        };
        window.finishPublish = () => {
          Object.assign(status, { remoteSaved: true, applied: true, pending: false }); feed();
        };
        window.emulateUnsupported = () => {
          Object.assign(status, { reloadRequired: true, applied: false, pending: true }); feed();
        };
        window.getRevisions = () => ({ restarts, hide, wifiFirst: status.wifiFirst, simMode: status.simMode, pid: status.systemUiPid });
        window.PixelSettings = {
          state: () => JSON.stringify(status),
          restartSystemUi: () => {
            if (!status.remoteSaved) throw new Error('Restart before commit');
            restarts++;
            Object.assign(status, { applied: true, pending: false, reloadRequired: false, systemUiPid: 76 });
            setTimeout(feed, 0);
          }
        };
        window.LabPanel = {
          supportedPlatform: () => true, getTheme: () => '{}', saveTheme: () => true,
          systemColor: () => 0xff9dbbff | 0, systemLanguage: () => navigator.language, setPanelColors() {},
          saveLayout: (wifiFirst, simMode) => dirty({ wifiFirst, simMode })
        };
        window.LabBattery = { getHidden: () => hide, saveHidden: value => { hide = value; return dirty({}); } };
        window.LabSheets = {
          versionName: () => '3.1.0',
          showCredits: language => { window.openedCredits = language; }
        };
      });
      await page.goto(base + 'index.html');
      assert.equal(await page.locator('html').getAttribute('lang'), locale.slice(0, 2));
      for (const id of ['look', 'theme', 'system']) {
        await page.locator('#tab-' + id).tap();
        assert(await page.locator('#' + id).isVisible());
        assert(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
      }
      assert(!(await page.locator('#root-button').isVisible()));
      assert.deepEqual(await page.locator('[data-coverage="2"] td').allTextContents(),
        ['Lab', 'Lab', locale.startsWith('en') ? 'Native' : 'Nativo', 'Lab']);
      assert.equal(await page.locator('#app-version').textContent(), '3.1.0');
      await page.locator('#language').tap();
      await page.locator('.menu [role="option"]').filter({ hasText: 'Español' }).tap();
      assert.equal(await page.locator('html').getAttribute('lang'), 'es');
      await page.locator('#credits').tap();
      assert.equal(await page.evaluate(() => window.openedCredits), 'es');
      await page.locator('#tab-look').tap();
      for (const surface of ['notifications', 'qs', 'bar']) {
        await page.locator('[data-preview="' + surface + '"]').tap();
        assert.equal(await page.locator('#preview-signal').getAttribute('data-surface'), surface);
        assert.equal(await page.locator('.preview-bar').evaluate(el => getComputedStyle(el).gap), '2px');
        const battery = await page.locator('.preview-bar .battery svg').evaluate(el => {
          const style = getComputedStyle(el);
          return { width: parseFloat(style.width), height: parseFloat(style.height) };
        });
        assert.equal(battery.height, 13);
        assert(Math.abs(battery.width - 30.8) < .05);
        assert.equal(await page.locator('.preview-bar .mobile svg').last().evaluate(el => getComputedStyle(el).height), '15px');
      }
      await page.locator('[data-rat="4g"]').tap();
      assert.equal(await page.locator('#preview-signal').getAttribute('data-network'), '4g');
      assert(!(await page.locator('#apply-layout').isVisible()));
      assert.equal(await page.locator('#preview-battery').getAttribute('href'), '#i-battery-percent');
      assert.equal(await page.locator('#preview-mobile').getAttribute('href'), '#i-dual');
      for (const icon of ['#preview-mobile', '#preview-battery', '.wifi .icon use']) {
        assert(await page.locator(icon).evaluate(el => el.getBBox().width > 0 && el.getBBox().height > 0));
      }
      for (const key of ['warning', 'charging', 'secondary']) {
        const button = page.locator(`[data-preview-state="${key}"]`);
        await button.tap();
        assert.equal(await button.getAttribute('aria-pressed'), 'true');
      }
      assert.equal(await page.locator('#preview-mobile').getAttribute('href'), '#i-dual-secondary-warning');
      assert.equal(await page.locator('#preview-charge').evaluate(el =>
        el.getAnimations({ subtree: true }).some(animation => animation.effect.getTiming().duration === 3883)), true);
      await page.locator('#preview-wifi-cycle').tap();
      assert.equal(await page.locator('#preview-wifi').getAttribute('href'), '#i-wifi-connecting');
      await page.waitForFunction(() => document.querySelector('#preview-wifi').getAttribute('href') === '#i-wifi');
      await page.waitForFunction(() => document.querySelector('#preview-wifi').getAttribute('href') === '#i-wifi-error');
      assert.equal(await page.locator('#preview-battery').getAttribute('href'), '#i-battery-percent-charging');
      assert(!(await page.locator('.preview-bar .network').isVisible()));
      const simulatedSize = await page.locator('.preview-bar .battery svg').evaluate(el => getComputedStyle(el).width);
      for (const key of ['warning', 'charging', 'secondary']) {
        await page.locator(`[data-preview-state="${key}"]`).tap();
      }
      assert.equal(await page.locator('.preview-bar .battery svg').evaluate(el => getComputedStyle(el).width), simulatedSize);
      await page.locator('[data-preview-state="oneSim"]').tap();
      assert.equal(await page.locator('#preview-mobile').getAttribute('href'), '#i-mobile');
      await page.locator('[data-preview-state="twoSims"]').tap();
      assert.equal(await page.locator('#preview-mobile').getAttribute('href'), '#i-dual');
      await page.locator('#preview-light').tap();
      assert.equal(await page.locator('#preview-signal').getAttribute('data-light'), 'true');
      await page.waitForFunction(() => getComputedStyle(document.querySelector('#preview-device')).color
        === 'rgb(0, 0, 0)');
      await page.locator('#preview-light').tap();
      assert.equal(await page.locator('#preview-signal').getAttribute('data-light'), 'false');
      await page.locator('[data-order="wifi"]').tap();
      await page.locator('[data-sim="one"]').tap();
      assert.equal(await page.locator('#preview-mobile').getAttribute('href'), '#i-mobile');
      await page.locator('[data-preview-state="warning"]').tap();
      assert.equal(await page.locator('#preview-mobile').getAttribute('href'), '#i-mobile-warning');
      await page.locator('[data-preview-state="warning"]').tap();
      await page.locator('#hide-percent').check();
      assert.equal(await page.locator('#preview-battery').getAttribute('href'), '#i-battery');
      assert(!(await page.locator('#apply-layout').isVisible()));
      assert.deepEqual(await page.evaluate(() => window.getRevisions()), {
        restarts: 0, hide: true, wifiFirst: true, simMode: 'ONE', pid: 75
      });
      await page.evaluate(() => window.finishPublish());
      await page.locator('#layout-apply').waitFor({ state: 'hidden' });
      assert.equal(await page.evaluate(() => window.getRevisions().pid), 75);
      await page.evaluate(() => window.emulateUnsupported());
      await page.locator('#apply-layout').tap();
      await page.locator('#apply-layout').waitFor({ state: 'hidden' });
      assert.equal(await page.evaluate(() => window.getRevisions().restarts), 1);
      assert.deepEqual(errors, []);
      await page.close();
      console.log(locale + ' · ' + width + 'px / ' + scale + '× panel passed');
    }
  } finally {
    await browser.close();
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
