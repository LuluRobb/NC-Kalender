// Szenarien: Detailansicht, Formular, Wiederholungs-Editor, Serien aendern/loeschen, lange Texte.
const dlgBtn = (text) => ({ sel: '#overlay .dbtns button', text });
const pillOf = (a) => ({ sel: `[data-act="pickDate"][data-a="${a}"]` });

export const scenarios = [
  {
    name: 'detail',
    title: 'TE-08/TE-14: Detailansicht normal, nur lesbar, Serie, mehrtaegig',
    async run(t) {
      await t.step('Termin mit Ort und Beschreibung', async () => {
        await t.click(t.ev('Kundentermin'));
        t.expect('Detailansicht', (await t.screen()) === 'detail', await t.screen());
        await t.layout('kundentermin');
        const txt = await t.text('#screen');
        t.expect('Titel, Ort, Beschreibung sichtbar', /Kundentermin/.test(txt) && /Besprechungsraum 2/.test(txt) && /Angebot besprechen/.test(txt));
        t.expect('Bearbeiten oben, "Termin loeschen" als roter Rahmen-Button unten, kein Muelleimer oben (E4)', (await t.exists('[data-act="detailEdit"]')) && (await t.exists('.appbar [data-act="detailEdit"]')) && !(await t.exists('.appbar [data-act="detailDelete"]')) && (await t.exists('.foot .btn.outline.danger[data-act="detailDelete"]')) && /Termin löschen/.test(await t.text('.foot')));
        await t.click(t.act('mapOpen'));
        t.expect('Karten-Symbol zeigt Hinweis', /Karten-App/.test((await t.snack()) || ''), await t.snack());
      });
      await t.step('zurueck per Esc und per Dreieck unten', async () => {
        await t.escape();
        t.expect('Esc: zurueck', (await t.screen()) === 'main');
        await t.click(t.ev('Kundentermin'));
        await t.click({ sel: '#nav [data-act="back"]' });
        t.expect('Dreieck unten: zurueck', (await t.screen()) === 'main');
        await t.click(t.ev('Kundentermin'));
        await t.click({ sel: '#screen [data-act="back"]' });
        t.expect('Pfeil oben: zurueck', (await t.screen()) === 'main');
      });
      await t.step('nur lesbar', async () => {
        await t.click(t.seg('week'));
        await t.click(t.ev('Fußball'));
        t.expect('Detail nur lesbar', (await t.screen()) === 'detail');
        t.expect('Keine Bearbeiten/Loeschen-Schaltflaechen (TE-14)', !(await t.exists('[data-act="detailEdit"]')) && !(await t.exists('[data-act="detailDelete"]')));
        await t.layout('nur-lesbar');
        await t.escape();
      });
      await t.step('Serientermin', async () => {
        await t.click(t.ev('Team-Stand-up', { index: 1 }));
        const txt = await t.text('#screen');
        t.expect('Wiederholungstext (Jede Woche am Montag und Mittwoch)', /Jede Woche am Montag und Mittwoch/.test(txt), txt.slice(0, 200));
        await t.layout('serie');
        await t.escape();
      });
      await t.step('mehrtaegig ganztaegig', async () => {
        await t.click(t.bar('Wanderwochenende'));
        const txt = await t.text('#screen');
        t.expect('Zeitraum "bis" und "3 Tage"', /bis/.test(txt) && /3 Tage/.test(txt), txt.slice(0, 200));
        await t.layout('mehrtaegig');
        await t.escape();
      });
      await t.step('Heute-Benachrichtigung Zahnarzt: lange Ortsangabe', async () => {
        await t.click(t.ev('Zahnarzt'));
        await t.layout('zahnarzt');
        await t.escape();
      });
    },
  },
  {
    name: 'loeschen',
    title: 'TE-11/WH-05: Loeschen mit Rueckfrage, Serie nur dieser / folgende / alle',
    async run(t) {
      await t.step('normalen Termin loeschen', async () => {
        await t.click(t.ev('Mittagessen'));
        await t.click(t.act('detailDelete'));
        t.expect('Rueckfrage erscheint', /Termin löschen/.test((await t.dialog()) || ''), await t.dialog());
        await t.layout('loeschen-dialog');
        await t.click(dlgBtn('Abbrechen'));
        t.expect('Abbrechen: Detailansicht bleibt', (await t.screen()) === 'detail');
        await t.click(t.act('detailDelete'));
        await t.click(dlgBtn('Löschen'));
        t.expect('nach Loeschen: Wochenansicht ohne Termin', (await t.screen()) === 'main' && (await t.evs('Mittagessen')).length === 0);
        t.expect('Snackbar "Termin gelöscht"', /gelöscht/.test((await t.snack()) || ''), await t.snack());
      });
      await t.step('Serie: nur dieser Termin', async () => {
        await t.click(t.ev('Team-Stand-up', { index: 1 }));
        await t.click(t.act('detailDelete'));
        t.expect('Serien-Dialog', /Was soll gelöscht werden/.test((await t.dialog()) || ''), await t.dialog());
        await t.click({ sel: '.dopt', text: 'Nur dieser Termin' });
        const e = await t.evs('Team-Stand-up');
        t.expect('Nur Mittwoch geloescht, Montag bleibt', e.length === 1 && e[0].col === 0, JSON.stringify(e));
      });
      await t.step('Serie: dieser und folgende', async () => {
        await t.fresh();
        await t.click(t.ev('Team-Stand-up', { index: 1 }));
        await t.click(t.act('detailDelete'));
        await t.click({ sel: '.dopt', text: 'Dieser und alle folgenden' });
        const e = await t.evs('Team-Stand-up');
        t.expect('Montag bleibt, Mittwoch weg', e.length === 1 && e[0].col === 0, JSON.stringify(e));
        await t.swipe('left');
        t.expect('naechste Woche: keine Stand-ups mehr', (await t.evs('Team-Stand-up')).length === 0, JSON.stringify(await t.evs('Team-Stand-up')));
      });
      await t.step('Serie: alle', async () => {
        await t.fresh();
        await t.click(t.ev('Team-Stand-up', { index: 1 }));
        await t.click(t.act('detailDelete'));
        await t.click({ sel: '.dopt', text: 'Alle Termine' });
        t.expect('Alle Stand-ups weg', (await t.evs('Team-Stand-up')).length === 0);
      });
    },
  },
  {
    name: 'formular',
    title: 'TE-01..03, TE-07: Formular, Picker, Rueckfrage beim Verwerfen, Fehler',
    async run(t) {
      await t.click(t.act('fab'));
      await t.layout('leer');
      t.expect('Formular offen', (await t.screen()) === 'form');
      await t.step('Esc ohne Aenderung schliesst', async () => {
        await t.escape();
        t.expect('ohne Aenderung kein Dialog', (await t.screen()) === 'main' && !(await t.dialog()));
        await t.click(t.act('fab'));
      });
      await t.step('Titel eingeben, Esc fragt nach', async () => {
        await t.click({ sel: '.title-in' });
        await t.type('Planungsrunde');
        await t.escape();
        t.expect('Verwerfen-Dialog', /Änderungen verwerfen/.test((await t.dialog()) || ''), await t.dialog());
        await t.layout('verwerfen');
        await t.click(dlgBtn('Weiter bearbeiten'));
        t.expect('Weiter bearbeiten: Formular noch offen, Titel erhalten', (await t.screen()) === 'form' && (await t.eval(`document.querySelector('.title-in').value`)) === 'Planungsrunde');
      });
      await t.step('Ganztaegig ein/aus', async () => {
        await t.click(t.act('formAllDay'));
        t.expect('Ganztaegig: nur noch 2 Datums-Pills, keine Uhrzeit', (await t.count('[data-act="pickTime"]')) === 0);
        t.expect('Erinnerung wechselt auf Ganztags-Standard (Am Vortag um 18 Uhr)', /Vortag um 18 Uhr/.test(await t.text('.remlist')), await t.text('.remlist'));
        await t.layout('ganztaegig');
        await t.click(t.act('formAllDay'));
        t.expect('Zurueck: Uhrzeiten wieder da', (await t.count('[data-act="pickTime"]')) === 2);
      });
      await t.step('Datumspicker', async () => {
        await t.click(pillOf('s'));
        t.expect('Datumsdialog', /Datum wählen/.test((await t.dialog()) || ''));
        await t.layout('datumspicker');
        await t.click({ sel: '[data-act="pkNav"]', attr: { 'data-a': '1' } });
        const ms = await t.ms('2027-01-15');
        await t.click({ sel: `.pkg button[data-a="${ms}"]` });
        await t.click(dlgBtn('OK'));
        const pills = await t.texts('.frow .pill');
        t.expect('Beginn 15. Jan. 2027, Ende folgt (gleiche Dauer)', /15\. Jan/.test(pills[0]) && /15\. Jan/.test(pills[2]), pills.join(' | '));
        await t.shot('nach-datum');
      });
      await t.step('Uhrzeitpicker', async () => {
        await t.click({ sel: '[data-act="pickTime"][data-a="s"]' });
        await t.layout('uhrzeitpicker');
        await t.click({ sel: '[data-act="pkH"][data-a="14"]' });
        await t.click({ sel: '[data-act="pkM"][data-a="30"]' });
        await t.click(dlgBtn('OK'));
        const pills = await t.texts('.frow .pill');
        t.expect('Beginn 14:30, Ende 15:30', pills[1] === '14:30' && pills[3] === '15:30', pills.join(' | '));
      });
      await t.step('Ende vor Beginn: Fehler', async () => {
        await t.click({ sel: '[data-act="pickTime"][data-a="e"]' });
        await t.click({ sel: '[data-act="pkH"][data-a="13"]' });
        await t.click(dlgBtn('OK'));
        await t.click(t.act('formSave'));
        t.expect('Fehlermeldung Ende vor Beginn', /Ende liegt vor dem Beginn/.test(await t.text('#screen')), await t.text('.err-t'));
        t.expect('Formular bleibt offen', (await t.screen()) === 'form');
        await t.layout('fehler');
        await t.click({ sel: '[data-act="pickTime"][data-a="e"]' });
        await t.click({ sel: '[data-act="pkH"][data-a="16"]' });
        await t.click(dlgBtn('OK'));
      });
      await t.step('Kalender waehlen', async () => {
        await t.layout('kalender-chips');
        t.expect('Kalenderwahl als Chips, nur beschreibbare Kalender (TE-14), kein Dialog (E3)', !(await t.dialog()) && (await t.count('.chipb.cal')) === 2 && !/Verein/.test(await t.text('.chips')), await t.text('.chips'));
        await t.click({ sel: '.chipb.cal', text: 'Familie' });
        const on = await t.eval(`(function(){var b=document.querySelector('.chipb.cal.on');return b?{t:b.textContent.trim(),bg:getComputedStyle(b).backgroundColor}:null})()`);
        t.expect('Chip Familie ist aktiv und in der Kalenderfarbe gefuellt', !!on && /Familie/.test(on.t) && on.bg === 'rgb(35, 130, 74)', JSON.stringify(on));
      });
      await t.step('Erinnerungen', async () => {
        await t.click(t.act('remAdd'));
        await t.layout('erinnerung-auswahl');
        t.expect('Erinnerung hinzufuegen oeffnet ein Sheet mit Auswahlzeilen (Haken beim Gewaehlten)', (await t.exists('.sheet .picker-row')) && !(await t.dialog()));
        await t.click({ sel: '.sheet .picker-row', text: 'Zu Beginn' });
        t.expect('Zweite Erinnerung als Chip mit x', (await t.count('.remlist .chipb:not(.add)')) === 2);
        await t.click({ sel: '[data-act="remDel"]', index: 0 });
        t.expect('Erinnerung entfernt (Tippen auf den Chip)', (await t.count('.remlist .chipb:not(.add)')) === 1);
        await t.click(t.act('remAdd'));
        const opts = await t.count('.sheet .picker-row');
        t.info('Erinnerungs-Optionen (Termin mit Uhrzeit): ' + opts);
        await t.escape();
      });
      await t.step('Ort und Beschreibung', async () => {
        await t.click({ sel: '[data-bind="loc"]' });
        await t.type('Rathaus, Hauptstraße 1');
        await t.click(t.act('mapForm'));
        t.expect('Karte-Hinweis mit Ort', /Rathaus/.test((await t.snack()) || ''), await t.snack());
        await t.click({ sel: '[data-bind="desc"]' });
        await t.type('Zeile 1\nZeile 2\nZeile 3\nZeile 4\nZeile 5\nZeile 6');
        await t.layout('ort-beschreibung');
      });
      await t.step('Speichern', async () => {
        await t.click(t.act('formSave'));
        t.expect('Gespeichert, Wochenansicht', (await t.screen()) === 'main');
      });
      await t.step('Kalender X und Schliessen-Schaltflaeche', async () => {
        await t.click(t.act('fab'));
        await t.click({ sel: '[data-act="formClose"]' });
        t.expect('X schliesst Formular', (await t.screen()) === 'main');
      });
    },
  },
  {
    name: 'wiederholung',
    title: 'WH-01..04: Wiederholungs-Editor, Serien-Anzeige',
    async run(t) {
      await t.click(t.act('fab'));
      await t.click({ sel: '[data-bind="title"]' });
      await t.type('Serie X');
      await t.click(t.act('openRecur'));
      t.expect('Editor offen', (await t.screen()) === 'recur', await t.screen());
      await t.layout('nie');
      await t.step('taeglich', async () => {
        await t.click({ sel: '.chipb', text: 'Täglich' });
        await t.layout('taeglich');
        await t.click({ sel: '[data-act="rrInt"][data-a="1"]' });
        t.expect('Alle 2 Tage', /Alle 2 Tage/.test(await t.text('.sumbox')), await t.text('.sumbox'));
        await t.click({ sel: '[data-act="rrInt"][data-a="-1"]' });
        await t.click({ sel: '[data-act="rrInt"][data-a="-1"]' });
        t.expect('Intervall nicht unter 1', /Täglich/.test(await t.text('.sumbox')), await t.text('.sumbox'));
      });
      await t.step('woechentlich', async () => {
        await t.click({ sel: '.chipb', text: 'Wöchentlich' });
        await t.click({ sel: '[data-act="rrDay"][data-a="4"]' });
        await t.layout('woechentlich');
        t.expect('Mittwoch und Freitag', /Mittwoch und Freitag/.test(await t.text('.sumbox')), await t.text('.sumbox'));
        await t.click({ sel: '[data-act="rrDay"][data-a="2"]' });
        await t.click({ sel: '[data-act="rrDay"][data-a="4"]' });
        t.expect('Mindestens ein Tag bleibt', /Mittwoch|Freitag/.test(await t.text('.sumbox')), await t.text('.sumbox'));
        await t.click({ sel: '[data-act="rrDay"][data-a="4"]' });
      });
      await t.step('monatlich', async () => {
        await t.click({ sel: '.chipb', text: 'Monatlich' });
        await t.layout('monatlich');
        await t.click({ sel: '[data-act="rrMode"][data-a="nth"]' });
        t.expect('n-ter Wochentag', /zweiten Mittwoch/.test(await t.text('.sumbox')), await t.text('.sumbox'));
      });
      await t.step('jaehrlich und Enden', async () => {
        await t.click({ sel: '.chipb', text: 'Jährlich' });
        await t.layout('jaehrlich');
        await t.click({ sel: '[data-act="rrEnd"][data-a="count"]' });
        await t.layout('anzahl');
        await t.click({ sel: '[data-act="rrEnd"][data-a="until"]' });
        await t.layout('bis-datum');
        await t.click({ sel: '[data-act="pickDate"][data-a="u"]' });
        await t.layout('bis-datum-picker');
        await t.click(dlgBtn('OK'));
      });
      await t.step('taeglich mit Anzahl 3 speichern und pruefen', async () => {
        await t.click({ sel: '.chipb', text: 'Täglich' });
        await t.click({ sel: '[data-act="rrEnd"][data-a="count"]' });
        for (let i = 0; i < 12; i++) await t.click({ sel: '[data-act="rrCnt"][data-a="-1"]' }, { settle: 30 });
        t.expect('Zaehler minimal 1', /1-mal/.test(await t.text('.sumbox')), await t.text('.sumbox'));
        await t.click({ sel: '[data-act="rrCnt"][data-a="1"]' });
        await t.click({ sel: '[data-act="rrCnt"][data-a="1"]' });
        t.expect('3-mal', /3-mal/.test(await t.text('.sumbox')), await t.text('.sumbox'));
        await t.click({ sel: '.appbar .btn' });
        t.expect('Zurueck im Formular, Zusammenfassung sichtbar', (await t.screen()) === 'form' && /Täglich, 3-mal/.test(await t.text('#screen')), await t.text('.srow'));
        await t.click(t.act('formSave'));
        const e = await t.evs('Serie X');
        t.expect('3 Vorkommen: Mi, Do, Fr', e.map((x) => x.col).join(',') === '2,3,4', JSON.stringify(e));
        await t.swipe('left');
        t.expect('Naechste Woche keine', (await t.evs('Serie X')).length === 0);
        await t.shot('serie-gespeichert');
      });
      await t.step('Serie bearbeiten: dieser und folgende (Aufspalten)', async () => {
        await t.click(t.act('today'));
        await t.click(t.ev('Serie X', { index: 1 }));
        await t.click(t.act('detailEdit'));
        await t.click({ sel: '.dopt', text: 'Dieser und alle folgenden' });
        t.expect('Formular, Wiederholung bearbeitbar', (await t.screen()) === 'form' && (await t.exists('[data-act="openRecur"]')));
        await t.click({ sel: '[data-bind="title"]' });
        await t.eval(`document.querySelector('[data-bind="title"]').select()`);
        await t.type('Serie Y');
        await t.click(t.act('formSave'));
        await t.escape();
        const x = await t.evs('Serie X');
        const y = await t.evs('Serie Y');
        t.expect('Donnerstag und Freitag heissen jetzt Serie Y, Mittwoch bleibt Serie X', x.map((q) => q.col).join(',') === '2' && y.map((q) => q.col).join(',') === '3,4', JSON.stringify(x) + ' ' + JSON.stringify(y));
      });
    },
  },
  {
    name: 'serie-aendern',
    title: 'WH-05: Serie bearbeiten (nur dieser / folgende / alle) ueber das Formular',
    async run(t) {
      await t.step('dieser und alle folgenden (Stand-up umbenennen)', async () => {
        await t.click(t.ev('Team-Stand-up', { index: 1 }));
        await t.click(t.act('detailEdit'));
        await t.click({ sel: '.dopt', text: 'Dieser und alle folgenden' });
        await t.eval(`document.querySelector('[data-bind="title"]').select()`);
        await t.click({ sel: '[data-bind="title"]' });
        await t.eval(`document.querySelector('[data-bind="title"]').select()`);
        await t.type('Daily NEU');
        await t.click(t.act('formSave'));
        t.expect('Detailansicht zeigt neuen Titel', /Daily NEU/.test(await t.text('#screen .dhead')), await t.text('#screen'));
        await t.escape();
        const neu = await t.evs('Daily NEU');
        const alt = await t.evs('Team-Stand-up');
        t.expect('Diese Woche: Montag alt, Mittwoch neu', alt.some((x) => x.col === 0) && neu.some((x) => x.col === 2) && !neu.some((x) => x.col === 0), JSON.stringify(alt) + JSON.stringify(neu));
        await t.swipe('left');
        const n2 = await t.evs('Daily NEU');
        t.expect('Naechste Woche: Montag und Mittwoch neu', n2.map((x) => x.col).join(',') === '0,2', JSON.stringify(n2));
        await t.swipe('right'); await t.swipe('right');
        const alt2 = await t.evs('Team-Stand-up');
        t.expect('Vorwoche: Montag und Mittwoch alt', alt2.map((x) => x.col).join(',') === '0,2', JSON.stringify(alt2));
      });
      await t.step('nur dieser Termin: Uhrzeit aendern im Formular', async () => {
        await t.fresh();
        await t.click(t.ev('Team-Stand-up', { index: 1 }));
        await t.click(t.act('detailEdit'));
        await t.click({ sel: '.dopt', text: 'Nur dieser Termin' });
        t.expect('Bei "Nur dieser Termin": Kalender und Wiederholung gesperrt', (await t.exists('.chipb.cal.dis')) && /nicht ändern/.test(await t.text('#screen')));
        await t.layout('nur-dieser');
        await t.click({ sel: '[data-act="pickTime"][data-a="s"]' });
        await t.click({ sel: '[data-act="pkH"][data-a="11"]' });
        await t.click(dlgBtn('OK'));
        await t.click(t.act('formSave'));
        await t.escape();
        const e = await t.evs('Team-Stand-up');
        t.expect('Nur Mittwoch auf 11:30 verschoben, Montag bleibt 09:30', e.length === 2 && e.find((x) => x.col === 2).time.startsWith('11:30') && e.find((x) => x.col === 0).time.startsWith('09:30'), JSON.stringify(e));
      });
      await t.step('alle Termine: Uhrzeit aendern', async () => {
        await t.fresh();
        await t.click(t.ev('Team-Stand-up', { index: 1 }));
        await t.click(t.act('detailEdit'));
        await t.click({ sel: '.dopt', text: 'Alle Termine' });
        await t.click({ sel: '[data-act="pickTime"][data-a="s"]' });
        await t.click({ sel: '[data-act="pkH"][data-a="8"]' });
        await t.click(dlgBtn('OK'));
        await t.click(t.act('formSave'));
        await t.escape();
        const e = await t.evs('Team-Stand-up');
        t.expect('Alle Stand-ups jetzt 08:30', e.length === 2 && e.every((x) => x.time.startsWith('08:30')), JSON.stringify(e));
      });
    },
  },
  {
    name: 'lange-texte',
    title: 'Lange Titel/Orte/Woerter in Raster, Monat, Detail, Formular',
    async run(t) {
      const long = 'Außerordentliche Mitgliederversammlung des Vereins für Freunde der Kalenderoptimierung und Terminplanung';
      const word = 'Donaudampfschifffahrtsgesellschaftskapitaensmuetze2026';
      await t.step('anlegen', async () => {
        await t.centerTime('10:00');
        await t.draftForm(t.slot(1, '09:00'), t.slot(1, '10:00'));
        await t.click({ sel: '[data-bind="title"]' });
        await t.type(long);
        await t.click({ sel: '[data-bind="loc"]' });
        await t.type('Konferenzraum im Gebäude der Verbandsgemeindeverwaltung Musterstadt-Neustadt an der Weinstraße');
        await t.click({ sel: '[data-bind="desc"]' });
        await t.type(word + ' ' + word);
        await t.layout('formular-lang');
        await t.click(t.act('formSave'));
      });
      await t.step('zweiten Termin mit langem Wort', async () => {
        await t.centerTime('10:00');
        await t.draftForm(t.slot(3, '09:00'), t.slot(3, '11:00'));
        await t.click({ sel: '[data-bind="title"]' });
        await t.type(word);
        await t.click(t.act('formSave'));
        await t.layout('raster-lang');
        const over = await t.eval(`Array.from(document.querySelectorAll('.ev .et')).filter(function(e){return getComputedStyle(e).whiteSpace!=='nowrap'&&e.scrollWidth>e.clientWidth+1}).map(function(e){return e.textContent.slice(0,30)+' '+e.scrollWidth+'>'+e.clientWidth})`);
        t.expect('Lange Woerter im Termintitel ragen nicht seitlich aus dem Termin (Befund 14)', over.length === 0, over.join(' | '));
      });
      await t.step('Detail', async () => {
        await t.click(t.ev('Außerordentliche'));
        await t.layout('detail-lang');
        await t.escape();
      });
      await t.step('Monat', async () => {
        await t.click(t.seg('month'));
        await t.layout('monat-lang');
      });
      await t.step('Tagesansicht', async () => {
        await t.click(await t.mcellOff(1));
        await t.click(await t.mcellOff(1));
        const probe = () => t.eval(`(function(){return Array.from(document.querySelectorAll('.ag-row')).map(function(r){var e=r.querySelector('.ag-t'),c=getComputedStyle(e),lh=parseFloat(c.lineHeight)||parseFloat(c.fontSize)*1.3,er=r.querySelector('.ag-ev').getBoundingClientRect(),
          rr=r.getBoundingClientRect(),tr=e.getBoundingClientRect(),lines=Math.round(e.scrollHeight/lh);
          return {t:e.textContent.slice(0,30),lines:lines,h:Math.round(tr.height),lh:Math.round(lh),sx:e.scrollWidth-e.clientWidth,out:tr.right>rr.right+1||tr.left<rr.left-1||tr.right>er.right+1}})})()`);
        const rows = await probe();
        t.expect('Tagesliste: Zeile mit langem Wort vorhanden', rows.some((x) => /Donaudampf/.test(x.t)), JSON.stringify(rows));
        t.expect('Tagesliste: Titel ist auf hoechstens 2 Zeilen begrenzt, Text ragt nicht seitlich heraus', rows.every((x) => x.h <= 2 * x.lh + 2 && x.sx <= 1 && !x.out), JSON.stringify(rows));
        const lay = await t.layout('tag-lang');
        t.expect('Tagesliste: Layout-Pruefung ohne herausragenden Text in der Liste', lay.filter((r) => /^text-out/.test(r.type) && /ag-/.test(r.sel)).length === 0, JSON.stringify(lay.filter((r) => /^text-out/.test(r.type) && /ag-/.test(r.sel))));
      });
      await t.step('Tagesansicht mit langem Titel (Dienstag)', async () => {
        await t.swipe('right');
        await t.swipe('right');
        const rows = await t.eval(`(function(){return Array.from(document.querySelectorAll('.ag-row')).map(function(r){var e=r.querySelector('.ag-t'),c=getComputedStyle(e),lh=parseFloat(c.lineHeight)||parseFloat(c.fontSize)*1.3,rr=r.getBoundingClientRect(),tr=e.getBoundingClientRect();
          return {t:e.textContent.slice(0,30),h:Math.round(tr.height),lh:Math.round(lh),clamp:c.webkitLineClamp,out:tr.right>rr.right+1}})})()`);
        const lg = rows.filter((x) => /Außerordentliche/.test(x.t));
        t.expect('Tagesliste Dienstag: langer Titel steht in einer Zeile mit hoechstens 2 Textzeilen (line-clamp 2)', lg.length === 1 && lg[0].h <= 2 * lg[0].lh + 2 && lg[0].h > lg[0].lh + 2 && !lg[0].out, JSON.stringify(rows));
        const sub = await t.eval(`(function(){var s=Array.from(document.querySelectorAll('.ag-row')).filter(function(r){return /Außerordentliche/.test(r.textContent)})[0];var e=s&&s.querySelector('.ag-s');if(!e)return null;var c=getComputedStyle(e);return {nowrap:c.whiteSpace==='nowrap',ell:c.textOverflow==='ellipsis',out:e.getBoundingClientRect().right>s.getBoundingClientRect().right+1,h:Math.round(e.getBoundingClientRect().height)}})()`);
        t.expect('Tagesliste Dienstag: Ort (lang) steht in einer Zeile mit Auslassungspunkten und ragt nicht aus der Zeile', !!sub && sub.nowrap && sub.ell && !sub.out && sub.h <= 22, JSON.stringify(sub));
        await t.layout('tag-lang-dienstag');
      });
    },
  },
];
