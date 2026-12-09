// Szenarien: Startansicht, Umschalter, Heute-Button, Layout der drei Ansichten.
export const scenarios = [
  {
    name: 'start',
    title: 'Startansicht Arbeitswoche, Layout, Zeitachse',
    async run(t) {
      await t.layout('start');
      t.expect('Umschalter zeigt Arbeitswoche', (await t.view()) === 'work');
      t.expect('5 Tagesspalten', (await t.count('.col')) === 5, 'Spalten: ' + (await t.count('.col')));
      t.expect('Jetzt-Linie vorhanden', await t.exists('#nowline'));
      const st = await t.scrollTop();
      const h = await t.hourH();
      const now = await t.nowInfo();
      const vis = await t.eval(`document.querySelector('.wk-scroll').clientHeight`);
      // Anforderung AN-07: aktuelle Uhrzeit etwas oberhalb der senkrechten Mitte
      const y = (now.h * 60 + now.m) / 60 * h - st;
      t.expect('Uhrzeit etwas oberhalb der Mitte (AN-07)', y > 0.25 * vis && y < 0.5 * vis, `Linie bei ${Math.round(y)}px von ${vis}px Sichtbereich`);
      t.expect('Titel zeigt Monat und KW', /Dezember 2026/.test(await t.title()) && /KW 50/.test(await t.title()), await t.title());
    },
  },
  {
    name: 'umschalter',
    title: 'Arbeitswoche / Woche / Monat umschalten, Heute',
    async run(t) {
      await t.click(t.seg('week'));
      t.expect('Woche: 7 Spalten', (await t.count('.col')) === 7);
      await t.layout('woche');
      await t.click(t.seg('month'));
      t.expect('Monat: Raster sichtbar', await t.exists('.mgrid'));
      await t.layout('monat');
      await t.click(t.seg('work'));
      t.expect('zurueck in Arbeitswoche: 5 Spalten', (await t.count('.col')) === 5);
      await t.click(t.seg('work'));
      t.expect('erneutes Tippen auf aktives Segment aendert nichts', (await t.count('.col')) === 5);
      // Heute
      await t.swipe('left');
      await t.swipe('left');
      const t1 = await t.title();
      await t.click(t.act('today'));
      const t2 = await t.title();
      t.expect('Heute springt zurueck (Titel/KW aendert sich)', t1 !== t2, `${t1} -> ${t2}`);
      t.expect('Heute: aktuelle Woche, Jetzt-Linie wieder da', await t.exists('#nowline'));
    },
  },
];
