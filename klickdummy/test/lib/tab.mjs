// Tab: Browser-Seite mit Eingabe-Helfern (Maus und Touch), Screenshots, Konsolen-Sammler.
import fs from 'node:fs';
import { sleep } from './browser.mjs';

export class Tab {
  constructor(cdp) {
    this.cdp = cdp;
    this.consoleLog = [];
    this.mode = 'mouse'; // 'mouse' | 'touch'
    this.down = false;
    this.last = { x: 0, y: 0 };
    this.vp = { w: 1440, h: 1000, mobile: false, dsf: 1 };
  }

  async init() {
    const c = this.cdp;
    c.on('Runtime.consoleAPICalled', (p) => {
      if (['error', 'warning', 'assert'].includes(p.type)) {
        this.consoleLog.push({ kind: 'console.' + p.type, text: (p.args || []).map((a) => a.value !== undefined ? String(a.value) : (a.description || a.type)).join(' ') });
      }
    });
    c.on('Runtime.exceptionThrown', (p) => {
      const d = p.exceptionDetails || {};
      this.consoleLog.push({ kind: 'exception', text: (d.exception && (d.exception.description || d.exception.value)) || d.text || 'Exception', line: d.lineNumber, col: d.columnNumber });
    });
    c.on('Log.entryAdded', (p) => {
      const e = p.entry || {};
      if (e.level === 'error' || e.level === 'warning') this.consoleLog.push({ kind: 'log.' + e.level, text: e.text + (e.url ? ' (' + e.url + ')' : '') });
    });
    c.on('Page.javascriptDialogOpening', (p) => {
      this.consoleLog.push({ kind: 'dialog', text: p.type + ': ' + p.message });
      c.send('Page.handleJavaScriptDialog', { accept: true }).catch(() => {});
    });
    await c.send('Page.enable');
    await c.send('Runtime.enable');
    await c.send('Log.enable');
    await c.send('Network.enable');
    c.on('Network.loadingFailed', (p) => {
      if (!p.canceled) this.consoleLog.push({ kind: 'network', text: 'Laden fehlgeschlagen: ' + (p.errorText || '') });
    });
  }

  async setViewport({ w, h, mobile = false, dsf = 1 }) {
    this.vp = { w, h, mobile, dsf };
    await this.cdp.send('Emulation.setDeviceMetricsOverride', { width: w, height: h, deviceScaleFactor: dsf, mobile, screenWidth: w, screenHeight: h });
    await this.cdp.send('Emulation.setTouchEmulationEnabled', { enabled: mobile, maxTouchPoints: mobile ? 5 : 1 });
    this.mode = mobile ? 'touch' : 'mouse';
  }

  async setColorScheme(scheme) {
    await this.cdp.send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: scheme }] });
  }

  /** Feste Uhrzeit (Date-Shim, Zeit laeuft weiter). nowMs = null: echte Zeit. */
  async setFixedNow(nowMs) {
    if (this.shimId) { await this.cdp.send('Page.removeScriptToEvaluateOnNewDocument', { identifier: this.shimId }); this.shimId = null; }
    if (nowMs == null) return;
    const src = `(function(){var R=Date,off=${nowMs}-R.now();
function F(a,b,c,d,e,f,g){
  if(!(this instanceof F))return new R(R.now()+off).toString();
  switch(arguments.length){case 0:return new R(R.now()+off);case 1:return new R(a);case 2:return new R(a,b);case 3:return new R(a,b,c);case 4:return new R(a,b,c,d);case 5:return new R(a,b,c,d,e);case 6:return new R(a,b,c,d,e,f);default:return new R(a,b,c,d,e,f,g);}
}
F.prototype=R.prototype;F.now=function(){return R.now()+off;};F.UTC=R.UTC;F.parse=R.parse;
window.Date=F;})();`;
    const r = await this.cdp.send('Page.addScriptToEvaluateOnNewDocument', { source: src });
    this.shimId = r.identifier;
  }

  async navigate(url) {
    let loaded;
    const p = new Promise((res) => { loaded = res; });
    const off = (() => { const hs = this.cdp.handlers.get('Page.loadEventFired') || []; const h = () => loaded(); hs.push(h); this.cdp.handlers.set('Page.loadEventFired', hs); return () => { const i = hs.indexOf(h); if (i >= 0) hs.splice(i, 1); }; })();
    await this.cdp.send('Page.navigate', { url });
    await Promise.race([p, sleep(15000)]);
    off();
    this.down = false;
    await sleep(250);
  }

  async eval(expr) {
    const r = await this.cdp.send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true });
    if (r.exceptionDetails) {
      const d = r.exceptionDetails;
      throw new Error('Auswertung fehlgeschlagen: ' + ((d.exception && d.exception.description) || d.text));
    }
    return r.result.value;
  }

  /* ------------------------------------------------------------ Zeiger */
  async pDown(x, y) {
    this.last = { x, y };
    if (this.mode === 'touch') {
      await this.cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x, y, id: 1 }] });
    } else {
      await this.cdp.send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y, button: 'none', buttons: 0 });
      await this.cdp.send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', buttons: 1, clickCount: 1 });
    }
    this.down = true;
  }
  async pMove(x, y) {
    this.last = { x, y };
    if (this.mode === 'touch') {
      await this.cdp.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x, y, id: 1 }] });
    } else {
      await this.cdp.send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y, button: this.down ? 'left' : 'none', buttons: this.down ? 1 : 0 });
    }
  }
  async pUp(x = this.last.x, y = this.last.y) {
    if (this.mode === 'touch') {
      await this.cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    } else {
      await this.cdp.send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'left', buttons: 0, clickCount: 1 });
    }
    this.down = false;
  }
  async moveTo(x0, y0, x1, y1, steps = 10, stepMs = 16) {
    for (let i = 1; i <= steps; i++) {
      await this.pMove(x0 + ((x1 - x0) * i) / steps, y0 + ((y1 - y0) * i) / steps);
      if (stepMs) await sleep(stepMs);
    }
  }
  async hover(x, y) {
    if (this.mode === 'mouse') await this.cdp.send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y, button: 'none', buttons: 0 });
  }

  async twoFingerPinch(cx, cy, d0, d1, steps = 10, stepMs = 16) {
    const mk = (d) => [{ x: cx - d / 2, y: cy, id: 1 }, { x: cx + d / 2, y: cy, id: 2 }];
    await this.cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: mk(d0) });
    for (let i = 1; i <= steps; i++) {
      await this.cdp.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: mk(d0 + ((d1 - d0) * i) / steps) });
      await sleep(stepMs);
    }
    await this.cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
  }

  async wheel(x, y, deltaY, ctrl = false) {
    await this.cdp.send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y, button: 'none', buttons: 0 });
    await this.cdp.send('Input.dispatchMouseEvent', { type: 'mouseWheel', x, y, deltaX: 0, deltaY, modifiers: ctrl ? 2 : 0 });
  }

  async key(key, code, vk) {
    const base = { key, code: code || key, windowsVirtualKeyCode: vk || 0, nativeVirtualKeyCode: vk || 0 };
    await this.cdp.send('Input.dispatchKeyEvent', { type: 'rawKeyDown', ...base });
    await this.cdp.send('Input.dispatchKeyEvent', { type: 'keyUp', ...base });
  }
  async insertText(text) { await this.cdp.send('Input.insertText', { text }); }

  /* ------------------------------------------------------------ Screenshot */
  async screenshot(file, clip) {
    const params = { format: 'png', fromSurface: true };
    if (clip) params.clip = { x: clip.x, y: clip.y, width: clip.w, height: clip.h, scale: 1 };
    const r = await this.cdp.send('Page.captureScreenshot', params);
    fs.writeFileSync(file, Buffer.from(r.data, 'base64'));
  }
}
