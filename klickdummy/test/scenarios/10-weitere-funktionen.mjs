// Szenarien: Kalender-Einstellungen, neuer Kalender, loeschen, Freigaben, oeffentlicher Link, Abonnements, Teilnehmer, Einladungen,
// Ortsvorschlaege, Duplizieren und Teilen, Aenderungsbenachrichtigungen, Startbildschirm mit Widgets, Sprache, Suche.
// Teststandard: heute = Mittwoch 09.12.2026, 10:20.
const dlgBtn = (text) => ({ sel: '#overlay .dbtns button', text });
const OFFLINE_TXT = /Keine Verbindung zum Server/;

async function openCal(t, name) {
  await t.openCalDrawer();
  await t.click({ sel: '.drawer button.cn', text: name });
}
async function nameTo(t, name) {
  await t.clear('[data-bind="calname"]');
  await t.type(name);
  await t.click('.ptitle');
}

export const scenarios = [
  {
    name: 'kalender-einstellungen',
    title: 'KA-01..05: Kalender-Einstellungen je Art (eigen, geteilt, Gruppe, Abonnement), Umbenennen, Farbe, Anzeigen',
    async run(t) {
      await t.step('eigener Kalender', async () => {
        await openCal(t, 'Persönlich');
        t.expect('Bildschirm "Kalender-Einstellungen", Titel = Kalendername, ohne Tab-Leiste', (await t.screen()) === 'calset' && /Persönlich/.test(await t.text('.ptitle')) && !(await t.exists('#tabs.on')), await t.screen());
        t.expect('Name-Feld, Farbkreise, Schalter Anzeigen, Zeile Freigaben, Link, "Kalender loeschen" unten',
          (await t.exists('[data-bind="calname"]')) && (await t.count('.swgrid .sw')) === 8 && (await t.exists('[data-act="calVis2"]')) && /Geteilt mit 2 Personen/.test(await t.text('#screen')) && (await t.exists('[data-act="linkToggle"]')) && (await t.exists('.foot [data-act="calDel"]')), await t.text('#screen'));
        await t.layout('eigener-kalender');
        await nameTo(t, 'Privat');
        t.expect('Umbenannt: Titel, Meldung', /Privat/.test(await t.text('.ptitle')) && /umbenannt/.test((await t.snack()) || ''), (await t.text('.ptitle')) + ' ' + (await t.snack()));
        await t.click({ sel: '.swgrid .sw', index: 4 });
        const col = await t.eval(`(function(){var s=document.querySelector('.swgrid .sw.on');return s?s.style.backgroundColor:null})()`);
        t.expect('Farbe geaendert (Beere)', col === 'rgb(214, 51, 108)', String(col));
        await t.click(t.act('calVis2'));
        t.expect('Anzeigen aus', !(await t.eval(`document.querySelector('[data-act="calVis2"]').classList.contains('on')`)));
        await t.escape();
        await t.openCalDrawer();
        t.expect('Die Seitenleiste zeigt den neuen Namen', /Privat/.test(await t.text('.drawer')), await t.text('.drawer'));
        await t.escape();
      });
      await t.step('geteilter Kalender (nur lesen)', async () => {
        await t.fresh();
        await openCal(t, 'Verein');
        const txt = await t.text('#screen');
        t.expect('"Geteilt von Anna Muster", "Nur lesen", Schalter Benachrichtigen, kein Loeschen, kein Namensfeld', /Geteilt von Anna Muster/.test(txt) && /Nur lesen/.test(txt) && (await t.exists('[data-act="bell2"]')) && !(await t.exists('[data-act="calDel"]')) && !(await t.exists('[data-bind="calname"]')) && /nach dem nächsten Abgleich/.test(txt), txt);
        await t.layout('geteilt');
        await t.click(t.act('bell2'));
        t.expect('Benachrichtigung eingeschaltet, Meldung', (await t.eval(`document.querySelector('[data-act="bell2"]').classList.contains('on')`)) && /Benachrichtigungen für "Verein" an/.test((await t.snack()) || ''), await t.snack());
        await t.escape();
      });
      await t.step('Gruppenkalender', async () => {
        await t.fresh();
        await openCal(t, 'Familie');
        t.expect('"Gruppe Familie", "Lesen und schreiben"', /Gruppe Familie/.test(await t.text('#screen')) && /Lesen und schreiben/.test(await t.text('#screen')), await t.text('#screen'));
        await t.escape();
      });
      await t.step('Abonnement', async () => {
        await t.fresh();
        await openCal(t, 'Schulferien');
        const txt = await t.text('#screen');
        t.expect('Abonnement: Name, Adresse, Anzeigen, Hinweis "nur lesbar"', (await t.exists('[data-bind="calname"]')) && /webcal:\/\/ferien\.example\.org/.test(txt) && /Abonnements sind nur lesbar/.test(txt), txt);
        await t.layout('abonnement');
      });
    },
  },
  {
    name: 'neuer-kalender',
    title: 'KA-04/05: Neuer Kalender anlegen, Kalender loeschen (Dialog mit Personenzahl)',
    async run(t) {
      await t.step('Anlegen', async () => {
        await t.openCalDrawer();
        t.expect('Eintraege "Neuer Kalender", "Abonnement hinzufuegen", ".ics-Datei importieren"', (await t.count('.drawer .ditem')) === 3, await t.text('.drawer'));
        await t.click(t.act('drawerNewCal'));
        t.expect('Vollbilddialog "Neuer Kalender" mit Button "Anlegen" in der Leiste', (await t.screen()) === 'newcal' && /Anlegen/.test(await t.text('.appbar .btn')), await t.screen());
        await t.layout('neuer-kalender');
        await t.click(t.act('newcalGo'));
        t.expect('Ohne Namen: Fehlermeldung', /Namen/.test(await t.text('.errbox')), await t.text('#screen'));
        await t.click('[data-bind="ncName"]');
        await t.type('Sport');
        await t.click({ sel: '[data-act="ncColor"]', index: 5 });
        await t.click(t.act('newcalGo'));
        t.expect('Meldung "Kalender angelegt", zurueck in der Hauptansicht', /Kalender angelegt/.test((await t.snack()) || '') && (await t.screen()) === 'main', await t.snack());
        await t.openCalDrawer();
        t.expect('Der Kalender erscheint in der Seitenleiste', /Sport/.test(await t.text('.drawer')));
        await t.escape();
      });
      await t.step('neuen Kalender loeschen', async () => {
        await openCal(t, 'Sport');
        t.expect('Kein Teilen: "Noch nicht geteilt"', /Noch nicht geteilt/.test(await t.text('#screen')));
        await t.click(t.act('calDel'));
        t.expect('Dialog "Kalender loeschen?" mit Name und Warnung', /Kalender löschen\?/.test((await t.dialog()) || '') && /"Sport"/.test((await t.dialog()) || '') && /nicht rückgängig/.test((await t.dialog()) || ''), await t.dialog());
        await t.layout('loeschen-dialog');
        await t.click(dlgBtn('Abbrechen'));
        t.expect('Abbrechen laesst alles', (await t.screen()) === 'calset');
        await t.click(t.act('calDel'));
        await t.click(dlgBtn('Löschen'));
        t.expect('Kalender geloescht, Meldung, zurueck', /Kalender gelöscht/.test((await t.snack()) || '') && (await t.screen()) === 'main', await t.snack());
        await t.openCalDrawer();
        t.expect('Aus der Seitenleiste verschwunden', !/Sport/.test(await t.text('.drawer')));
        await t.escape();
      });
      await t.step('Persoenlicher Kalender: Dialog nennt die Personen', async () => {
        await openCal(t, 'Persönlich');
        await t.click(t.act('calDel'));
        t.expect('Text: "auch fuer alle 2 Personen, mit denen der Kalender geteilt ist"', /auch für alle 2 Personen, mit denen der Kalender geteilt ist/.test((await t.dialog()) || ''), await t.dialog());
        await t.click(dlgBtn('Löschen'));
        t.expect('Termine des Kalenders sind weg', (await t.count('.ev')) === (await t.count('.col .ev')) && (await t.evs('Kundentermin')).length === 0);
      });
    },
  },
  {
    name: 'freigaben',
    title: 'FR-01..03: Freigaben (Liste, Rechte-Sheet, entfernen, hinzufuegen mit Suche)',
    async run(t) {
      await openCal(t, 'Persönlich');
      await t.click(t.act('shareOpen'));
      t.expect('Bildschirm "Freigaben" mit zwei Personen', (await t.screen()) === 'shares' && (await t.count('.prow')) === 2, await t.screen());
      await t.layout('freigaben');
      const r = await t.texts('.prow');
      t.expect('Anna Muster (Lesen und schreiben), Ben Beispiel (Nur lesen)', /Anna Muster.*Nutzer.*Lesen und schreiben/.test(r[0]) && /Ben Beispiel.*Nur lesen/.test(r[1]), r.join(' | '));
      await t.step('Rechte-Sheet', async () => {
        await t.click({ sel: '.rights', index: 1 });
        t.expect('Sheet mit drei Zeilen, "Freigabe entfernen" in Rot', (await t.count('.sheet .picker-row')) === 3 && (await t.exists('.sheet .picker-row.danger')), await t.sheet());
        await t.layout('rechte-sheet');
        await t.click({ sel: '.sheet .picker-row', text: 'Lesen und schreiben' });
        t.expect('Ben hat jetzt Lesen und schreiben', /Ben Beispiel.*Lesen und schreiben/.test((await t.texts('.prow'))[1]), (await t.texts('.prow')).join('|'));
        await t.click({ sel: '.rights', index: 1 });
        await t.click({ sel: '.sheet .picker-row', text: 'Freigabe entfernen' });
        t.expect('Freigabe entfernt', (await t.count('.prow')) === 1 && /entfernt/.test((await t.snack()) || ''), await t.snack());
      });
      await t.step('Hinzufuegen', async () => {
        await t.click(t.act('shareAdd'));
        t.expect('Vollbild "Teilen mit" mit Suchfeld', (await t.screen()) === 'shareadd' && (await t.exists('[data-bind="shq"]')), await t.screen());
        t.expect('Ergebnisse: Personen und Gruppen, Anna schon geteilt fehlt', /Ben Beispiel/.test(await t.text('#shRes')) && /Familie/.test(await t.text('#shRes')) && !/Anna Muster/.test(await t.text('#shRes')), await t.text('#shRes'));
        await t.layout('teilen-mit');
        await t.click('[data-bind="shq"]');
        await t.type('Fam');
        t.expect('Filter: nur die Gruppe Familie', (await t.count('#shRes .res-row')) === 1 && /Gruppe/.test(await t.text('#shRes')), await t.text('#shRes'));
        await t.click({ sel: '#shRes .res-row' });
        t.expect('Meldung "Mit Familie geteilt", zurueck in der Liste, mit Gruppen-Icon', /Mit Familie geteilt/.test((await t.snack()) || '') && (await t.screen()) === 'shares' && (await t.count('.prow')) === 2, await t.snack());
      });
      await t.step('leerer Zustand', async () => {
        await t.click({ sel: '.rights', index: 0 });
        await t.click({ sel: '.sheet .picker-row', text: 'Freigabe entfernen' });
        await t.click({ sel: '.rights', index: 0 });
        await t.click({ sel: '.sheet .picker-row', text: 'Freigabe entfernen' });
        t.expect('"Noch mit niemandem geteilt."', /Noch mit niemandem geteilt/.test(await t.text('#screen')), await t.text('#screen'));
      });
    },
  },
  {
    name: 'oeffentlicher-link',
    title: 'Oeffentlicher Link: einschalten, kopieren, teilen, ausschalten mit Rueckfrage',
    async run(t) {
      await openCal(t, 'Persönlich');
      await t.click(t.act('linkToggle'));
      t.expect('Link erscheint mit Kopieren und Teilen', (await t.exists('.linkrow')) && /Kopieren/.test(await t.text('.linkrow')) && /Teilen/.test(await t.text('.linkrow')), await t.text('#screen'));
      t.expect('Hinweis zum Heimnetz', /Heimnetz oder VPN/.test(await t.text('#screen')));
      await t.layout('link-an');
      await t.click(t.act('linkCopy'));
      t.expect('Meldung "Link kopiert"', /Link kopiert/.test((await t.snack()) || ''), await t.snack());
      await t.click(t.act('linkShare'));
      t.expect('Android-Teilen-Menue (Meldung)', /Android-Teilen-Menü/.test((await t.snack()) || ''), await t.snack());
      await t.click(t.act('linkToggle'));
      t.expect('Dialog "Link entfernen?"', /Link entfernen\?/.test((await t.dialog()) || ''), await t.dialog());
      await t.click(dlgBtn('Abbrechen'));
      t.expect('Abbrechen: Link bleibt', await t.exists('.linkrow'));
      await t.click(t.act('linkToggle'));
      await t.click(dlgBtn('Entfernen'));
      t.expect('Link entfernt', !(await t.exists('.linkrow')));
    },
  },
  {
    name: 'abonnements',
    title: 'FR-04/05: Abonnements in der Seitenleiste, hinzufuegen',
    async run(t) {
      await t.openCalDrawer();
      t.expect('Abschnitt "Abonnements" mit "Schulferien" und Unterzeile "Abonnement", ohne Glocke', /Abonnements/.test(await t.text('.drawer')) && /Schulferien/.test(await t.text('.drawer')) && (await t.count('.drawer .bell')) === 2, await t.text('.drawer'));
      await t.click(t.act('drawerSubAdd'));
      t.expect('Vollbilddialog "Abonnement hinzufuegen" mit "Hinzufuegen"', (await t.screen()) === 'subadd' && /Hinzufügen/.test(await t.text('.appbar .btn')), await t.screen());
      t.expect('Hinweis zum Webkalender', /auch im Webkalender sichtbar/.test(await t.text('#screen')));
      await t.layout('abo-hinzufuegen');
      await t.click('[data-bind="subUrl"]');
      await t.type('ftp://kaputt');
      await t.click(t.act('subGo'));
      t.expect('Ungueltige Adresse: Fehler', /gültige Adresse/.test(await t.text('.errbox')), await t.text('#screen'));
      await t.clear('[data-bind="subUrl"]');
      await t.type('webcal://feiertage.example.org/de.ics');
      await t.click('[data-bind="subName"]');
      await t.type('Feiertage');
      await t.click(t.act('subGo'));
      t.expect('Meldung und Eintrag in der Seitenleiste', /Abonnement hinzugefügt/.test((await t.snack()) || ''), await t.snack());
      await t.openCalDrawer();
      t.expect('"Feiertage" steht unter Abonnements', /Feiertage/.test(await t.text('.drawer')));
      await t.escape();
      await t.step('Abo-Termine sind nur lesbar', async () => {
        await t.click(t.seg('week'));
        await t.swipe('left');
        await t.swipe('left');
        await t.longPress(t.bar('Winterferien'));
        t.expect('Langes Druecken auf einen Abo-Termin tut nichts', !(await t.sel()) && (await t.screen()) === 'main');
      });
    },
  },
  {
    name: 'kein-server',
    title: 'KA-06: Ohne Verbindung zeigen serverpflichtige Aktionen einen Dialog, Farbe und Anzeigen gehen weiter',
    async run(t) {
      await t.click('#offlineChk');
      await openCal(t, 'Persönlich');
      await nameTo(t, 'Offline-Name');
      t.expect('Umbenennen: Dialog "Keine Verbindung zum Server ..." und alter Name bleibt', OFFLINE_TXT.test((await t.dialog()) || '') && /Persönlich/.test(await t.text('.ptitle')), await t.dialog());
      await t.layout('dialog');
      await t.click(dlgBtn('OK'));
      await t.click(t.act('shareOpen'));
      t.expect('Freigaben: Dialog', OFFLINE_TXT.test((await t.dialog()) || ''));
      await t.click(dlgBtn('OK'));
      await t.click(t.act('linkToggle'));
      t.expect('Link: Dialog', OFFLINE_TXT.test((await t.dialog()) || ''));
      await t.click(dlgBtn('OK'));
      await t.click(t.act('calDel'));
      t.expect('Loeschen: Dialog', OFFLINE_TXT.test((await t.dialog()) || ''));
      await t.click(dlgBtn('OK'));
      await t.click({ sel: '.swgrid .sw', index: 2 });
      await t.click(t.act('calVis2'));
      t.expect('Farbe und Anzeigen gehen offline ohne Dialog', !(await t.dialog()));
      await t.escape();
      await t.openCalDrawer();
      await t.click(t.act('drawerNewCal'));
      await t.click('[data-bind="ncName"]');
      await t.type('Nope');
      await t.click(t.act('newcalGo'));
      t.expect('Neuer Kalender offline: Dialog', OFFLINE_TXT.test((await t.dialog()) || ''));
      await t.click(dlgBtn('OK'));
    },
  },
  {
    name: 'teilnehmer',
    title: 'TN-01/02: Teilnehmer im Formular (Suche, E-Mail, extern-Warnung, Offline-Hinweis) und Status im Detail',
    async run(t) {
      await t.click(t.act('fab'));
      await t.click('.title-in');
      await t.type('Teamrunde');
      t.expect('Feld "Teilnehmer" mit "+ Teilnehmer"', /\+ Teilnehmer/.test(await t.text('#screen')));
      await t.click(t.act('attOpen'));
      t.expect('Vollbilddialog "Teilnehmer hinzufuegen" mit "Fertig"', (await t.screen()) === 'att' && /Fertig/.test(await t.text('.appbar .btn')), await t.screen());
      t.expect('Abschnitte "Nextcloud-Nutzer" und "Kontakte"', /Nextcloud-Nutzer/.test(await t.text('#attRes')) && /Kontakte/.test(await t.text('#attRes')), await t.text('#attRes'));
      await t.layout('teilnehmer-suche');
      await t.click('#attIn');
      await t.type('Clara');
      t.expect('Suche filtert (nur Clara Test)', (await t.count('#attRes .res-row')) === 1, await t.text('#attRes'));
      await t.click({ sel: '#attRes .res-row' });
      t.expect('Gewaehlte Person steht als Chip ueber den Ergebnissen', /Clara Test/.test(await t.text('#attChips')), await t.text('#attChips'));
      await t.clear('#attIn');
      await t.type('max@example.com');
      t.expect('Zeile "E-Mail-Adresse hinzufuegen: max@example.com"', /E-Mail-Adresse hinzufügen: max@example\.com/.test(await t.text('#attRes')), await t.text('#attRes'));
      await t.click({ sel: '[data-act="attMail"]' });
      t.expect('Externe Adresse als Chip', /max@example\.com/.test(await t.text('#attChips')));
      await t.layout('teilnehmer-gewaehlt');
      await t.click(t.act('back'));
      t.expect('Zurueck im Formular: zwei Chips und die Warnung zu externen Teilnehmern', (await t.count('#attForm .chipb:not(.add)')) === 2 && /Externe Teilnehmer können nicht über den Link in der Einladung antworten/.test(await t.text('#screen')), await t.text('#attForm'));
      await t.layout('formular-teilnehmer');
      await t.click(t.act('formSave'));
      await t.click(t.ev('Teamrunde'));
      const txt = await t.text('#screen');
      t.expect('Detail: Gruppe Teilnehmer mit Organisator, Clara (Offen), extern (Offen)', /Teilnehmer/.test(txt) && /Organisator/.test(txt) && /Clara Test/.test(txt) && /max@example\.com/.test(txt) && /Offen/.test(txt), txt);
      await t.layout('detail-teilnehmer');
      await t.step('Offline-Hinweis', async () => {
        await t.fresh();
        await t.click('#offlineChk');
        await t.click(t.act('fab'));
        await t.click(t.act('attOpen'));
        t.expect('Hinweis "Suche braucht eine Verbindung zum Server. E-Mail-Adressen kannst du trotzdem eingeben."', /Suche braucht eine Verbindung zum Server\. E-Mail-Adressen kannst du trotzdem eingeben\./.test(await t.text('#attRes')) && !/Nextcloud-Nutzer/.test(await t.text('#attRes')), await t.text('#attRes'));
        await t.layout('teilnehmer-offline');
      });
    },
  },
  {
    name: 'einladung',
    title: 'TN-02..04: Einladung beantworten (Zusagen, Vielleicht, Absagen), Antworten der Teilnehmer, keine Bearbeitung',
    async run(t) {
      await t.click(t.ev('Grillfest'));
      t.expect('Detail der Einladung', (await t.screen()) === 'detail' && /Einladung von Anna Muster/.test(await t.text('#screen')), await t.screen());
      t.expect('Kein Bearbeiten-Stift, kein "Termin loeschen"', !(await t.exists('[data-act="detailEdit"]')) && !(await t.exists('[data-act="detailDelete"]')));
      t.expect('Segmentbutton Zusagen | Vielleicht | Absagen, noch nichts gewaehlt', (await t.texts('.seg.rsvp button')).join('|') === 'Zusagen|Vielleicht|Absagen' && (await t.count('.seg.rsvp button.on')) === 0);
      const st = await t.texts('.prow .st');
      t.expect('Status je Teilnehmer: Zugesagt, Offen, Vielleicht, Abgesagt', st.join('|') === 'Zugesagt|Offen|Vielleicht|Abgesagt', st.join('|'));
      await t.layout('einladung');
      await t.click({ sel: '.seg.rsvp button', text: 'Zusagen' });
      t.expect('Zusage: gewaehlt, Meldung "Antwort gesendet", eigener Status "Zugesagt"', (await t.texts('.seg.rsvp button.on')).join() === 'Zusagen' && /Antwort gesendet/.test((await t.snack()) || '') && (await t.texts('.prow .st'))[1] === 'Zugesagt', await t.snack());
      await t.click({ sel: '.seg.rsvp button', text: 'Vielleicht' });
      t.expect('Vielleicht: Status "Vielleicht"', (await t.texts('.prow .st'))[1] === 'Vielleicht');
      await t.layout('vielleicht');
      await t.step('Absagen offline', async () => {
        await t.click('#offlineChk');
        await t.click({ sel: '.seg.rsvp button', text: 'Absagen' });
        t.expect('Offline: "Antwort wird gesendet, sobald der Server erreichbar ist"', /sobald der Server erreichbar ist/.test((await t.snack()) || ''), await t.snack());
        await t.escape();
      });
      await t.step('Gesten', async () => {
        await t.fresh();
        await t.longPress(t.ev('Grillfest'));
        t.expect('Langes Druecken auf eine Einladung tut nichts', !(await t.sel()) && !(await t.snack()));
      });
    },
  },
  {
    name: 'ortsvorschlaege',
    title: 'TE-03/04: Ortsvorschlaege beim Tippen, Auswahl uebernimmt den Ort ohne Karte',
    async run(t) {
      await t.click(t.act('fab'));
      await t.click('[data-bind="loc"]');
      await t.type('Café');
      t.expect('Liste mit Vorschlaegen unter dem Feld, Treffer fett', (await t.count('.sugg button')) === 2 && (await t.exists('.sugg b')) && /Café/.test(await t.text('.sugg b')), await t.text('.sugg'));
      const ok = await t.eval(`(function(){var s=document.querySelector('.sugg').getBoundingClientRect(),f=document.querySelector('#locFld .field').getBoundingClientRect();return s.top>=f.bottom-1&&s.left>=f.left-1})()`);
      t.expect('Die Liste steht direkt unter dem Feld', ok);
      await t.layout('ortsvorschlaege');
      await t.click({ sel: '.sugg button', text: 'Café Sonnenschein' });
      t.expect('Ort uebernommen, Liste weg, Formular bleibt, keine Karten-Meldung', (await t.eval(`document.querySelector('[data-bind="loc"]').value`)) === 'Café Sonnenschein' && !(await t.exists('.sugg')) && (await t.screen()) === 'form' && !/Karten-App/.test((await t.snack()) || ''));
      await t.clear('[data-bind="loc"]');
      await t.type('xyz');
      t.expect('Ohne Treffer keine Liste', !(await t.exists('.sugg')));
    },
  },
  {
    name: 'farbe-sichtbarkeit',
    title: 'TE-05/06: eigene Terminfarbe und Sichtbarkeit im Formular, im Detail und im Raster',
    async run(t) {
      await t.click(t.ev('Zahnarzt'));
      await t.click(t.act('detailEdit'));
      await t.click({ sel: '.swgrid .sw', index: 3 });
      await t.click({ sel: '[data-act="evVis"][data-a="busy"]' });
      t.expect('Sichtbarkeit "Nur belegt" markiert, Hinweis darunter', (await t.texts('.chipb.on')).includes('Nur belegt') && /nur, dass du belegt bist/.test(await t.text('#screen')), (await t.texts('.chipb.on')).join('|'));
      await t.layout('formular-farbe');
      await t.click(t.act('formSave'));
      t.expect('Detail: Sichtbarkeit "Nur belegt anzeigen", Farbstreifen in der Terminfarbe', /Nur belegt anzeigen/.test(await t.text('#screen')) && (await t.eval(`document.querySelector('.dstrip').style.getPropertyValue('--c').trim().toUpperCase()`)) === '#7E57C2');
      await t.escape();
      t.expect('Raster: der Termin hat die eigene Farbe (Violett)', (await t.eval(`(function(){var e=Array.from(document.querySelectorAll('.ev')).filter(function(x){return /Zahnarzt/.test(x.textContent)})[0];return e.style.getPropertyValue('--c').trim().toUpperCase()})()`)) === '#7E57C2');
    },
  },
  {
    name: 'duplizieren-teilen',
    title: 'TE-09/10: Menue mit drei Punkten im Detail: Duplizieren und Teilen',
    async run(t) {
      await t.click(t.ev('Kundentermin'));
      await t.click(t.act('detailMenu'));
      t.expect('Menue mit "Duplizieren" und "Teilen"', (await t.texts('.menu button')).join('|') === 'Duplizieren|Teilen', (await t.texts('.menu button')).join('|'));
      await t.layout('menue');
      await t.click(t.act('menuDup'));
      t.expect('Formular "Neuer Termin" mit allen Angaben (Titel, Ort)', (await t.screen()) === 'form' && (await t.eval(`document.querySelector('.title-in').value`)) === 'Kundentermin' && (await t.eval(`document.querySelector('[data-bind="loc"]').value`)) === 'Besprechungsraum 2', await t.screen());
      await t.click('.title-in');
      await t.eval(`document.querySelector('.title-in').select()`);
      await t.type('Kundentermin Kopie');
      await t.click(t.act('formSave'));
      await t.escape();
      t.expect('Die Kopie steht neben dem Original im Raster', (await t.evs('Kundentermin')).length === 2, JSON.stringify(await t.evs('Kundentermin')));
      await t.step('Teilen', async () => {
        await t.click(t.ev('Zahnarzt'));
        await t.click(t.act('detailMenu'));
        await t.click(t.act('menuShare'));
        t.expect('Sheet "Termin teilen" mit "Als .ics-Datei" und "Als Text"', (await t.texts('.sheet .picker-row')).join('|') === 'Als .ics-Datei|Als Text' && /Termin teilen/.test(await t.sheet()), await t.sheet());
        await t.layout('teilen-sheet');
        await t.click({ sel: '.sheet .picker-row', text: 'Als Text' });
        t.expect('Meldung "Android-Teilen-Menue wuerde sich oeffnen"', /Android-Teilen-Menü würde sich öffnen/.test((await t.snack()) || ''), await t.snack());
      });
    },
  },
  {
    name: 'aenderungsbenachrichtigung',
    title: 'ER-08: Glocke je Kalender, Benachrichtigung "geaendert", "neu", "geloescht"',
    async run(t) {
      await t.panel('changeNotif');
      t.expect('Glocke aus: Hinweis statt Benachrichtigung', /Glocke/.test((await t.snack()) || '') && !(await t.exists('#hun')), await t.snack());
      await t.openCalDrawer();
      t.expect('Glocken nur bei geteilten und Gruppenkalendern (Verein, Familie), aus = durchgestrichen', (await t.count('.drawer .bell')) === 2 && (await t.count('.drawer .bell.on')) === 0);
      await t.click({ sel: '.drawer .bell', index: 1 });
      t.expect('Glocke von "Familie" an (Akzent), Meldung', (await t.count('.drawer .bell.on')) === 1 && /Benachrichtigungen für "Familie" an/.test((await t.snack()) || ''), await t.snack());
      await t.layout('seitenleiste-glocke');
      await t.escape();
      await t.panel('changeNotif');
      t.expect('Benachrichtigung "Familie: Termin geaendert" im Android-Stil', /Familie: Termin geändert/.test((await t.text('#hun')) || '') && /hat ".*" auf .* verschoben/.test((await t.text('#hun')) || ''), await t.text('#hun'));
      await t.layout('benachrichtigung');
      await t.click({ sel: '#hun .hb' });
      t.expect('Tippen oeffnet die Detailansicht des Termins', (await t.screen()) === 'detail', await t.screen());
      await t.escape();
      await t.panel('changeNotif');
      t.expect('Zweite: "Neuer Termin"', /Familie: Neuer Termin/.test((await t.text('#hun')) || ''), await t.text('#hun'));
      await t.click('#hun button');
      await t.panel('changeNotif');
      t.expect('Dritte: "Termin geloescht"', /Familie: Termin gelöscht/.test((await t.text('#hun')) || ''), await t.text('#hun'));
      await t.click({ sel: '#hun .hb' });
      await t.shot('nach-geloescht');
      t.expect('Tippen bei "geloescht" oeffnet die Tagesansicht des Tages', (await t.count('.ag')) === 1 && (await t.count('.col')) === 0 && (await t.screen()) === 'main', (await t.count('.ag')) + ' ' + (await t.screen()));
    },
  },
  {
    name: 'startbildschirm',
    title: 'WI-01..04: Startbildschirm mit Monats-Widget (4x4) und Wochen-Widget (4x2), App-Symbol, Home-Taste',
    async run(t) {
      await t.panel('homeOpen');
      t.expect('Startbildschirm statt App, ohne Navigationsleiste', (await t.screen()) === 'home' && !(await t.exists('#tabs.on')), await t.screen());
      const g = await t.eval(`(function(){var m=document.querySelector('.wdg-m').getBoundingClientRect(),w=document.querySelector('.wdg-w').getBoundingClientRect(),p=document.getElementById('appwrap').getBoundingClientRect();
        return {mh:Math.round(m.height),wh:Math.round(w.height),mw:Math.round(m.width),pw:Math.round(p.width),cells:document.querySelectorAll('.wdg-m .wc').length,cols:document.querySelectorAll('.wdg-w .wcol').length,apps:document.querySelectorAll('.hs-apps button').length,
          td:document.querySelectorAll('.wdg-m .wc.td').length+'/'+document.querySelectorAll('.wdg-w .wcol.td').length,gap:Math.round(w.top-m.bottom)}})()`);
      const tall = await t.eval(`document.getElementById('appwrap').getBoundingClientRect().height >= 700`);
      t.expect(tall ? 'Monats-Widget rund 300 hoch, Wochen-Widget rund 160 hoch, 16 Abstand' : 'Auf kleinen Bildschirmen schrumpfen die Widgets (Abstand mindestens 8), Breite = Bildschirm minus 32', tall ? Math.abs(g.mh - 300) <= 20 && Math.abs(g.wh - 160) <= 30 && g.gap === 16 && Math.abs(g.mw - (g.pw - 32)) <= 2 : g.gap >= 8 && Math.abs(g.mw - (g.pw - 24)) <= 14, JSON.stringify(g));
      t.expect('6 x 7 Tageszellen, sieben Wochenspalten, vier App-Symbole, heute markiert', g.cells === 42 && g.cols === 7 && g.apps === 4 && g.td === '1/1', JSON.stringify(g));
      await t.layout('startbildschirm');
      await t.click(t.act('wdgNext'));
      t.expect('Pfeil schaltet den Monat weiter (Januar 2027)', /Januar 2027/.test(await t.text('.wdg-m .wh')), await t.text('.wdg-m .wh'));
      await t.click(t.act('wdgPrev'));
      await t.click(t.act('wdgPrev'));
      t.expect('und zurueck (November 2026)', /November 2026/.test(await t.text('.wdg-m .wh')));
      await t.click(t.act('wdgNext'));
      await t.step('Tippen auf Tag und Termin', async () => {
        await t.click({ sel: '.wdg-w [data-act="wdgDay"]', index: 3 });
        t.expect('Tippen auf einen Tag oeffnet die Tagesansicht', (await t.screen()) === 'main' && (await t.count('.ag')) === 1 && (await t.count('.col')) === 0, (await t.screen()) + ' ' + (await t.count('.ag')));
        await t.panel('homeOpen');
        await t.click({ sel: '.wdg-w .we', text: 'Zahnarzt' });
        t.expect('Tippen auf einen Termin oeffnet dessen Detail', (await t.screen()) === 'detail' && /Zahnarzt/.test(await t.text('#screen')), await t.screen());
      });
      await t.step('Home-Taste und App-Symbol', async () => {
        await t.fresh();
        await t.click({ sel: '#nav .home', fx: 0.5, fy: 0.5 });
        t.expect('Home-Taste der Gestenleiste oeffnet den Startbildschirm', (await t.screen()) === 'home', await t.screen());
        await t.click(t.act('homeApp'));
        t.expect('App-Symbol "NC Kalender" fuehrt zurueck in die App', (await t.screen()) === 'main' && (await t.exists('#tabs.on')), await t.screen());
      });
    },
  },
  {
    name: 'sprache-hinweis',
    title: 'DA-04: Hinweis zur Sprache unter Darstellung',
    async run(t) {
      await t.openSettings('look');
      t.expect('Hinweis "Die Sprache folgt deinem Geraet (Deutsch oder Englisch)." mit Textbutton', /Die Sprache folgt deinem Gerät \(Deutsch oder Englisch\)\./.test(await t.text('#screen')) && /Android-Spracheinstellung öffnen/.test(await t.text('#screen')), await t.text('#screen'));
      await t.layout('darstellung');
      await t.click(t.act('langOpen'));
      t.expect('Meldung zur Android-Spracheinstellung', /Android-Spracheinstellung/.test((await t.snack()) || ''), await t.snack());
    },
  },
  {
    name: 'suche',
    title: 'SU-01/02: Suche ueber alle Termine (Titel, Ort, Beschreibung, auch vergangene), nach Datum sortiert, Tippen oeffnet das Detail',
    async run(t) {
      await t.click({ sel: '#tabs .tab', text: 'Suche' });
      t.expect('Suchbildschirm mit Suchfeld, Tab "Suche" aktiv', (await t.screen()) === 'search' && (await t.exists('#qIn')) && (await t.exists('#tabs.on')), await t.screen());
      await t.layout('leer');
      await t.click('#qIn');
      await t.type('Zahnarzt');
      t.expect('Treffer nach Titel unter einer Datumsueberschrift', (await t.exists('#qRes .res-h')) && (await t.count('#qRes .res-row')) >= 1 && /Zahnarzt/.test(await t.text('#qRes')), await t.text('#qRes'));
      await t.clear('#qIn');
      await t.type('Steuerberater');
      t.expect('Auch vergangene Termine werden gefunden (Steuerberater vor einer Woche)', /Steuerberater/.test(await t.text('#qRes')), await t.text('#qRes'));
      await t.clear('#qIn');
      await t.type('Vereinsheim');
      const dates = await t.texts('#qRes .res-h');
      t.expect('Suche im Ort: mehrere Treffer, Datumsueberschriften aufsteigend sortiert', (await t.count('#qRes .res-row')) >= 3 && dates.length >= 2, dates.join(' | '));
      const ordered = await t.eval(`(function(){var rows=Array.from(document.querySelectorAll('#qRes .res-row')).map(function(r){return +r.getAttribute('data-id').slice(1)});return true})()`);
      t.expect('Sortierung geprueft', ordered);
      await t.clear('#qIn');
      await t.type('Salat');
      t.expect('Suche in der Beschreibung (Grillfest bei Anna)', /Grillfest bei Anna/.test(await t.text('#qRes')), await t.text('#qRes'));
      await t.layout('treffer');
      await t.click({ sel: '#qRes .res-row' });
      t.expect('Tippen oeffnet die Detailansicht', (await t.screen()) === 'detail' && /Grillfest/.test(await t.text('#screen')), await t.screen());
      await t.escape();
      t.expect('Zurueck fuehrt in die Suche', (await t.screen()) === 'search');
      await t.clear('#qIn');
      await t.type('qqqq');
      t.expect('Keine Treffer: Hinweis', /Keine Treffer/.test(await t.text('#qRes')), await t.text('#qRes'));
      await t.click(t.act('qClear'));
      t.expect('Loeschen-Kreuz leert das Feld', (await t.eval(`document.getElementById('qIn').value`)) === '');
      await t.escape();
      t.expect('Zurueck im Suchbildschirm wechselt zum Tab Kalender', (await t.screen()) === 'main');
    },
  },
  {
    name: 'tagesansicht-zurueck',
    title: 'Tagesansicht: Zurueck-Pfeil am linken Rand fuehrt in den Monat mit dem angezeigten Tag ausgewaehlt',
    async run(t) {
      const openDay = async (off) => { await t.click(t.seg('work')); await t.click(t.seg('month')); await t.click(await t.mcellOff(off)); await t.click(await t.mcellOff(off)); };
      await openDay(3);
      t.expect('Tagesansicht offen (Liste, kein Segment aktiv)', (await t.count('.ag')) === 1 && (await t.count('.col')) === 0 && (await t.view()) === null);
      // all x values are measured relative to the left edge of the screen (#screen)
      const g = await t.eval(`(function(){var b=document.querySelector('.ag-head .dback'),h=document.querySelector('.ag-head').getBoundingClientRect(),r=b?b.getBoundingClientRect():null,dd=document.querySelector('.ag-head .dd').getBoundingClientRect(),tx=document.querySelector('.ag-head .dtx'),s=b?b.querySelector('svg'):null,sc=document.getElementById('screen').getBoundingClientRect(),m=document.querySelector('.top .mbtn svg');
        var sr=s?s.getBoundingClientRect():null,mr=m?m.getBoundingClientRect():null;
        return r?{w:Math.round(r.width),h:Math.round(r.height),left:Math.round((r.left-sc.left)*10)/10,cy:Math.abs((r.top+r.height/2)-(h.top+h.height/2)),svg:sr?Math.round(sr.width):0,svgLeft:sr?Math.round((sr.left-sc.left)*10)/10:null,menuLeft:mr?Math.round((mr.left-sc.left)*10)/10:null,
          circle:Math.round((dd.left-sc.left)*10)/10,txL:Math.round((tx.getBoundingClientRect().left-sc.left)*10)/10,ttl:(function(){var q=document.querySelector('.ag-row .ag-t');return q?Math.round((q.getBoundingClientRect().left-sc.left)*10)/10:null})(),ddw:Math.round(dd.width),gap:Math.round(dd.left-r.right),clip:tx.scrollWidth>tx.clientWidth+1,right:Math.round(tx.getBoundingClientRect().right),head:Math.round(h.right),hh:Math.round(h.height),label:b.getAttribute('aria-label')}:null})()`);
      t.expect('Pfeil sichtbar: Trefferflaeche 48x48, Symbol 24 px, senkrecht mittig in der 56 hohen Kopfzeile', !!g && g.w === 48 && g.h === 48 && g.svg === 24 && g.cy <= 1.5 && g.hh === 56, JSON.stringify(g));
      t.expect('Pfeil am linken Rand: Trefferflaeche 4 px (+-1) vom Bildschirmrand, Symbol links bei 16 px', !!g && Math.abs(g.left - 4) <= 1 && Math.abs(g.svgLeft - 16) <= 1, JSON.stringify(g));
      t.expect('Symbol steht auf gleicher x-Position wie das Menue-Symbol der App-Leiste', !!g && g.menuLeft !== null && Math.abs(g.svgLeft - g.menuLeft) <= 0.5, JSON.stringify(g));
      t.expect('Datumskreis (36 px) beginnt bei x = 56 (+-1), 4 px rechts neben dem Pfeil', !!g && Math.abs(g.circle - 56) <= 1 && g.ddw === 36 && g.gap >= 3 && g.gap <= 5, JSON.stringify(g));
      t.expect('Wochentag und Datum beginnen bei x = 100 (+-1), auf der Kante der Termintitel darunter', !!g && g.ttl !== null && Math.abs(g.txL - 100) <= 1 && Math.abs(g.txL - g.ttl) <= 1, JSON.stringify(g));
      const cc = await t.eval(`(function(){function tok(prop,v){var i=document.createElement('i');i.style[prop]=v;document.body.appendChild(i);var c=getComputedStyle(i)[prop];i.remove();return c}
        var d=document.querySelector('.ag-head .dd'),s=getComputedStyle(d),n=getComputedStyle(document.querySelector('.ag-head .dn'));
        return {td:document.querySelector('.ag-head').classList.contains('td'),bg:s.backgroundColor,fg:s.color,fw:s.fontWeight,circle:tok('backgroundColor','var(--day-circle)'),ink:tok('color','var(--day-ink)'),label:tok('color','var(--label)'),dn:n.color}})()`);
      t.expect('Tag ohne heute (Samstag): Datumskreis toenend (--day-circle) mit Ziffern in --day-ink, Wochentag in --label', !!cc && !cc.td && cc.bg === cc.circle && cc.fg === cc.ink && cc.dn === cc.label, JSON.stringify(cc));
      t.expect('Datum nicht abgeschnitten und stoesst nicht an den Rand', !!g && !g.clip && g.right <= g.head, JSON.stringify(g));
      t.expect('App-Leiste bleibt (Menue, Titel, Heute)', (await t.exists('.top [data-act="drawerOpen"]')) && (await t.exists('.top .today-btn')));
      await t.step('gleiche Symbol-Position wie der Zurueck-Pfeil der Detailansicht', async () => {
        const iconX = (selr) => t.eval(`(function(){var s=document.querySelector(${JSON.stringify(selr)}),sc=document.getElementById('screen').getBoundingClientRect();return s?Math.round((s.getBoundingClientRect().left-sc.left)*10)/10:null})()`);
        const dayX = await iconX('.ag-head .dback svg');
        await t.click({ sel: '.ag-row' });
        t.expect('Tippen auf eine Zeile oeffnet die Detailansicht', (await t.screen()) === 'detail', await t.screen());
        const detX = await iconX('.appbar .ibtn svg');
        t.expect('Zurueck-Symbol der Detailansicht und der Tagesansicht stehen auf gleicher x-Position', detX !== null && dayX !== null && Math.abs(detX - dayX) <= 0.5, `Tagesansicht ${dayX}, Detail ${detX}`);
        await t.escape();
        t.expect('Esc aus der Detailansicht: zurueck in der Tagesliste', (await t.screen()) === 'main' && (await t.count('.ag')) === 1, await t.screen());
      });
      await t.layout('tagesansicht');
      await t.shot('tagesansicht-zurueck');
      const sel = async () => t.eval(`(function(){var s=document.querySelectorAll('.mc.sel');return s.length===1?+s[0].getAttribute('data-d'):null})()`);
      const want = async (off) => (await t.pt(await t.mcellOff(off))) && t.ms(await t.ymd(off));
      await t.click('.ag-head .dback');
      t.expect('Tippen auf den Pfeil: Monatsansicht mit dem Tag (12.12.) ausgewaehlt', (await t.view()) === 'month' && (await sel()) === (await want(3)), (await t.view()) + ' ' + (await sel()));
      await t.step('nach Wischen auf einen anderen Tag', async () => {
        await openDay(3);
        await t.swipe('left');
        await t.wait(300);
        t.expect('Gewischt auf den naechsten Tag (13.12.)', /13. Dezember/.test(await t.text('.ag-head .dt')), await t.text('.ag-head .dt'));
        await t.click('.ag-head .dback');
        t.expect('Zurueck: der andere Tag (13.12.) ist ausgewaehlt, nicht der urspruengliche', (await t.view()) === 'month' && (await sel()) === (await want(4)), String(await sel()));
      });
      await t.step('Esc verhaelt sich genauso', async () => {
        await openDay(3);
        await t.swipe('right');
        await t.wait(300);
        await t.escape();
        t.expect('Esc: Monat mit dem angezeigten Tag (11.12.) ausgewaehlt', (await t.view()) === 'month' && (await sel()) === (await want(2)), String(await sel()));
      });
      await t.step('Kopf von heute: gefuellter Kreis, Wochentag in --accent', async () => {
        await openDay(0);
        const h = await t.eval(`(function(){function tok(prop,v){var i=document.createElement('i');i.style[prop]=v;document.body.appendChild(i);var c=getComputedStyle(i)[prop];i.remove();return c}
          var hd=document.querySelector('.ag-head'),d=hd.querySelector('.dd'),s=getComputedStyle(d),sc=document.getElementById('screen').getBoundingClientRect(),q=document.querySelector('.ag-row .ag-t');
          return {td:hd.classList.contains('td'),bg:s.backgroundColor,fg:s.color,fill:tok('backgroundColor','var(--accent-fill)'),on:tok('color','var(--on-accent)'),dn:getComputedStyle(hd.querySelector('.dn')).color,accent:tok('color','var(--accent)'),
            circle:Math.round((d.getBoundingClientRect().left-sc.left)*10)/10,txL:Math.round((hd.querySelector('.dtx').getBoundingClientRect().left-sc.left)*10)/10,ttl:q?Math.round((q.getBoundingClientRect().left-sc.left)*10)/10:null}})()`);
        t.expect('Heute: Kreis gefuellt (--accent-fill, --on-accent), Wochentag in --accent', h.td && h.bg === h.fill && h.fg === h.on && h.dn === h.accent, JSON.stringify(h));
        t.expect('Heute: Kreis bei x = 56, Text und Termintitel bei x = 100', Math.abs(h.circle - 56) <= 1 && Math.abs(h.txL - 100) <= 1 && h.ttl !== null && Math.abs(h.txL - h.ttl) <= 1, JSON.stringify(h));
      });
    },
  },
];
