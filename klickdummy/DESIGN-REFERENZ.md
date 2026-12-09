> **Überholt:** Dieses Dokument gilt nicht mehr. Maßgeblich ist allein `klickdummy/DESIGN.md`.

# NC Kalender - Abgleich mit der Referenz-App "Nextcloud Calendar" (Soluce Technologies)

Stand: 08.12.2026. Dieses Dokument ergänzt `DESIGN.md` und ändert es noch nicht. Es beschreibt, was wir von der Referenz-App übernehmen wollen, was nicht, und wo der Projektinhaber entscheiden muss. Am Ende stehen die genauen Token- und CSS-Änderungen gegenüber `DESIGN.md`, die nach der Freigabe eingearbeitet werden.

Referenz: https://github.com/SoluceTechnologies/nextcloud-calendar-mobile (Stand des Repos: Commit vom 05.12.2026). Gesichtet wurden README, alle Screenshots in `.github/assets` (Woche, Monat, Agenda, Termin, Neuer Termin, Kalender-Leiste, Einstellungen, Login, Dunkelmodus, Android) sowie `src/theme.ts`, `src/features/calendar/utils/eventInk.ts` und einige Komponenten (Terminblock, Kopfzeile, Plus-Button, Chips, Typografie).

**Lizenz:** GPL-3.0 (wie NC Kalender). Wir orientieren uns nur am Aussehen. Kein Code, keine Icons (die App nutzt Lucide), keine Bilder und keine anderen Dateien werden übernommen. Alle Werte unten sind eigene Festlegungen, die sich am Eindruck orientieren.

Kommentar des Projektinhabers: Das Aussehen gefällt, aber die Reihe mit 3 Tage, Agenda usw. oben ist zu viel. Fehlende Funktionen sind hier kein Thema, die regelt `ANFORDERUNGEN.md`.

## 1. Wie die Referenz aussieht

- **Kräftige Termine.** Terminblöcke voll in der Kalenderfarbe, Radius 6, fette Schrift. Die Schriftfarbe wird je Farbe automatisch gewählt (weiß auf dunklen, fast schwarz auf hellen Farben wie Orange). Vergangene Termine sind nicht durchsichtig, sondern die Farbe wird um 35 % zum Hintergrund hin aufgehellt. Ganztägige Termine stehen als kleine volle Balken unter dem Tageskopf. Im Monat sind alle Termine volle Balken mit weißer Schrift.
- **Ein blauer Akzent.** Helles Blau (`#109be6`, dunkel `#29aef7`) für den aktiven Ansichts-Chip, den Heute-Kreis, "Today", den Plus-Button, Schalter und Hauptbuttons. Die Jetzt-Linie ist rot. Sonst neutral: weißer Hintergrund, graue Flächen `#f5f5f5`, Text `#1a1a1a`. Dunkel: `#121212`, Flächen `#1e1e1e`.
- **Kopfzeile:** links Hamburger-Menü, mittig "November 2026 · W48" fett, rechts "Today" als blauer Text (verblasst, wenn heute sichtbar ist). Darunter eine waagerecht scrollbare Chip-Reihe mit sechs Ansichten (Monat, Woche, Arbeitswoche, 3 Tage, Tag, Agenda): graue Pillen, die aktive blau gefüllt. **Genau diese Reihe findet der Projektinhaber zu viel.**
- **Zeitachse:** große Tageszahlen (ca. 22 px) unter kleinen Wochentagen, heute im blauen Kreis. Stunden- und feinere Halbstundenlinien, senkrechte Spaltenlinien, Uhrzeiten "07:00" links. Plus-Button als blauer Kreis unten rechts.
- **Unterseiten:** runde, leicht erhabene Buttons oben (Zurück, Mehr, Bearbeiten), darunter ein 4 bis 6 px breiter Streifen in der Kalenderfarbe, dann ein großer fetter Titel (ca. 28 px). Angaben in grau hinterlegten, abgerundeten Gruppen (Radius 16) mit Icons und eingerückten Trennlinien, Abschnittsüberschriften grau. "Delete Event" als rot umrandeter, breiter Button ganz unten.
- **Formular:** großer Titel "New Event" im Inhalt, Felder mit Beschriftung darüber und grau gefüllter Fläche (Radius 12), Kalenderwahl als Chips (aktiver Chip in der Kalenderfarbe), Datum und Uhrzeit als graue Pillen, Auswahlen mit Pfeil.
- **Navigation:** Kalenderliste in einer Seitenleiste (Konto, Kalender mit Farbpunkt, Glocke und Schalter, .ics-Import). Unten eine Tab-Leiste Kalender, Suche, Einstellungen (iOS als schwebende Glas-Kapsel, Android als klassische Leiste). Einstellungen als gruppierte Liste mit blauen Icon-Kacheln.
- **Login:** linksbündig, kleine blaue Zeile über großer Überschrift, Feld mit Beschriftung darüber, breiter blauer Button (Radius 12), grauer Zweitbutton, Textlink.

Glas setzt die Referenz nur sparsam ein: Tab-Leiste und Plus-Button unter iOS, sonst leicht erhabene Kreise. Der Kalenderbereich ist komplett flach und deckend.

## 2. Vergleich mit `DESIGN.md`

| Thema | DESIGN.md heute | Referenz | Bewertung |
|---|---|---|---|
| Terminblöcke | Getönte Fläche 16 %, Kante links, farbige Schrift | Volle Farbe, automatische weiße oder dunkle Schrift | Referenz ist lesbarer bei kleinen Blöcken und gefällt dem Projektinhaber. Übernehmen. |
| Vergangene Termine (V4) | noch offen, Deckkraft | Farbe 35 % zum Hintergrund | Übernehmen (bleibt lesbar, keine Durchsicht auf Linien). |
| Akzent | Wallpaper, Rückfall Rot | festes Blau | Entscheidung nötig (E1). |
| Ansichts-Umschalter | Glas-Kapsel, grauer Daumen | Einzelne Pillen, aktive blau gefüllt, 6 Stück, scrollend | Form übernehmen, aber nur unsere 3 Ansichten, nicht scrollend. Entscheidung nötig (E2), weil sie das Glas oben ersetzt. |
| Titel | 24 px links, KW grau dahinter | 19 px fett mittig, "· W48" | Größe und "·"-Schreibweise übernehmen, linksbündig bleiben (kein Hamburger links). |
| "Heute" | Glas-Kapsel, V5: grau wenn sichtbar | blauer Text, verblasst wenn sichtbar | Übernehmen (V5 bleibt inhaltlich gleich, nur die Darstellung ändert sich). |
| Tageskopf | Zahl 15 px in 28-px-Kreis | Zahl ca. 22 px, Kreis ca. 40 px | Übernehmen (20 px in 36-px-Kreis). |
| Halbstundenlinien | keine | ja, heller | Übernehmen, hilft beim Ziehen in 15-Minuten-Schritten. |
| Jetzt-Linie | Akzentfarbe | immer rot | Übernehmen: immer rot, auch bei Akzent aus dem Hintergrundbild. |
| Detail | Zeilen ohne Kästen, Punkt vor Titel | Farbstreifen, großer Titel, graue Gruppen | Übernehmen. |
| Löschen | Mülleimer oben | roter Rahmen-Button unten | Entscheidung nötig (E4), Empfehlung ja. |
| Formular | Zeilenliste mit Icons | Gefüllte Felder, Gruppen, Chips | Gruppen und gefüllte Felder übernehmen. Kalender-Chips: Entscheidung (E3). |
| Einstellungen | grauer Grund, weiße Gruppen | weißer Grund, graue Gruppen, Icon-Kacheln | Grund und Gruppen übernehmen, Icon-Kacheln nicht. |
| Glas | Kopf, Umschalter, Plus, Unterseiten-Buttons, Overlays | Plus, runde Buttons, (iOS-Tab-Leiste) | Wird weniger: Kopfzeile der Hauptansicht deckend (E5). |
| Dunkelmodus | `#0D0D0D` / `#1C1C1E` | `#121212` / `#1E1E1E` | Übernehmen (weicher). |

## 3. Übernehmen

1. **Volle Terminfarben** in Zeitachse, Ganztagsleiste und Monat, Radius 6 (Monat 4), Schriftfarbe automatisch nach WCAG-Kontrast (weiß oder `#1C1C1E`). Feine Innenlinie in Schriftfarbe mit 30 % Deckkraft, außen 1 px Ring in Hintergrundfarbe zur Trennung. Die farbige Kante links entfällt (bei voller Farbe ohne Funktion), Ausnahme V6 im Monat (siehe E6).
2. **Palette angepasst**, damit weiße Schrift mindestens 4,5:1 erreicht: Grün `#23824A`, Petrol `#0F7C84`, Graphit `#66707A`. Orange `#E07A1F` bekommt automatisch dunkle Schrift.
3. **Vergangene Termine (V4)** durch Aufhellen der Farbe um 35 % zum Hintergrund, nicht durch Deckkraft.
4. **Nur lesbare Termine** behalten die feine Schraffur, jetzt hell auf der vollen Farbe.
5. **Tageskopf** größer: Wochentag 13 px, Zahl 20 px in 36-px-Kreis, Kopf 60 px hoch. Heute im gefüllten Akzentkreis, Wochentag in Akzent.
6. **Halbstundenlinien** in halber Stärke der Stundenlinien.
7. **Jetzt-Linie immer rot** (eigenes Token `--now`), unabhängig vom Akzent.
8. **Kopfzeile:** Titel 20 px 700, "Dezember 2026 · KW 50" mit KW in `--label-2` (gleiche Größe), linksbündig. "Heute" als reiner Textbutton in Akzent, verblasst (40 %), wenn heute sichtbar ist (Darstellung von V5). Menü als einfaches Icon. Keine Glasflächen in der Kopfzeile.
9. **Nur drei Ansichten**, nicht scrollend, über die volle Breite verteilt (das entspricht AN-01 und dem Wunsch des Projektinhabers). Form siehe E2.
10. **Unterseiten wie in der Referenz:** runde Buttons oben (bleiben Glas-Kreise), großer Titel 28 px im Inhalt statt in der Leiste ("Neuer Termin", "Termin bearbeiten", "Wiederholung", "Einstellungen"), in der Detailansicht ein 4-px-Streifen in Kalenderfarbe über die volle Breite unter der Leiste (statt des Punkts vor dem Titel).
11. **Gruppen** (Radius 16, Fläche `--group`) in Detail, Formular und Einstellungen einheitlich: weißer Grund, graue Gruppen, Icons 20 px, Trennlinien ab der Textspalte. Abschnittsüberschriften grau 13 px 600 über den Gruppen.
12. **Formularfelder:** Titelfeld gefüllt (Radius 14, `--group`, 20 px 600), Beschreibung gefüllt, Datum und Uhrzeit als graue Pillen (wie bisher).
13. **Breite Buttons** (Login, Löschen, Berechtigungen) mit Radius 14 statt Kapsel, 50 px hoch. Kleine Buttons bleiben Kapseln.
14. **Login linksbündig:** App-Symbol 56 px links, "NC Kalender" 34 px, Unterzeile, Feld, breiter Button. Keine Zeile über der Überschrift.
15. **Dunkelmodus** `--bg #121212`, Gruppen `#1E1E1E`.

## 4. Nicht übernehmen

- **Sechs Ansichten in einer scrollenden Chip-Reihe** (3 Tage, Tag, Agenda): widerspricht AN-01 und dem Wunsch des Projektinhabers.
- **Tab-Leiste unten** (Kalender, Suche, Einstellungen): Suche ist erst Stufe 2, Einstellungen erreicht man über das Menü. Eine Tab-Leiste kostet Platz in der Zeitachse. Kann mit der Suche (SU-01) neu bewertet werden.
- **Hamburger und Seitenleiste** für die Kalender: Die Kalenderliste bleibt das Sheet aus dem Menü. Die Seitenleiste wäre eine zweite Navigationsart ohne zusätzlichen Nutzen im MVP.
- **Blaue Icon-Kacheln in den Einstellungen:** reine Deko, unsere Einstellungen sind direkte Werte, keine Unterseiten.
- **Mittiger Titel:** Ohne Hamburger links wirkt er unausgewogen, Android-Titel stehen links.
- **Großbuchstaben bei Wochentagen** im Monat ("MO TU"): bleibt "Mo Di".
- **Beschreibung in grauer, umrandeter Box mit grauer Schrift:** zu wenig Kontrast. Beschreibung bleibt normaler Text in einer Gruppe.
- **Durchgestrichene Termine, Konto-Karte, Sprachflagge, "Made with ..."-Fußzeile, Talk-Button:** Funktionen, die NC Kalender nicht hat, oder Schmuck.
- **Sehr helles Blau als Schrift** (`#109be6` auf Weiß hat nur etwa 3:1): falls Blau gewählt wird, nur in dunklerer Abstufung (E1).
- **Code, Icons und Bilder** der Referenz.

## 5. Entscheidung nötig

- **E1 Akzentfarbe ohne Hintergrundbild-Farbe.** (a) Rot wie in `DESIGN.md` (Kalender-Tradition, unterscheidet sich klar von Nextcloud-Apps). (b) Blau wie in der Referenz, aber kontraststark: Text und Linien hell `#0878BA`, dunkel `#29AEF7`, Flächen mit weißer Schrift `#0878BA`. Bei (b) werden die Schalter blau statt grün (wie in der Referenz), die Jetzt-Linie bleibt rot. Hinweis: Ein Blau nahe am Nextcloud-Blau `#0082C9` lässt die App offizieller wirken, als sie ist. `#0878BA` liegt bewusst etwas daneben. Die bereits beschlossene Akzentfarbe aus dem Hintergrundbild gilt in beiden Fällen weiter.
- **E2 Form des Umschalters.** (a) Referenz: drei einzelne Pillen, inaktiv grau, aktiv in Akzent gefüllt mit weißer Schrift, kein Glas. (b) `DESIGN.md`: Glas-Kapsel mit grauem Daumen. Empfehlung (a), weil der Projektinhaber genau diesen Eindruck mag. Folge: Kopfzeile ganz ohne Glas.
- **E3 Kalenderwahl im Formular als Chips.** Statt Pille plus Auswahldialog eine Reihe Chips aller beschreibbaren Kalender, der aktive in seiner Farbe. Ein Tipp weniger, gleiche Auswahl, nur lesbare Kalender fehlen wie bisher. Bei "Nur dieser Termin" gesperrt wie bisher. Empfehlung ja, wenn nicht mehr als etwa sechs Kalender üblich sind (sonst wird die Reihe lang und muss scrollen).
- **E4 Löschen unten.** "Löschen" als rot umrandeter breiter Button am Ende der Detailansicht, der Mülleimer oben entfällt, Bearbeiten bleibt oben. Rückfrage wie bisher (TE-11). Bei nur lesbaren Kalendern nicht vorhanden. Empfehlung ja (eindeutiger, weniger Fehlgriffe neben "Bearbeiten").
- **E5 Weniger Glas.** Mit E2 (a) und Punkt 8 bleibt Glas nur noch auf Plus-Button, runden Buttons der Unterseiten, Sheets, Dialogen, Menü, Snackbar und Benachrichtigung. Das ist näher an der Referenz und weiterhin "schwebendes Glas", aber der Kopf der Hauptansicht ist deckend. Bitte bestätigen, dass das gewünscht ist.
- **E6 V6 bei vollen Farben.** V6 (Termine mit Uhrzeit im Monat mit Kante) ist beschlossen. Auf voller Farbe wirkt eine Kante kaum. Vorschlag: 3 px Kante in einer dunkleren Abstufung der Kalenderfarbe (`--c` mit 35 % Schwarz). Alternativ V6 streichen, die Referenz unterscheidet im Monat nicht.

Unverändert gültig: V2 (Uhrzeit an der Jetzt-Linie), V3 (Wochenende hinterlegt), V5 (Heute-Zustand, neue Darstellung siehe Punkt 8), V7 (Sheet ziehen), KW nur im Wochentitel und in der Monatsspalte.

## 6. Änderungen gegenüber `DESIGN.md` nach Freigabe

Die Blöcke beziehen sich auf Abschnitt 13 von `DESIGN.md`. Wo "ersetzt" steht, wird die genannte Regel dort vollständig ersetzt. Werte für E1 (b) und E2 (a) sind als eigene Blöcke markiert.

### 6.1 Tokens

```css
/* hell: ergänzen bzw. ändern */
:root{
  --bg-grouped:#FFFFFF;      /* vorher #F2F2F7: weißer Grund, graue Gruppen */
  --surface:#F4F4F6;         /* vorher #FFFFFF: Gruppenfläche */
  --group:#F4F4F6;           /* neu: Gruppen in Detail, Formular, Einstellungen */
  --grid-half:#F4F4F7;       /* neu: Halbstundenlinien */
  --now:#E5322D;             /* neu: Jetzt-Linie, immer rot */
  --ev-line-a:30%;           /* neu: Innenlinie der Termine in Schriftfarbe */
  --past-fade:35%;           /* neu: Aufhellung vergangener Termine */
  /* entfallen: --ev-fill-pct, --ev-ink-pct, --ev-ink-base, --ev-edge-pct */
}
/* dunkel: ergänzen bzw. ändern */
:root[data-rt="dark"]{
  --bg:#121212;              /* vorher #0D0D0D */
  --bg-grouped:#121212;
  --surface:#1E1E1E;
  --group:#1E1E1E;
  --grid:#222224;
  --grid-half:#1A1A1C;
  --now:#FF5A52;
  --glass-solid:#262628;
}

/* Nur bei E1 (b) Blau */
:root{--accent:#0878BA;--accent-fill:#0878BA;--focus:rgba(8,120,186,.40);--switch-on:#0878BA}
:root[data-rt="dark"]{--accent:#29AEF7;--accent-fill:#0878BA;--focus:rgba(41,174,247,.45);--switch-on:#29AEF7}
```

### 6.2 Termine (ersetzt die Regeln `.ev,.bar,.mb`, `.ev`, `.ev.ro`, `.ghost`, `.ev.ghost`, `.bar.ghost`)

```css
.ev,.bar,.mb{
  background-color:var(--c,#66707A);
  color:var(--ink,#FFFFFF)}
.ev{position:absolute;border-radius:var(--r-s);overflow:hidden;cursor:pointer;padding:2px 4px 2px 5px;line-height:15px;
  box-shadow:inset 0 0 0 1px color-mix(in srgb,var(--ink,#fff) var(--ev-line-a),transparent),0 0 0 1px var(--bg);
  container-type:size}
.ev .es{opacity:.85}
.ev .ic,.bar .ic,.mb .ic{color:currentColor}
/* Vergangene Termine (V4): Farbe zum Hintergrund hin aufhellen */
.ev.past,.bar.past,.mb.past{
  background-color:color-mix(in srgb,var(--c,#66707A) calc(100% - var(--past-fade)),var(--bg));
  color:color-mix(in srgb,var(--ink,#fff) calc(100% - var(--past-fade)),var(--bg))}
/* Nur lesbar: helle Schraffur auf voller Farbe */
.ev.ro{background-image:repeating-linear-gradient(135deg,transparent 0 6px,color-mix(in srgb,var(--ink,#fff) 18%,transparent) 6px 7px)}
/* Ziehen */
.ghost{z-index:7;pointer-events:none;opacity:.94;background-color:var(--c,#66707A)}
.ev.ghost,.bar.ghost{box-shadow:0 0 0 2px var(--bg),var(--lift-shadow)}
/* V6 bei E6: Termine mit Uhrzeit im Monat mit dunklerer Kante */
.mb.timed{box-shadow:inset 3px 0 0 color-mix(in srgb,var(--c,#66707A) 65%,#000)}
```

Skript (klein): neben `--c` auch `--ink` setzen. Hilfsfunktion:

```js
/* Schriftfarbe mit dem besseren Kontrast (WCAG) zur Kalenderfarbe */
function inkFor(hex){
  var n=parseInt(hex.slice(1),16);
  var c=[n>>16&255,n>>8&255,n&255].map(function(v){v/=255;return v<=0.04045?v/12.92:Math.pow((v+0.055)/1.055,2.4);});
  var L=0.2126*c[0]+0.7152*c[1]+0.0722*c[2];
  return 1.05/(L+0.05)>=(L+0.05)/0.0616?'#FFFFFF':'#1C1C1E';
}
```

Ausgabe in `rGrid` und `placeMonthBars`: `'--c:'+evColor(i)+';--ink:'+inkFor(evColor(i))`, beim Geist zusätzlich `gh.style.setProperty('--ink',inkFor(color))`. Vergangene Termine bekommen die Klasse `past` (Ende vor jetzt), Termine mit Uhrzeit im Monat die Klasse `timed`.

Palette:

```js
var PAL=['#2D6FD6','#23824A','#E07A1F','#7E57C2','#D6336C','#0F7C84','#9A6B4A','#66707A'];
```

### 6.3 Zeitachse (ersetzt bzw. ergänzt)

```css
.wk-head{height:60px}
.dh{gap:2px}
.dh .dn{font-size:13px;line-height:16px;font-weight:500}
.dh .dd{width:36px;height:36px;font-size:20px;font-weight:500}
.dh.td .dd{font-weight:600}
.cols{background-image:linear-gradient(var(--grid) 1px,transparent 1px),linear-gradient(var(--grid-half) 1px,transparent 1px);
  background-size:100% var(--h),100% var(--h);background-position:0 0,0 calc(var(--h) / 2)}
.now{border-top-color:color-mix(in srgb,var(--now) 45%,transparent)}
.now i,.now i::before{background:var(--now)}
```

### 6.4 Kopfzeile und Umschalter

```css
.top .t1{font-size:20px;line-height:25px}
.kw{font-family:var(--font-display);font-size:inherit;font-weight:600;letter-spacing:-.01em;color:var(--label-2);margin-left:6px}
.kw::before{content:"\00B7\00A0"}
.today-btn{padding:0 8px;font-size:15px;font-weight:600;color:var(--accent)}
.today-btn.here{color:color-mix(in srgb,var(--accent) 40%,transparent)}   /* V5: heute sichtbar */
.top .ibtn{width:40px;height:40px;color:var(--label)}

/* Nur bei E2 (a): drei Pillen */
.seg{gap:8px;margin:4px 16px 10px;padding:0}
.seg button{height:34px;background:var(--fill-2);font-size:15px;font-weight:500}
.seg button.on{background:var(--accent-fill);color:var(--on-accent);font-weight:600}
```

Im Glas-Block von Abschnitt 13 werden `.today-btn`, `.top .ibtn` und (bei E2 a) `.seg` aus allen Selektorlisten entfernt: Grundregel, `::after`-Lichtrand, `@supports`-Rückfall, `prefers-reduced-transparency` und `data-glass="off"`. Skript: `today-btn` bekommt die Klasse `here`, wenn heute im sichtbaren Zeitraum liegt (ersetzt die bisherige Umsetzung von V5).

### 6.5 Unterseiten, Gruppen, Detail, Formular

```css
/* Großer Titel im Inhalt */
.ptitle{margin:4px 16px 12px;font-family:var(--font-display);font-size:28px;line-height:34px;font-weight:700;letter-spacing:-.02em}
.dhead h1{font-size:28px;line-height:34px}
.dhead .cdot{display:none}
.dstrip{height:4px;background:var(--c);margin:0 0 12px}

/* Gruppen */
.grp{margin:0 16px 8px;background:var(--group);border-radius:var(--r-l);overflow:hidden}
.grp-label{padding:16px 32px 6px;font-size:13px;line-height:18px;font-weight:600;color:var(--label-2)}
.grp>.drow,.grp>.frow{padding-left:16px;padding-right:16px}
.grp>.drow>.ic,.grp>.frow>.ic{width:20px;height:20px}
.grp>.drow+.drow,.grp>.frow+.frow{background-image:linear-gradient(var(--sep),var(--sep));background-size:calc(100% - 52px) 1px;
  background-position:right top;background-repeat:no-repeat}
.grp>.frow+.frow::before{content:none}

/* Formularfelder */
.title-in{width:calc(100% - 32px);margin:0 16px 8px;padding:12px 14px;border-radius:14px;background:var(--group);
  font-family:var(--font);font-size:20px;line-height:25px;font-weight:600;letter-spacing:0}
.frow textarea{background:var(--bg)}

/* Breite Buttons und Löschen (E4) */
.btn.wide{height:50px;border-radius:14px}
.btn.outline{width:100%;height:50px;border-radius:14px;background:transparent;box-shadow:inset 0 0 0 1.5px currentColor}
.btn.danger{color:var(--danger)}
.dfoot{padding:24px 16px 8px}
```

Skript und Markup (klein, ohne Verhaltensänderung):

1. `rForm`, `rRecur`, `rSettings`: Titel aus `.appbar .ttl` entfernen und als `<h1 class="ptitle">` an den Anfang von `.scroll` setzen. Die Leiste enthält dann nur noch die runden Buttons und "Speichern" bzw. "Fertig".
2. `rDetail`: als erstes Element in `.scroll` `<div class="dstrip" style="--c:Kalenderfarbe"></div>`. Zeilen Zeit, Wiederholung, Ort, Kalender in eine `.grp`, Beschreibung mit `.grp-label` "Beschreibung" in eine eigene `.grp`, Erinnerungen ebenso.
3. `rForm`: Gruppen (Ganztägig, Beginn, Ende), (Kalender, Ort), (Beschreibung), (Erinnerungen), (Wiederholung) jeweils in `.grp`, die bisherigen `.sect` werden `.grp-label`.
4. Einstellungen: dank der Token-Änderung (`--bg-grouped`, `--surface`) sonst keine Änderung nötig.
5. Bei E4: Mülleimer-Button in der Leiste von `rDetail` entfernen, am Ende von `.scroll` (nicht bei nur lesbaren Kalendern) `<div class="dfoot"><button class="btn outline danger" data-act="detailDelete">Termin löschen</button></div>`.
6. Bei E3: in `rForm` statt der Kalender-Pille eine `.chips`-Reihe mit `.chipb` je beschreibbarem Kalender. Aktiver Chip: `style="--c:..;--ink:.."` und Klasse `cal`:

```css
.chipb.cal.on{background:var(--c);color:var(--ink,#fff)}
```

### 6.6 Login

```css
.login{align-items:stretch;justify-content:flex-start;text-align:left;padding:72px 24px 32px}
.logo{width:56px;height:56px;border-radius:14px;margin-bottom:16px}
.login .btn.wide{margin-top:8px}
```

### 6.7 Was gleich bleibt

Glas-Rezept und Rückfallebenen, Abstände, Radien (außer breiten Buttons), Bewegung, Sheets, Dialoge, Menü, Snackbar, Benachrichtigung, Monatsraster mit nur waagerechten Linien, Statusleiste, Gestenleiste, Seitenleiste, keine Scrollbalken.

## 7. Screenshots der Referenz (lokal, nur zum Ansehen)

Im Scratchpad, nicht im Projekt:

- `C:\Users\rel\AppData\Local\Temp\claude\s\344858455886\scratchpad\ref-repo\repo\.github\assets\week.png` (Woche, hell)
- `C:\Users\rel\AppData\Local\Temp\claude\s\344858455886\scratchpad\ref-repo\repo\.github\assets\month.png` (Monat)
- `C:\Users\rel\AppData\Local\Temp\claude\s\344858455886\scratchpad\ref-repo\repo\.github\assets\event.png` (Termin-Detail)
- weitere: `new-event.png`, `week-dark.png`, `android-week.png`, `drawer.png`, `settings.png`, `login.png` im selben Ordner
