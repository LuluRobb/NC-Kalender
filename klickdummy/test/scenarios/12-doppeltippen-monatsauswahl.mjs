// Szenarien: Doppeltippen (Doppelklick) in Arbeitswoche und Woche legt einen Termin an der Stelle an; Auswahl eines Tages im Monat.
// Teststandard: heute = Mittwoch 09.12.2026 10:20. Donnerstag 10.12. ist in der Zeitachse frei (Spaltenindex 3 in Arbeitswoche und Woche).
// Formular: .frow .pill = [Startdatum, Startzeit, Enddatum, Endzeit].

/** Form state: screen, date and time pills. */
async function formInfo(t) {
  const p = await t.texts('.frow .pill');
  return { screen: await t.screen(), p, txt: p.join(' | ') };
}

/** Get out of any form / detail back to the main view (at most 3 Esc), returns the screen. */
async function backToMain(t) {
  for (let i = 0; i < 3 && (await t.screen()) !== 'main'; i++) await t.escape();
  return t.screen();
}

/** In-page expression: everything about the selected month cell and a plain reference cell. */
const cellProbe = (sel, refSel) => `(function(){
  function tok(prop,v){var i=document.createElement('i');i.style[prop]=v;document.body.appendChild(i);var c=getComputedStyle(i)[prop];i.remove();return c}
  function box(c){var s=getComputedStyle(c);return {shadow:s.boxShadow,outline:s.outlineStyle+' '+s.outlineWidth,bw:[s.borderTopWidth,s.borderLeftWidth,s.borderRightWidth,s.borderBottomWidth].join(),bc:[s.borderTopColor,s.borderLeftColor].join(),bg:s.backgroundColor,z:s.zIndex,cursor:s.cursor,bgImg:s.backgroundImage}}
  function px(css){var cv=document.createElement('canvas');cv.width=cv.height=1;var x=cv.getContext('2d',{willReadFrequently:true});x.fillStyle=css;x.fillRect(0,0,1,1);var d=x.getImageData(0,0,1,1).data;return [d[0],d[1],d[2]]}
  function over(fg,bgc){var cv=document.createElement('canvas');cv.width=cv.height=1;var x=cv.getContext('2d',{willReadFrequently:true});x.fillStyle=bgc;x.fillRect(0,0,1,1);x.fillStyle=fg;x.fillRect(0,0,1,1);var d=x.getImageData(0,0,1,1).data;return [d[0],d[1],d[2]]}
  function lum(a){a=a.map(function(v){v/=255;return v<=0.03928?v/12.92:Math.pow((v+0.055)/1.055,2.4)});return 0.2126*a[0]+0.7152*a[1]+0.0722*a[2]}
  function backdrop(e){while(e){var b=getComputedStyle(e).backgroundColor;if(px(b)&&!/rgba?\\(0, 0, 0, 0\\)|transparent/.test(b))return b;e=e.parentElement}return '#fff'}
  function contrast(cell,dn){var s=getComputedStyle(dn),bd=backdrop(cell),circ=over(s.backgroundColor,bd),ink=over(s.color,'rgb('+circ.join(',')+')'),a=lum(circ),b=lum(ink);return Math.round((Math.max(a,b)+0.05)/(Math.min(a,b)+0.05)*100)/100}
  var c=document.querySelector(${JSON.stringify(sel)}),r=${JSON.stringify(refSel)}?document.querySelector(${JSON.stringify(refSel)}):null;
  if(!c)return null;
  var d=c.querySelector('.dn'),ds=getComputedStyle(d),cr=c.getBoundingClientRect(),dr=d.getBoundingClientRect();
  return {cls:c.className,cell:box(c),ref:r?box(r):null,dnBg:ds.backgroundColor,dnColor:ds.color,dnFw:ds.fontWeight,contrast:contrast(c,d),theme:document.documentElement.getAttribute('data-rt'),dnW:Math.round(dr.width*10)/10,dnH:Math.round(dr.height*10)/10,dnX:Math.round((dr.left-cr.left)*10)/10,dnY:Math.round((dr.top-cr.top)*10)/10,cw:Math.round(cr.width*10)/10,ch:Math.round(cr.height*10)/10,
    soft:tok('backgroundColor','var(--day-circle)'),accent:tok('color','var(--day-ink)'),accSoft:tok('backgroundColor','var(--accent-soft)'),accentTok:tok('color','var(--accent)'),fill:tok('backgroundColor','var(--accent-fill)'),on:tok('color','var(--on-accent)'),transp:tok('backgroundColor','transparent')}})()`;

export const scenarios = [
  {
    name: 'doppeltippen-woche',
    title: 'Doppeltippen/Doppelklick auf freie Stelle der Zeitachse (Arbeitswoche, Woche): Formular fuer neuen Termin an dieser Stelle',
    async run(t) {
      for (const v of ['work', 'week']) {
        const name = v === 'work' ? 'Arbeitswoche' : 'Woche';
        const tm = v === 'work' ? '15:22' : '19:40';
        const want = v === 'work' ? ['15:15', '16:15'] : ['19:30', '20:30'];
        await t.step(name + ': Doppeltippen auf freier Stelle', async () => {
          await t.click(t.seg(v));
          await t.centerTime(tm);
          await t.dblClick(await t.slot(3, tm));
          const f = await formInfo(t);
          t.expect(name + ': Formular fuer neuen Termin offen', f.screen === 'form', f.screen);
          t.expect(name + ': Donnerstag, 10. Dez., Beginn ' + want[0] + ' (auf 15 Minuten gerundet), Ende ' + want[1], /10\. Dez/.test(f.p[0] || '') && f.p[1] === want[0] && f.p[3] === want[1], f.txt);
          t.expect(name + ': kein Dialog, kein Sheet, Formular nur einmal geoeffnet', !(await t.dialog()) && !(await t.sheet()) && (await t.count('#screen .scr')) === 1);
          await t.shot(v + '-doppeltippen-formular');
          await t.escape();
          t.expect(name + ': Abbrechen: zurueck in der Woche ohne Entwurf und ohne neuen Termin', (await t.screen()) === 'main' && !(await t.sel()) && (await t.count('.ev.sel')) === 0 && (await t.view()) === v, (await t.screen()) + ' ' + (await t.view()));
        });
        await t.step(name + ': einfaches Tippen unveraendert', async () => {
          await t.click(await t.slot(3, tm));
          await t.wait(500);
          t.expect(name + ': einzelnes Tippen auf freie Stelle tut nichts (kein Formular, kein Entwurf)', (await t.screen()) === 'main' && !(await t.sel()));
          await t.click(await t.slot(3, tm));
          t.expect(name + ': zwei Tipps im Abstand von 0,8 s sind kein Doppeltippen', (await t.screen()) === 'main' && !(await t.sel()), await t.screen());
        });
      }
      await t.step('Ganztagsleiste: freie Stelle ohne Wirkung', async () => {
        await t.click(t.seg('work'));
        const g = await t.slot(3, '10:00');
        const y = await t.eval(`(function(){var a=document.querySelector('.wk-ad .bars').getBoundingClientRect();return a.top+10})()`);
        await t.dblClick({ x: g.x, y });
        t.expect('Doppeltippen auf freie Stelle der Ganztagsleiste: kein Formular (Langdruck legt dort auch nichts an)', (await t.screen()) === 'main' && !(await t.sel()), await t.screen());
      });
      await t.step('Doppeltippen auf vorhandenem Termin legt nichts an', async () => {
        await t.click(t.seg('work'));
        await t.dblClick(t.ev('Mittagessen'));
        const sc = await t.screen();
        t.expect('Doppeltippen auf einen Termin oeffnet kein Formular fuer einen neuen Termin (Detailansicht wie beim einfachen Tippen)', sc === 'detail', sc);
        t.expect('Kein Formular "Neuer Termin" im Stapel', !/Neuer Termin/.test((await t.text('#screen')) || ''));
        t.expect('Zurueck in die Woche', (await backToMain(t)) === 'main');
      });
      await t.step('Doppeltippen auf Ganztagsbalken legt nichts an', async () => {
        await t.dblClick(t.bar('Wanderwochenende'));
        const sc = await t.screen();
        t.expect('Doppeltippen auf einen Ganztagsbalken: Detail, kein neues Formular', sc === 'detail', sc);
        await backToMain(t);
      });
      await t.step('Doppeltippen mit aktivem Entwurf', async () => {
        await t.centerTime('15:22');
        await t.longPress(await t.slot(3, '15:22'));
        t.expect('Entwurf steht (Langdruck)', !!(await t.sel()));
        await t.dblClick(await t.slot(1, '15:22'));
        const sc = await t.screen();
        t.expect('Doppeltippen bei aktivem Entwurf: Entwurf beendet, Zeitachse bleibt, kein Formular', sc === 'main' && !(await t.sel()), sc);
        await t.wait(450);
        await t.dblClick(await t.slot(1, '15:22'));
        const f = await formInfo(t);
        t.expect('Danach funktioniert das Doppeltippen wieder (Dienstag, 15:15)', f.screen === 'form' && /8\. Dez/.test(f.p[0] || '') && f.p[1] === '15:15', f.txt);
        await backToMain(t);
      });
      await t.step('Doppeltippen auf den Entwurf selbst', async () => {
        await t.centerTime('15:22');
        await t.longPress(await t.slot(3, '15:22'));
        await t.dblClick('.ev.sel .et');
        // the first tap opens the form (existing behaviour of tapping the draft), the second one lands on whatever the form shows there
        // walk back to the week and count how often the form screen shows up on the way (a second tap may open a sub page, a sheet or the discard dialog)
        const seen = [];
        for (let k = 0; k < 8; k++) {
          const sc = await t.screen();
          if (sc === 'main') break;
          const dlg = await t.dialog();
          seen.push(dlg ? 'dialog' : (await t.sheet()) ? 'sheet' : sc);
          if (dlg && /verwerfen/i.test(dlg)) await t.click({ sel: '#overlay .dbtns button', text: 'Verwerfen' });
          else await t.escape();
        }
        t.expect('Doppeltippen auf den Entwurf: das Formular erscheint auf dem Rueckweg genau einmal (nicht zweimal geoeffnet)', seen.filter((x) => x === 'form').length === 1, seen.join(' > '));
        t.expect('Danach: zurueck in der Woche, kein Entwurf, kein Dialog', (await t.screen()) === 'main' && !(await t.sel()) && !(await t.dialog()) && !(await t.sheet()), await t.screen());
      });
      await t.step('Wischen und Ziehen zaehlen nicht als Doppeltippen', async () => {
        const p = await t.slot(3, '12:00');
        await t.click(p, { settle: 0 });
        await t.swipe('left');
        t.expect('Tippen, dann Wischen: kein Formular', (await t.screen()) === 'main', await t.screen());
        await t.click(t.act('today'));
      });
      await t.layout('ende');
    },
  },
  {
    name: 'monat-auswahl-tonal',
    title: 'Monat: ausgewaehlter Tag als toenender Kreis (--accent-soft) ohne Rahmen, heute bleibt gefuellt, kein Layoutsprung',
    async run(t) {
      await t.click(t.seg('month'));
      const fri = '.mc[data-d="' + (await t.ms(await t.ymd(2))) + '"]';
      const mon = '.mc[data-d="' + (await t.ms(await t.ymd(-2))) + '"]';
      const tod = '.mc[data-d="' + (await t.ms(await t.ymd(0))) + '"]';
      const before = await t.eval(cellProbe(fri, mon));
      await t.step('Freitag ausgewaehlt', async () => {
        await t.click(await t.mcellOff(2));
        t.expect('Genau eine ausgewaehlte Zelle (.mc.sel)', (await t.count('.mc.sel')) === 1);
        const a = await t.eval(cellProbe(fri + '.sel', mon));
        t.expect('Zelle ist ausgewaehlt', !!a && /sel/.test(a.cls), JSON.stringify(a && a.cls));
        if (!a) return;
        t.expect('Kein Schatten, keine Kontur, kein Hintergrundverlauf an der Zelle', a.cell.shadow === 'none' && /^none|0px/.test(a.cell.outline) && a.cell.bgImg === 'none', JSON.stringify(a.cell));
        t.expect('Rahmen der Zelle wie bei einer nicht ausgewaehlten Zelle (nur das Gitter)', a.cell.bw === a.ref.bw && a.cell.bc === a.ref.bc, a.cell.bw + ' / ' + a.ref.bw + ' ' + a.cell.bc + ' / ' + a.ref.bc);
        t.expect('Keine Tönung der Zelle (Hintergrund transparent), kein z-index, kein Greifer-Cursor', a.cell.bg === a.transp && a.cell.z === 'auto' && a.cell.cursor !== 'grab', JSON.stringify(a.cell));
        t.expect('Tageszahl im toenenden Kreis: Hintergrund --day-circle (18 % --accent, im dunklen Design --accent-soft), Ziffern --day-ink, Gewicht 600', a.dnBg === a.soft && a.dnColor === a.accent && a.dnFw === '600', a.dnBg + ' / ' + a.soft + ' ; ' + a.dnColor + ' / ' + a.accent + ' ; ' + a.dnFw);
        t.info('Kontrast Ziffern auf Kreis (' + a.theme + '): ' + a.contrast + ' : 1');
        t.expect('Helles Design: Ziffern auf dem Kreis mindestens 4,5 : 1 (dunkles Design: nur gemeldet)', a.theme === 'dark' || a.contrast >= 4.5, a.theme + ' ' + a.contrast);
        t.expect('Gemeinsames Token --accent-soft unveraendert benutzt (Kreis ist im hellen Design nicht --accent-soft)', a.theme === 'dark' || a.dnBg !== a.accSoft, a.dnBg + ' / ' + a.accSoft);
        t.expect('Kreis wie bei heute: 24 x 24 px', a.dnW === 24 && a.dnH === 24, a.dnW + 'x' + a.dnH);
        t.expect('Kein Layoutsprung: Zellgroesse und Lage der Zahl unveraendert gegenueber vorher', !!before && a.cw === before.cw && a.ch === before.ch && a.dnX === before.dnX && a.dnY === before.dnY && a.dnW === before.dnW, JSON.stringify({ before: [before.cw, before.ch, before.dnX, before.dnY], after: [a.cw, a.ch, a.dnX, a.dnY] }));
        await t.shot('monat-auswahl-freitag');
      });
      await t.step('heute bleibt gefuellt', async () => {
        const t0 = await t.eval(cellProbe(tod, mon));
        t.expect('Heute (nicht ausgewaehlt): gefuellter Kreis --accent-fill, weisse Ziffern', !!t0 && t0.dnBg === t0.fill && t0.dnColor === t0.on, t0 && (t0.dnBg + ' / ' + t0.fill));
        await t.click(await t.mcellOff(0));
        const t1 = await t.eval(cellProbe(tod + '.sel', mon));
        t.expect('Heute ausgewaehlt: Kreis bleibt gefuellt (--accent-fill, --on-accent), kein zweiter Hinweis', !!t1 && t1.dnBg === t1.fill && t1.dnColor === t1.on && t1.cell.shadow === 'none' && t1.cell.bg === t1.transp, JSON.stringify(t1 && [t1.dnBg, t1.dnColor, t1.cell.shadow]));
        t.expect('Heute: Kreis und Zelle unveraendert gross', !!t0 && !!t1 && t0.dnW === t1.dnW && t0.dnX === t1.dnX && t0.dnY === t1.dnY && t0.ch === t1.ch, JSON.stringify([t0 && [t0.dnW, t0.dnX, t0.dnY, t0.ch], t1 && [t1.dnW, t1.dnX, t1.dnY, t1.ch]]));
        await t.shot('monat-auswahl-heute');
      });
      await t.step('Tag des Nachbarmonats und Abwahl', async () => {
        const out = await t.eval(`(function(){var c=document.querySelectorAll('.mc.out');return c.length?c[0].getAttribute('data-d'):null})()`);
        if (out) {
          await t.click({ sel: `.mc[data-d="${out}"]` });
          const o = await t.eval(cellProbe(`.mc[data-d="${out}"].sel`, mon));
          t.expect('Ausgewaehlter Tag des Nachbarmonats: Ziffern in --accent, Kreis --accent-soft', !!o && o.dnBg === o.soft && o.dnColor === o.accent, o && (o.dnBg + ' ' + o.dnColor));
        }
        await t.click(await t.mcellOff(2));
        const f = await t.eval(cellProbe(fri + '.sel', mon));
        await t.click(await t.mcellOff(5));
        const g = await t.eval(cellProbe(fri, mon));
        t.expect('Nach Abwahl: Freitag wieder ohne Kreis (Hintergrund transparent) und an gleicher Stelle', !!g && !/sel/.test(g.cls) && g.dnBg === g.transp && !!f && g.dnX === f.dnX && g.dnY === f.dnY && g.ch === f.ch, JSON.stringify(g && [g.cls, g.dnBg, g.dnX, g.dnY]));
        t.expect('Nicht ausgewaehlte Zahl in der Textfarbe wie die Nachbarzelle (Wochenende/Nachbarmonat unveraendert)', !!g && !!before && g.dnColor === before.dnColor, g && (g.dnColor + ' / ' + before.dnColor));
        await t.layout('monat-auswahl');
      });
    },
  },
];
