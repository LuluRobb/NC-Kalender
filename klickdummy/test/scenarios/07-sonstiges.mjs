// Szenarien: Seitenpanel, mobiles Seiten-Scrollen, viele Ganztagstermine, Randzeiten, Jahreswechsel, lange Titel.
export const scenarios = [
  {
    name: 'seitenpanel',
    title: 'Seitenpanel "Bedienhilfe": keine Scrollbar bei 1000 px Hoehe, Schublade in schmalen Fenstern, Seite scrollt nie (Befund 9, 18)',
    async run(t) {
      await t.layout('gesamt', { full: true });
      const g = await t.eval(`(function(){var p=document.getElementById('panel'),ph=document.getElementById('phone'),tg=document.getElementById('demoToggle');
        var a=p.getBoundingClientRect(),b=ph.getBoundingClientRect(),d=document.documentElement;
        return {panel:[Math.round(a.left),Math.round(a.top),Math.round(a.width),Math.round(a.height)],phone:[Math.round(b.left),Math.round(b.top),Math.round(b.width),Math.round(b.height)],
          sh:p.scrollHeight,ch:p.clientHeight,drawer:!!tg&&getComputedStyle(tg).display!=='none',ih:innerHeight,iw:innerWidth,dsh:d.scrollHeight,dsw:d.scrollWidth}})()`);
      t.info('Panel/Telefon-Geometrie: ' + JSON.stringify(g));
      t.expect('Die Seite selbst scrollt nicht (Hoehe und Breite passen ins Fenster)', g.dsh <= g.ih + 1 && g.dsw <= g.iw + 1, 'Dokument ' + g.dsw + 'x' + g.dsh + ' Fenster ' + g.iw + 'x' + g.ih);
      if (!g.drawer) {
        t.expect('Seitenpanel steht neben dem Handy, nicht darunter', g.panel[0] >= g.phone[0] + g.phone[2] - 1, JSON.stringify(g));
        if (g.ih >= 1000) t.expect('Seitenpanel braucht bei >= 1000 px Fensterhoehe keine eigene Scrollbar', g.sh <= g.ch + 1, 'scrollHeight ' + g.sh + ' / clientHeight ' + g.ch);
        const reachable = await t.eval(`(function(){var b=document.querySelector('#panel [data-act="reset"]');var r=b.getBoundingClientRect();return r.top>=0&&r.bottom<=innerHeight})()`);
        t.expect('"Zuruecksetzen" ist ohne Scrollen sichtbar', reachable);
      } else {
        t.expect('Demo-Schalter in der Statusleiste sichtbar', await t.eval(`(function(){var r=document.getElementById('demoToggle').getBoundingClientRect();return r.width>0&&r.right<=innerWidth&&r.top>=0})()`));
        await t.click('#demoToggle', { settle: 450 });
        await t.eval(`document.querySelector('#panel [data-act="reset"]').scrollIntoView({block:'center'})`);
        await t.wait(150);
        await t.shot('schublade-offen');
        const o = await t.eval(`(function(){var b=document.querySelector('#panel [data-act="reset"]').getBoundingClientRect(),p=document.getElementById('panel').getBoundingClientRect();return {top:b.top,bottom:b.bottom,ih:innerHeight,ptop:p.top}})()`);
        t.expect('Geoeffnete Schublade: "Zuruecksetzen" liegt im Fenster', o.top >= 0 && o.bottom <= o.ih + 1, JSON.stringify(o));
        t.expect('Schublade verdeckt hoechstens 70 % des Fensters', o.ptop >= o.ih * 0.3 - 1, JSON.stringify(o));
        await t.layout('schublade', { shot: false });
        await t.escape();
        t.expect('Esc schliesst die Schublade', await t.eval(`!document.body.classList.contains('demo-open')`));
        await t.click('#demoToggle', { settle: 450 });
        await t.click({ x: 60, y: 72 }, { settle: 450 });
        t.expect('Tippen ins Handy schliesst die Schublade', await t.eval(`!document.body.classList.contains('demo-open')`));
        await t.panel('remind');
        t.expect('Demo-Aktion aus der Schublade wirkt (Benachrichtigung) und die Schublade schliesst', (await t.exists('#hun')) && (await t.eval(`!document.body.classList.contains('demo-open')`)));
      }
    },
  },
  {
    name: 'mobil-seite-scrollt',
    title: 'Mobil: senkrechtes Ziehen im Telefon scrollt die Seite nicht (Befund 2)',
    viewports: ['mobile', 'klein'],
    async run(t) {
      const doc = () => t.eval('window.scrollY + "/" + document.scrollingElement.scrollTop + "/" + (document.scrollingElement.scrollHeight - innerHeight)');
      t.expect('Dokument ist nicht hoeher als das Fenster', (await doc()).endsWith('/0'), await doc());
      await t.click(t.seg('month'));
      const y0 = await t.eval('window.scrollY');
      await t.drag({ sel: '.mbody', fy: 0.8 }, { sel: '.mbody', fy: 0.2 }, { steps: 12, stepMs: 20 });
      const y1 = await t.eval('window.scrollY');
      t.expect('Senkrechtes Ziehen in der Monatsansicht scrollt nicht die Seite', y1 === y0, `scrollY ${y0} -> ${y1}`);
      const ph1 = await t.eval('Math.round(document.getElementById("phone").getBoundingClientRect().top)');
      t.expect('Das Handy bleibt an seinem Platz', ph1 === 0, 'top=' + ph1);
      await t.shot('nach-ziehen-monat', { full: true });
      await t.drag({ sel: '.top', fy: 0.8 }, { sel: '.mbody', fy: 0.2 }, { steps: 12, stepMs: 20 });
      const y2 = await t.eval('window.scrollY');
      t.expect('Senkrechtes Ziehen auf der Kopfzeile scrollt nicht die Seite', y2 === 0, `scrollY ${y2}`);
      await t.click(t.seg('work'));
      await t.drag({ sel: '.wk-scroll', fy: 0.9 }, { sel: '.wk-scroll', fy: 0.1 }, { steps: 12, stepMs: 20 });
      const y3 = await t.eval('window.scrollY');
      t.expect('Ziehen in der Zeitachse scrollt nur die Zeitachse', y3 === 0, `scrollY ${y3}`);
      await t.drag({ sel: '.wk-head', fy: 0.5 }, { sel: '.wk-scroll', fy: 0.2 }, { steps: 12, stepMs: 20 });
      const y4 = await t.eval('window.scrollY');
      t.expect('Ziehen am Wochenkopf scrollt nicht die Seite', y4 === 0, `scrollY ${y4}`);
      t.expect('Das Seitenpanel liegt nicht unter dem Handy (kein Scrollen noetig)', (await doc()).endsWith('/0'), await doc());
    },
  },
  {
    name: 'ganztag-viele',
    title: 'Mehr als 3 Ganztagstermine am selben Tag: Ganztagsleiste scrollt/Ausrichtung',
    async run(t) {
      for (let i = 0; i < 4; i++) {
        await t.step('Ganztagstermin ' + i, async () => {
          await t.click(t.act('fab'));
          await t.click(t.act('formAllDay'));
          await t.click({ sel: '[data-bind="title"]' });
          await t.type('Ganztag ' + i);
          await t.click(t.act('formSave'));
        });
      }
      const lanes = await t.eval(`document.querySelectorAll('.wk-ad .bar').length`);
      t.info('Ganztags-Balken in der Leiste: ' + lanes);
      const sc = await t.eval(`(function(){var a=document.querySelector('.wk-ad');return {sh:a.scrollHeight,ch:a.clientHeight,sbw:a.offsetWidth-a.clientWidth}})()`);
      t.expect('Ganztagsleiste zeigt alle Zeilen ohne eigene Scrollbar', sc.sh <= sc.ch + 1 && sc.sbw === 0, JSON.stringify(sc));
      const inside = await t.eval(`(function(){var a=document.querySelector('.wk-ad').getBoundingClientRect();var bad=[];document.querySelectorAll('.wk-ad .bar').forEach(function(b){var r=b.getBoundingClientRect();if(r.top<a.top-0.5||r.bottom>a.bottom+0.5)bad.push(b.textContent)});return {n:document.querySelectorAll('.wk-ad .bar').length,bad:bad}})()`);
      t.expect('Alle Ganztags-Balken liegen vollstaendig in der Leiste (keine verdeckte Zeile, Befund 4)', inside.n >= 4 && inside.bad.length === 0, JSON.stringify(inside));
      await t.layout('vier-ganztag');
      await t.click(t.seg('week'));
      await t.layout('woche');
      await t.click(t.seg('month'));
      await t.layout('monat');
    },
  },
  {
    name: 'titel-lang-kw',
    title: 'Kopfzeile bei langen Monatsnamen + KW-Chip + Monatswechsel in der Woche',
    now: '2026-09-30T10:20:00',
    async run(t) {
      const ti = await t.title();
      t.info('Titel Arbeitswoche 28.9.-2.10.: ' + ti);
      await t.layout('arbeitswoche');
      await t.click(t.seg('week'));
      t.info('Titel Woche: ' + (await t.title()));
      await t.layout('woche');
      await t.click(t.seg('month'));
      await t.swipe('right');
      t.info('Titel Monat: ' + (await t.title()));
      await t.layout('monat-august');
    },
  },
  {
    name: 'jahreswechsel',
    title: 'KW 53 / Jahreswechsel: Woche 28.12.2026-03.01.2027',
    now: '2026-12-30T10:20:00',
    async run(t) {
      t.expect('KW 53 in Arbeitswoche', (await t.text('.kw')) === 'KW 53', await t.text('.kw'));
      t.info('Titel: ' + (await t.title()));
      await t.click(t.seg('week'));
      t.info('Titel Woche: ' + (await t.title()));
      await t.layout('woche');
      await t.click(t.seg('month'));
      const kws = await t.texts('.kwc');
      t.info('KW-Spalte Dezember: ' + kws.join(','));
      t.expect('KW-Spalte Dezember 2026: 49 bis 53', kws.join(',') === '49,50,51,52,53', kws.join(','));
      await t.layout('monat');
      await t.swipe('left');
      t.info('Titel Januar: ' + (await t.title()));
      const kws2 = await t.texts('.kwc');
      t.expect('KW-Spalte Januar 2027: 53,1,2,3,4', kws2.join(',').startsWith('53,1,2,3,4'), kws2.join(','));
    },
  },
  {
    name: 'mitternacht',
    title: 'Startzeit kurz nach Mitternacht: Scrollposition, Jetzt-Linie, Beispieltermin',
    now: '2026-12-09T00:05:00',
    async run(t) {
      await t.layout('start');
      t.expect('Jetzt-Linie sichtbar am oberen Rand', await t.exists('#nowline'));
      const st = await t.scrollTop();
      t.expect('Scrollposition 0 (nicht negativ)', st === 0, st);
      await t.panel('remind');
      t.info('Erinnerungstext: ' + (await t.text('#hun')));
    },
  },
];
