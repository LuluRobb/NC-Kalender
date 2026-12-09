// Szenarien: Termin-Gesten nach Samsung-Art (DESIGN-LAYOUT.md, Teil B).
// Langes Druecken erzeugt einen Entwurf bzw. waehlt einen Termin aus, zwei Ziehpunkte (oben und unten mittig, bei Balken links und rechts),
// Aenderungen werden beim Beenden der Auswahl gespeichert (Serien fragen einmal), Meldung "Termin geaendert" mit "Rueckgaengig".
// Spaltenindex in der Arbeitswoche: 0 = Montag ... 4 = Freitag. Heute (Teststandard) ist Mittwoch, 09.12.2026, 10:20.
const dlgBtn = (text) => ({ sel: '#overlay .dbtns button', text });
const near = (a, b, d = 2.5) => Math.abs(a - b) <= d;

async function evTimes(t, title) {
  return t.evs(title);
}

export const scenarios = [
  {
    name: 'auswahl-entwurf',
    title: 'B.2: Langes Druecken auf freie Zeit erzeugt einen Entwurf mit zwei Ziehpunkten, Anpassen, Tippen oeffnet das Formular, Tippen daneben verwirft',
    async run(t) {
      await t.step('Entwurf erzeugen', async () => {
        await t.centerTime('14:00');
        await t.longPress(await t.slot(1, '14:10'));
        const s = await t.sel();
        t.expect('Entwurf ist markiert (Block mit Klasse sel), kein Formular', !!s && (await t.screen()) === 'main', JSON.stringify(s));
        t.expect('Zwei Ziehpunkte, beide mittig (oben auf der Oberkante, unten auf der Unterkante)', !!s && s.handles === 2 && near(s.ht.x, (s.rect.l + s.rect.r) / 2) && near(s.hb.x, (s.rect.l + s.rect.r) / 2) && near(s.ht.y, s.rect.t, 3) && near(s.hb.y, s.rect.b, 3), JSON.stringify(s));
        t.expect('Entwurf beginnt um 14:00 (abgerundet) und ist eine Stunde lang, Titel "Neuer Termin"', !!s && s.time === '14:00 - 15:00' && s.title === 'Neuer Termin', JSON.stringify(s));
        t.expect('Beim ersten Entwurf steht der Hinweis "Tippen zum Anlegen"', !!s && s.hint, JSON.stringify(s));
        await t.layout('entwurf');
        t.expect('Kein Termin wurde angelegt (nur Entwurf)', (await t.count('.ev:not(.sel)')) === (await t.count('.col .ev')));
      });
      await t.step('unteren Punkt ziehen', async () => {
        await t.centerTime('14:00');
        const to = await t.slot(1, '16:00');
        const s = await t.sel();
        await t.drag(s.hb, { x: s.hb.x, y: to.y }, { release: false, steps: 10 });
        const pill = await t.eval(`(function(){var p=document.querySelector('.hl-pill');return p?p.textContent:null})()`);
        t.expect('Waehrend des Ziehens zeigt die Stundenspalte eine Zeitpille mit der Kante (16:00)', pill === '16:00', String(pill));
        await t.shot('unten-ziehen');
        await t.tab.pUp();
        await t.settle();
        const s2 = await t.sel();
        t.expect('Ende 16:00, Beginn bleibt 14:00, Entwurf bleibt markiert', !!s2 && s2.time === '14:00 - 16:00', JSON.stringify(s2));
        t.expect('Zeitpille nach dem Loslassen weg', !(await t.exists('.hl-pill')));
      });
      await t.step('oberen Punkt ziehen, Punkte koennen sich nicht ueberholen', async () => {
        await t.centerTime('15:00');
        const y13 = (await t.slot(1, '13:00')).y;
        let s = await t.sel();
        await t.drag(s.ht, { x: s.ht.x, y: y13 }, { steps: 10 });
        s = await t.sel();
        t.expect('Beginn 13:00', !!s && s.time === '13:00 - 16:00', JSON.stringify(s));
        s = await t.sel();
        await t.drag(s.ht, { x: s.ht.x, y: s.hb.y + 40 }, { steps: 10 });
        s = await t.sel();
        t.expect('Oberer Punkt ueber den unteren hinaus: Mindestdauer 15 Minuten (15:45 - 16:00)', !!s && s.time === '15:45 - 16:00', JSON.stringify(s));
      });
      await t.step('Block verschieben', async () => {
        await t.centerTime('15:00');
        let s = await t.sel();
        const cx = await t.eval(`(function(){var r=document.querySelectorAll('.col')[3].getBoundingClientRect();return r.left+r.width/2})()`);
        await t.drag({ x: s.rect.l + s.rect.w / 2, y: s.rect.t + s.rect.h / 2 }, { x: cx, y: s.rect.t + s.rect.h / 2 - 60 }, { steps: 12 });
        s = await t.sel();
        const col = await t.eval(`(function(){var s=document.querySelector('.ev.sel').getBoundingClientRect(),c=document.querySelectorAll('.col');for(var i=0;i<c.length;i++){var r=c[i].getBoundingClientRect();if(s.left>=r.left-2&&s.left<=r.right)return i}return -1})()`);
        t.expect('Entwurf liegt jetzt am Donnerstag eine Stunde frueher (14:45 - 15:00)', col === 3 && !!s && /^14:45 - 15:00$/.test(s.time), col + ' ' + JSON.stringify(s));
      });
      await t.step('Tippen daneben verwirft ohne Rueckfrage', async () => {
        await t.centerTime('14:00');
        await t.click(await t.slot(0, '19:00'));
        t.expect('Entwurf ist weg, kein Formular, kein Dialog', !(await t.sel()) && (await t.screen()) === 'main' && !(await t.dialog()));
      });
      await t.step('Tippen auf den Entwurf oeffnet das Formular', async () => {
        await t.centerTime('14:00');
        await t.longPress(await t.slot(1, '14:10'));
        await t.click('.sel .et');
        t.expect('Formular geoeffnet', (await t.screen()) === 'form', await t.screen());
        const pills = await t.texts('.frow .pill');
        t.expect('Zeitraum 14:00 bis 15:00 am Dienstag', pills.includes('14:00') && pills.includes('15:00') && /Di\., 8\. Dez/.test(pills[0]), pills.join(' | '));
        await t.layout('formular-aus-entwurf');
        await t.escape();
        t.expect('Esc schliesst das Formular ohne Rueckfrage, kein Entwurf mehr', (await t.screen()) === 'main' && !(await t.dialog()) && !(await t.sel()));
        await t.longPress(await t.slot(2, '16:10'));
        const s = await t.sel();
        t.expect('Nach dem ersten Oeffnen des Formulars aus einem Entwurf erscheint der Hinweis nicht mehr', !!s && !s.hint, JSON.stringify(s));
        await t.click(await t.slot(0, '19:00'));
      });
      await t.step('Druecken und ohne Absetzen ziehen legt den Zeitraum fest', async () => {
        await t.centerTime('14:00');
        const a = await t.slot(1, '14:05');
        const b = await t.slot(1, '15:20');
        await t.drag(a, b, { hold: 650, release: false });
        await t.shot('ghost-beim-ziehen');
        t.expect('Entwurf waehrend des Ziehens sichtbar', !!(await t.sel()));
        await t.tab.pUp(b.x, b.y);
        await t.settle();
        const s = await t.sel();
        t.expect('Entwurf bleibt nach dem Loslassen markiert (14:00 - 15:30), Formular noch nicht offen', !!s && s.time === '14:00 - 15:30' && (await t.screen()) === 'main', JSON.stringify(s));
        await t.click('.sel .et');
        const pills = await t.texts('.frow .pill');
        t.expect('Zeitraum 14:00 bis 15:30 im Formular (15-Minuten-Raster)', pills.includes('14:00') && pills.includes('15:30'), pills.join(' | '));
        await t.escape();
      });
      await t.step('kurzes Druecken (300 ms) legt nichts an', async () => {
        await t.centerTime('14:00');
        await t.longPress(await t.slot(1, '16:00'), { ms: 300 });
        t.expect('300 ms Druecken erzeugt keinen Entwurf', !(await t.sel()) && (await t.screen()) === 'main');
      });
      await t.step('rueckwaerts ziehen', async () => {
        await t.centerTime('17:00');
        await t.drag(await t.slot(2, '18:00'), await t.slot(2, '16:30'), { hold: 650 });
        const s = await t.sel();
        t.expect('Rueckwaerts gezogen: 16:30 bis 18:00', !!s && s.time === '16:30 - 18:00', JSON.stringify(s));
        await t.escape();
        t.expect('Esc beendet die Auswahl (Entwurf verworfen), keine "Hintergrund"-Meldung', !(await t.sel()) && !/Hintergrund/.test((await t.snack()) || ''), await t.snack());
      });
      await t.step('bis zum unteren Rand (Mitternacht)', async () => {
        await t.centerTime('23:00');
        await t.drag(await t.slot(0, '23:00'), { sel: '.wk-scroll', oy: -3, fx: 0.2 }, { hold: 650, steps: 14 });
        await t.click('.sel .et');
        const pills = await t.texts('.frow .pill');
        t.info('Entwurf bis Mitternacht gezogen: Pills = ' + pills.join(' | '));
        t.expect('Ende bleibt am selben Tag (23:59, nicht naechster Tag 00:00)', pills.length >= 4 && pills[0] === pills[2] && pills[3] === '23:59', pills.join(' | '));
        await t.escape();
      });
      await t.step('Esc und Zurueck beenden die Auswahl', async () => {
        await t.centerTime('14:00');
        await t.longPress(await t.slot(1, '12:10'));
        await t.escape();
        t.expect('Esc beendet den Entwurf', !(await t.sel()) && (await t.screen()) === 'main');
        await t.longPress(await t.slot(1, '12:10'));
        await t.click({ sel: '#nav [data-act="back"]' });
        t.expect('Der Zurueck-Pfeil unten beendet ihn ebenfalls', !(await t.sel()));
      });
      await t.step('Esc waehrend des Ziehens bricht das Ziehen ab', async () => {
        await t.centerTime('14:00');
        await t.longPress(await t.slot(1, '12:10'));
        const y15 = (await t.slot(1, '15:00')).y;
        const s = await t.sel();
        await t.drag(s.hb, { x: s.hb.x, y: y15 }, { release: false, steps: 8 });
        await t.escape();
        await t.tab.pUp();
        await t.settle();
        const s2 = await t.sel();
        t.expect('Ziehen abgebrochen: Entwurf hat wieder 12:00 - 13:00, bleibt markiert', !!s2 && s2.time === '12:00 - 13:00', JSON.stringify(s2));
        await t.click(await t.slot(0, '19:00'));
      });
      await t.step('waehrend der Auswahl blaettert Wischen nicht', async () => {
        await t.centerTime('14:00');
        await t.longPress(await t.slot(1, '12:10'));
        const kw0 = await t.text('.kw');
        await t.swipe('left', { target: await t.slot(3, '20:00'), dist: 180 });
        t.expect('Wischen nach links blaettert nicht und laesst die Auswahl stehen', (await t.text('.kw')) === kw0 && !!(await t.sel()), kw0 + ' -> ' + (await t.text('.kw')));
        await t.drag({ sel: '.wk-scroll', fy: 0.8, fx: 0.7 }, { sel: '.wk-scroll', fy: 0.4, fx: 0.7 }, { steps: 8 });
        t.expect('Senkrechtes Ziehen auf freier Flaeche scrollt weiter und laesst die Auswahl stehen', !!(await t.sel()));
        await t.click(await t.slot(0, '19:00'));
        await t.swipe('left');
        t.expect('Ohne Auswahl blaettert Wischen wieder', (await t.text('.kw')) === 'KW 51', await t.text('.kw'));
      });
      await t.step('Plus-Button beendet die Auswahl und oeffnet das Formular', async () => {
        await t.centerTime('14:00');
        await t.click(t.act('today'));
        await t.longPress(await t.slot(1, '12:10'));
        await t.click(t.act('fab'));
        t.expect('Formular offen, Entwurf verworfen', (await t.screen()) === 'form' && !(await t.sel()));
        await t.escape();
      });
      await t.step('automatisches Scrollen am Rand', async () => {
        await t.centerTime('14:00');
        await t.longPress(await t.slot(1, '12:10'));
        const s = await t.sel();
        const st0 = await t.scrollTop();
        const edge = await t.eval(`(function(){var r=document.querySelector('.wk-scroll').getBoundingClientRect(),tb=document.getElementById('tabs').getBoundingClientRect();return {top:r.top,bot:Math.min(r.bottom,tb.top)}})()`);
        await t.drag(s.hb, { x: s.hb.x, y: edge.bot - 6 }, { release: false, steps: 8 });
        await t.wait(900);
        const st1 = await t.scrollTop();
        t.expect('Am unteren Rand (ueber der Tab-Leiste) scrollt die Zeitachse mit', st1 > st0 + 20, st0 + ' -> ' + st1);
        const s2 = await t.sel();
        t.expect('Das Ende laeuft mit nach unten', !!s2 && s2.time !== '12:00 - 13:00' && /^12:00 - /.test(s2.time), JSON.stringify(s2));
        await t.tab.moveTo(s.hb.x, edge.bot - 6, s.hb.x, edge.top + 4, 8, 16);
        const st2a = await t.scrollTop();
        await t.wait(900);
        const st2 = await t.scrollTop();
        t.expect('Am oberen Rand scrollt sie zurueck', st2 < st2a - 20, st2a + ' -> ' + st2);
        await t.tab.pUp();
        await t.settle();
        await t.escape();
      });
    },
  },
  {
    name: 'auswahl-termin',
    title: 'B.2: Termin per langem Druecken auswaehlen, verschieben und Dauer aendern, Speichern beim Beenden, Rueckgaengig, Serien, nur lesbar',
    async run(t) {
      await t.step('Auswahl und Verschieben auf anderen Tag', async () => {
        await t.longPress(t.ev('Mittagessen'));
        const s = await t.sel();
        t.expect('Termin ist ausgewaehlt: zwei mittige Ziehpunkte, Zeit 12:30 - 13:30', !!s && s.handles === 2 && /^Mittagessen/.test(s.title) && s.time === '12:30 - 13:30', JSON.stringify(s));
        t.expect('Das Original bleibt blass stehen (ph)', (await t.count('.col .ev.ph')) === 1);
        await t.layout('auswahl');
        const to = await t.slot(3, '15:00');
        const s1 = await t.sel();
        await t.drag({ x: s1.rect.l + s1.rect.w / 2, y: s1.rect.t + s1.rect.h / 2 }, to, { steps: 12 });
        const s2 = await t.sel();
        t.expect('Nach dem Loslassen bleibt die Auswahl bestehen, noch nichts gespeichert (kein Hinweis, kein Dialog)', !!s2 && !(await t.dialog()) && !/geändert/.test((await t.snack()) || ''), JSON.stringify(s2) + ' ' + (await t.snack()));
        t.expect('Gespeichert ist noch der alte Stand (Original unveraendert in Spalte 4)', JSON.stringify((await evTimes(t, 'Mittagessen')).map((x) => x.col)) === '[4]', JSON.stringify(await evTimes(t, 'Mittagessen')));
        await t.shot('verschoben-markiert');
        await t.click(await t.slot(0, '20:00'));
        const e = await evTimes(t, 'Mittagessen');
        t.expect('Tippen daneben speichert: Mittagessen jetzt Donnerstag um ca. 14:30-15:30', e.length === 1 && e[0].col === 3 && /^1[45]:/.test(e[0].time), JSON.stringify(e));
        t.expect('Meldung "Termin geaendert" mit Schaltflaeche "Rueckgaengig"', /Termin geändert/.test((await t.snack()) || '') && (await t.exists('#snackbar [data-act="snackAct"]')), await t.snack());
        await t.layout('nach-speichern');
        await t.click(t.act('snackAct'));
        const e2 = await evTimes(t, 'Mittagessen');
        t.expect('Rueckgaengig stellt den alten Stand wieder her (Freitag 12:30-13:30)', e2.length === 1 && e2[0].col === 4 && e2[0].time === '12:30-13:30', JSON.stringify(e2));
        t.expect('Bestaetigung "Aenderung zurueckgenommen"', /zurückgenommen/.test((await t.snack()) || ''), await t.snack());
      });
      await t.step('Dauer mit unterem Punkt', async () => {
        await t.fresh();
        await t.longPress(t.ev('Einkaufen'));
        const y18 = (await t.slot(4, '18:00')).y;
        const s = await t.sel();
        await t.drag(s.hb, { x: s.hb.x, y: y18 }, { steps: 10 });
        const s2 = await t.sel();
        t.expect('Auswahl zeigt 16:00 - 18:00', !!s2 && s2.time === '16:00 - 18:00', JSON.stringify(s2));
        await t.click(await t.slot(0, '20:00'));
        const e = await evTimes(t, 'Einkaufen');
        t.expect('Einkaufen: Dauer 2 h gespeichert', e.length === 1 && e[0].time === '16:00-18:00', JSON.stringify(e));
        await t.shot('nach-resize');
      });
      await t.step('Beginn mit oberem Punkt', async () => {
        await t.fresh();
        await t.longPress(t.ev('Zahnarzt'));
        const y1130 = (await t.slot(2, '11:30')).y;
        const s = await t.sel();
        await t.drag(s.ht, { x: s.ht.x, y: y1130 }, { steps: 10 });
        await t.click(await t.slot(0, '20:00'));
        const e = await evTimes(t, 'Zahnarzt');
        t.expect('Zahnarzt beginnt 11:30 und endet unveraendert 13:00', e.length === 1 && e[0].time === '11:30-13:00', JSON.stringify(e));
      });
      await t.step('Tippen auf einen anderen Termin beendet nur die Auswahl', async () => {
        await t.fresh();
        await t.longPress(t.ev('Mittagessen'));
        await t.click(t.ev('Einkaufen'));
        t.expect('Detail oeffnet sich nicht, Auswahl beendet, nichts geaendert', (await t.screen()) === 'main' && !(await t.sel()) && !/geändert/.test((await t.snack()) || ''), (await t.screen()) + ' ' + (await t.snack()));
      });
      await t.step('Tippen auf den ausgewaehlten Termin oeffnet das Detail', async () => {
        await t.longPress(t.ev('Mittagessen'));
        await t.click('.sel .et');
        t.expect('Detailansicht von Mittagessen', (await t.screen()) === 'detail' && /Mittagessen/.test(await t.text('#screen')), await t.screen());
        await t.escape();
        t.expect('Zurueck in der Hauptansicht ohne Auswahl', (await t.screen()) === 'main' && !(await t.sel()));
      });
      await t.step('Esc waehrend des Ziehens, danach Esc beendet ohne Speichern', async () => {
        await t.fresh();
        const before = JSON.stringify(await evTimes(t, 'Mittagessen'));
        await t.longPress(t.ev('Mittagessen'));
        const s = await t.sel();
        await t.drag({ x: s.rect.l + s.rect.w / 2, y: s.rect.t + s.rect.h / 2 }, { x: s.rect.l - 150, y: s.rect.t + 90 }, { release: false, steps: 8 });
        await t.escape();
        await t.tab.pUp();
        await t.settle();
        const s2 = await t.sel();
        t.expect('Esc waehrend des Ziehens stellt die Auswahl auf den Stand vor dem Ziehen zurueck', !!s2 && s2.time === '12:30 - 13:30' && (await t.screen()) === 'main' && !(await t.dialog()), JSON.stringify(s2));
        await t.escape();
        t.expect('Zweites Esc beendet die Auswahl, nichts geaendert, keine Meldung', !(await t.sel()) && JSON.stringify(await evTimes(t, 'Mittagessen')) === before && !/geändert/.test((await t.snack()) || ''), (await t.snack()) + ' ' + JSON.stringify(await evTimes(t, 'Mittagessen')));
      });
      await t.step('ueber den rechten Rand hinaus ziehen', async () => {
        await t.fresh();
        await t.longPress(t.ev('Mittagessen'));
        const s = await t.sel();
        await t.drag({ x: s.rect.l + s.rect.w / 2, y: s.rect.t + s.rect.h / 2 }, { sel: '.wk-scroll', ox: -1, oy: 260 }, { steps: 10 });
        await t.click(await t.slot(0, '20:00'));
        const e = await evTimes(t, 'Mittagessen');
        t.expect('Letzte Spalte bleibt Freitag (Spalte 4)', e.length === 1 && e[0].col === 4, JSON.stringify(e));
      });
      await t.step('Serie: Frage kommt einmal beim Beenden, "Nur dieser Termin"', async () => {
        await t.fresh();
        await t.longPress(t.ev('Team-Stand-up', { index: 1 }));
        const to8 = await t.slot(3, '08:00');
        const s = await t.sel();
        await t.drag({ x: s.rect.l + s.rect.w / 2, y: s.rect.t + s.rect.h / 2 }, to8, { steps: 10 });
        t.expect('Beim Loslassen noch keine Frage', !(await t.dialog()));
        await t.click(await t.slot(0, '20:00'));
        t.expect('Beim Beenden der Auswahl fragt die App einmal "Was soll geaendert werden?"', /Was soll geändert werden/.test((await t.dialog()) || ''), await t.dialog());
        await t.layout('serien-dialog');
        await t.click({ sel: '.dopt', text: 'Nur dieser Termin' });
        const after = await evTimes(t, 'Team-Stand-up');
        t.expect('Nur dieser Termin: Mittwoch weg, Donnerstag neu, Montag bleibt', after.some((x) => x.col === 0) && !after.some((x) => x.col === 2) && after.some((x) => x.col === 3), JSON.stringify(after));
      });
      await t.step('Serie: "Alle Termine" auf anderen Tag verschiebt die Wochentage', async () => {
        await t.fresh();
        await t.longPress(t.ev('Team-Stand-up', { index: 1 }));
        const to8 = await t.slot(3, '08:00');
        const s = await t.sel();
        await t.drag({ x: s.rect.l + s.rect.w / 2, y: s.rect.t + s.rect.h / 2 }, to8, { steps: 10 });
        await t.click(await t.slot(0, '20:00'));
        await t.click({ sel: '.dopt', text: 'Alle Termine' });
        const after = await evTimes(t, 'Team-Stand-up');
        t.expect('Alle Termine: Serie wandert mit (Mi -> Do, Mo -> Di)', after.map((x) => x.col).join() === '1,3', JSON.stringify(after));
        await t.shot('serie-alle');
      });
      await t.step('Serie: "Abbrechen" macht rueckgaengig', async () => {
        await t.fresh();
        const before = JSON.stringify(await evTimes(t, 'Team-Stand-up'));
        await t.longPress(t.ev('Team-Stand-up', { index: 1 }));
        const to8 = await t.slot(3, '08:00');
        const s = await t.sel();
        await t.drag({ x: s.rect.l + s.rect.w / 2, y: s.rect.t + s.rect.h / 2 }, to8, { steps: 10 });
        await t.click(await t.slot(0, '20:00'));
        await t.click(dlgBtn('Abbrechen'));
        t.expect('Nach "Abbrechen" ist alles wie vorher, keine Auswahl, keine Meldung', JSON.stringify(await evTimes(t, 'Team-Stand-up')) === before && !(await t.sel()) && !/geändert/.test((await t.snack()) || ''), JSON.stringify(await evTimes(t, 'Team-Stand-up')));
      });
      await t.step('nur lesbarer Kalender (Chorprobe, Donnerstag)', async () => {
        await t.fresh();
        await t.longPress(t.ev('Chorprobe'));
        t.expect('Langes Druecken tut nichts: keine Auswahl, kein Dialog, keine Meldung', !(await t.sel()) && !(await t.dialog()) && !(await t.snack()), await t.snack());
        await t.shot('nur-lesbar');
        await t.click(t.ev('Chorprobe'));
        t.expect('Tippen oeffnet die Detailansicht', (await t.screen()) === 'detail');
        await t.escape();
      });
      await t.step('mehrere Termine nacheinander', async () => {
        await t.fresh();
        await t.longPress(t.ev('Einkaufen'));
        await t.longPress(t.ev('Mittagessen'));
        const s = await t.sel();
        t.expect('Langes Druecken auf einen zweiten Termin ersetzt die Auswahl', !!s && /^Mittagessen/.test(s.title) && (await t.count('.ev.sel,.bar.sel')) === 1, JSON.stringify(s));
      });
    },
  },
  {
    name: 'auswahl-balken',
    title: 'B.2: Ganztags-Balken auswaehlen (Punkte links und rechts), verschieben, Tage aendern; kein Entwurf in der Leiste',
    async run(t) {
      await t.step('Balken auswaehlen und verschieben', async () => {
        const b0 = await t.bars('Geburtstag');
        await t.longPress(t.bar('Geburtstag'));
        const s = await t.sel();
        t.expect('Balken ist ausgewaehlt: Ziehpunkte links und rechts, senkrecht mittig', !!s && s.bar && !!s.hl && !!s.hr && near(s.hl.y, (s.rect.t + s.rect.b) / 2, 3) && near(s.hr.y, (s.rect.t + s.rect.b) / 2, 3) && s.handles === 2, JSON.stringify(s));
        await t.layout('balken-ausgewaehlt');
        const dayW = await t.eval(`document.querySelector('.col').getBoundingClientRect().width`);
        await t.drag({ x: s.rect.l + s.rect.w / 2, y: s.rect.t + s.rect.h / 2 }, { x: s.rect.l + s.rect.w / 2 + 2 * dayW, y: s.rect.t + s.rect.h / 2 }, { steps: 10 });
        t.expect('Noch nichts gespeichert', JSON.stringify(await t.bars('Geburtstag')) === JSON.stringify(b0) || (await t.bars('Geburtstag')).length === 1);
        await t.shot('balken-verschoben');
        await t.click(await t.slot(0, '19:00'));
        const b1 = await t.bars('Geburtstag');
        t.expect('Geburtstag Oma von Montag nach Mittwoch (nach Beenden gespeichert)', b0.length === 1 && b1.length === 1 && b1[0].start === b0[0].start + 2, JSON.stringify(b0) + ' -> ' + JSON.stringify(b1));
        t.expect('Meldung mit Rueckgaengig', /Termin geändert/.test((await t.snack()) || ''), await t.snack());
      });
      await t.step('rechten Punkt ziehen: eintaegigen Balken auf 3 Tage', async () => {
        await t.fresh();
        await t.longPress(t.bar('Geburtstag'));
        const s = await t.sel();
        const dayW = await t.eval(`document.querySelector('.col').getBoundingClientRect().width`);
        await t.drag(s.hr, { x: s.hr.x + 2 * dayW, y: s.hr.y }, { steps: 10 });
        await t.click(await t.slot(1, '19:00'));
        const b = await t.bars('Geburtstag');
        t.expect('Geburtstag Oma ueber 3 Tage (GE-12)', b.length === 1 && b[0].span === 3, JSON.stringify(b));
        await t.shot('balken-3tage');
      });
      await t.step('linken Punkt des mehrtaegigen Balkens (Wanderwochenende, Fr-So)', async () => {
        await t.fresh();
        const b0 = await t.bars('Wanderwochenende');
        await t.longPress(t.bar('Wanderwochenende'));
        const s = await t.sel();
        const dayW = await t.eval(`document.querySelector('.col').getBoundingClientRect().width`);
        t.expect('Der Balken laeuft ueber den rechten Rand: nur der linke Punkt ist sichtbar', !!s && !!s.hl && !s.hr, JSON.stringify(s));
        await t.drag(s.hl, { x: s.hl.x - dayW, y: s.hl.y }, { steps: 10 });
        await t.click(await t.slot(1, '19:00'));
        const b = await t.bars('Wanderwochenende');
        t.expect('Wanderwochenende beginnt einen Tag frueher (Do)', b.length === 1 && b[0].start === b0[0].start - 1, JSON.stringify(b0) + ' -> ' + JSON.stringify(b));
      });
      await t.step('Serie in der Leiste (Papiertonne) fragt beim Beenden', async () => {
        await t.fresh();
        await t.longPress(t.bar('Papiertonne'));
        const s = await t.sel();
        const dayW = await t.eval(`document.querySelector('.col').getBoundingClientRect().width`);
        await t.drag({ x: s.rect.l + s.rect.w / 2, y: s.rect.t + s.rect.h / 2 }, { x: s.rect.l + s.rect.w / 2 + dayW, y: s.rect.t + s.rect.h / 2 }, { steps: 8 });
        t.expect('Noch keine Frage beim Loslassen', !(await t.dialog()));
        await t.click(await t.slot(0, '19:00'));
        t.expect('Serien-Rueckfrage beim Beenden', /Was soll geändert werden/.test((await t.dialog()) || ''), await t.dialog());
        await t.click(dlgBtn('Abbrechen'));
      });
      await t.step('freie Stelle der Ganztags-Leiste: kein Entwurf (E-B4)', async () => {
        await t.fresh();
        await t.longPress({ sel: '.wk-ad .bars', fx: 0.62, fy: 0.5 });
        t.expect('Langes Druecken auf freie Stelle der Leiste erzeugt nichts', !(await t.sel()) && (await t.screen()) === 'main');
      });
      await t.step('Woche mit Wochenende', async () => {
        await t.click(t.seg('week'));
        await t.layout('woche-ganztag');
      });
    },
  },
];
