// Szenarien: Login, Berechtigungen, alle Demo-Schaltflaechen des Seitenpanels.
const dlgBtn = (text) => ({ sel: '#overlay .dbtns button', text });

export const scenarios = [
  {
    name: 'login',
    title: 'KO-02/KO-05: Login, Fehlermeldungen, Warten, Berechtigungen, Start',
    async run(t) {
      await t.panel('toLogin');
      t.expect('Login-Seite', (await t.screen()) === 'login', await t.screen());
      await t.layout('login');
      await t.step('Esc auf Login tut nichts', async () => {
        await t.escape();
        t.expect('Esc auf Login bleibt', (await t.screen()) === 'login');
      });
      await t.step('leeres Feld', async () => {
        await t.clear('#serverIn');
        await t.click(t.act('loginGo'));
        t.expect('Fehler leere Adresse', /Bitte eine Serveradresse/.test(await t.text('.login .lf')), await t.text('.login .lf'));
        await t.layout('fehler-leer');
      });
      await t.step('http statt https', async () => {
        await t.click('#serverIn');
        await t.type('http://cloud.example.org');
        await t.click(t.act('loginGo'));
        t.expect('Fehler nur HTTPS', /Nur HTTPS/.test(await t.text('.login .lf')), await t.text('.login .lf'));
        await t.layout('fehler-http');
      });
      await t.step('Server nicht erreichbar (offline)', async () => {
        await t.clear('#serverIn');
        await t.click('#serverIn');
        await t.type('cloud.example.org');
        await t.click('#offlineChk');
        await t.click(t.act('loginGo'));
        t.expect('Fehler Heimnetz/VPN', /Heimnetz oder per VPN/.test(await t.text('.login .lf')), await t.text('.login .lf'));
        await t.layout('fehler-offline');
        await t.click('#offlineChk');
      });
      await t.step('Anmelden, Warten, Abbrechen', async () => {
        await t.click(t.act('loginGo'));
        t.expect('Warte-Seite', (await t.screen()) === 'wait', await t.screen());
        await t.layout('warten');
        await t.click(t.act('loginCancel'));
        t.expect('Abbrechen: Login', (await t.screen()) === 'login');
        await t.click(t.act('loginGo'));
        await t.escape();
        t.expect('Esc auf Warte-Seite bricht ab', (await t.screen()) === 'login', await t.screen());
      });
      await t.step('Anmelden bis Berechtigungen', async () => {
        await t.click(t.act('loginGo'));
        await t.wait(3200);
        t.expect('Berechtigungsseite (ER-07)', (await t.screen()) === 'perm', await t.screen());
        await t.layout('berechtigungen');
        t.expect('Berechtigungen starten auf "nicht erlaubt" mit Schaltflaeche "Systemeinstellung oeffnen" (ER-07, Befund 17)', (await t.count('.card')) === 2 && (await t.exists('[data-act="permNotif"]')) && (await t.exists('[data-act="permAlarm"]')));
        await t.click(t.act('permNotif'));
        t.expect('Nach Erlaubnis zeigt die Karte "Erlaubt"', (await t.count('.card .ok')) === 1 && (await t.exists('[data-act="permAlarm"]')), String(await t.count('.card .ok')));
        await t.shot('eine-erlaubt');
        await t.escape();
        t.expect('Esc auf Berechtigungsseite bleibt', (await t.screen()) === 'perm');
        await t.click(t.act('permNext'));
        t.expect('Hauptansicht Arbeitswoche', (await t.screen()) === 'main' && (await t.view()) === 'work');
        t.expect('Snackbar Angemeldet', /Angemeldet als/.test((await t.snack()) || ''), await t.snack());
        await t.layout('nach-login');
      });
    },
  },
  {
    name: 'login-klein',
    title: 'Login auf kleinem Display (360x640): Inhalt abgeschnitten?',
    viewports: ['klein', 'laptop'],
    async run(t) {
      await t.panel('toLogin');
      await t.layout('login');
      await t.click('#serverIn');
      await t.type('x');
      await t.click(t.act('loginGo'));
      await t.wait(3200);
      await t.layout('berechtigungen');
    },
  },
  {
    name: 'demo-erinnerung',
    title: 'ER-03/ER-04: Heads-up-Benachrichtigung',
    async run(t) {
      await t.panel('remind');
      t.expect('Benachrichtigung sichtbar', await t.exists('#hun'));
      await t.layout('benachrichtigung');
      const txt = await t.text('#hun');
      t.expect('Text enthaelt Zahnarzt und Zeit', /Zahnarzt/.test(txt) && /12:00 - 13:00/.test(txt), txt);
      await t.step('Tippen oeffnet Detail', async () => {
        await t.click({ sel: '#hun .hb' });
        t.expect('Detail des Termins', (await t.screen()) === 'detail' && /Zahnarzt/.test(await t.text('#screen')));
        t.expect('Benachrichtigung verschwindet', !(await t.exists('#hun')));
        await t.escape();
      });
      await t.step('Wegwischen', async () => {
        await t.panel('remind');
        await t.drag({ sel: '#hun .hb' }, { sel: '#hun .hb', ox: -2 }, { steps: 8 });
        await t.drag({ sel: '#hun', fx: 0.3 }, { sel: '#hun', fx: 0.95 }, { steps: 8 }).catch(() => {});
        t.expect('Wegwischen verwirft', !(await t.exists('#hun')), 'noch da: ' + (await t.exists('#hun')));
      });
      await t.step('Schliessen-Button', async () => {
        await t.panel('remind');
        await t.click('#hun button');
        t.expect('X verwirft', !(await t.exists('#hun')));
      });
      await t.step('Benachrichtigung ueber Formular', async () => {
        await t.click(t.act('fab'));
        await t.panel('remind');
        await t.layout('ueber-formular');
        await t.click({ sel: '#hun .hb' });
        t.info('Tippen auf Benachrichtigung waehrend Formular offen: Bildschirm = ' + (await t.screen()) + ' (Stapel: Detail ueber Formular?)');
      });
    },
  },
  {
    name: 'demo-konflikt',
    title: 'SY-08: Konflikt (geaendert / auf Server geloescht)',
    async run(t) {
      await t.step('Konflikt geaendert', async () => {
        await t.panel('conflict');
        t.expect('Konflikt-Dialog', /Konflikt/.test((await t.dialog()) || ''), await t.dialog());
        await t.layout('dialog');
        await t.click(dlgBtn('Später'));
        t.expect('Sync-Hinweis "Konflikt" in der Kopfzeile', /Konflikt/.test((await t.text('.syncbar')) || ''), await t.text('.syncbar'));
        const warn = await t.eval(`!!document.querySelector('.ev svg, .bar svg')`);
        t.expect('Termin ist als Konflikt erkennbar (Warn-Symbol)', warn);
        await t.layout('spaeter');
        await t.click({ sel: '.syncbar' });
        t.expect('Tippen auf Hinweis oeffnet Dialog erneut', /Konflikt/.test((await t.dialog()) || ''));
        await t.click(t.act('cfServer'));
        t.expect('Server-Version uebernommen (Titel mit "(Server)")', (await t.evs('(Server)')).length === 1, JSON.stringify(await t.evs('Kundentermin')));
        t.expect('Konflikt-Hinweis weg', !(await t.exists('.syncbar')));
        await t.shot('nach-server');
      });
      await t.step('Meine behalten', async () => {
        await t.fresh();
        await t.panel('conflict');
        await t.click(t.act('cfMine'));
        t.expect('Meine behalten: Snackbar', /Deine Version/.test((await t.snack()) || ''), await t.snack());
      });
      await t.step('auf Server geloescht', async () => {
        await t.fresh();
        await t.panel('conflictDel');
        t.expect('Dialog', /gelöscht/.test((await t.dialog()) || ''), await t.dialog());
        await t.layout('geloescht');
        await t.click(dlgBtn('Löschung übernehmen'));
        t.expect('Kundentermin weg', (await t.evs('Kundentermin')).length === 0);
        await t.fresh();
        await t.panel('conflictDel');
        await t.click(dlgBtn('Eigene Fassung behalten'));
        t.expect('Kundentermin bleibt', (await t.evs('Kundentermin')).length === 1);
      });
      await t.step('Konflikt in Detailansicht', async () => {
        await t.fresh();
        await t.panel('conflict');
        await t.click(dlgBtn('Später'));
        await t.click(t.ev('Kundentermin'));
        await t.layout('detail-konflikt');
      });
    },
  },
  {
    name: 'demo-ics',
    title: 'IM-01/IM-02/IM-04: .ics-Import',
    async run(t) {
      await t.panel('ics');
      t.expect('Import-Bildschirm (eigener Unterbildschirm statt Sheet, ohne Tab-Leiste)', (await t.screen()) === 'import' && /Termine importieren/.test(await t.text('#screen')) && !(await t.exists('.sheet')) && !(await t.exists('#tabs.on')), await t.screen());
      await t.layout('import');
      await t.step('Kalender waehlen und importieren', async () => {
        await t.click({ sel: '[data-act="impCal"]', text: 'Familie' });
        await t.layout('kalender-gewaehlt');
        await t.click(t.act('impGo'));
        t.expect('Snackbar importiert', /importiert/.test((await t.snack()) || ''), await t.snack());
        t.expect('Import-Bildschirm zu, zurueck in der Hauptansicht', (await t.screen()) === 'main');
        await t.click(t.seg('week'));
        await t.swipe('left');
        await t.layout('woche-danach');
        const e = await t.evs('Bahnfahrt');
        t.info('Bahnfahrten in Folgewoche: ' + JSON.stringify(e));
      });
      await t.step('nochmal importieren: schon vorhanden', async () => {
        await t.panel('ics');
        t.expect('Hinweis Schon vorhanden', /Schon vorhanden/.test(await t.text('#screen')), await t.text('#screen'));
        await t.layout('schon-vorhanden');
        await t.click(t.act('impGo'));
        t.expect('Snackbar aktualisiert (keine Doppelten)', /aktualisiert/.test((await t.snack()) || ''), await t.snack());
      });
      await t.step('Esc und Schliessen-Kreuz', async () => {
        await t.panel('ics');
        await t.escape();
        t.expect('Esc schliesst den Import-Bildschirm', (await t.screen()) === 'main');
        await t.panel('ics');
        await t.click({ sel: '.appbar [data-act="back"]' });
        t.expect('Schliessen-Kreuz oben links schliesst ihn', (await t.screen()) === 'main');
      });
      await t.step('ics ohne Anmeldung', async () => {
        await t.panel('toLogin');
        await t.panel('ics');
        t.expect('Hinweis "zuerst anmelden"', /anmelden/.test((await t.snack()) || ''), await t.snack());
      });
    },
  },
  {
    name: 'demo-update',
    title: 'UP-01..03: Update-Dialog, Erlaubnis, Download, Installation',
    async run(t) {
      await t.panel('update');
      t.expect('Update-Dialog', /Update verfügbar/.test((await t.dialog()) || ''), await t.dialog());
      await t.layout('dialog');
      await t.click(dlgBtn('Später'));
      await t.panel('update');
      await t.click(dlgBtn('Aktualisieren'));
      t.expect('Erlaubnis-Dialog', /Erlaubnis nötig/.test((await t.dialog()) || ''), await t.dialog());
      await t.layout('erlaubnis');
      await t.click(dlgBtn('Einstellung öffnen'));
      t.expect('Download-Dialog', /Update wird geladen/.test((await t.dialog()) || ''), await t.dialog());
      await t.layout('download');
      await t.wait(4200);
      t.expect('Installations-Dialog', /Installieren/.test((await t.dialog()) || ''), await t.dialog());
      await t.layout('installieren');
      await t.click(dlgBtn('Installieren'));
      t.expect('Snackbar aktualisiert', /aktualisiert/.test((await t.snack()) || ''), await t.snack());
      await t.panel('update');
      t.expect('Zweites Update: bereits neueste', /neueste Version/.test((await t.snack()) || ''), await t.snack());
      await t.step('Abbrechen mit realistischer Klickdauer (150 ms) waehrend des Downloads', async () => {
        await t.fresh();
        await t.panel('update');
        await t.click(dlgBtn('Aktualisieren'));
        await t.click(dlgBtn('Einstellung öffnen'));
        await t.wait(400);
        let ok = 0;
        for (let i = 0; i < 4 && (await t.dialog()); i++) {
          await t.longPress(dlgBtn('Abbrechen'), { ms: 150, settle: 100 });
          if (!(await t.dialog())) ok++;
        }
        t.expect('Abbrechen-Klick (150 ms) funktioniert waehrend des Downloads beim ersten Versuch', ok === 1, 'Dialog nach Versuch 1 ' + (ok ? 'geschlossen' : 'noch offen (Klick ging verloren)'));
      });
      await t.step('Abbrechen waehrend Download', async () => {
        await t.fresh();
        await t.panel('update');
        await t.click(dlgBtn('Aktualisieren'));
        await t.click(dlgBtn('Einstellung öffnen'));
        await t.wait(500);
        await t.click(dlgBtn('Abbrechen'));
        t.expect('Dialog zu', !(await t.dialog()));
        await t.wait(1500);
        t.expect('Kein neuer Dialog taucht nach Abbrechen auf', !(await t.dialog()), await t.dialog());
      });
    },
  },
  {
    name: 'demo-offline',
    title: 'SY-03..SY-09: Offline simulieren, Warteschlange, Sync-Hinweis',
    async run(t) {
      await t.click('#offlineChk');
      t.expect('WLAN-Symbol gedimmt', await t.eval(`document.getElementById('wifi').classList.contains('off')`));
      t.expect('Kopfzeile zeigt Offline', /Offline/.test((await t.text('.syncbar')) || ''), await t.text('.syncbar'));
      await t.layout('offline');
      await t.step('Termin offline anlegen', async () => {
        await t.click(t.act('fab'));
        await t.click(t.act('formSave'));
        t.expect('Snackbar wartet auf Upload', /wartet auf den Upload/.test((await t.snack()) || ''), await t.snack());
        t.expect('Kopfzeile: 1 Aenderung', /1 Änderung wartet/.test((await t.text('.syncbar')) || ''), await t.text('.syncbar'));
        await t.layout('wartend');
      });
      await t.step('Sync-Hinweis antippen', async () => {
        await t.click({ sel: '.syncbar' });
        t.expect('Hinweis-Snackbar', /Offline|warten/.test((await t.snack()) || ''), await t.snack());
      });
      await t.step('Einstellungen zeigen Fehler', async () => {
        await t.openSettings('sync');
        t.expect('Fehler: Server nicht erreichbar, 1 wartende', /Server nicht erreichbar/.test(await t.text('#screen')) && /Wartende Änderungen\s*1/.test(await t.text('#screen')), '');
        await t.click(t.act('syncNow'));
        t.expect('Jetzt synchronisieren offline: Hinweis', /nicht erreichbar/.test((await t.snack()) || ''), await t.snack());
        await t.escape();
      });
      await t.step('wieder online', async () => {
        await t.click('#offlineChk');
        t.expect('Snackbar hochgeladen', /hochgeladen/.test((await t.snack()) || ''), await t.snack());
        t.expect('Kopfzeile ohne Hinweis', !(await t.exists('.syncbar')));
        await t.layout('online');
      });
    },
  },
  {
    name: 'demo-restart-reset-theme',
    title: 'AN-06: App neu starten, Zuruecksetzen, Design-Schalter',
    async run(t) {
      await t.step('Neustart nach Tagesansicht -> Monat', async () => {
        await t.click(t.seg('month'));
        await t.click(await t.mcellOff(0));
        await t.click(await t.mcellOff(0));
        await t.panel('restart');
        t.expect('Start im Monat (zuletzt Tagesansicht)', (await t.view()) === 'month', await t.view());
        t.expect('Snackbar nennt Ansicht', /Tagesansicht, daher Monat/.test((await t.snack()) || ''), await t.snack());
      });
      await t.step('Neustart in Woche', async () => {
        await t.click(t.seg('week'));
        await t.panel('restart');
        t.expect('Start in Woche', (await t.view()) === 'week', await t.view());
      });
      await t.step('Zuruecksetzen', async () => {
        await t.click(t.seg('month'));
        await t.panel('reset');
        t.expect('Reset: Arbeitswoche', (await t.view()) === 'work', await t.view());
        t.expect('Snackbar Demodaten', /zurückgesetzt/.test((await t.snack()) || ''), await t.snack());
      });
      await t.step('Design-Schalter', async () => {
        await t.panel('theme', 'Dunkel');
        t.expect('dunkel', (await t.eval(`document.documentElement.getAttribute('data-rt')`)) === 'dark');
        t.expect('Schalter Dunkel markiert', /on/.test(await t.eval(`document.querySelector('#themeBtns button[data-a="dark"]').className`)));
        await t.layout('dunkel');
        await t.panel('theme', 'Hell');
        t.expect('hell', (await t.eval(`document.documentElement.getAttribute('data-rt')`)) === 'light');
        await t.layout('hell');
        await t.panel('theme', 'System');
      });
    },
  },
  {
    name: 'tastatur-esc',
    title: 'Esc in verschiedenen Zustaenden',
    async run(t) {
      await t.escape();
      t.expect('Esc in Arbeitswoche: Hintergrund-Hinweis', /Hintergrund/.test((await t.snack()) || ''), await t.snack());
      await t.openSettings('cal');
      await t.escape();
      t.expect('Esc fuehrt von der Unterseite zur Wurzel der Einstellungen', (await t.screen()) === 'settings' && (await t.exists('.ptitle.big')));
      await t.escape();
      t.expect('Esc dann in den Tab Kalender', (await t.screen()) === 'main');
      await t.openCalDrawer();
      await t.click(t.act('drawerImport'));
      await t.escape();
      t.expect('Esc schliesst die Dateiauswahl (Dialog) zuerst', !(await t.dialog()) && (await t.screen()) === 'main');
      await t.click(t.ev('Kundentermin'));
      await t.click(t.act('detailDelete'));
      await t.escape();
      t.expect('Esc im Loesch-Dialog bricht ab, Detail bleibt', (await t.screen()) === 'detail' && !(await t.dialog()));
    },
  },
];
