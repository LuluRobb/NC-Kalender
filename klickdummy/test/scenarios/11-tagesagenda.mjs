// Szenarien: Tagesansicht als Liste ("Tagesagenda", .ag): Aufbau, Ganztag/Mehrtag, Bedienung, leerer Tag, lange Liste.
// Teststandard: heute = Mittwoch 09.12.2026 10:20. Heute: Team-Stand-up (vorbei), Projektbesprechung (laeuft), Kundentermin,
// Elternabend vorbereiten, Zahnarzt, Yoga. Fr 11.12.: Wanderwochenende (ganztaegig, 3 Tage), Mittagessen, Einkaufen, Grillfest (Einladung).
// Sa 12.12.: Wanderwochenende (mittlerer Tag) und Fussballturnier (Kalender "Verein", nur lesbar). Fr 18.12. ist leer.
const dlgBtn = (text) => ({ sel: '#overlay .dbtns button', text });
const SC = '.ag-scroll';

/** Open the day view of today + off days through the month (select, then tap again). */
async function openDay(t, off) {
  await t.click(t.seg('month'));
  await t.click(await t.mcellOff(off));
  await t.click(await t.mcellOff(off));
}

/** In-page expression: all rows of the day list with the data the checks need. */
const ROWS = `(function(){
  function col(v,host){var i=document.createElement('i');i.style.color=v;host.appendChild(i);var c=getComputedStyle(i).color;i.remove();return c}
  return Array.from(document.querySelectorAll('.ag-row')).map(function(r){
    var bar=r.querySelector('.ag-bar'),tm=r.querySelector('.ag-time'),b=tm.querySelector('b'),sp=tm.querySelector('span'),t=r.querySelector('.ag-t'),s=r.querySelector('.ag-s');
    return {title:t.textContent.trim(),sub:s?s.textContent.trim():'',b:b?b.textContent.trim():'',e:sp?sp.textContent.trim():'',ad:tm.classList.contains('ad'),txt:tm.textContent.trim(),
      ab:r.getAttribute('data-ab')==='1',past:r.classList.contains('past'),ro:r.classList.contains('ro'),barBg:getComputedStyle(bar).backgroundColor,barW:Math.round(bar.getBoundingClientRect().width),
      cal:col('var(--c)',r),rowBg:getComputedStyle(r).backgroundColor,hasKey:!!r.getAttribute('data-key')&&!!r.getAttribute('data-start')&&!!r.getAttribute('data-end')}})})()`;

/** In-page expression: marker state; rows are located by title part (a, b = rows above and below the marker). */
const nowProbe = (above, below) => `(function(){
  var n=document.getElementById('agnow');if(!n)return null;var nb=n.getBoundingClientRect(),cols=[];
  [n].concat(Array.from(n.querySelectorAll('*'))).forEach(function(e){var own=Array.from(e.childNodes).some(function(c){return c.nodeType===3&&c.nodeValue.trim()});if(own)cols.push(getComputedStyle(e).color)});
  function row(nm){var e=Array.from(document.querySelectorAll('.ag-row')).filter(function(x){return x.textContent.indexOf(nm)>=0})[0];return e?e.getBoundingClientRect():null}
  var a=${JSON.stringify(above)}?row(${JSON.stringify(above)}):null,b=${JSON.stringify(below)}?row(${JSON.stringify(below)}):null;
  var i=document.createElement('i');i.style.color='var(--now)';document.body.appendChild(i);var now=getComputedStyle(i).color;i.remove();
  return {n:document.querySelectorAll('#agnow').length,txt:n.textContent.trim(),cols:cols,now:now,after:a?a.bottom<=nb.top+1:null,before:b?nb.bottom<=b.top+1:null}})()`;

/** Scroll state of the list. */
const scrollState = (t) => t.eval(`(function(){var s=document.querySelector('${SC}');return s?{top:s.scrollTop,max:s.scrollHeight-s.clientHeight,ch:s.clientHeight}:null})()`);

/** Tap a fully visible row by coordinates (no automatic scrolling): which = 'last' | 'mid'. Returns the title. */
async function tapVisibleRow(t, which) {
  const p = await t.eval(`(function(){var s=document.querySelector('${SC}'),sr=s.getBoundingClientRect(),tb=document.getElementById('tabs'),bot=Math.min(sr.bottom,tb&&tb.className==='on'?tb.getBoundingClientRect().top:sr.bottom);
    var rows=Array.from(document.querySelectorAll('.ag-row')).filter(function(r){var q=r.getBoundingClientRect();return q.top>=sr.top+2&&q.bottom<=bot-2});
    if(!rows.length)return null;var r=rows[${which === 'last' ? 'rows.length-1' : 'Math.floor(rows.length/2)'}],q=r.getBoundingClientRect();
    return {x:q.left+80,y:q.top+q.height/2,title:r.querySelector('.ag-t').textContent.trim()}})()`);
  if (!p) throw new Error('keine vollstaendig sichtbare Zeile');
  await t.click({ x: p.x, y: p.y });
  return p.title;
}

/** Make sure the list scrolls: add events for the shown day through the plus button (at most 12). */
async function ensureScrollable(t) {
  for (let i = 0; i < 12; i++) {
    const st = await scrollState(t);
    if (st && st.max > 60) return true;
    await t.click(t.act('fab'));
    await t.click({ sel: '[data-bind="title"]' });
    await t.type('Fuellzeile ' + i);
    await t.click(t.act('formSave'));
  }
  const st = await scrollState(t);
  return !!st && st.max > 60;
}

export const scenarios = [
  {
    name: 'tagesagenda-aufbau',
    title: 'Tagesansicht von heute: Liste ohne Zeitachse, Reihenfolge, Zeitspalte, Farbbalken, Jetzt-Marke, Abstand unten',
    async run(t) {
      await openDay(t, 0);
      t.expect('Liste statt Zeitachse: .ag da, kein .wk, .col, .hl-lab', (await t.count('.ag')) === 1 && (await t.count('.ag-head')) === 1 && (await t.count('.ag-scroll')) === 1 && (await t.count('.wk')) === 0 && (await t.count('.col')) === 0 && (await t.count('.hl-lab')) === 0 && (await t.view()) === null);
      const titles = await t.agTitles();
      const want = ['Team-Stand-up', 'Projektbesprechung', 'Kundentermin', 'Elternabend', 'Zahnarzt', 'Yoga'];
      t.expect('Reihenfolge nach Beginn: Stand-up, Projektbesprechung, Kundentermin, Elternabend, Zahnarzt, Yoga', titles.length === want.length && want.every((w, i) => titles[i].startsWith(w)), titles.join(' | '));
      const rows = await t.eval(ROWS);
      const hm = (x) => String(x).replace('.', ':').padStart(5, '0');
      const times = ['09:30-10:00', '10:00-11:30', '10:30-12:00', '11:00-12:00', '12:00-13:00', '18:30-19:30'];
      t.expect('Zeitspalte: Beginn ueber Ende (b / span)', rows.length === 6 && rows.every((r, i) => !r.ad && hm(r.b) + '-' + hm(r.e) === times[i]), JSON.stringify(rows.map((r) => r.b + '-' + r.e)));
      t.expect('Keine Zeile heute gehoert zur ersten Gruppe (data-ab), kein Trenner', rows.every((r) => !r.ab) && !(await t.exists('.ag-sep')));
      t.expect('Alle Zeilen tragen data-key, data-start und data-end', rows.length === 6 && rows.every((r) => r.hasKey));
      t.expect('Farbbalken 4 px breit, Hintergrund = Kalenderfarbe (--c)', rows.length === 6 && rows.every((r) => r.barW === 4 && r.barBg === r.cal), JSON.stringify(rows.map((r) => [r.barW, r.barBg, r.cal])));
      t.expect('Neutrale Zeilen: keine Kalenderfarbe als Hintergrund der Zeile', rows.length === 6 && rows.every((r) => r.rowBg !== r.cal), JSON.stringify(rows.map((r) => [r.rowBg, r.cal])));
      const byT = (p) => rows.find((r) => r.title.startsWith(p));
      t.expect('Stand-up ist vergangen (past), Projektbesprechung (laeuft) und Zahnarzt nicht', !!byT('Team-Stand-up') && byT('Team-Stand-up').past && !byT('Projektbesprechung').past && !byT('Zahnarzt').past, JSON.stringify(rows.map((r) => [r.title, r.past])));
      t.expect('Keine Zeile ist nur lesbar (ro) heute', rows.every((r) => !r.ro));
      const now = await t.eval(nowProbe('Projektbesprechung', 'Kundentermin'));
      t.expect('Jetzt-Marke #agnow genau einmal, zeigt 10:20 in der Farbe --now', !!now && now.n === 1 && hm(now.txt.slice(0, 5)) === '10:20' && now.cols.indexOf(now.now) >= 0, JSON.stringify(now));
      t.expect('Jetzt-Marke steht zwischen Projektbesprechung (laeuft, bleibt darueber) und Kundentermin', !!now && now.after === true && now.before === true, JSON.stringify(now));
      const mk = await t.eval(`(function(){var n=document.getElementById('agnow'),a=document.querySelector('.ag-row.past');return {cls:n.className,pastAbove:a?a.getBoundingClientRect().bottom<=n.getBoundingClientRect().top:null}})()`);
      t.expect('Das vergangene Stand-up steht ueber der Jetzt-Marke', !!mk && mk.pastAbove === true, JSON.stringify(mk));
      const pad = await t.eval(`parseFloat(getComputedStyle(document.querySelector('${SC}')).paddingBottom)`);
      t.expect('Abstand unten mindestens 160 px (Plus-Button und Navigationsleiste)', pad >= 160, String(pad));
      const sb = await t.eval(`(function(){var s=document.querySelector('${SC}'),c=getComputedStyle(s);return {w:s.offsetWidth-s.clientWidth,sbw:c.scrollbarWidth}})()`);
      t.expect('Keine Scrollbar belegt Platz, Scrollbar versteckt', sb.w === 0 && sb.sbw === 'none', JSON.stringify(sb));
      const head = await t.eval(`(function(){var h=document.querySelector('.ag-head');return {td:h.classList.contains('td'),txt:h.textContent.replace(/\\s+/g,' ').trim()}})()`);
      t.expect('Kopf von heute (Klasse td): Mittwoch, 9. Dezember', head.td && /Mittwoch/.test(head.txt) && /9\. Dezember/.test(head.txt), JSON.stringify(head));
      await t.layout('tagesagenda');
    },
  },
  {
    name: 'tagesagenda-ganztag',
    title: 'Tagesansicht: Ganztag und Mehrtag zuerst, Trenner, Zeitspalte bei Mehrtag mit Uhrzeit, nur lesbare Termine',
    async run(t) {
      await t.step('Freitag 11.12.: Ganztag zuerst, dann Trenner, dann Termine mit Uhrzeit', async () => {
        await openDay(t, 2);
        const rows = await t.eval(ROWS);
        const titles = rows.map((r) => r.title);
        const want = ['Wanderwochenende', 'Mittagessen', 'Einkaufen', 'Grillfest'];
        t.expect('Reihenfolge: Wanderwochenende, Mittagessen, Einkaufen, Grillfest', rows.length === 4 && want.every((w, i) => titles[i].startsWith(w)), titles.join(' | '));
        t.expect('Die erste Zeile hat "Ganztägig" in der Zeitspalte (.ag-time.ad), die anderen Uhrzeiten', rows.length === 4 && rows[0].ad && rows[0].txt === 'Ganztägig' && rows.slice(1).every((r) => !r.ad && /\d/.test(r.b)), JSON.stringify(rows.map((r) => r.txt)));
        t.expect('Unterzeile des Mehrtagestermins: Datumsspanne, dann " · Harzer Hexenstieg"', rows.length === 4 && /Dez/.test(rows[0].sub) && / - /.test(rows[0].sub) && / · Harzer Hexenstieg$/.test(rows[0].sub), rows[0] && rows[0].sub);
        t.expect('Nur die Ganztag-Zeile ist data-ab="1" (erste Gruppe), Zeilen mit Uhrzeit nicht', rows.length === 4 && rows[0].ab && rows.slice(1).every((r) => !r.ab), JSON.stringify(rows.map((r) => r.ab)));
        t.expect('Unterzeile mit Ort: Mittagessen "Café Sonnenschein"', rows.length === 4 && /Café Sonnenschein/.test(rows[1].sub), rows[1] && rows[1].sub);
        const sep = await t.eval(`(function(){var s=document.querySelectorAll('.ag-sep'),r=document.querySelectorAll('.ag-row');if(s.length!==1||r.length<2)return {n:s.length};var q=s[0].getBoundingClientRect();return {n:1,ok:r[0].getBoundingClientRect().bottom<=q.top+1&&q.bottom<=r[1].getBoundingClientRect().top+1}})()`);
        t.expect('Genau ein Trenner (.ag-sep) zwischen Ganztag-Gruppe und Terminen mit Uhrzeit', sep.n === 1 && sep.ok === true, JSON.stringify(sep));
        t.expect('Keine Jetzt-Marke an einem anderen Tag', !(await t.exists('#agnow')));
        await t.layout('tagesagenda-ganztag');
      });
      await t.step('Einladung (Grillfest) oeffnet Detail', async () => {
        await t.click(t.agRow('Grillfest'));
        t.expect('Tippen auf die Einladung oeffnet die Detailansicht', (await t.screen()) === 'detail' && /Grillfest/.test(await t.text('#screen')), await t.screen());
        await t.escape();
        t.expect('Esc: zurueck in der Tagesliste', (await t.screen()) === 'main' && (await t.count('.ag')) === 1, await t.screen());
      });
      await t.step('Samstag 12.12.: mittlerer Tag "Ganztägig", nur lesbarer Termin hat ro', async () => {
        await t.swipe('left');
        t.expect('Samstag 12. Dezember', /12\. Dezember/.test(await t.text('.ag-head .dt')), await t.text('.ag-head .dt'));
        const rows = await t.eval(ROWS);
        const w = rows.find((r) => r.title.startsWith('Wanderwochenende')), f = rows.find((r) => r.title.startsWith('Fußballturnier'));
        t.expect('Mehrtagestermin am mittleren Tag: "Ganztägig"', !!w && w.ad && w.txt === 'Ganztägig', JSON.stringify(w));
        t.expect('Termin des Kalenders "Verein" (nur lesbar) hat die Klasse ro, Wanderwochenende nicht', !!f && f.ro && !!w && !w.ro, JSON.stringify(rows.map((r) => [r.title, r.ro])));
        await t.layout('tagesagenda-nur-lesbar');
        await t.click(t.agRow('Fußballturnier'));
        t.expect('Tippen auf den nur lesbaren Termin oeffnet das Detail', (await t.screen()) === 'detail' && /Fußballturnier/.test(await t.text('#screen')), await t.screen());
        await t.escape();
      });
      await t.step('Optional: Termin ueber Nacht mit Uhrzeiten (Beginn / Ende)', async () => {
        await t.swipe('right');
        t.expect('Zurueck auf Freitag 11. Dezember', /11\. Dezember/.test(await t.text('.ag-head .dt')), await t.text('.ag-head .dt'));
        await t.click(t.act('fab'));
        await t.click({ sel: '[data-bind="title"]' });
        await t.type('Nachtzug');
        await t.click({ sel: '[data-act="pickDate"][data-a="e"]' });
        await t.click({ sel: `[data-act="pkDay"][data-a="${await t.ms(await t.ymd(3))}"]` });
        await t.click(dlgBtn('OK'));
        await t.click(t.act('formSave'));
        t.expect('Nach dem Speichern: Tagesliste von Freitag', (await t.screen()) === 'main' && (await t.count('.ag')) === 1, await t.screen());
        let rows = await t.eval(ROWS);
        let n = rows.find((r) => r.title.startsWith('Nachtzug'));
        t.expect('Erster Tag: Beginn-Uhrzeit ueber "Beginn", Zeile steht in der Gruppe vor dem Trenner', !!n && !n.ad && /\d/.test(n.b) && n.e === 'Beginn' && n.ab && rows.indexOf(n) < 2, JSON.stringify(n));
        await t.swipe('left');
        rows = await t.eval(ROWS);
        n = rows.find((r) => r.title.startsWith('Nachtzug'));
        t.expect('Letzter Tag (Samstag): Ende-Uhrzeit ueber "Ende"', !!n && !n.ad && /\d/.test(n.b) && n.e === 'Ende', JSON.stringify(n));
        await t.layout('tagesagenda-ueber-nacht');
      });
    },
  },
  {
    name: 'tagesagenda-bedienung',
    title: 'Tagesansicht: Tippen, Plus-Button, Wischen, langer Druck, Zoom ohne Wirkung, Heute, Zurueck, Woche, Ziehen',
    async run(t) {
      await t.step('Plus-Button: Formular fuer den angezeigten Tag, danach neue Zeile', async () => {
        await openDay(t, 2);
        await t.click(t.act('fab'));
        t.expect('Formular offen', (await t.screen()) === 'form', await t.screen());
        const p = await t.texts('.frow .pill');
        t.expect('Datum: Freitag 11. Dez., Beginn und Ende gefuellt (naechste volle Stunde)', /11\. Dez/.test(p[0] || '') && /^\d/.test(p[1] || '') && p.length >= 4, p.join(' | '));
        await t.shot('plus-formular');
        await t.click({ sel: '[data-bind="title"]' });
        await t.type('Plus-Test');
        await t.click(t.act('formSave'));
        t.expect('Nach dem Speichern: Tagesliste (main, .ag) zeigt die neue Zeile', (await t.screen()) === 'main' && (await t.count('.ag')) === 1 && (await t.agTitles()).some((x) => x.startsWith('Plus-Test')), (await t.agTitles()).join(' | '));
      });
      await t.step('Wischen ab einer Zeile wechselt den Tag, Liste steht oben', async () => {
        await t.swipe('left', { target: t.agRow('Mittagessen') });
        t.expect('Wischen links ab einer Zeile: Samstag, 12. Dezember, Detail nicht geoeffnet', (await t.screen()) === 'main' && /12\. Dezember/.test(await t.text('.ag-head .dt')), (await t.screen()) + ' ' + (await t.text('.ag-head .dt')));
        t.expect('Liste des Nachbartags steht in Ausgangsposition (scrollTop 0)', (await scrollState(t)).top === 0);
        await t.swipe('right');
        await t.swipe('right', { target: t.agRow('Mittagessen') });
        t.expect('Zweimal rechts: Donnerstag, 10. Dezember', /10\. Dezember/.test(await t.text('.ag-head .dt')), await t.text('.ag-head .dt'));
        await t.swipe('left');
      });
      await t.step('Langer Druck auf Zeile und freie Flaeche tut nichts', async () => {
        const s0 = await t.snack();
        await t.longPress(t.agRow('Mittagessen'));
        t.expect('Langer Druck auf eine Zeile: Hauptansicht, keine Auswahl (.sel), kein Detail, keine neue Meldung', (await t.screen()) === 'main' && (await t.count('.sel')) === 0 && (await t.count('.ag')) === 1 && ((await t.snack()) === null || (await t.snack()) === s0), (await t.screen()) + ' ' + (await t.snack()));
        const pt = await t.eval(`(function(){var s=document.querySelector('${SC}'),sr=s.getBoundingClientRect(),tb=document.getElementById('tabs'),bot=Math.min(sr.bottom,tb&&tb.className==='on'?tb.getBoundingClientRect().top:sr.bottom),rows=document.querySelectorAll('.ag-row'),l=rows[rows.length-1].getBoundingClientRect();
          return {x:sr.left+sr.width*0.3,y:Math.min(l.bottom+30,bot-12)}})()`);
        await t.longPress(pt);
        t.expect('Langer Druck auf freie Flaeche: nichts passiert', (await t.screen()) === 'main' && (await t.count('.sel')) === 0 && (await t.count('.ag')) === 1 && ((await t.snack()) === null || (await t.snack()) === s0), (await t.screen()) + ' ' + (await t.snack()));
      });
      await t.step('Zoom (Strg+Rad bzw. Pinch) hat keine Wirkung', async () => {
        const before = { titles: (await t.agTitles()).join('|'), st: await scrollState(t), rows: await t.eval(`document.querySelector('.ag-row').getBoundingClientRect().height`) };
        await t.zoom('in', SC);
        await t.zoom('out', SC);
        const after = { titles: (await t.agTitles()).join('|'), st: await scrollState(t), rows: await t.eval(`document.querySelector('.ag-row').getBoundingClientRect().height`) };
        t.expect('Nach Zoom: gleiche Liste, gleiche Zeilenhoehe, gleiche Ansicht, kein Fehler', (await t.screen()) === 'main' && (await t.count('.ag')) === 1 && before.titles === after.titles && before.rows === after.rows && before.st.top === after.st.top, JSON.stringify({ before, after }));
      });
      await t.step('"Heute": von einem anderen Tag zu heute, an heute zur Jetzt-Marke', async () => {
        await t.click(t.act('today'));
        const h = await t.eval(`(function(){var e=document.querySelector('.ag-head');return {td:e.classList.contains('td'),txt:e.textContent}})()`);
        t.expect('Heute: Kopf von heute (9. Dezember), Jetzt-Marke da', h.td && /9\. Dezember/.test(h.txt) && (await t.exists('#agnow')), JSON.stringify(h));
        await t.eval(`(function(){var s=document.querySelector('${SC}');s.scrollTop=s.scrollHeight})()`);
        await t.wait(150);
        await t.click(t.act('today'));
        await t.wait(450);
        const m = await t.eval(`(function(){var s=document.querySelector('${SC}').getBoundingClientRect(),n=document.getElementById('agnow').getBoundingClientRect();return {top:n.top-s.top,bottom:s.bottom-n.bottom}})()`);
        t.expect('"Heute" auf heute: die Jetzt-Marke ist im sichtbaren Bereich der Liste', m.top >= -1 && m.bottom >= -1, JSON.stringify(m));
      });
      await t.step('Segment "Woche" aus der Tagesansicht: Zeitachse bei der aktuellen Uhrzeit', async () => {
        await t.click(t.seg('week'));
        t.expect('Woche (Zeitachse .wk), keine Tagesliste', (await t.view()) === 'week' && (await t.count('.wk')) === 1 && (await t.count('.ag')) === 0);
        const v = await t.eval(`(function(){var s=document.querySelector('.wk-scroll').getBoundingClientRect(),n=document.getElementById('nowline');if(!n)return null;var r=n.getBoundingClientRect();return {top:r.top-s.top,bottom:s.bottom-r.top}})()`);
        t.expect('Jetzt-Linie liegt im sichtbaren Bereich (Zeitachse zur aktuellen Uhrzeit gescrollt)', !!v && v.top >= 0 && v.bottom >= 0, JSON.stringify(v));
        await t.shot('woche-aus-tag');
      });
      await t.step('Zurueck: Pfeil, Esc und Navigationstaste fuehren in den Monat mit dem Tag', async () => {
        const sel = () => t.eval(`(function(){var s=document.querySelectorAll('.mc.sel');return s.length===1?+s[0].getAttribute('data-d'):null})()`);
        await openDay(t, 0);
        await t.click('.ag-head .dback');
        t.expect('Pfeil: Monat, heute (9.12.) ausgewaehlt', (await t.view()) === 'month' && (await sel()) === (await t.ms(await t.ymd(0))), (await t.view()) + ' ' + (await sel()));
        await t.click(await t.mcellOff(0));
        t.expect('Erneutes Tippen auf den ausgewaehlten Tag mit Terminen oeffnet die Liste', (await t.count('.ag')) === 1);
        await t.escape();
        t.expect('Esc: Monat, heute ausgewaehlt', (await t.view()) === 'month' && (await sel()) === (await t.ms(await t.ymd(0))), (await t.view()) + ' ' + (await sel()));
        await t.click(await t.mcellOff(0));
        await t.swipe('left');
        await t.click('#nav [data-act="back"]');
        t.expect('Navigationstaste unten links: Monat mit dem angezeigten Tag (10.12.)', (await t.view()) === 'month' && (await sel()) === (await t.ms(await t.ymd(1))), (await t.view()) + ' ' + (await sel()));
      });
      await t.step('Tippen auf eine Zeile oeffnet Detail, Esc behaelt die Scrollposition', async () => {
        await openDay(t, 2);
        const ok = await ensureScrollable(t);
        t.info('Tagesliste Freitag scrollt (nach Auffuellen): ' + ok + ' ' + JSON.stringify(await scrollState(t)));
        const st = await scrollState(t);
        await t.eval(`(function(){var s=document.querySelector('${SC}');s.scrollTop=Math.round(s.scrollHeight-s.clientHeight)/2})()`);
        await t.wait(200);
        const st0 = (await scrollState(t)).top;
        const title = await tapVisibleRow(t, 'mid');
        t.expect('Tippen auf eine Zeile oeffnet die Detailansicht', (await t.screen()) === 'detail' && (await t.text('#screen')).includes(title.slice(0, 12)), (await t.screen()) + ' ' + title);
        await t.escape();
        const st1 = (await scrollState(t)).top;
        t.expect('Esc: zurueck in die Liste, Scrollposition bleibt erhalten', (await t.screen()) === 'main' && (await t.count('.ag')) === 1 && Math.abs(st1 - st0) <= 1 && (st.max <= 60 || st0 > 0), `${st0} -> ${st1}`);
      });
      await t.step('Ziehen scrollt die Liste (Maus: mit gedrueckter Taste, Touch: nicht die Seite)', async () => {
        await t.eval(`document.querySelector('${SC}').scrollTop=0`);
        await t.wait(100);
        const y0 = await t.eval('window.scrollY');
        const ph0 = await t.eval('Math.round(document.getElementById("phone").getBoundingClientRect().top)');
        const st0 = (await scrollState(t)).top;
        await t.drag({ sel: SC, fx: 0.4, fy: 0.8 }, { sel: SC, fx: 0.4, fy: 0.3 }, { steps: 12, stepMs: 20 });
        const st1 = (await scrollState(t)).top;
        const y1 = await t.eval('window.scrollY');
        const ph = await t.eval('Math.round(document.getElementById("phone").getBoundingClientRect().top)');
        t.expect(t.mode === 'mouse' ? 'Maus ziehen (Taste gehalten) scrollt die Liste senkrecht' : 'Touch-Ziehen scrollt die Liste', st1 > st0 + 20, `${st0} -> ${st1}`);
        t.expect('Die Seite selbst scrollt nicht, das Handy bleibt an seinem Platz', y1 === y0 && y0 === 0 && ph === ph0, `scrollY ${y0} -> ${y1}, phone top ${ph0} -> ${ph}`);
        t.expect('Nach dem Ziehen: Hauptansicht, kein Detail geoeffnet', (await t.screen()) === 'main' && (await t.count('.ag')) === 1);
        await t.shot('nach-ziehen');
      });
    },
  },
  {
    name: 'tagesagenda-leer',
    title: 'Leerer Tag: Hinweistext, Plus-Button, Layout',
    async run(t) {
      await openDay(t, 0);
      let found = false;
      for (let i = 0; i < 14 && !found; i++) {
        await t.swipe('left');
        found = await t.exists('.ag-empty');
      }
      t.expect('Nach hoechstens 14 Wischern erscheint ein leerer Tag (.ag-empty)', found, await t.text('.ag-head'));
      if (!found) return;
      t.expect('Text "Keine Termine an diesem Tag."', (await t.text('.ag-empty')) === 'Keine Termine an diesem Tag.', await t.text('.ag-empty'));
      t.expect('Leere Liste: keine Zeilen, keine Jetzt-Marke, Klasse empty-t', (await t.count('.ag-row')) === 0 && !(await t.exists('#agnow')) && (await t.exists('.empty-t.ag-empty')));
      await t.layout('tagesagenda-leer');
      await t.step('Plus-Button am leeren Tag', async () => {
        const day = (await t.text('.ag-head .dt')) || '';
        await t.click(t.act('fab'));
        t.expect('Formular offen', (await t.screen()) === 'form', await t.screen());
        const p = await t.texts('.frow .pill');
        const dn = (day.match(/^\d+/) || [''])[0];
        t.expect('Das Formular steht auf dem angezeigten leeren Tag (' + day + ')', !!dn && new RegExp('(^|\\s)' + dn + '\\. Dez').test(p[0] || ''), p.join(' | ') + ' / ' + day);
        await t.layout('formular-leerer-tag');
        await t.escape();
        t.expect('Esc: zurueck am leeren Tag', (await t.screen()) === 'main' && (await t.exists('.ag-empty')), await t.screen());
      });
    },
  },
  {
    name: 'tagesagenda-lang',
    title: 'Lange Liste: Liste scrollt, Kopf bleibt, letzte Zeile frei ueber dem Plus-Button',
    async run(t) {
      await t.click(t.seg('month'));
      for (let i = 0; i < 7; i++) {
        await t.step('Termin ' + i, async () => {
          await t.longPress(await t.mcellOff(20));
          await t.click({ sel: '.title-in' });
          await t.type('Langliste ' + i);
          await t.click(t.act('formSave'));
        });
      }
      await t.click(await t.mcellOff(20));
      await t.click(await t.mcellOff(20));
      t.expect('Tagesansicht mit 7 Zeilen', (await t.count('.ag')) === 1 && (await t.count('.ag-row')) === 7, await t.count('.ag-row'));
      const ok = await ensureScrollable(t);
      const n = await t.count('.ag-row');
      t.info('Zeilen: ' + n + ', Liste scrollt: ' + ok + ' ' + JSON.stringify(await scrollState(t)));
      t.expect('Die Liste scrollt (Inhalt hoeher als der Sichtbereich)', ok, JSON.stringify(await scrollState(t)));
      await t.shot('tagesagenda-lang-oben');
      const headTop = await t.eval(`Math.round(document.querySelector('.ag-head').getBoundingClientRect().top)`);
      await t.eval(`(function(){var s=document.querySelector('${SC}');s.scrollTop=s.scrollHeight})()`);
      await t.wait(200);
      const h2 = await t.eval(`(function(){var h=document.querySelector('.ag-head').getBoundingClientRect(),s=document.querySelector('${SC}'),sr=s.getBoundingClientRect(),rows=document.querySelectorAll('.ag-row'),l=rows[rows.length-1].getBoundingClientRect(),f=document.querySelector('.fab').getBoundingClientRect(),tb=document.getElementById('tabs');
        return {top:Math.round(h.top),bottom:Math.round(h.bottom),srTop:Math.round(sr.top),st:s.scrollTop,lastBottom:Math.round(l.bottom),lastTop:Math.round(l.top),fabTop:Math.round(f.top),
          free:l.right<=f.left||l.left>=f.right||l.bottom<=f.top||l.top>=f.bottom,above:l.bottom<=f.top-8}})()`);
      t.expect('Kopf bleibt beim Scrollen stehen (gleiche Position, ueber der Liste)', h2.st > 0 && h2.top === headTop && h2.bottom <= h2.srTop + 1, JSON.stringify({ headTop, h2 }));
      t.expect('Die letzte Zeile liegt am Scrollende frei ueber dem Plus-Button', h2.free && h2.above, JSON.stringify(h2));
      const lay = await t.layout('tagesagenda-lang-unten');
      t.expect('Layout-Pruefung: kein "covered-by-fab" in der Tagesliste', lay.filter((r) => r.type === 'covered-by-fab').length === 0, JSON.stringify(lay.filter((r) => r.type === 'covered-by-fab')));
      await t.step('letzte Zeile antippen und zurueck', async () => {
        const st0 = (await scrollState(t)).top;
        const title = await tapVisibleRow(t, 'last');
        t.expect('Tippen auf die letzte Zeile oeffnet deren Detail, nicht das Formular', (await t.screen()) === 'detail' && (await t.text('#screen')).includes(title.slice(0, 10)), (await t.screen()) + ' ' + title);
        await t.escape();
        const st1 = (await scrollState(t)).top;
        t.expect('Esc: Scrollposition der Liste bleibt erhalten', (await t.screen()) === 'main' && Math.abs(st1 - st0) <= 1, `${st0} -> ${st1}`);
      });
    },
  },
];
