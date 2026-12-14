# Hinweise für Claude

## Versionsnummer

Die Version steht in `app/build.gradle.kts` als `val baseVersion = "X.Y.Z"` (genau diese Zeilenform, die Release-Werkzeuge lesen sie).

- **Bugfix oder ganz kleine Änderung:** `Z` um eins erhöhen (z. B. 0.2.0 -> 0.2.1).
- **Neue Funktion (Feature):** `Y` um eins erhöhen und `Z` auf 0 setzen (z. B. 0.2.1 -> 0.3.0).
- **`X` (Hauptversion):** nur auf ausdrückliche Anweisung des Projektinhabers erhöhen.

Die Version wird mit der Änderung hochgezählt, spätestens vor dem Push. Mehrere Änderungen vor einem Push zählen nur einmal, und zwar nach der größten (ein Feature schlägt einen Bugfix).

## Projektstand

Aktueller Stand, Pakete und offene Punkte: `PROJEKTSTAND.md`. Architektur: `docs/architektur.md`, Anforderungen: `ANFORDERUNGEN.md`, Oberfläche: `docs/DESIGN.md`, Handprüfungen: `docs/servertest-plan.md`.
