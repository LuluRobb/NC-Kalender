// Szenarien: Gesten in Arbeitswoche/Woche (Blaettern, Zoom, Anlegen, Verschieben, Dauer).
// Spaltenindex in der Arbeitswoche: 0 = Montag ... 4 = Freitag. Heute (Teststandard) ist Mittwoch, 09.12.2026, 10:20.
export const scenarios = [
  {
    name: 'blaettern-woche',
    title: 'Wischen blaettert Woche, Wischen ueber Termin, kurzes/langsames Wischen',
    async run(t) {
      const kw0 = await t.text('.kw');
      await t.step('links wischen', async () => {
        await t.swipe('left');
        const kw1 = await t.text('.kw');
        t.expect('Wischen nach links: naechste KW', kw1 === 'KW 51', `${kw0} -> ${kw1}`);
        await t.shot('kw51');
      });
      await t.step('rechts wischen x2', async () => {
        await t.swipe('right');
        await t.swipe('right');
        const kw = await t.text('.kw');
        t.expect('zweimal rechts: KW 49', kw === 'KW 49', kw);
      });
      await t.step('Heute', async () => {
        await t.click(t.act('today'));
        t.expect('Heute: KW 50', (await t.text('.kw')) === 'KW 50');
      });
      await t.step('Wischen startet auf einem Termin', async () => {
        await t.swipe('left', { target: t.ev('Mittagessen') });
        t.expect('Wischen ueber Termin blaettert (oeffnet keine Detailansicht)', (await t.screen()) === 'main' && (await t.text('.kw')) === 'KW 51', (await t.screen()) + ' ' + (await t.text('.kw')));
        await t.click(t.act('today'));
      });
      await t.step('kurzes Wischen (20 px) blaettert nicht', async () => {
        await t.swipe('left', { dist: 20 });
        t.expect('20 px Wischen blaettert nicht', (await t.text('.kw')) === 'KW 50', await t.text('.kw'));
      });
      await t.step('langsames Wischen (100 px in 1 s)', async () => {
        await t.swipe('left', { dist: 100, steps: 10, stepMs: 100 });
        t.expect('langsames Wischen 100 px blaettert', (await t.text('.kw')) === 'KW 51', await t.text('.kw'));
        await t.click(t.act('today'));
      });
      await t.step('Wischen im Tageskopf und in Ganztagsleiste', async () => {
        await t.swipe('left', { target: '.wk-head .dhs' });
        t.expect('Wischen im Tageskopf blaettert', (await t.text('.kw')) === 'KW 51', await t.text('.kw'));
        await t.click(t.act('today'));
        await t.swipe('left', { target: '.wk-ad .bars', y: undefined });
        t.expect('Wischen in der Ganztagsleiste blaettert', (await t.text('.kw')) === 'KW 51', await t.text('.kw'));
      });
      await t.layout('ende');
    },
  },
  {
    name: 'scroll-zoom',
    title: 'Scrollen der Zeitachse, Zoom per Strg+Mausrad bzw. Pinch',
    async run(t) {
      const h0 = await t.hourH();
      const st0 = await t.scrollTop();
      await t.step('Mausrad scrollt', async () => {
        if (t.mode === 'mouse') {
          await t.wheel('.wk-scroll', 300);
          const st1 = await t.scrollTop();
          t.expect('Mausrad scrollt die Zeitachse', st1 > st0, `${st0} -> ${st1}`);
        } else {
          await t.drag({ sel: '.wk-scroll', fy: 0.7 }, { sel: '.wk-scroll', fy: 0.3 }, { steps: 10 });
          const st1 = await t.scrollTop();
          t.expect('Ziehen am Touch scrollt die Zeitachse', st1 !== st0, `${st0} -> ${st1}`);
        }
      });
      await t.step('hineinzoomen', async () => {
        await t.zoom('in');
        const h1 = await t.hourH();
        t.expect('Zoom hinein vergroessert Stundenhoehe', h1 > h0, `${h0} -> ${h1}`);
        await t.shot('zoom-hinein');
        await t.layout('zoom-hinein', { shot: false });
      });
      await t.step('herauszoomen bis Minimum', async () => {
        for (let i = 0; i < 4; i++) await t.zoom('out', '.wk-scroll', 6);
        const h2 = await t.hourH();
        const vis = await t.eval(`document.querySelector('.wk-scroll').clientHeight`);
        t.expect('Minimal-Zoom: 24 Stunden passen (ungefaehr) in den Sichtbereich', h2 * 24 <= vis + 30, `Stundenhoehe ${h2}, Sicht ${vis}`);
        await t.shot('zoom-minimum');
        await t.layout('zoom-minimum', { shot: false });
        const sb = await t.eval(`(function(){var s=document.querySelector('.wk-scroll');return s.scrollHeight>s.clientHeight+1})()`);
        t.info('Bei Minimal-Zoom scrollt die Zeitachse noch: ' + sb);
      });
      await t.step('maximaler Zoom', async () => {
        for (let i = 0; i < 6; i++) await t.zoom('in', '.wk-scroll', 8);
        const h3 = await t.hourH();
        t.expect('Maximaler Zoom begrenzt (<= 170)', h3 <= 170.5, h3);
        await t.shot('zoom-maximum');
      });
      await t.step('Zoom bleibt nach Ansichtswechsel erhalten', async () => {
        const hb = await t.hourH();
        await t.click(t.seg('week'));
        const h4 = await t.hourH();
        t.expect('Zoom bleibt in Woche erhalten', Math.abs(h4 - hb) < 0.1, hb + ' -> ' + h4);
      });
    },
  },
  {
    name: 'tippen-frei',
    title: 'GE-01: Tippen auf freie Zeit/Tageskopf tut nichts; Tippen auf Termin oeffnet Detail',
    async run(t) {
      await t.step('freie Zeit', async () => {
        await t.click(await t.slot(1, '15:00'));
        t.expect('Tippen auf freie Zeit: nichts passiert', (await t.screen()) === 'main' && !(await t.dialog()));
      });
      await t.step('Tageskopf', async () => {
        await t.click({ sel: '.dh', index: 1 });
        t.expect('Tippen auf Tageskopf: nichts passiert', (await t.screen()) === 'main' && !(await t.dialog()));
      });
      await t.step('Termin', async () => {
        await t.click(t.ev('Mittagessen'));
        t.expect('Tippen auf Termin oeffnet Detailansicht', (await t.screen()) === 'detail', await t.screen());
        await t.escape();
        t.expect('Esc aus Detail zurueck in die Wochenansicht', (await t.screen()) === 'main');
      });
      await t.step('Ganztagsbalken', async () => {
        await t.click(t.bar('Geburtstag'));
        t.expect('Tippen auf Ganztagsbalken oeffnet Detailansicht', (await t.screen()) === 'detail');
        await t.shot('detail-ganztag');
        await t.escape();
      });
    },
  },
];
