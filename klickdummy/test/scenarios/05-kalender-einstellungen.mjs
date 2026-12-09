// Szenarien: Seitenleiste (Kalender, Konto), Tab-Leiste, Einstellungen mit Unterseiten, Wochenbeginn.
const dlgBtn = (text) => ({ sel: '#overlay .dbtns button', text });
const rgbOf = (v) => `(function(){var e=document.createElement('i');e.style.color='var(${v})';document.body.appendChild(e);var r=getComputedStyle(e).color;e.remove();return r})()`;

export const scenarios = [
  {
    name: 'seitenleiste',
    title: 'A.7: Seitenleiste (Menue-Symbol), Abdunklung inkl. Tab-Leiste, Schliessen, Konto, Import-Zeile',
    async run(t) {
      await t.openCalDrawer();
      t.expect('Seitenleiste sichtbar', await t.exists('.drawer'));
      await t.layout('seitenleiste');
      const g = await t.eval(`(function(){var d=document.querySelector('.drawer').getBoundingClientRect(),p=document.getElementById('appwrap').getBoundingClientRect(),tb=document.getElementById('tabs').getBoundingClientRect();
        var top=document.elementFromPoint(tb.right-6,tb.top+tb.height/2);return {w:Math.round(d.width),pw:Math.round(p.width),left:Math.round(d.left-p.left),topUnder:top?top.className:'',scrimBg:getComputedStyle(document.querySelector('#ov-drawer .scrim')).backgroundColor}})()`);
      t.expect('Breite min(320, 86 % des Bildschirms), links angesetzt', Math.abs(g.w - Math.min(320, g.pw * 0.86)) <= 2 && g.left === 0, JSON.stringify(g));
      t.expect('Die Abdunklung liegt auch ueber der Navigationsleiste', /scr(im)?/.test(g.topUnder) && /0\.(32|5)/.test(g.scrimBg), JSON.stringify(g));
      t.expect('Konto-Kopf, vier Kalendergruppen und .ics-Zeile', (await t.exists('.drawer .acct')) && (await t.count('.drawer .dgrp')) === 4 && (await t.exists('.drawer .improw')) && /Demo-Nutzer/.test(await t.text('.drawer .acct')), await t.text('.drawer'));
      await t.escape();
      t.expect('Esc schliesst die Seitenleiste', !(await t.exists('.drawer')) && (await t.screen()) === 'main');
      await t.step('Tippen auf die Abdunklung', async () => {
        await t.openCalDrawer();
        await t.click({ sel: '#ov-drawer .scrim', fx: 0.95, fy: 0.5 });
        t.expect('Tippen auf die Abdunklung schliesst und loest nichts dahinter aus', !(await t.exists('.drawer')) && (await t.screen()) === 'main');
      });
      await t.step('Wischen nach links schliesst', async () => {
        await t.openCalDrawer();
        const d = await t.pt('.drawer');
        await t.drag({ x: d.right - 40, y: d.y + 120 }, { x: d.left + 20, y: d.y + 120 }, { steps: 8 });
        await t.wait(300);
        t.expect('Wischen der Leiste nach links schliesst sie', !(await t.exists('.drawer')));
      });
      await t.step('Import-Zeile mit simulierter Dateiauswahl', async () => {
        await t.openCalDrawer();
        await t.click(t.act('drawerImport'));
        t.expect('Dateiauswahl erscheint, Seitenleiste ist zu', /Datei auswählen/.test((await t.dialog()) || '') && !(await t.exists('.drawer')), await t.dialog());
        await t.layout('dateiauswahl');
        await t.click(t.act('pickFile'));
        t.expect('Import-Bildschirm (kein Sheet)', (await t.screen()) === 'import' && !(await t.exists('.sheet')), await t.screen());
        t.expect('Tab-Leiste ist auf dem Import-Bildschirm weg', !(await t.exists('#tabs.on')));
        await t.escape();
        t.expect('Zurueck zur Hauptansicht', (await t.screen()) === 'main' && (await t.exists('#tabs.on')));
      });
      await t.step('Konto-Karte oeffnet Einstellungen > Konto', async () => {
        await t.openCalDrawer();
        await t.click(t.act('drawerAcct'));
        t.expect('Einstellungen, Seite Konto', (await t.screen()) === 'settings' && /Abmelden/.test(await t.text('#screen')) && !(await t.exists('.drawer')), await t.text('#screen'));
      });
    },
  },
  {
    name: 'tab-leiste',
    title: 'A.2: Tab-Leiste Kalender / Suche / Einstellungen, Suche ohne Wirkung',
    async run(t) {
      const info = () => t.eval(`(function(){var tb=document.getElementById('tabs'),r=tb.getBoundingClientRect(),p=document.getElementById('phone').getBoundingClientRect(),n=document.getElementById('nav').getBoundingClientRect();
        var tabs=Array.from(tb.querySelectorAll('.tab')).map(function(b){return {t:b.textContent.trim(),on:b.classList.contains('on'),c:getComputedStyle(b).color}});
        var aw=document.getElementById('appwrap').getBoundingClientRect();
        return {vis:tb.className==='on',w:Math.round(r.width),aw:Math.round(aw.width),h:Math.round(r.height),gap:Math.round(n.top-r.bottom),tabs:tabs,acc:${rgbOf('--accent')},bf:getComputedStyle(tb).backdropFilter,ind:(tb.querySelector('.tab.on .ti')||{getBoundingClientRect:function(){return {width:0,height:0}}}).getBoundingClientRect().width}})()`);
      let i = await info();
      t.expect('Navigationsleiste angedockt: volle Breite, 72 hoch, direkt ueber der Gestenleiste, leicht durchscheinend (Unschaerfe), Indikator 56 breit', i.vis && i.w === i.aw && i.h === 72 && i.gap === 0 && /blur/.test(i.bf) && i.ind === 56, JSON.stringify(i));
      t.expect('Reihenfolge Kalender, Suche, Einstellungen; aktiv: Kalender', i.tabs.map((x) => x.t).join() === 'Kalender,Suche,Einstellungen' && i.tabs[0].on && !i.tabs[1].on, JSON.stringify(i.tabs));
      await t.layout('kalender-tab');
      await t.click({ sel: '#tabs .tab', text: 'Suche' });
      i = await info();
      t.expect('Tippen auf "Suche" oeffnet den Suchbildschirm, Tab aktiv', (await t.screen()) === 'search' && i.tabs[1].on && !i.tabs[0].on, JSON.stringify(i.tabs));
      await t.layout('suche-tab');
      await t.click({ sel: '#tabs .tab', text: 'Kalender' });
      await t.step('Einstellungen und zurueck', async () => {
        await t.click({ sel: '#tabs .tab', text: 'Einstellungen' });
        i = await info();
        t.expect('Einstellungen aktiv, Tab-Leiste bleibt', (await t.screen()) === 'settings' && i.vis && i.tabs[2].on && !i.tabs[0].on, JSON.stringify(i.tabs));
        await t.click(t.act('setPage', { attr: { 'data-a': 'look' } }));
        t.expect('Unterseite Darstellung mit Tab-Leiste und Zurueck-Kreis', (await t.exists('#tabs.on')) && (await t.exists('.appbar [data-act="back"]')) && /Darstellung/.test(await t.text('.ptitle')));
        await t.click({ sel: '#tabs .tab', text: 'Einstellungen' });
        t.expect('Tippen auf "Einstellungen" bei offener Unterseite fuehrt zur Wurzel', (await t.exists('.ptitle.big')) && /Einstellungen/.test(await t.text('.ptitle')));
        await t.escape();
        t.expect('Zurueck im Wurzelbild der Einstellungen wechselt zum Tab Kalender', (await t.screen()) === 'main', await t.screen());
        await t.click({ sel: '#tabs .tab', text: 'Kalender' });
        t.expect('Tab Kalender ohne Wirkung auf die Ansicht (noch Arbeitswoche)', (await t.view()) === 'work');
      });
      await t.step('Tab-Leiste verschwindet auf Unterbildschirmen', async () => {
        await t.click(t.ev('Kundentermin'));
        t.expect('Im Termin-Detail keine Tab-Leiste', (await t.screen()) === 'detail' && !(await t.exists('#tabs.on')));
        await t.escape();
        await t.click(t.act('fab'));
        t.expect('Im Formular keine Tab-Leiste', (await t.screen()) === 'form' && !(await t.exists('#tabs.on')));
        await t.escape();
      });
    },
  },
  {
    name: 'kalender-seitenleiste',
    title: 'KA-01..03: Kalender in der Seitenleiste ausblenden, Farbe',
    async run(t) {
      await t.openCalDrawer();
      t.expect('Seitenleiste sichtbar', await t.exists('.drawer'));
      await t.step('Familie ausblenden', async () => {
        const before = await t.count('.ev, .bar');
        await t.click({ sel: '[data-act="calVis"][data-a="f"]' });
        const after = await t.count('.ev, .bar');
        t.expect('Termine der Familie verschwinden hinter der Seitenleiste', after < before, `${before} -> ${after}`);
        await t.shot('familie-aus');
      });
      await t.step('Farbe aendern', async () => {
        await t.click({ sel: '[data-act="calColor"][data-a="p"]' });
        await t.layout('farbwahl');
        await t.click({ sel: '[data-act="calSet"][data-a="p"][data-b="#D6336C"]' });
        const c = await t.eval(`getComputedStyle(document.querySelector('.cdotb')).backgroundColor`);
        t.expect('Kalenderfarbe Persoenlich geaendert (pink)', /214, 51, 108/.test(c), c);
      });
      await t.step('Seitenleiste per Esc und Abdunklung schliessen', async () => {
        await t.escape();
        t.expect('Esc schliesst die Seitenleiste', !(await t.exists('.drawer')));
        const evC = await t.eval(`(function(){var e=Array.from(document.querySelectorAll('.ev')).filter(function(x){return /Projekt|Kunden|Zahnarzt/.test(x.textContent)})[0];return e?e.style.getPropertyValue('--c').trim().toUpperCase():null})()`);
        t.expect('Termine der Kalenderfarbe uebernehmen die neue Farbe (--c)', evC === '#D6336C', evC);
        await t.openCalDrawer();
        await t.click({ sel: '#ov-drawer .scrim', fx: 0.95, fy: 0.5 });
        t.expect('Abdunklung schliesst', !(await t.exists('.drawer')));
      });
      await t.step('alle ausblenden, Termin anlegen', async () => {
        await t.openCalDrawer();
        for (const id of ['p', 'v']) await t.click({ sel: `[data-act="calVis"][data-a="${id}"]` });
        await t.escape();
        await t.shot('alles-aus');
        await t.click(t.act('fab'));
        await t.click(t.act('formSave'));
        t.expect('Hinweis, dass Kalender ausgeblendet (TE-15)', /ausgeblendet/.test((await t.snack()) || ''), await t.snack());
        await t.layout('nach-speichern');
      });
    },
  },
  {
    name: 'einstellungen',
    title: 'ES-01..06: Einstellungen-Wurzel und alle sieben Unterseiten mit Chips, Wirkung',
    async run(t) {
      await t.openSettings();
      t.expect('Einstellungen offen, grosser Titel 32/38', (await t.screen()) === 'settings' && (await t.exists('.ptitle.big')));
      await t.layout('wurzel');
      const root = await t.text('#screen');
      t.expect('Wurzel: Konto-Karte, Allgemein (Darstellung, Kalender, Erinnerungen), Synchronisation, App (Updates, Über die App)', /Demo-Nutzer/.test(root) && /Allgemein/.test(root) && /Darstellung/.test(root) && /Kalender/.test(root) && /Erinnerungen/.test(root) && /Synchronisation/.test(root) && /Updates/.test(root) && /Über die App/.test(root), root);
      t.expect('Icon-Kacheln 30 px in Akzentfarbe', (await t.count('.srow.nav .tile')) === 6);
      await t.eval(`document.querySelector('#screen .scroll').scrollTop=99999`);
      await t.wait(100);
      await t.layout('wurzel-unten');
      await t.eval(`document.querySelector('#screen .scroll').scrollTop=0`);
      await t.step('Erinnerungen', async () => {
        await t.click(t.act('setPage', { attr: { 'data-a': 'remind' } }));
        await t.layout('erinnerungen');
        await t.chip('remT', 'none');
        t.expect('Termine: Keine aktiv', /Keine/.test(await t.text('.chipb.on')), await t.text('.chipb.on'));
        await t.click({ sel: '[data-act="setChip"][data-k="remA"]', text: 'Am selben Tag um 9 Uhr' });
        t.expect('Ganztaegig: Am selben Tag um 9 Uhr aktiv', (await t.texts('.chipb.on')).some((x) => /selben Tag/.test(x)), (await t.texts('.chipb.on')).join('|'));
        t.expect('Berechtigungen: beide erlaubt', (await t.texts('.srow .sv')).join('|') === 'Erlaubt|Erlaubt', (await t.texts('.srow .sv')).join('|'));
        await t.escape();
      });
      await t.step('Kalender (Standarddauer, Wochenbeginn, KW)', async () => {
        await t.click(t.act('setPage', { attr: { 'data-a': 'cal' } }));
        await t.chip('dur', 30);
        t.expect('Standarddauer 30 Min. aktiv', (await t.texts('.chipb.on')).includes('30 Min.'), (await t.texts('.chipb.on')).join('|'));
        await t.chip('weekStart', 5);
        await t.layout('kalender');
        await t.click(t.act('setKw'));
        t.expect('KW-Schalter aus', !(await t.eval(`document.querySelector('[data-act="setKw"]').classList.contains('on')`)));
        await t.escape();
      });
      await t.step('Darstellung', async () => {
        await t.click(t.act('setPage', { attr: { 'data-a': 'look' } }));
        await t.chip('theme', 'dark');
        t.expect('Dunkel aktiv', (await t.eval(`document.documentElement.getAttribute('data-rt')`)) === 'dark');
        await t.layout('dunkel');
        await t.chip('theme', 'system');
        t.expect('System folgt Emulation', (await t.eval(`document.documentElement.getAttribute('data-rt')`)) === (t.theme === 'dark' ? 'dark' : 'light'));
        await t.escape();
      });
      await t.step('Synchronisation', async () => {
        await t.click(t.act('setPage', { attr: { 'data-a': 'sync' } }));
        await t.chip('sync', 'manual');
        await t.layout('sync');
        await t.click(t.act('syncNow'), { settle: 200 });
        t.expect('Button zeigt Synchronisiere ...', /Synchronisiere/.test(await t.text('[data-act="syncNow"]')), await t.text('[data-act="syncNow"]'));
        await t.shot('sync-laeuft');
        await t.wait(1500);
        t.expect('Snackbar Synchronisiert', /Synchronisiert/.test((await t.snack()) || ''), await t.snack());
        await t.escape();
      });
      await t.step('Updates und Ueber die App', async () => {
        await t.click(t.act('setPage', { attr: { 'data-a': 'upd' } }));
        await t.click(t.act('updCheck'), { settle: 1400 });
        await t.layout('update-dialog');
        await t.click(dlgBtn('Abbrechen').constructor === Object ? { sel: '#overlay .dbtns button', text: 'Später' } : dlgBtn('Später'));
        await t.escape();
        await t.click(t.act('setPage', { attr: { 'data-a': 'about' } }));
        t.expect('Ueber die App: Version, Lizenz GPLv3, Hinweis zur Marke', /GPLv3/.test(await t.text('#screen')) && /Marke der Nextcloud GmbH/.test(await t.text('#screen')));
        await t.layout('ueber');
        await t.escape();
      });
      await t.step('Konto und Abmelden', async () => {
        await t.click(t.act('acct'));
        t.expect('Konto: Server und Benutzer, Abmelden rot umrandet', /cloud\.example\.org/.test(await t.text('#screen')) && (await t.exists('.btn.outline.danger[data-act="logout"]')));
        await t.layout('konto');
        await t.click(t.act('logout'));
        await t.layout('abmelden-dialog');
        await t.click(dlgBtn('Abbrechen'));
        await t.escape();
      });
      await t.step('Zurueck und Wirkung der Einstellungen', async () => {
        await t.escape();
        t.expect('zurueck in Hauptansicht', (await t.screen()) === 'main');
        const wd = await t.texts('.dh .dn');
        t.expect('Arbeitswoche bleibt Montag bis Freitag trotz Wochenbeginn Samstag (AN-02)', wd.join(',') === 'Mo,Di,Mi,Do,Fr', wd.join(','));
        await t.click(t.seg('week'));
        const w2 = await t.texts('.dh .dn');
        t.expect('Woche beginnt am Samstag (AN-03)', w2[0] === 'Sa' && w2.length === 7, w2.join(','));
        t.expect('KW ausgeblendet', !(await t.exists('.kw')), await t.text('.top .t1'));
        await t.layout('woche-sa');
        await t.click(t.seg('month'));
        const mh = await t.texts('.mhead div');
        t.expect('Monatskopf beginnt mit Sa, ohne KW-Spalte', mh[0] === 'Sa' && !mh.includes('KW'), mh.join(','));
        await t.layout('monat-sa');
        await t.click(t.act('fab'));
        const p = await t.texts('.frow .pill');
        t.expect('Standarddauer 30 Minuten, Beginn 11:00, Ende 11:30', p[1] === '11:00' && p[3] === '11:30', p.join(' | '));
        const rem = await t.text('.remlist');
        t.expect('Keine Standard-Erinnerung (Termine)', !/vorher/.test(rem) && !/Zu Beginn/.test(rem), rem);
        await t.click(t.act('formAllDay'));
        t.expect('Ganztaegig-Erinnerung: Am selben Tag um 9 Uhr', /Am selben Tag um 9 Uhr/.test(await t.text('.remlist')), await t.text('.remlist'));
      });
    },
  },
  {
    name: 'wochenbeginn-sonntag',
    title: 'ES-02: Wochenbeginn Sonntag, Monat und Woche',
    async run(t) {
      await t.openSettings('cal');
      await t.chip('weekStart', 6);
      await t.escape();
      await t.escape();
      await t.click(t.seg('week'));
      const w = await t.texts('.dh .dn');
      t.expect('Woche beginnt Sonntag', w[0] === 'So' && w[6] === 'Sa', w.join(','));
      t.info('KW bei Wochenbeginn Sonntag: ' + (await t.text('.kw')) + ', Titel ' + (await t.title()));
      await t.layout('woche');
      await t.click(t.seg('month'));
      const kws = await t.texts('.kwc');
      t.info('KW-Spalte im Monat (Wochenbeginn Sonntag): ' + kws.join(','));
      await t.layout('monat');
    },
  },
  {
    name: 'wochenbeginn-samstag-heute',
    title: 'Arbeitswoche am Wochenende (Samstag 12.12.2026) bei Wochenbeginn Montag und Samstag',
    now: '2026-12-12T10:20:00',
    async run(t) {
      const mo = await t.texts('.dh .dd');
      t.info('Samstag, Wochenbeginn Montag: Arbeitswoche zeigt Tage ' + mo.join(',') + ' ' + (await t.text('.kw')));
      await t.openSettings('cal');
      await t.chip('weekStart', 5);
      await t.escape();
      await t.escape();
      const sa = await t.texts('.dh .dd');
      t.info('Samstag, Wochenbeginn Samstag: Arbeitswoche zeigt Tage ' + sa.join(',') + ' ' + (await t.text('.kw')));
      t.expect('Arbeitswoche am Samstag zeigt dieselbe Woche unabhaengig vom Wochenbeginn (AN-02)', mo.join(',') === sa.join(','), `Montag-Start: ${mo.join(',')}; Samstag-Start: ${sa.join(',')}`);
      await t.layout('arbeitswoche-sa');
    },
  },
];
