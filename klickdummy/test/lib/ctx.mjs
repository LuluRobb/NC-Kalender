// Szenario-Kontext "t": Hilfsfunktionen fuer die Szenarien (Klicken, Ziehen, Pruefen, Screenshots).
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { sleep } from './browser.mjs';
import { layoutCheck } from './layout-check.mjs';

/* ---- in der Seite ausgefuehrt: Element/Slot suchen ---- */
function findRect(spec) {
  const els = Array.from(document.querySelectorAll(spec.sel)).filter((e) => {
    const r = e.getBoundingClientRect();
    if (r.width <= 0 || r.height <= 0) return false;
    if (spec.text && !(e.textContent || '').includes(spec.text)) return false;
    if (spec.attr) { for (const k in spec.attr) if (e.getAttribute(k) !== String(spec.attr[k])) return false; }
    return true;
  });
  const el = els[spec.index || 0];
  if (!el) return null;
  const inPanel = !!el.closest('#panel');
  if (inPanel && spec.reveal !== false) { const q = el.getBoundingClientRect(); if (q.top < 0 || q.bottom > innerHeight) el.scrollIntoView({ block: 'center' }); }
  const sc = el.closest('.wk-scroll, .ag-scroll, .scroll, .drawer');
  if (sc && spec.reveal !== false) {
    const sr = sc.getBoundingClientRect();
    let r = el.getBoundingClientRect();
    if (r.top < sr.top + 4 || r.bottom > sr.bottom - 4) {
      sc.scrollTop += (r.top + r.height / 2) - (sr.top + sr.height / 2);
    }
  }
  if (sc && spec.reveal !== false && !el.closest('.fab, #tabs')) {
    const q = el.getBoundingClientRect(), sr2 = sc.getBoundingClientRect();
    const top = document.elementFromPoint(q.left + q.width / 2, q.top + q.height / 2);
    if (top && top.closest('.fab, #tabs')) sc.scrollTop += (q.top + q.height / 2) - (sr2.top + sr2.height / 2);
  }
  const r = el.getBoundingClientRect();
  const px = (o, size, fr) => (o === undefined ? size * fr : (o >= 0 ? o : size + o));
  // ohne feste Position: Punkt waehlen, an dem das Element wirklich getroffen wird (ueberlappende Termine, ein Nutzer tippt auf den sichtbaren Teil)
  let pfx = spec.fx, pfy = spec.fy;
  if (spec.fx === undefined && spec.ox === undefined && spec.fy === undefined && spec.oy === undefined) {
    const hits = (fx, fy) => { const t2 = document.elementFromPoint(r.left + r.width * fx, r.top + r.height * fy); return !!t2 && (t2 === el || el.contains(t2)); };
    if (!hits(0.5, 0.5)) {
      let best = null;
      for (let i = 1; i <= 9; i++) for (let j = 1; j <= 9; j++) {
        const fx = i / 10, fy = j / 10;
        if (hits(fx, fy)) { const d = Math.abs(fx - 0.5) + Math.abs(fy - 0.5); if (!best || d < best.d) best = { fx, fy, d }; }
      }
      if (best) { pfx = best.fx; pfy = best.fy; }
    }
  }
  return { x: r.left + px(spec.ox, r.width, pfx === undefined ? 0.5 : pfx), y: r.top + px(spec.oy, r.height, pfy === undefined ? 0.5 : pfy), w: r.width, h: r.height, left: r.left, top: r.top, right: r.right, bottom: r.bottom, count: els.length, panel: inPanel };
}
function findSlot(dayIdx, minutes, fxOff) {
  const cols = document.querySelector('.cols');
  const sc = document.querySelector('.wk-scroll');
  if (!cols || !sc) return null;
  const h = parseFloat(getComputedStyle(document.querySelector('.wk')).getPropertyValue('--h')) || 52;
  const sr = sc.getBoundingClientRect();
  const tb = document.getElementById('tabs');
  const tr = tb && tb.className === 'on' ? tb.getBoundingClientRect() : null;
  const bot = Math.min(sr.bottom, tr ? tr.top : sr.bottom);
  let r = cols.getBoundingClientRect();
  let y = r.top + (minutes / 60) * h;
  // Ziel nicht in die Auto-Scroll-Zone (56 px) oder unter die Tab-Leiste legen
  if (y < sr.top + 64 || y > bot - 64) {
    sc.scrollTop += y - (sr.top + (bot - sr.top) / 2);
    r = cols.getBoundingClientRect();
    y = r.top + (minutes / 60) * h;
  }
  const n = document.querySelectorAll('.col').length;
  return { x: r.left + (r.width / n) * (dayIdx + (fxOff === undefined ? 0.5 : fxOff)), y, n, h };
}

export class Ctx {
  constructor({ tab, url, outDir, vpName, theme, scenario, sink }) {
    this.tab = tab; this.url = url; this.outDir = outDir;
    this.vpName = vpName; this.theme = theme; this.scenario = scenario;
    this.sink = sink; // { shots, layout, expects, notes }
    this.shotN = 0;
    this.mode = tab.mode;
  }

  /* ---------------------------------------------------------- Seite */
  async fresh() {
    await this.tab.navigate(this.url);
    await this.tab.eval(`new Promise(r=>{var n=0;(function w(){if(document.querySelector('#screen .scr')||n++>100)r(1);else setTimeout(w,50)})()})`);
    await this.settle();
  }
  wait(ms) { return sleep(ms); }
  settle(ms = 380) { return sleep(ms); }
  eval(expr) { return this.tab.eval(expr); }
  async text(sel) { return this.eval(`(function(){var e=document.querySelector(${JSON.stringify(sel)});return e?e.textContent.replace(/\\s+/g,' ').trim():null})()`); }
  async texts(sel) { return this.eval(`Array.from(document.querySelectorAll(${JSON.stringify(sel)})).map(function(e){return e.textContent.replace(/\\s+/g,' ').trim()})`); }
  async count(sel) { return this.eval(`document.querySelectorAll(${JSON.stringify(sel)}).length`); }
  async exists(sel) { return (await this.count(sel)) > 0; }
  /** Welche Seite der App ist oben? main | detail | form | recur | settings | login | wait | perm */
  async screen() {
    return this.eval(`(function(){var s=document.querySelector('#screen .scr');if(!s)return 'none';
      if(s.classList.contains('main'))return 'main';if(s.classList.contains('settings'))return 'settings';if(s.classList.contains('hs'))return 'home';if(s.classList.contains('search'))return 'search';if(s.classList.contains('calset'))return 'calset';
      if(s.classList.contains('login'))return s.querySelector('.spin')?'wait':'login';
      var t=s.querySelector('.ptitle')||s.querySelector('.appbar .ttl');var tt=t?t.textContent.trim():'';
      if(tt==='Neuer Termin'||tt==='Termin bearbeiten')return 'form';if(tt==='Wiederholung')return 'recur';if(tt==='Fast geschafft')return 'perm';if(tt==='Termine importieren')return 'import';var M={'Neuer Kalender':'newcal','Abonnement hinzufügen':'subadd','Teilnehmer hinzufügen':'att','Freigaben':'shares','Teilen mit':'shareadd'};if(M[tt])return M[tt];
      if(s.querySelector('.dhead'))return 'detail';return 'unknown:'+tt;})()`);
  }
  async view() {
    return this.eval(`(function(){var b=document.querySelector('.seg button.on');if(!b)return null;return b.getAttribute('data-a')})()`);
  }
  async snack() { return this.eval(`(function(){var s=document.getElementById('snackbar');return s&&/show/.test(s.className)?s.textContent.trim():null})()`); }
  async dialog() { return this.eval(`(function(){var d=document.querySelector('#overlay .dialog');return d?d.innerText.replace(/\\s+/g,' ').trim():null})()`); }
  async sheet() { return this.eval(`(function(){var d=document.querySelector('#overlay .sheet');return d?d.innerText.replace(/\\s+/g,' ').trim():null})()`); }
  async title() { return this.text('.top .t1'); }
  async hourH() { return this.eval(`parseFloat(getComputedStyle(document.querySelector('.wk')).getPropertyValue('--h'))`); }
  async scrollTop() { return this.eval(`(document.querySelector('.wk-scroll')||{}).scrollTop`); }
  /** Datum "YYYY-MM-DD" relativ zu heute (Seitenzeit) */
  ymd(offsetDays = 0) {
    return this.eval(`(function(){var d=new Date();d=new Date(d.getFullYear(),d.getMonth(),d.getDate()+(${offsetDays}));return d.getFullYear()+'-'+('0'+(d.getMonth()+1)).slice(-2)+'-'+('0'+d.getDate()).slice(-2)})()`);
  }
  async nowInfo() { return this.eval(`(function(){var d=new Date();return {iso:d.toString(),h:d.getHours(),m:d.getMinutes(),wd:(d.getDay()+6)%7}})()`); }

  /* ---------------------------------------------------------- Ziele */
  /** Ziel in Koordinaten aufloesen. target: string (CSS), {sel,text,index,fx,fy,ox,oy,attr}, {x,y} oder Promise davon. */
  async pt(target) {
    target = await target;
    if (target && typeof target.x === 'number' && target.sel === undefined) return target;
    const spec = typeof target === 'string' ? { sel: target } : target;
    const r = await this.eval(`(${findRect.toString()})(${JSON.stringify(spec)})`);
    if (!r) throw new Error('Element nicht gefunden: ' + JSON.stringify(spec));
    await sleep(30);
    // nach evtl. Scrollen neu messen
    const r2 = await this.eval(`(${findRect.toString()})(${JSON.stringify({ ...spec, reveal: false })})`);
    return r2 || r;
  }
  /** Punkt in der Zeitachse: Tag-Index (0 = erste Spalte) und Uhrzeit "HH:MM" */
  async slot(dayIdx, hhmm, fx) {
    const [h, m] = hhmm.split(':').map(Number);
    const r = await this.eval(`(${findSlot.toString()})(${dayIdx},${h * 60 + (m || 0)},${fx === undefined ? 'undefined' : fx})`);
    if (!r) throw new Error('Zeitachse nicht sichtbar');
    await sleep(30);
    const r2 = await this.eval(`(${findSlot.toString()})(${dayIdx},${h * 60 + (m || 0)},${fx === undefined ? 'undefined' : fx})`);
    return r2;
  }
  /** Zeitachse so scrollen, dass die Uhrzeit mittig im sichtbaren Bereich steht */
  async centerTime(hhmm) {
    const [hh, mm] = hhmm.split(':').map(Number);
    await this.eval(`(function(){var sc=document.querySelector('.wk-scroll'),h=parseFloat(getComputedStyle(document.querySelector('.wk')).getPropertyValue('--h'))||60,tb=document.getElementById('tabs');
      var sr=sc.getBoundingClientRect(),bot=Math.min(sr.bottom,tb&&tb.className==='on'?tb.getBoundingClientRect().top:sr.bottom);
      sc.scrollTop=Math.max(0,(${hh * 60 + (mm || 0)}/60)*h-(bot-sr.top)/2)})()`);
    await sleep(80);
  }
  /** Zeitachse so scrollen, dass das Element mittig steht (z. B. weg vom Plus-Button) */
  async center(sel, text) {
    await this.eval(`(function(){var els=Array.from(document.querySelectorAll(${JSON.stringify(sel)})).filter(function(e){return !${JSON.stringify(text || '')}||e.textContent.indexOf(${JSON.stringify(text || '')})>=0});var e=els[0],sc=document.querySelector('.wk-scroll');if(!e||!sc)return;var r=e.getBoundingClientRect(),s=sc.getBoundingClientRect();sc.scrollTop+=r.top+r.height/2-(s.top+s.height/2)})()`);
    await sleep(60);
  }
  /** Alle Zeitachsen-Termine mit Titel (Teilstring): [{col, time, w}] */
  evs(title) {
    return this.eval(`(function(){var r=[];document.querySelectorAll('.col').forEach(function(c,i){c.querySelectorAll('.ev:not(.ghost)').forEach(function(e){var et=e.querySelector('.et');if(et&&et.textContent.indexOf(${JSON.stringify(title)})>=0)r.push({col:i,time:e.querySelector('.es').textContent.split(' ')[0]+'-'+e.querySelector('.es').textContent.split(' ')[2],w:Math.round(e.getBoundingClientRect().width)})})});return r})()`);
  }
  /** Ganztags-Balken mit Titel: [{start, span}] (Spaltenindex und Anzahl Spalten) */
  bars(title) {
    return this.eval(`(function(){var r=[];var host=document.querySelector('.wk-ad .bars');if(!host)return r;var hr=host.getBoundingClientRect(),n=document.querySelectorAll('.col').length,cw=hr.width/n;
      host.querySelectorAll('.bar:not(.ghost):not(.sel)').forEach(function(b){if(b.textContent.indexOf(${JSON.stringify(title)})>=0){var br=b.getBoundingClientRect();r.push({start:Math.round((br.left-hr.left)/cw),span:Math.round(br.width/cw),lane:b.getAttribute('data-lane')})}});return r})()`);
  }
  /** Titel der Monats-Balken einer Zelle/Zeile: Liste der .mb Texte */
  mbars() { return this.texts('.mb'); }
  /** Termin in Zeitachse nach Titel */
  ev(title, o = {}) { return { sel: '.ev', text: title, ...o }; }
  bar(title, o = {}) { return { sel: '.bar', text: title, ...o }; }
  /** Zeile der Tagesansicht (Liste) nach Titel */
  agRow(title, o = {}) { return { sel: '.ag-row', text: title, ...o }; }
  /** Titel der Zeilen der Tagesansicht in Reihenfolge */
  agTitles() { return this.eval(`Array.from(document.querySelectorAll('.ag-row .ag-t')).map(function(e){return e.textContent.replace(/\\s+/g,' ').trim()})`); }
  /** Zeitstempel (lokale Mitternacht) fuer "YYYY-MM-DD" */
  ms(ymd) { return this.eval(`(function(){var p='${ymd}'.split('-');return new Date(+p[0],+p[1]-1,+p[2]).getTime()})()`); }
  /** Monatszelle nach Datum "YYYY-MM-DD" */
  async mcell(ymd, o = {}) {
    const ms = await this.eval(`(function(){var p='${ymd}'.split('-');return new Date(+p[0],+p[1]-1,+p[2]).getTime()})()`);
    return { sel: `.mc[data-d="${ms}"]`, ...o };
  }
  async mcellOff(offsetDays, o = {}) { return this.mcell(await this.ymd(offsetDays), o); }
  /** Spalte (Tag-Index) der Wochenansicht per Kopfzeile: Mitte der Spaltenueberschrift */
  seg(v) { return { sel: `.seg button[data-a="${v}"]` }; }
  act(a, o = {}) { return { sel: `[data-act="${a}"]`, ...o }; }

  /* ---------------------------------------------------------- Aktionen */
  async click(target, { settle = 250 } = {}) {
    // Bedienelemente des Seitenpanels liegen in schmalen Fenstern in der Schublade
    const inDrawer = typeof target === 'string' && (target === '#offlineChk' || target === '#glassChk' || target.startsWith('#panel'));
    if (inDrawer) await this.openDrawer();
    const p = await this.pt(target);
    await this.tab.pDown(p.x, p.y);
    await sleep(40);
    await this.tab.pUp(p.x, p.y);
    if (settle) await sleep(settle);
    if (inDrawer) await this.closeDrawer();
    if (p.panel) await this.toTop();
    return p;
  }
  async clickAt(x, y, o) { return this.click({ x, y }, o); }
  /** Doppeltippen / Doppelklick: zwei kurze Tipps am selben Punkt im Abstand gap ms (Maus: Zeiger, Touch: Finger). */
  async dblClick(target, { gap = 110, settle = 350 } = {}) {
    const p = await this.pt(target);
    for (let i = 0; i < 2; i++) {
      await this.tab.pDown(p.x, p.y);
      await sleep(40);
      await this.tab.pUp(p.x, p.y);
      if (i === 0) await sleep(gap);
    }
    if (settle) await sleep(settle);
    return p;
  }
  /** Halten ohne Ziehen: Zeigerdruck, warten, loslassen */
  async longPress(target, { ms = 650, settle = 300 } = {}) {
    const p = await this.pt(target);
    await this.tab.pDown(p.x, p.y);
    await sleep(ms);
    await this.tab.pUp(p.x, p.y);
    if (settle) await sleep(settle);
    return p;
  }
  /** Ziehen. hold: Haltezeit vor dem Ziehen (0 = sofort ziehen = Wischen/Scrollen). */
  async drag(from, to, { hold = 0, steps = 12, stepMs = 16, release = true, settle = 300, pauseBeforeUp = 80 } = {}) {
    const a = await this.pt(from);
    const b = await this.pt(to);
    await this.tab.pDown(a.x, a.y);
    if (hold) await sleep(hold);
    await this.tab.moveTo(a.x, a.y, b.x, b.y, steps, stepMs);
    if (pauseBeforeUp) await sleep(pauseBeforeUp);
    if (release) { await this.tab.pUp(b.x, b.y); if (settle) await sleep(settle); }
    return { a, b };
  }
  /** Zug nach langem Druck (500 ms Pflicht, hier 650 ms) */
  dragHold(from, to, o = {}) { return this.drag(from, to, { hold: 650, ...o }); }
  /** Wischen: 'left' = Finger/Maus nach links (naechster Zeitraum) */
  async swipe(dir, { target, dist = 160, steps = 8, stepMs = 12, y } = {}) {
    let c;
    if (target) c = await this.pt(target);
    else { const r = await this.eval(`(function(){var e=document.querySelector('.content')||document.querySelector('#screen');var r=e.getBoundingClientRect();return {x:r.left+r.width/2,y:r.top+r.height*0.45}})()`); c = r; }
    if (y !== undefined) c = { x: c.x, y };
    const dx = dir === 'left' ? -dist : dist;
    // mit Ziel: Start genau dort, sonst symmetrisch um die Mitte der Ansicht
    const x0 = target ? c.x : c.x - dx / 2;
    await this.tab.pDown(x0, c.y);
    await this.tab.moveTo(x0, c.y, x0 + dx, c.y, steps, stepMs);
    await this.tab.pUp(x0 + dx, c.y);
    await sleep(380);
  }
  /** Strg + Mausrad (negativ = hineinzoomen) oder Pinch auf Touch-Geraeten */
  async zoom(dir /* 'in' | 'out' */, target = '.wk-scroll', times = 3) {
    const p = await this.pt(target);
    if (this.mode === 'touch') {
      if (dir === 'in') await this.tab.twoFingerPinch(p.x, p.y, 60, 160);
      else await this.tab.twoFingerPinch(p.x, p.y, 160, 60);
    } else {
      for (let i = 0; i < times; i++) { await this.tab.wheel(p.x, p.y, dir === 'in' ? -120 : 120, true); await sleep(60); }
    }
    await sleep(250);
  }
  async wheel(target, deltaY, ctrl = false) { const p = await this.pt(target); await this.tab.wheel(p.x, p.y, deltaY, ctrl); await sleep(200); }
  async escape() { await this.tab.key('Escape', 'Escape', 27); await sleep(250); }
  async type(text) { await this.tab.insertText(text); await sleep(80); }
  async clear(target) { await this.click(target, { settle: 50 }); await this.eval(`(function(){var e=document.activeElement;if(e&&e.select)e.select()})()`); await this.tab.key('Backspace', 'Backspace', 8); await sleep(60); }
  /** Neuer Termin per langem Druecken und Ziehen: Entwurf, dann Tippen auf den Entwurf oeffnet das Formular */
  async draftForm(a, b) {
    const from = await a, to = await b;
    await this.drag(from, to, { hold: 650 });
    await this.click('.sel .et');
  }
  /** Tab-Leiste: 'Kalender' | 'Einstellungen' (optional direkt eine Unterseite) */
  async tabTo(name, page) {
    await this.click({ sel: '#tabs .tab', text: name });
    if (page) await this.click({ sel: `[data-act="setPage"][data-a="${page}"]` });
  }
  async openSettings(page) { await this.tabTo('Einstellungen', page); }
  /** Seitenleiste (Kalender, Konto) der App oeffnen */
  async openCalDrawer() { await this.click(this.act('drawerOpen')); await sleep(450); }
  /** Option-Chip der Einstellungen */
  async chip(k, v) { return this.click({ sel: `[data-act="setChip"][data-k="${k}"][data-v="${v}"]` }); }
  /** Zustand der Auswahl im Raster (oder null) */
  async sel() {
    return this.eval(`(function(){var e=document.querySelector('.ev.sel,.bar.sel');if(!e)return null;var r=e.getBoundingClientRect(),t=e.querySelector('.hd.t'),b=e.querySelector('.hd.b'),l=e.querySelector('.hd.l'),rr=e.querySelector('.hd.r');
      function c(h){if(!h)return null;var q=h.getBoundingClientRect();return {x:q.left+q.width/2,y:q.top+q.height/2}}
      return {bar:e.classList.contains('bar'),title:(e.querySelector('.et,.bt')||{textContent:''}).textContent.trim(),time:(e.querySelector('.es')||{textContent:''}).textContent.trim(),
        rect:{l:r.left,t:r.top,r:r.right,b:r.bottom,w:r.width,h:r.height},ht:c(t),hb:c(b),hl:c(l),hr:c(rr),hint:!!e.querySelector('.sel-hint'),handles:e.querySelectorAll('.hd').length}})()`);
  }
  /** Seitenpanel ist in schmalen Fenstern eine Schublade: zuerst per Demo-Schalter oeffnen */
  async openDrawer() {
    const need = await this.eval(`(function(){var tg=document.getElementById('demoToggle');if(!tg||getComputedStyle(tg).display==='none')return false;return tg.getAttribute('aria-expanded')!=='true'})()`);
    if (need) await this.click('#demoToggle', { settle: 450 });
  }
  async closeDrawer() {
    const open = await this.eval(`(function(){var tg=document.getElementById('demoToggle');return !!tg&&getComputedStyle(tg).display!=='none'&&tg.getAttribute('aria-expanded')==='true'})()`);
    if (open) await this.click('#demoToggle', { settle: 450 });
  }
  /** Demo-Schaltflaeche aus dem Seitenpanel (am Handy als Schublade, am PC daneben) */
  async panel(act, text) {
    const sel = text ? { sel: `#panel [data-act="${act}"]`, text } : { sel: `#panel [data-act="${act}"]` };
    await this.openDrawer();
    await this.eval(`(function(){var e=document.querySelector(${JSON.stringify(sel.sel)});if(e)e.scrollIntoView({block:'center'})})()`);
    await sleep(80);
    const r = await this.click(sel, { settle: 350 });
    await this.closeDrawer();
    await this.toTop();
    return r;
  }
  async toTop() { await this.eval('window.scrollTo(0,0)'); await sleep(60); }
  async setTheme(name) { return this.panel('theme', { system: 'System', light: 'Hell', dark: 'Dunkel' }[name]); }

  /* ---------------------------------------------------------- Ausgabe */
  _name(label) {
    this.shotN++;
    const safe = (s) => String(s).replace(/[^A-Za-z0-9._-]+/g, '-').replace(/^-+|-+$/g, '');
    return `${this.vpName}-${this.theme}__${safe(this.scenario)}__${String(this.shotN).padStart(2, '0')}-${safe(label)}.png`;
  }
  /** Screenshot. opts.full: ganzes Fenster, sonst nur das Telefon (Standard). */
  async shot(label, opts = {}) {
    const file = this._name(label);
    let clip = null;
    if (!opts.full) {
      clip = await this.eval(`(function(){var e=document.getElementById('phone'),r=e.getBoundingClientRect();return {x:Math.max(0,r.left),y:Math.max(0,r.top),w:Math.min(r.width,innerWidth),h:Math.min(r.height,innerHeight)}})()`);
    }
    await this.tab.screenshot(path.join(this.outDir, file), clip);
    this.sink.shots.push({ file, label, scenario: this.scenario });
    return file;
  }
  /** Layoutpruefung. opts.shot: gleichzeitig Screenshot ablegen. opts.scope: 'phone' | 'all' */
  async layout(label, opts = {}) {
    const res = await this.eval(`(${layoutCheck.toString()})(${JSON.stringify({ scope: opts.scope || 'all' })})`);
    let file = null;
    if (opts.shot !== false) file = await this.shot(label, opts);
    for (const i of res) this.sink.layout.push({ ...i, label, scenario: this.scenario, shot: file });
    return res;
  }
  expect(desc, ok, detail = '') {
    this.sink.expects.push({ desc, ok: !!ok, detail: String(detail), scenario: this.scenario, vp: this.vpName, theme: this.theme });
    return !!ok;
  }
  info(text) { this.sink.notes.push({ scenario: this.scenario, text, vp: this.vpName, theme: this.theme }); }
  /** Teilschritt: Fehler (z. B. Element nicht gefunden) werden als fehlgeschlagene Pruefung notiert, das Szenario laeuft weiter. */
  async step(name, fn) {
    try { await fn(); } catch (e) {
      this.expect('Schritt "' + name + '" ausfuehrbar', false, String(e && e.message || e));
      try { await this.shot('fehler-' + name); } catch (e2) { /* egal */ }
      try { await this.eval('(function(){document.activeElement&&document.activeElement.blur&&document.activeElement.blur()})()'); } catch (e3) { /* egal */ }
      try { await this.tab.pUp(); } catch (e4) { /* egal */ }
    }
  }
}
