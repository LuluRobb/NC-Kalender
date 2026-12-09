// Szenarien zum Redesign (v2): vorgeschlagene Bedienung V2 bis V7, Akzent-Umschalter, Transparenz,
// Regressionspruefungen zu den Befunden aus BEFUNDE-v1.md.
// Teststandard: heute = Mittwoch 09.12.2026, 10:20.
const dlgBtn = (text) => ({ sel: '#overlay .dbtns button', text });
const settingRow = (k) => ({ sel: `[data-act="setOpt"][data-a="${k}"]` });
/** Ausdruck: aufgeloeste Farbe einer CSS-Variablen */
const varColor = (name) => `(function(){var e=document.createElement('i');e.style.color='var(${name})';document.body.appendChild(e);var r=getComputedStyle(e).color;e.remove();return r})()`;
/** Alle Elemente im Handy, die eine Scrollbar belegen oder anzeigen koennten */
const SCROLLBAR_PROBE = `(function(){var ph=document.getElementById('phone'),bad=[];Array.from(ph.querySelectorAll('*')).forEach(function(e){var c=getComputedStyle(e);
  if(c.display==='inline')return;var sy=c.overflowY==='auto'||c.overflowY==='scroll',sx=c.overflowX==='auto'||c.overflowX==='scroll';
  var bw=(parseFloat(c.borderLeftWidth)||0)+(parseFloat(c.borderRightWidth)||0),bh=(parseFloat(c.borderTopWidth)||0)+(parseFloat(c.borderBottomWidth)||0);
  var wv=e.offsetWidth-e.clientWidth-bw,wh=e.offsetHeight-e.clientHeight-bh;
  if((sy||e.tagName==='TEXTAREA')&&wv>0.5)bad.push(e.className+' v'+wv);if((sx)&&wh>0.5)bad.push(e.className+' h'+wh);
  if((sy||sx||e.tagName==='TEXTAREA')&&c.scrollbarWidth!=='none')bad.push(e.className+' scrollbar-width:'+c.scrollbarWidth);});return bad})()`;

async function openSettings(t, page) { await t.openSettings(page); }

export const scenarios = [
  /* ------------------------------------------------------------ V2 */
  {
    name: 'v2-jetzt-zeit',
    title: 'V2/AN-13: aktuelle Uhrzeit in der Stundenspalte neben der Jetzt-Linie',
    now: '2026-12-09T10:05:00',
    async run(t) {
      const probe = () => t.eval(`(function(){var l=document.getElementById('nowline'),h=document.getElementById('hlnow');if(!l||!h)return null;
        var a=l.getBoundingClientRect(),b=h.getBoundingClientRect();return {txt:h.textContent,dy:Math.abs((b.top+b.height/2)-a.top),
        hid10:document.querySelector('.hl-lab[data-h="10"]').classList.contains('hid'),hid11:document.querySelector('.hl-lab[data-h="11"]').classList.contains('hid'),
        col:getComputedStyle(h).color,acc:${varColor('--now')},line:getComputedStyle(l).borderTopColor}})()`);
      const p = await probe();
      t.expect('Uhrzeit "10:05" steht in der Stundenspalte', !!p && p.txt === '10:05', JSON.stringify(p));
      t.expect('Uhrzeit liegt auf Hoehe der Jetzt-Linie (max. 2 px Abweichung)', !!p && p.dy <= 2, JSON.stringify(p));
      t.expect('Uhrzeit in der Farbe der Jetzt-Linie (--now, rot, unabhaengig vom Akzent)', !!p && p.col === p.acc, JSON.stringify(p));
      t.expect('Die kollidierende Stundenmarke "10:00" ist ausgeblendet, "11:00" bleibt', !!p && p.hid10 === true && p.hid11 === false, JSON.stringify(p));
      await t.layout('arbeitswoche');
      await t.step('Zoom', async () => {
        await t.zoom('out');
        const p2 = await probe();
        t.expect('Nach dem Zoomen liegt die Uhrzeit weiter auf der Jetzt-Linie', !!p2 && p2.dy <= 2, JSON.stringify(p2));
      });
      await t.step('Woche ohne heute', async () => {
        await t.swipe('left');
        t.expect('In einer anderen Woche gibt es weder Jetzt-Linie noch Uhrzeit', !(await t.exists('#nowline')) && !(await t.exists('#hlnow')));
        t.expect('Alle Stundenmarken sind dort sichtbar', (await t.count('.hl-lab.hid')) === 0);
      });
      await t.step('Tagesansicht', async () => {
        await t.click(t.act('today'));
        await t.click(t.seg('month'));
        await t.click(await t.mcellOff(0));
        await t.click(await t.mcellOff(0));
        t.expect('Tagesansicht von heute ist die Liste: keine Zeitachse, keine Jetzt-Linie der Zeitachse', (await t.count('.ag')) === 1 && (await t.count('.col')) === 0 && !(await t.exists('#hlnow')) && !(await t.exists('#nowline')));
        const ag = await t.eval(`(function(){var n=document.getElementById('agnow');if(!n)return null;var nb=n.getBoundingClientRect(),cols=[];
          [n].concat(Array.from(n.querySelectorAll('*'))).forEach(function(e){var own=Array.from(e.childNodes).some(function(c){return c.nodeType===3&&c.nodeValue.trim()});if(own)cols.push(getComputedStyle(e).color)});
          function row(nm){var e=Array.from(document.querySelectorAll('.ag-row')).filter(function(x){return x.textContent.indexOf(nm)>=0})[0];return e?e.getBoundingClientRect():null}
          var a=row('Projektbesprechung'),b=row('Kundentermin');
          return {txt:n.textContent.replace(/\\s+/g,' ').trim(),cols:cols,now:${varColor('--now')},after:!!a&&a.bottom<=nb.top+1,before:!!b&&nb.bottom<=b.top+1}})()`);
        t.expect('Jetzt-Marke "10:05" in --now, zwischen Projektbesprechung (laeuft) und Kundentermin', !!ag && /10:05/.test(ag.txt) && ag.cols.indexOf(ag.now) >= 0 && ag.after && ag.before, JSON.stringify(ag));
        await t.layout('tagesansicht');
      });
    },
  },
  /* ------------------------------------------------------------ V3 */
  {
    name: 'v3-wochenende',
    title: 'V3/AN-14: Samstag und Sonntag in der Woche (sieben Tage) leicht hinterlegt',
    async run(t) {
      const cols = () => t.eval(`Array.from(document.querySelectorAll('.col')).map(function(c,i){return c.classList.contains('we')?i:-1}).filter(function(i){return i>=0})`);
      t.expect('Arbeitswoche: keine Spalte hinterlegt', (await cols()).length === 0);
      await t.click(t.seg('week'));
      t.expect('Woche (Montag-Start): Spalten 5 und 6 (Sa, So) hinterlegt', (await cols()).join(',') === '5,6', (await cols()).join(','));
      const bg = await t.eval(`(function(){var a=document.querySelectorAll('.col')[5],b=document.querySelectorAll('.col')[4];return [getComputedStyle(a).backgroundColor,getComputedStyle(b).backgroundColor]})()`);
      t.expect('Hinterlegung ist sichtbar, Werktage bleiben ohne Flaeche', bg[0] !== 'rgba(0, 0, 0, 0)' && bg[1] === 'rgba(0, 0, 0, 0)', JSON.stringify(bg));
      await t.layout('woche');
      await t.step('Wochenbeginn Samstag', async () => {
        await openSettings(t, 'cal');
        await t.chip('weekStart', 5);
        await t.escape();
        await t.escape();
        await t.click(t.seg('week'));
        t.expect('Wochenbeginn Samstag: Spalten 0 und 1 hinterlegt', (await cols()).join(',') === '0,1', (await cols()).join(','));
        await t.layout('woche-sa');
      });
      await t.step('Tagesansicht', async () => {
        await t.click(t.seg('month'));
        await t.click(await t.mcellOff(3));
        await t.click(await t.mcellOff(3));
        t.expect('Tagesansicht: Liste (.ag), keine Spalten und keine Hinterlegung', (await t.count('.ag')) === 1 && (await t.count('.col')) === 0 && (await cols()).length === 0);
      });
    },
  },
  /* ------------------------------------------------------------ V4 */
  {
    name: 'v4-vergangen',
    title: 'V4/AN-15: vergangene Termine leicht abgeschwaecht (Farbe zum Hintergrund aufgehellt)',
    async run(t) {
      const info = (title) => t.eval(`(function(){var e=Array.from(document.querySelectorAll('.ev,.bar')).filter(function(x){return x.textContent.indexOf(${JSON.stringify(title)})>=0})[0];
        if(!e)return null;var s=getComputedStyle(e);var c=e.style.getPropertyValue('--c').trim();var p=document.createElement('i');p.style.color=c;document.body.appendChild(p);var full=getComputedStyle(p).color;p.remove();
        return {past:e.classList.contains('past'),op:s.opacity,bg:s.backgroundColor,bgNormal:full}})()`);
      const stand = await info('Team-Stand-up');
      t.expect('Stand-up heute 09:30-10:00 (vor 10:20) ist abgeschwaecht (Farbe 35 % zum Hintergrund, keine Transparenz)', !!stand && stand.past && stand.op === '1' && stand.bg !== stand.bgNormal, JSON.stringify(stand));
      const zahn = await info('Zahnarzt');
      t.expect('Zahnarzt heute 12:00 ist nicht abgeschwaecht (volle Kalenderfarbe)', !!zahn && !zahn.past && zahn.op === '1' && zahn.bg === zahn.bgNormal, JSON.stringify(zahn));
      const proj = await info('Projektbesprechung');
      t.expect('Projektbesprechung 10:00-11:30 laeuft noch: nicht abgeschwaecht', !!proj && !proj.past, JSON.stringify(proj));
      const oma = await info('Geburtstag Oma');
      t.expect('Ganztags-Balken von Montag (vergangen) ist abgeschwaecht', !!oma && oma.past, JSON.stringify(oma));
      const wander = await info('Wanderwochenende');
      t.expect('Ganztags-Balken der Zukunft nicht', !!wander && !wander.past, JSON.stringify(wander));
      await t.layout('arbeitswoche');
      await t.click(t.seg('month'));
      const mb = await t.eval(`(function(){var p=document.querySelectorAll('.mb.past').length,n=document.querySelectorAll('.mb:not(.past)').length;return {p:p,n:n}})()`);
      t.expect('Im Monat gibt es abgeschwaechte und normale Balken', mb.p > 0 && mb.n > 0, JSON.stringify(mb));
      await t.layout('monat');
    },
  },
  /* ------------------------------------------------------------ V5 */
  {
    name: 'v5-heute-button',
    title: 'V5/GE-11: "Heute" ist Akzenttext, wenn heute nicht sichtbar ist, sonst grau (--label-3), bleibt antippbar',
    async run(t) {
      const st = () => t.eval(`(function(){var b=document.querySelector('.today-btn');return {here:b.classList.contains('here'),c:getComputedStyle(b).color,l3:${varColor('--label-3')},acc:${varColor('--accent')}}})()`);
      let s = await st();
      t.expect('Arbeitswoche mit heute: Heute grau (--label-3)', s.here && s.c === s.l3, JSON.stringify(s));
      await t.swipe('left');
      await t.wait(350);
      s = await st();
      t.expect('Naechste Woche: Heute in Akzentfarbe', !s.here && s.c === s.acc, JSON.stringify(s));
      await t.layout('naechste-woche');
      await t.click(t.act('today'));
      await t.wait(350);
      s = await st();
      t.expect('Nach Heute wieder grau', s.here && s.c === s.l3, JSON.stringify(s));
      await t.click(t.seg('month'));
      s = await st();
      t.expect('Monat mit heute: grau', s.here, JSON.stringify(s));
      await t.swipe('left');
      await t.wait(350);
      s = await st();
      t.expect('Naechster Monat: Akzentfarbe', !s.here && s.c === s.acc, JSON.stringify(s));
      await t.click(t.act('today'));
      await t.click(await t.mcellOff(3));
      await t.click(await t.mcellOff(3));
      s = await st();
      t.expect('Tagesansicht eines anderen Tages: Akzentfarbe', (await t.count('.ag')) === 1 && !s.here, JSON.stringify(s));
      await t.click(t.act('today'));
      await t.wait(350);
      s = await st();
      t.expect('Tagesansicht von heute: grau', s.here, JSON.stringify(s));
    },
  },
  /* ------------------------------------------------------------ V6 entfaellt */
  {
    name: 'monat-balken-einheitlich',
    title: 'V6 entfaellt (Entscheidung): im Monat sind alle Termine gleiche volle Balken, keine Kante fuer Termine mit Uhrzeit',
    async run(t) {
      await t.click(t.seg('month'));
      const probe = await t.eval(`(function(){function f(e){if(!e)return null;var c=getComputedStyle(e);return {shadow:c.boxShadow,bg:c.backgroundColor,color:c.color,ink:e.style.getPropertyValue('--ink').trim(),cc:e.style.getPropertyValue('--c').trim()}}
        var all=Array.from(document.querySelectorAll('.mb:not(.past)'));
        var timed=all.filter(function(e){return /Projektbesprechung|Zahnarzt|Yoga/.test(e.textContent)})[0];
        var allday=all.filter(function(e){return /Wanderwochenende|Skiurlaub/.test(e.textContent)})[0];
        return {timed:f(timed),allday:f(allday),withEdge:document.querySelectorAll('.mb.timed,.mb.allday').length}})()`);
      t.expect('Beide Balkenarten kommen vor', !!probe.timed && !!probe.allday, JSON.stringify(probe));
      t.expect('Keine Sonderklassen und keine Kante (box-shadow ohne inset) fuer Termine mit Uhrzeit', probe.withEdge === 0 && !!probe.timed && !/inset/.test(probe.timed.shadow) && !/inset/.test(probe.allday.shadow), JSON.stringify(probe));
      t.expect('Voll gefuellt in der Kalenderfarbe, Schrift in der automatischen Kontrastfarbe', !!probe.timed && probe.timed.ink !== '' && probe.timed.color !== probe.timed.bg, JSON.stringify(probe.timed));
      const ratio = await t.eval(`(function(){function lum(rgb){var m=rgb.match(/\\d+/g).map(Number).map(function(v){v/=255;return v<=0.04045?v/12.92:Math.pow((v+0.055)/1.055,2.4)});return 0.2126*m[0]+0.7152*m[1]+0.0722*m[2]}
        var worst=99,who='';document.querySelectorAll('.mb:not(.past), .ev:not(.past):not(.ghost), .bar:not(.past):not(.ghost)').forEach(function(e){var s=getComputedStyle(e),a=lum(s.backgroundColor),b=lum(s.color),r=(Math.max(a,b)+0.05)/(Math.min(a,b)+0.05);if(r<worst){worst=r;who=e.textContent.slice(0,20)}});return {worst:Math.round(worst*100)/100,who:who}})()`);
      t.expect('Kontrast Schrift/Balken in Monat und Raster mindestens 4,5:1', ratio.worst >= 4.5, JSON.stringify(ratio));
      await t.layout('monat');
      await t.click(t.seg('week'));
      const sh = await t.eval(`(function(){var e=document.querySelector('.ev');return getComputedStyle(e).boxShadow})()`);
      t.expect('Zeitachse: Termine ohne farbige Kante links, feine Innenlinie und Ring (box-shadow)', !/inset 3px/.test(sh) && /inset/.test(sh), sh);
    },
  },
  /* ------------------------------------------------------------ V7 */
  {
    name: 'v7-sheet-ziehen',
    title: 'V7: Sheet (Auswahl "Erinnerung hinzufuegen") per Ziehen am Griff nach unten schliessen',
    async run(t) {
      const openSheet = async () => { await t.click(t.act('fab')); await t.click(t.act('remAdd')); await t.wait(450); };
      await openSheet();
      t.expect('Sheet mit Griff vorhanden', (await t.exists('.sheet .grabber')) && (await t.exists('.sheet')));
      await t.layout('sheet');
      await t.step('weit ziehen schliesst', async () => {
        const g = await t.pt('.sheet .grabber');
        await t.drag(g, { x: g.x, y: g.y + 160 }, { steps: 12, stepMs: 25, settle: 450 });
        t.expect('Ziehen am Griff um 160 px schliesst das Sheet', !(await t.exists('.sheet')) && !(await t.exists('#overlay .scrim')));
      });
      await t.step('kurz und langsam ziehen: federt zurueck', async () => {
        await t.click(t.act('remAdd'));
        await t.wait(450);
        const g = await t.pt('.sheet .grabber');
        await t.drag(g, { x: g.x, y: g.y + 36 }, { steps: 10, stepMs: 45, settle: 450 });
        const tr = await t.eval(`(function(){var s=document.querySelector('.sheet');return s?getComputedStyle(s).transform:'weg'})()`);
        t.expect('36 px langsam ziehen: Sheet bleibt offen und liegt wieder an seinem Platz', tr === 'none' || tr === 'matrix(1, 0, 0, 1, 0, 0)', tr);
      });
      await t.step('schneller Wisch schliesst', async () => {
        const g = await t.pt('.sheet .grabber');
        await t.drag(g, { x: g.x, y: g.y + 50 }, { steps: 4, stepMs: 12, settle: 450, pauseBeforeUp: 0 });
        t.expect('Schneller Wisch nach unten schliesst das Sheet', !(await t.exists('.sheet')));
      });
      await t.step('nach oben ziehen tut nichts', async () => {
        await t.click(t.act('remAdd'));
        await t.wait(450);
        const g = await t.pt('.sheet .grabber');
        await t.drag(g, { x: g.x, y: g.y - 80 }, { steps: 8, stepMs: 20, settle: 400 });
        t.expect('Ziehen nach oben laesst das Sheet stehen', await t.exists('.sheet'));
        await t.escape();
        t.expect('Esc schliesst das Sheet, das Formular bleibt', !(await t.exists('.sheet')) && (await t.screen()) === 'form');
        await t.click(t.act('remAdd'));
        t.expect('Sheet laesst sich danach erneut oeffnen', await t.exists('.sheet'));
        await t.shot('wieder-offen');
      });
    },
  },
  /* ------------------------------------------------------------ Akzent und Glas */
  {
    name: 'akzent-glas',
    title: 'Demo-Schalter: Akzent Blau / vom Hintergrundbild (3 Beispiele), Transparenz reduzieren',
    async run(t) {
      const dark = t.theme === 'dark';
      const acc = () => t.eval(`(function(){var r=getComputedStyle(document.documentElement);return {a:r.getPropertyValue('--accent').trim().toUpperCase(),f:r.getPropertyValue('--accent-fill').trim().toUpperCase(),d:r.getPropertyValue('--danger').trim().toUpperCase(),attr:document.documentElement.getAttribute('data-accent')}})()`);
      const exp = { blue: dark ? '#29AEF7' : '#0878BA', teal: dark ? '#53DBC9' : '#006A60', violet: dark ? '#D0BCFF' : '#6750A4', gold: dark ? '#E9C349' : '#765B00' };
      let a = await acc();
      t.expect('Standard: Blau (' + exp.blue + ')', a.a === exp.blue && a.attr === null, JSON.stringify(a));

      const redDanger = a.d;
      await t.shot('rot');
      await t.step('Hintergrundbild Petrol', async () => {
        await t.panel('accent', 'Hintergrundbild');
        a = await acc();
        t.expect('Akzent vom Hintergrundbild (Petrol): ' + exp.teal, a.a === exp.teal && a.attr === 'wall', JSON.stringify(a));
        t.expect('Gefahrenfarbe bleibt Rot', a.d === redDanger && /^#(C62828|FF6B63)$/.test(a.d), a.d);
        const nowC = await t.eval(varColor('--now'));
        t.expect('Jetzt-Linie bleibt Rot, unabhaengig vom Akzent', /^rgb\(2[0-9]{2}, [0-9]{2}, [0-9]{2}\)$/.test(nowC), nowC);

        const circle = await t.eval(`(function(){var d=document.querySelector('.dh.td .dd');return d?getComputedStyle(d).backgroundColor:null})()`);
        const fill = await t.eval(varColor('--accent-fill'));
        t.expect('Heute-Kreis im Kopf folgt dem Akzent', circle === fill, circle + ' vs ' + fill);
        const fab = await t.eval(`getComputedStyle(document.querySelector('.fab')).backgroundColor`);
        t.expect('Plus-Button ist nicht mehr blau (Standard)', !/8, 120, 186/.test(fab), fab);
        t.expect('Schalter "Akzent vom Hintergrundbild" ist markiert', /on/.test(await t.eval(`document.querySelector('#accentBtns [data-a="wall"]').className`)));
        await t.shot('petrol-woche');
        await t.click(t.seg('month'));
        await t.shot('petrol-monat');
        await t.click(t.seg('work'));
      });
      await t.step('Beispiele Violett und Gold', async () => {
        await t.panel('wall', 'Violett');
        a = await acc();
        t.expect('Violett: ' + exp.violet, a.a === exp.violet, JSON.stringify(a));
        await t.shot('violett');
        await t.panel('wall', 'Gold');
        a = await acc();
        t.expect('Gold: ' + exp.gold, a.a === exp.gold, JSON.stringify(a));
        await t.shot('gold');
      });
      await t.step('Detail, Formular und Sheet mit Wandfarbe', async () => {
        await t.click(t.ev('Zahnarzt'));
        await t.click(t.act('detailEdit'));
        await t.shot('formular-gold');
        await t.escape();
        await t.escape();
      });
      await t.step('zurueck auf Blau und Zuruecksetzen', async () => {
        await t.panel('accent', 'Blau');
        a = await acc();
        t.expect('Blau (Standard) wieder aktiv', a.a === exp.blue && a.attr === null, JSON.stringify(a));
        await t.panel('wall', 'Petrol');
        await t.panel('reset');
        a = await acc();
        t.expect('"Zuruecksetzen" stellt Blau wieder her', a.a === exp.blue, JSON.stringify(a));
      });
      await t.step('Transparenz reduzieren', async () => {
        const glass = () => t.eval(`(function(){var s=getComputedStyle(document.querySelector('.seg')),f=getComputedStyle(document.querySelector('.fab'));return {off:document.documentElement.getAttribute('data-glass'),bf:s.backdropFilter||s.webkitBackdropFilter,bg:s.backgroundColor,fbf:f.backdropFilter,fbg:f.backgroundColor}})()`);
        const g0 = await glass();
        t.expect('Standard: Glas mit Unschaerfe', g0.off === null && /blur/.test(g0.bf), JSON.stringify(g0));
        await t.click('#glassChk');
        const g1 = await glass();
        t.expect('Reduziert: kein backdrop-filter, deckende Flaechen, Plus-Button voll deckend', g1.off === 'off' && g1.bf === 'none' && /^rgb\(/.test(g1.bg) && /^rgb\(/.test(g1.fbg), JSON.stringify(g1));
        await t.shot('transparenz-reduziert');
        await t.click(t.act('drawerOpen'));
        await t.wait(400);
        await t.shot('seitenleiste-deckend');
        const mb = await t.eval(`(function(){var m=getComputedStyle(document.querySelector('.drawer'));return m.backdropFilter+'|'+m.backgroundColor})()`);
        t.expect('Seitenleiste ist ebenfalls deckend', /^none\|rgb\(/.test(mb), mb);
        await t.escape();
        await t.click('#glassChk');
        t.expect('Wieder ausgeschaltet: Glas zurueck', /blur/.test((await glass()).bf));
      });
    },
  },
  /* ------------------------------------------------------------ Regression: Scrollbars (Befunde 3, 4, 8) */
  {
    name: 'regress-scrollbars',
    title: 'Befund 3/8: keine Scrollbar im Handy (Zeitachse, Leiste, Listen, Sheets, Dialoge), Spalten fluchten',
    async run(t) {
      const noBars = async (what) => {
        const bad = await t.eval(SCROLLBAR_PROBE);
        t.expect(`${what}: keine Scrollbar belegt Platz, alle Scroll-Container verstecken sie`, bad.length === 0, bad.join(' | '));
      };
      const aligned = async (label) => {
        const res = await t.layout(label);
        t.expect(`${label}: Tageskoepfe, Ganztagsleiste und Spalten fluchten`, res.filter((r) => r.type === 'misaligned').length === 0, JSON.stringify(res.filter((r) => r.type === 'misaligned')));
      };
      await noBars('Arbeitswoche');
      await aligned('arbeitswoche');
      const sc = await t.eval(`(function(){var s=document.querySelector('.wk-scroll');return {sh:s.scrollHeight,ch:s.clientHeight,ow:s.offsetWidth,cw:s.clientWidth}})()`);
      t.expect('Die Zeitachse scrollt weiterhin (Inhalt hoeher als Sichtbereich), ohne Scrollbar-Breite', sc.sh > sc.ch && sc.ow === sc.cw, JSON.stringify(sc));
      await t.click(t.seg('week'));
      await noBars('Woche');
      await aligned('woche');
      await t.step('Tagesansicht', async () => {
        await t.click(t.seg('month'));
        await t.click(await t.mcellOff(0));
        await t.click(await t.mcellOff(0));
        t.expect('Tagesansicht offen (Liste)', (await t.count('.ag-scroll')) === 1);
        await noBars('Tagesansicht');
        await t.escape();
      });
      await openSettings(t);
      await noBars('Einstellungen');
      await t.wheel('#screen .scroll', 400);
      t.expect('Einstellungen scrollen per Mausrad/Touch weiterhin', (await t.eval(`document.querySelector('#screen .scroll').scrollTop`)) > 0 || t.mode === 'touch');
      await t.escape();
      await t.click(t.act('fab'));
      await t.click({ sel: '[data-bind="desc"]' });
      await t.type('Zeile 1');
      for (let i = 2; i <= 6; i++) await t.type('\nZeile ' + i);
      await noBars('Formular mit sechszeiliger Beschreibung');
      await t.shot('formular-sechs-zeilen');
      await t.click(t.act('remAdd'));
      await noBars('Auswahl-Dialog');
      await t.escape();
      await t.escape();
      await t.escape().catch(() => {});
      await t.fresh();
      await t.openCalDrawer();
      await noBars('Seitenleiste');
    },
  },
  /* ------------------------------------------------------------ Regression: Plus-Button (Befund 5) */
  {
    name: 'regress-plus-button',
    title: 'Befund 5: Plus-Button blockiert keine Termine und keine Monatszellen',
    async run(t) {
      const fabRect = () => t.eval(`(function(){var r=document.querySelector('.fab').getBoundingClientRect();return {l:r.left,t:r.top,r:r.right,b:r.bottom}})()`);
      const pad = await t.eval(`(function(){var i=document.querySelector('.wk-inner'),h=parseFloat(getComputedStyle(document.querySelector('.wk')).getPropertyValue('--h'));return i.offsetHeight-24*h})()`);
      t.expect('Zeitachse laesst unten Platz (>= 144 px: Navigationsleiste, Plus-Button, Rand), Inhalt scrollt daran vorbei', pad >= 144, String(pad));
      await t.step('Termin am Tagesende', async () => {
        await t.centerTime('23:00');
        await t.draftForm(t.slot(4, '22:30'), t.slot(4, '23:20'));
        await t.click({ sel: '[data-bind="title"]' });
        await t.type('Spaetschicht');
        await t.click(t.act('formSave'));
        await t.eval(`(function(){var s=document.querySelector('.wk-scroll');s.scrollTop=s.scrollHeight})()`);
        await t.wait(150);
        const r = await t.eval(`(function(){var e=Array.from(document.querySelectorAll('.ev')).filter(function(x){return x.textContent.indexOf('Spaetschicht')>=0})[0],b=e.getBoundingClientRect();return {l:b.left,t:b.top,r:b.right,b:b.bottom}})()`);
        const f = await fabRect();
        const free = r.r <= f.l || r.l >= f.r || r.b <= f.t || r.t >= f.b;
        t.expect('Der letzte Termin des Tages liegt am Scrollende frei, nicht unter dem Plus-Button', free, JSON.stringify({ r, f }));
        await t.shot('scrollende');
        await t.click(t.ev('Spaetschicht'));
        t.expect('Tippen auf den Termin am Scrollende oeffnet die Detailansicht, nicht das Formular', (await t.screen()) === 'detail', await t.screen());
        await t.escape();
      });
      await t.step('Termine der rechten Spalte antippbar', async () => {
        await t.eval(`document.querySelector('.wk-scroll').scrollTop=0`);
        await t.center('.ev', 'Einkaufen');
        await t.click(t.ev('Einkaufen'));
        t.expect('Einkaufen (rechte Spalte) laesst sich oeffnen', (await t.screen()) === 'detail', await t.screen());
        await t.escape();
      });
      await t.step('Monat', async () => {
        await t.click(t.seg('month'));
        const hit = await t.eval(`(function(){var bad=[];document.querySelectorAll('.mc').forEach(function(c){var b=c.getBoundingClientRect(),ok=false;
          for(var i=1;i<=9&&!ok;i++)for(var j=1;j<=9&&!ok;j++){var h=document.elementFromPoint(b.left+b.width*i/10,b.top+b.height*j/10);if(h&&(h===c||c.contains(h)))ok=true}
          if(!ok)bad.push(c.getAttribute('data-d'))});return {n:document.querySelectorAll('.mc').length,bad:bad}})()`);
        t.expect('Im Monat bleibt jede Tageszelle antippbar (Plus-Button und Tab-Leiste verdecken keine Zelle ganz)', hit.bad.length === 0 && hit.n >= 28, JSON.stringify(hit));
        await t.layout('monat');
      });
    },
  },
  /* ------------------------------------------------------------ Regression: ueberlappende Termine (Befund 6) */
  {
    name: 'regress-ueberlappung',
    title: 'Befund 6/AN-10: ueberlappende Termine stehen nebeneinander, keiner verdeckt einen anderen, jeder bleibt antippbar',
    async run(t) {
      const measure = () => t.eval(`(function(){var out=[];Array.from(document.querySelectorAll('.ev')).filter(function(e){return /Projektbesprechung|Kundentermin|Elternabend/.test(e.textContent)}).forEach(function(e){
        var r=e.getBoundingClientRect(),et=e.querySelector('.et'),h=document.elementFromPoint(r.left+r.width/2,r.top+9);
        out.push({t:et.textContent.trim(),w:Math.round(r.width),l:r.left,r:r.right,t0:r.top,b:r.bottom,titleHit:!!h&&(h===e||e.contains(h)),overflowX:getComputedStyle(et).whiteSpace!=='nowrap'&&et.scrollWidth>et.clientWidth+1})});
        out.forEach(function(a,i){a.covered=out.some(function(b,j){return i!==j&&Math.min(a.r,b.r)-Math.max(a.l,b.l)>1&&Math.min(a.b,b.b)-Math.max(a.t0,b.t0)>1})});return out})()`);
      const check = async (label, minW) => {
        const m = await measure();
        t.expect(`${label}: drei ueberlappende Termine vorhanden`, m.length === 3, JSON.stringify(m));
        t.expect(`${label}: die Termine stehen nebeneinander, keiner verdeckt einen anderen (AN-10)`, m.length === 3 && m.every((x) => !x.covered), JSON.stringify(m));
        t.expect(`${label}: jede Spur ist mindestens ${minW} px breit (antippbar)`, m.length === 3 && m.every((x) => x.w >= minW), JSON.stringify(m));
        t.expect(`${label}: die Titelzeile jedes Termins ist sichtbar und antippbar`, m.length === 3 && m.every((x) => x.titleHit), JSON.stringify(m));
        t.expect(`${label}: kein Titel ragt seitlich heraus`, m.every((x) => !x.overflowX), JSON.stringify(m));
      };
      await check('Arbeitswoche', 14);
      await t.layout('arbeitswoche');
      await t.click(t.seg('week'));
      await check('Woche', 8);
      await t.layout('woche');
      await t.step('Tagesansicht', async () => {
        await t.click(t.seg('month'));
        await t.click(await t.mcellOff(0));
        await t.click(await t.mcellOff(0));
        // day view is a list: the three overlapping events are consecutive rows, never side by side
        const rows = await t.eval(`(function(){var out=[];Array.from(document.querySelectorAll('.ag-row')).filter(function(e){return /Projektbesprechung|Kundentermin|Elternabend/.test(e.textContent)}).forEach(function(e){
          var r=e.getBoundingClientRect(),h=document.elementFromPoint(r.left+r.width/2,r.top+r.height/2);
          out.push({t:e.querySelector('.ag-t').textContent.trim(),l:r.left,r:r.right,t0:r.top,b:r.bottom,hit:!!h&&(h===e||e.contains(h))})});
          out.forEach(function(a,i){a.covered=out.some(function(b,j){return i!==j&&Math.min(a.r,b.r)-Math.max(a.l,b.l)>1&&Math.min(a.b,b.b)-Math.max(a.t0,b.t0)>1})});return out})()`);
        t.expect('Tagesansicht: drei Zeilen vorhanden', rows.length === 3, JSON.stringify(rows));
        t.expect('Tagesansicht: die Zeilen stehen untereinander, keine verdeckt eine andere', rows.length === 3 && rows.every((x) => !x.covered), JSON.stringify(rows));
        t.expect('Tagesansicht: jede Zeile ist in der Mitte antippbar', rows.length === 3 && rows.every((x) => x.hit), JSON.stringify(rows));
        t.expect('Tagesansicht: Reihenfolge nach Beginn (Projektbesprechung, Kundentermin, Elternabend)', rows.map((x) => x.t.split(' ')[0]).join() === 'Projektbesprechung,Kundentermin,Elternabend', rows.map((x) => x.t).join(' | '));
        await t.layout('tag');
      });
      await t.step('Tippen auf jeden der drei Termine oeffnet den richtigen', async () => {
        await t.click(t.act('today'));
        for (const nm of ['Projektbesprechung', 'Kundentermin', 'Elternabend']) {
          // runs inside today's day view: rows instead of grid events
          await t.click(t.agRow(nm));
          t.expect(`Tippen auf "${nm}" oeffnet dessen Detail`, (await t.screen()) === 'detail' && new RegExp(nm).test(await t.text('#screen')), (await t.screen()) + ' ' + (await t.text('#screen')).slice(0, 40));
          await t.escape();
        }
      });
    },
  },
  /* ------------------------------------------------------------ Regression: Overlays bauen sich nicht neu auf (Befund 7) */
  {
    name: 'regress-overlay-stabil',
    title: 'Befund 7: Dialoge, Picker und Sheets bleiben beim Bedienen bestehen (kein Neuaufbau, kein Flackern)',
    async run(t) {
      const mark = (sel) => t.eval(`(function(){var e=document.querySelector(${JSON.stringify(sel)});if(!e)return false;e.__m=1;return true})()`);
      const marked = (sel) => t.eval(`(function(){var e=document.querySelector(${JSON.stringify(sel)});return !!e&&e.__m===1})()`);
      await t.step('Datumspicker', async () => {
        await t.click(t.act('fab'));
        await t.click(pillDate('s'));
        await mark('#overlay .dialog'); await mark('#overlay .scrim');
        await t.click({ sel: '.pkg button', index: 12 });
        t.expect('Datumspicker: Dialog und Abdunklung bleiben nach der Tagesauswahl dieselben Elemente', (await marked('#overlay .dialog')) && (await marked('#overlay .scrim')));
        await t.click({ sel: '.pkm [data-act="pkNav"]', index: 1 });
        t.expect('Datumspicker: auch nach dem Monatswechsel', await marked('#overlay .dialog'));
        const anim = await t.eval(`document.querySelector('#overlay .dialog').getAnimations().filter(function(a){return a.playState==='running'}).length`);
        t.expect('Keine neu startende Einblend-Animation im Dialog', anim === 0, String(anim));
        await t.click(dlgBtn('Abbrechen'));
      });
      await t.step('Uhrzeitpicker', async () => {
        await t.click({ sel: '[data-act="pickTime"][data-a="s"]' });
        await mark('#overlay .dialog');
        await t.click({ sel: '.tg.h button', index: 15 });
        await t.click({ sel: '.tg.m button', index: 3 });
        t.expect('Uhrzeitpicker: Dialog bleibt bestehen', await marked('#overlay .dialog'));
        t.expect('Auswahl wurde uebernommen (15:15)', /15:15/.test(await t.text('.pkhead')), await t.text('.pkhead'));
        await t.click(dlgBtn('Abbrechen'));
        await t.escape();
      });
      await t.step('Seitenleiste', async () => {
        await t.escape();
        await t.openCalDrawer();
        await mark('#overlay .drawer'); await mark('#overlay .scrim');
        await t.click({ sel: '[data-act="calVis"][data-a="f"]' });
        await t.click({ sel: '[data-act="calColor"][data-a="p"]' });
        await t.click({ sel: '[data-act="calSet"][data-a="p"]', index: 3 });
        t.expect('Seitenleiste und Abdunklung bleiben bei Schalter, Farbwahl und Farbe dieselben Elemente (keine erneute Einblendung)', (await marked('#overlay .drawer')) && (await marked('#overlay .scrim')));
        const anim = await t.eval(`document.querySelector('#overlay .drawer').getAnimations().filter(function(a){return a.playState==='running'}).length`);
        t.expect('Keine laufende Animation nach der Bedienung', anim === 0, String(anim));
        await t.escape();
      });
      await t.step('Update-Fortschritt', async () => {
        await t.panel('update');
        await t.click(dlgBtn('Aktualisieren'));
        await t.click(dlgBtn('Einstellung öffnen'));
        await t.wait(250);
        await mark('#overlay .dialog'); await mark('#overlay .dbtns button'); await mark('#overlay .scrim');
        const p0 = await t.text('#updPct');
        await t.wait(900);
        const p1 = await t.text('#updPct');
        t.expect('Fortschritt laeuft weiter', Number(p1) > Number(p0), p0 + ' -> ' + p1);
        t.expect('Dialog, Schaltflaeche und Abdunklung bleiben waehrend des Ladens dieselben Elemente', (await marked('#overlay .dialog')) && (await marked('#overlay .dbtns button')) && (await marked('#overlay .scrim')));
        await t.shot('download');
        await t.click(dlgBtn('Abbrechen'));
        t.expect('Abbrechen schliesst', !(await t.dialog()));
      });
    },
  },
  /* ------------------------------------------------------------ Regression: Heads-up, Touch-Ziele, Dialogtasten, Gefahr-Buttons */
  {
    name: 'regress-heads-up-auto',
    title: 'Befund 19: Heads-up-Benachrichtigung verschwindet nach einigen Sekunden von selbst, wirkt wie eine Android-Systembenachrichtigung',
    async run(t) {
      await t.panel('remind');
      t.expect('Benachrichtigung erscheint', await t.exists('#hun'));
      const st = await t.eval(`(function(){var h=document.getElementById('hun'),c=getComputedStyle(h);return {bf:c.backdropFilter,bg:c.backgroundColor,br:c.borderRadius}})()`);
      t.expect('Benachrichtigung im Stil der Android-Benachrichtigung: Radius 24, deckende Flaeche ohne Unschaerfe', st.br === '24px' && st.bf === 'none' && /^rgb[(]/.test(st.bg), JSON.stringify(st));
      await t.shot('heads-up');
      await t.wait(5000);
      t.expect('Nach 5 s noch sichtbar', await t.exists('#hun'));
      await t.wait(4000);
      t.expect('Nach 9 s von selbst verschwunden', !(await t.exists('#hun')));
    },
  },
  {
    name: 'regress-touchziele',
    title: 'Befund 16: ausreichend grosse Tippziele (Schalter, Farbpunkt, Sync-Hinweis, Schliessen der Benachrichtigung)',
    async run(t) {
      await openSettings(t, 'cal');
      const before = await t.eval(`document.querySelector('[data-act="setKw"]').classList.contains('on')`);
      const r = await t.pt('[data-act="setKw"]');
      const sw = await t.eval(`(function(){var b=document.querySelector('[data-act="setKw"]').getBoundingClientRect();return {w:b.width,h:b.height}})()`);
      await t.clickAt(r.x, r.y - sw.h / 2 - 8);
      const after = await t.eval(`document.querySelector('[data-act="setKw"]').classList.contains('on')`);
      t.expect('Ein Tipp 8 px ueber dem Schalter (Schalter 28 px hoch) schaltet ihn (Tippziel 48 px)', before !== after, `${before} -> ${after}`);
      await t.escape();
      await t.escape();
      await t.click('#offlineChk');
      const h = await t.eval(`document.querySelector('.syncbar').getBoundingClientRect().height`);
      t.expect('Sync-Streifen unter dem Umschalter ist 28 px hoch und ueber die volle Breite antippbar', h >= 28, String(h));
      await t.click({ sel: '.syncbar', oy: 3 });
      t.expect('Tippen am oberen Rand des Hinweises wirkt (Snackbar)', /Offline/.test((await t.snack()) || ''), await t.snack());
      await t.click('#offlineChk');
      await t.panel('remind');
      const cb = await t.eval(`(function(){var b=document.querySelector('#hun button').getBoundingClientRect();return Math.min(b.width,b.height)})()`);
      t.expect('Schliessen-Kreuz der Benachrichtigung mindestens 32 px', cb >= 32, String(cb));
      await t.click('#hun button');
      await t.openCalDrawer();
      await t.wait(400);
      const dot = await t.eval(`(function(){var b=document.querySelector('.cdotb'),r=b.getBoundingClientRect(),x=r.left+r.width/2,y=r.top-8,h=document.elementFromPoint(x,y);return !!h&&(h===b)})()`);
      t.expect('Tippen 8 px ueber dem Farbpunkt trifft den Farbpunkt (Tippziel 48 px)', dot);
    },
  },
  {
    name: 'regress-dialoge',
    title: 'Befund 20 und Gefahr-Aktionen: Dialogtasten, danger-Markierung',
    async run(t) {
      await t.step('Loeschen-Dialog', async () => {
        await t.click(t.ev('Kundentermin'));
        await t.click(t.act('detailDelete'));
        const out = await t.eval(`(function(){var b=document.querySelector('.foot .btn.outline.danger'),c=getComputedStyle(b);return {w:Math.round(b.getBoundingClientRect().width),h:Math.round(b.getBoundingClientRect().height),color:c.color,danger:${varColor('--danger')},r:c.borderRadius}})()`);
        t.expect('Die Dialogrueckfrage erscheint, der Loeschen-Button unten ist breit (48 px, Kapsel) und in Gefahrenrot', (await t.dialog()) !== null && out.h === 48 && out.w > 300 && out.color === out.danger, JSON.stringify(out));
        const d = await t.eval(`(function(){var b=Array.from(document.querySelectorAll('#overlay .dbtns button')).filter(function(x){return x.textContent==='Löschen'})[0];return b?{cls:b.className,c:getComputedStyle(b).color,danger:${varColor('--danger')}}:null})()`);
        t.expect('"Löschen" ist als zerstoerend markiert (Klasse danger, Farbe --danger)', !!d && /danger/.test(d.cls) && d.c === d.danger, JSON.stringify(d));
        await t.click(dlgBtn('Abbrechen'));
        await t.escape();
      });
      await t.step('Konflikt: auf Server geloescht', async () => {
        await t.panel('conflictDel');
        const b = await t.eval(`(function(){var d=document.querySelector('#overlay .dbtns');var bs=Array.from(d.querySelectorAll('button')),dr=d.getBoundingClientRect();
          return {stack:d.classList.contains('stack'),n:bs.length,full:bs.every(function(x){return x.getBoundingClientRect().width>=dr.width-2}),oneLine:bs.every(function(x){return x.getBoundingClientRect().height<=52}),
          x:d.parentElement.getBoundingClientRect().right-dr.right,danger:bs.filter(function(x){return /danger/.test(x.className)}).map(function(x){return x.textContent})}})()`);
        t.expect('Drei Tasten stehen untereinander (Android-Dialog, rechtsbuendig), jede einzeilig', b.n === 3 && b.stack && b.oneLine, JSON.stringify(b));
        t.expect('"Loeschung uebernehmen" ist als zerstoerend markiert', b.danger.join() === 'Löschung übernehmen', JSON.stringify(b));
        await t.shot('konflikt-geloescht');
        await t.click(dlgBtn('Später'));
      });
      await t.step('Abmelden', async () => {
        await openSettings(t);
        await t.click(t.act('acct'));
        await t.click(t.act('logout'));
        const c = await t.eval(`(function(){var b=Array.from(document.querySelectorAll('#overlay .dbtns button')).filter(function(x){return x.textContent==='Abmelden'})[0];return b?b.className:null})()`);
        t.expect('"Abmelden" im Bestaetigungsdialog ist als zerstoerend markiert', !!c && /danger/.test(c), String(c));
        await t.click(dlgBtn('Abbrechen'));
      });
    },
  },
  /* ------------------------------------------------------------ Regression: Serie, Titelzeile */
  {
    name: 'regress-serie-wochentage',
    title: 'Befund 1: Serie "Alle Termine" auf anderen Wochentag verschoben verschiebt die Wochentage der Serie',
    async run(t) {
      const moveTo = async (index, col, hhmm) => {
        await t.longPress(t.ev('Team-Stand-up', { index }));
        const to = await t.slot(col, hhmm);
        const s = await t.sel();
        await t.drag({ x: s.rect.l + s.rect.w / 2, y: s.rect.t + s.rect.h / 2 }, to, { steps: 10 });
        await t.click(await t.slot(0, '20:00'));
        await t.click({ sel: '.dopt', text: 'Alle Termine' });
      };
      await moveTo(1, 3, '08:00');
      const after = await t.evs('Team-Stand-up');
      t.expect('Stand-up jetzt Dienstag und Donnerstag (vorher Mo und Mi)', after.map((x) => x.col).join() === '1,3', JSON.stringify(after));
      await t.centerTime('10:00');
      await t.click(t.ev('Team-Stand-up', { index: 1 }));
      const txt = await t.text('#screen');
      t.expect('Detail nennt "Jede Woche am Dienstag und Donnerstag"', /Jede Woche am Dienstag und Donnerstag/.test(txt), txt.slice(0, 160));
      await t.escape();
      await t.step('naechste Woche ebenfalls', async () => {
        await t.centerTime('10:00');
        await t.swipe('left');
        const nxt = await t.evs('Team-Stand-up');
        t.expect('Auch in der Folgewoche Di und Do', nxt.map((x) => x.col).join() === '1,3', JSON.stringify(nxt));
      });
      await t.step('Serie einen Tag weiter (Montag nach Dienstag)', async () => {
        await t.fresh();
        await moveTo(0, 1, '09:30');
        const e = await t.evs('Team-Stand-up');
        t.expect('Montag nach Dienstag: die ganze Serie wandert um einen Tag (Di und Do)', e.map((x) => x.col).join() === '1,3', JSON.stringify(e));
      });
    },
  },
  {
    name: 'regress-design-review',
    title: 'Design-Review: Material (Leisten, Seitenleiste, Sheets durchscheinend; Dialoge, Menues, Vorschlaege, Heads-up deckend), Fokus, Snackbar, Startbildschirm',
    async run(t) {
      const mat = (sel) => t.eval(`(function(){var e=document.querySelector(${JSON.stringify(sel)});if(!e)return null;var c=getComputedStyle(e);return {bf:c.backdropFilter||c.webkitBackdropFilter,bg:c.backgroundColor}})()`);
      const bar = await mat('.scr.main>.top');
      t.expect('Obere Leiste durchscheinend mit Unschaerfe (--bar)', !!bar && /blur/.test(bar.bf) && /^rgba[(]/.test(bar.bg), JSON.stringify(bar));
      await t.openCalDrawer();
      const dr = await mat('.drawer');
      t.expect('Seitenleiste: gleiches Material wie die Leisten (gleiche Farbe, Unschaerfe)', !!dr && dr.bg === bar.bg && /blur/.test(dr.bf), JSON.stringify([dr, bar]));
      await t.click({ sel: '.bell', index: 1 });
      const sb = await t.eval(`(function(){var s=document.getElementById('snackbar'),d=document.querySelector('.drawer');return {cls:s.className,bottom:getComputedStyle(s).bottom,pad:getComputedStyle(d).paddingBottom}})()`);
      t.expect('Snackbar bei offener Seitenleiste: Klasse lo (16 px unten), Seitenleiste mit 80 px Polster unten', /(^| )lo( |$)/.test(sb.cls) && sb.bottom === '16px' && sb.pad === '80px', JSON.stringify(sb));
      await t.layout('seitenleiste-snackbar');
      await t.click(t.act('drawerImport'));
      const dl = await mat('.dialog');
      t.expect('Dialog deckend (--glass-solid), ohne Unschaerfe', !!dl && dl.bf === 'none' && /^rgb[(]/.test(dl.bg), JSON.stringify(dl));
      await t.click(dlgBtn('Abbrechen'));
      await t.click(t.act('fab'));
      await t.click(t.act('remAdd'));
      await t.wait(450);
      const sh = await mat('.sheet');
      t.expect('Sheet durchscheinend wie die Leisten', !!sh && sh.bg === bar.bg && /blur/.test(sh.bf), JSON.stringify(sh));
      await t.escape();
      await t.click('[data-bind="loc"]');
      const ol = await t.eval(`getComputedStyle(document.querySelector('[data-bind="loc"]')).outlineStyle`);
      t.expect('Fokus im Textfeld: nur der Ring des Feldes, kein zweiter Rahmen (outline none)', ol === 'none', String(ol));
      await t.type('Caf');
      const sg = await mat('.sugg');
      t.expect('Ortsvorschlaege deckend', !!sg && sg.bf === 'none' && /^rgb[(]/.test(sg.bg), JSON.stringify(sg));
      await t.escape();
      await t.escape().catch(() => {});
      await t.panel('homeOpen');
      const hs = await t.eval(`(function(){var d=document.querySelector('.wdg-m .wc i'),m=document.querySelector('.wdg-m .wc i.more'),ap=Array.from(document.querySelectorAll('.hs-apps .ico')),lb=document.querySelector('.hs-apps button:nth-child(2)');
        var r=d?d.getBoundingClientRect():null;return {dot:r?Math.round(r.width)+'x'+Math.round(r.height):null,more:!!m,svg:ap.slice(1).every(function(x){return !!x.querySelector('svg')}),lblShadow:getComputedStyle(lb).textShadow,plus:!!document.querySelector('.wdg-m .wc em')}})()`);
      t.expect('Monatswidget: Punkte 5x5, kein "+", Platzhalter-Apps mit Strichsymbol, Beschriftung ohne Schatten', hs.dot === '5x5' && !hs.plus && hs.svg && hs.lblShadow === 'none', JSON.stringify(hs));
      await t.layout('startbildschirm');
    },
  },
  {
    name: 'regress-titelzeile',
    title: 'Befund 15: Titelzeile mit langem Monatsnamen und KW wird nicht beschnitten',
    now: '2026-09-30T10:20:00',
    async run(t) {
      const probe = () => t.eval(`(function(){var e=document.querySelector('.top .t1'),k=document.querySelector('.top .kw');return {sh:e.scrollHeight,ch:e.clientHeight,sw:e.scrollWidth,cw:e.clientWidth,kwIn:k?(k.getBoundingClientRect().top>=e.getBoundingClientRect().top-0.5&&k.getBoundingClientRect().bottom<=e.getBoundingClientRect().bottom+0.5):true}})()`);
      for (const v of ['work', 'week', 'month']) {
        await t.click(t.seg(v));
        const p = await probe();
        t.expect(`Titelzeile (${v}): Inhalt hoeher/breiter als der Container? nein`, p.sh <= p.ch + 0 && p.sw <= p.cw + 0 && p.kwIn, JSON.stringify(p));
      }
      await t.click(t.seg('week'));
      await t.layout('woche');
    },
  },
];

function pillDate(a) { return { sel: `[data-act="pickDate"][data-a="${a}"]` }; }
