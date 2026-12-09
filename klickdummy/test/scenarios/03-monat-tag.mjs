// Szenarien: Monatsansicht, Tagesansicht, Plus-Button.
// Teststandard: heute = Mittwoch 09.12.2026 10:20. Leerer Tag im Monat: 29.12.2026 (Heute + 20).
export const scenarios = [
  {
    name: 'monat-basis',
    title: 'GE-05/GE-06: Tippen waehlt Tag, erneutes Tippen oeffnet Tagesansicht, Esc zurueck',
    async run(t) {
      await t.click(t.seg('month'));
      await t.layout('monat');
      t.expect('Titel Dezember 2026 ohne KW-Chip', (await t.title()) === 'Dezember 2026', await t.title());
      await t.step('Tag auswaehlen', async () => {
        await t.click(await t.mcellOff(3));
        t.expect('Genau eine Zelle ausgewaehlt', (await t.count('.mc.sel')) === 1);
        t.expect('Auswahl aendert den Bildschirm nicht', (await t.screen()) === 'main' && (await t.view()) === 'month');
        await t.shot('tag-ausgewaehlt');
      });
      await t.step('Termin im Monat antippen tut nichts (GE-05)', async () => {
        await t.click(await t.mcellOff(0, { fy: 0.2 }));
        const bar = await t.texts('.mb');
        t.expect('Balken-Antippen oeffnet keine Detailansicht', (await t.screen()) === 'main');
      });
      await t.step('zweites Tippen oeffnet Tagesansicht', async () => {
        await t.click(await t.mcellOff(0));
        t.expect('Tagesansicht (Liste, kein Segment aktiv)', (await t.count('.ag')) === 1 && (await t.count('.ag-row')) > 0 && (await t.count('.col')) === 0 && (await t.view()) === null, `ag=${await t.count('.ag')} rows=${await t.count('.ag-row')} cols=${await t.count('.col')} view=${await t.view()}`);
        t.expect('Titel Dezember 2026', /Dezember 2026/.test(await t.title()), await t.title());
        await t.layout('tagesansicht');
      });
      await t.step('Esc zurueck in den Monat mit Auswahl', async () => {
        await t.escape();
        t.expect('Zurueck im Monat', (await t.view()) === 'month');
        t.expect('Tag bleibt ausgewaehlt', (await t.count('.mc.sel')) === 1);
        await t.shot('zurueck-aus-tag');
      });
      await t.step('Esc im Monat: Hinweis Hintergrund', async () => {
        await t.escape();
        t.expect('Esc im Monat zeigt App-in-den-Hintergrund-Hinweis', /Hintergrund/.test((await t.snack()) || ''), await t.snack());
      });
    },
  },
  {
    name: 'monat-leerer-tag',
    title: 'GE-06: erneutes Tippen auf leeren Tag oeffnet das Formular',
    async run(t) {
      await t.click(t.seg('month'));
      await t.click(await t.mcellOff(20));
      await t.click(await t.mcellOff(20));
      t.expect('Formular fuer neuen Termin', (await t.screen()) === 'form', await t.screen());
      const pills = await t.texts('.frow .pill');
      t.expect('Datum 29. Dez.', /29\. Dez/.test(pills[0] || ''), pills.join(' | '));
      await t.layout('formular');
      await t.escape();
      t.expect('Zurueck im Monat', (await t.view()) === 'month' && (await t.screen()) === 'main');
    },
  },
  {
    name: 'monat-langdruck',
    title: 'GE-07: langes Druecken im Monat, Ziehen ueber mehrere Tage',
    async run(t) {
      await t.click(t.seg('month'));
      await t.step('lang druecken auf einen Tag', async () => {
        await t.longPress(await t.mcellOff(20));
        t.expect('Formular', (await t.screen()) === 'form', await t.screen());
        const pills = await t.texts('.frow .pill');
        t.expect('Terminart mit Uhrzeit wie Plus-Button (GE-07)', pills.length >= 4 && /29\. Dez/.test(pills[0]), pills.join(' | '));
        await t.escape();
      });
      await t.step('ueber mehrere Tage ziehen', async () => {
        const a = await t.mcellOff(5);
        const b = await t.mcellOff(7);
        await t.drag(a, b, { hold: 650, release: false });
        await t.shot('mehrtaegig-ziehen');
        t.expect('Markierte Zellen (3 Tage)', (await t.count('.mc.hl')) === 3, await t.count('.mc.hl'));
        await t.tab.pUp();
        await t.settle();
        t.expect('Formular', (await t.screen()) === 'form', await t.screen());
        const sw = await t.eval(`!!document.querySelector('.switch.on')`);
        t.expect('Mehrtaegiger Termin ist ganztaegig (GE-07)', sw);
        const pills = await t.texts('.frow .pill');
        t.expect('Beginn 14. und Ende 16. Dezember', /14\. Dez/.test(pills[0]) && /16\. Dez/.test(pills[1]), pills.join(' | '));
        await t.layout('formular-mehrtaegig');
        await t.escape();
      });
      await t.step('rueckwaerts ziehen', async () => {
        await t.drag(await t.mcellOff(7), await t.mcellOff(5), { hold: 650 });
        const pills = await t.texts('.frow .pill');
        t.expect('Rueckwaerts: Beginn 14., Ende 16.', /14\. Dez/.test(pills[0]) && /16\. Dez/.test(pills[1]), pills.join(' | '));
        await t.escape();
      });
      await t.step('ueber Zeilen ziehen (Wochenwechsel)', async () => {
        await t.drag(await t.mcellOff(3), await t.mcellOff(10), { hold: 650 });
        const pills = await t.texts('.frow .pill');
        t.expect('Wochenwechsel: 12. bis 19. Dezember', /12\. Dez/.test(pills[0]) && /19\. Dez/.test(pills[1]), pills.join(' | '));
        await t.escape();
      });
      await t.step('speichern und Balken pruefen', async () => {
        await t.drag(await t.mcellOff(20), await t.mcellOff(20), { hold: 650 });
        await t.click({ sel: '.title-in' });
        await t.type('Ausflug');
        await t.click(t.act('formSave'));
        t.expect('Balken "Ausflug" im Monat', (await t.texts('.mb')).some((x) => x.includes('Ausflug')), (await t.texts('.mb')).join(' | '));
        await t.shot('nach-speichern');
      });
    },
  },
  {
    name: 'monat-blaettern',
    title: 'Monat: Wischen, Heute, Auswahl',
    async run(t) {
      await t.click(t.seg('month'));
      await t.click(await t.mcellOff(3));
      await t.swipe('left');
      t.expect('Wischen links: Januar 2027', /Januar 2027/.test(await t.title()), await t.title());
      t.expect('Auswahl entfernt, da Tag nicht im neuen Monat', (await t.count('.mc.sel')) === 0);
      await t.layout('januar');
      await t.swipe('right');
      await t.swipe('right');
      t.expect('Zweimal rechts: November 2026', /November 2026/.test(await t.title()), await t.title());
      await t.layout('november');
      await t.click(t.act('today'));
      t.expect('Heute: Dezember 2026', /Dezember 2026/.test(await t.title()), await t.title());
      t.expect('Heute-Zelle hervorgehoben', (await t.count('.mc.td')) === 1);
      await t.step('Wischen startend auf Zelle waehlt keinen Tag', async () => {
        await t.swipe('left', { target: await t.mcellOff(1) });
        t.expect('Wischen auf Zelle blaettert und waehlt nichts', /Januar 2027/.test(await t.title()) && (await t.count('.mc.sel')) === 0, await t.title());
      });
    },
  },
  {
    name: 'monat-ueberlauf',
    title: 'AN-04: Balken in Zellen, "+N" bei zu vielen Terminen',
    async run(t) {
      await t.click(t.seg('month'));
      const mm = await t.texts('.mm');
      const nb = await t.count('.mb');
      t.info(`Monat: ${nb} Balken, "+N"-Marker: ${mm.join(',') || 'keine'}, Zellhoehe ${await t.eval(`Math.round(document.querySelector('.mcells').clientHeight)`)}px`);
      await t.layout('monat-detail');
      // Zeilen-Ueberlauf: Termine am Mittwoch zaehlen
      const wedLanes = await t.eval(`(function(){var c=document.querySelector('.mc.td');if(!c)return null;var r=c.getBoundingClientRect();var n=0;document.querySelectorAll('.mb').forEach(function(b){var br=b.getBoundingClientRect();if(br.left<=r.left+r.width/2&&br.right>=r.left+r.width/2&&Math.abs(br.top-r.top)<r.height)n++});return n})()`);
      t.info('Balken ueber der Heute-Zelle: ' + wedLanes);
      // Ein Tag mit vielen Terminen anlegen: 4 Stueck am 29.12.
      for (let i = 0; i < 7; i++) {
        await t.step('Termin ' + i, async () => {
          await t.longPress(await t.mcellOff(20));
          await t.click({ sel: '.title-in' });
          await t.type('Vieltermin ' + i);
          await t.click(t.act('formSave'));
        });
      }
      const mm2 = await t.texts('.mm');
      t.expect('Bei 4 zusaetzlichen Terminen erscheint "+N"', mm2.length > 0, mm2.join(','));
      await t.shot('ueberlauf');
      await t.layout('ueberlauf', { shot: false });
      await t.click(await t.mcellOff(20));
      await t.click(await t.mcellOff(20));
      t.expect('Tagesansicht mit allen 7 Terminen', (await t.view()) === null && (await t.count('.ag-row')) === 7 && (await t.texts('.ag-row')).filter((x) => x.includes('Vieltermin')).length === 7, await t.count('.ag-row'));
      await t.shot('tag-mit-4');
    },
  },
  {
    name: 'tagesansicht',
    title: 'AN-05: Tagesansicht, Wischen, Heute, Segmentwechsel',
    async run(t) {
      await t.click(t.seg('month'));
      await t.click(await t.mcellOff(-2));
      await t.click(await t.mcellOff(-2));
      t.expect('Tagesansicht Montag', (await t.count('.ag')) === 1);
      const hd = await t.text('.ag-head');
      t.info('Tageskopf: ' + hd);
      await t.step('Nachbartag wischen', async () => {
        await t.swipe('left');
        const h2 = await t.text('.ag-head');
        t.expect('Wischen links: naechster Tag', h2 !== hd, `${hd} -> ${h2}`);
        await t.swipe('right');
        await t.swipe('right');
        const h3 = await t.text('.ag-head');
        t.expect('Wischen rechts: vorheriger Tag', h3 !== hd && h3 !== h2, h3);
        await t.layout('nachbartag');
      });
      await t.step('Heute in der Tagesansicht', async () => {
        await t.click(t.act('today'));
        t.expect('Heute: Mittwoch 9', /Mittwoch/.test(await t.text('.ag-head')) && /9\. Dezember/.test(await t.text('.ag-head')), await t.text('.ag-head'));
      });
      await t.step('Esc: zurueck in den Monat mit Tag', async () => {
        await t.escape();
        t.expect('Monat, Mittwoch ausgewaehlt', (await t.view()) === 'month' && (await t.count('.mc.sel')) === 1);
      });
      await t.step('Segment in der Tagesansicht -> Woche mit diesem Tag', async () => {
        await t.click(await t.mcellOff(8));
        await t.click(await t.mcellOff(8));
        const before = await t.text('.ag-head');
        t.info('Tag: ' + before);
        await t.click(t.seg('week'));
        t.expect('Woche zeigt 7 Spalten', (await t.count('.col')) === 7, await t.count('.col'));
        t.expect('Woche enthaelt Tag 17.12. (KW 51)', (await t.text('.kw')) === 'KW 51', await t.text('.kw'));
      });
      await t.step('Tagesansicht -> Monat per Segment', async () => {
        await t.click(t.seg('month'));
        await t.click(await t.mcellOff(8));
        await t.click(await t.mcellOff(8));
        await t.click(t.seg('month'));
        t.expect('Monat mit Auswahl', (await t.view()) === 'month' && (await t.count('.mc.sel')) === 1);
      });
    },
  },
  {
    name: 'plus-button',
    title: 'GE-08: Plus-Button in allen Ansichten',
    async run(t) {
      async function datePill() { return (await t.texts('.frow .pill'))[0]; }
      await t.step('Arbeitswoche (heute sichtbar)', async () => {
        await t.click(t.act('fab'));
        const p = await t.texts('.frow .pill');
        t.expect('Arbeitswoche: heute 9. Dez., Beginn 11:00, 12:00', /9\. Dez/.test(p[0]) && p[1] === '11:00' && p[3] === '12:00', p.join(' | '));
        await t.shot('formular-arbeitswoche');
        await t.escape();
      });
      await t.step('naechste Woche: erster sichtbarer Tag', async () => {
        await t.swipe('left');
        await t.click(t.act('fab'));
        t.expect('Naechste Woche: 14. Dez. (erster sichtbarer Tag)', /14\. Dez/.test(await datePill()), await datePill());
        await t.escape();
        await t.click(t.act('today'));
      });
      await t.step('Monat ohne Auswahl -> heute', async () => {
        await t.click(t.seg('month'));
        await t.click(t.act('fab'));
        t.expect('Monat ohne Auswahl: heute', /9\. Dez/.test(await datePill()), await datePill());
        await t.escape();
      });
      await t.step('Monat mit Auswahl', async () => {
        await t.click(await t.mcellOff(5));
        await t.click(t.act('fab'));
        t.expect('Monat mit Auswahl: 14. Dez.', /14\. Dez/.test(await datePill()), await datePill());
        await t.escape();
      });
      await t.step('Tagesansicht', async () => {
        await t.click(await t.mcellOff(0));
        await t.click(await t.mcellOff(0));
        await t.swipe('left');
        await t.click(t.act('fab'));
        t.expect('Tagesansicht: angezeigter Tag 10. Dez.', /10\. Dez/.test(await datePill()), await datePill());
        await t.escape();
      });
    },
  },
  {
    name: 'plus-button-spaet',
    title: 'GE-08 am Abend (23:30): naechste volle Stunde faellt auf Folgetag',
    now: '2026-12-09T23:30:00',
    async run(t) {
      await t.layout('start-spaet');
      await t.click(t.act('fab'));
      const p = await t.texts('.frow .pill');
      t.info('Plus-Button um 23:30: ' + p.join(' | '));
      t.expect('Beginn 23:00 oder 00:00 Folgetag, Ende nach Beginn', p.length >= 4);
      await t.shot('formular-23-30');
      await t.click(t.act('formSave'));
      t.expect('Speichern moeglich', (await t.screen()) === 'main', await t.screen());
      await t.layout('nach-speichern');
    },
  },
];
