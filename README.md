# Ich verkaufe mein Auto (Android)

Kotlin / Jetpack Compose · minSdk 26 · Paket `de.quantum.autoverkauf`

## Funktionen

**Foto-Assistent**
- Checkliste mit ~20 Basis-Fotos (Außen, Innen, Räder, Technik, Unterlagen) plus automatisch erzeugte Aufgaben:
  - je Ausstattungsmerkmal (Navi, AHK, Panoramadach, Leder, Rückfahrkamera, Scheckheft …)
  - je eingetragenem Mangel (Nahaufnahme + Übersicht)
- „Was noch fehlt“: priorisierte Hinweise (Titelbild zuerst, fehlende Pflichtfotos, Fotos mit Qualitätsproblemen,
  Zustand „gebraucht“ ohne eingetragene Mängel …)
- Kamera (CameraX) im Querformat mit Rahmen-Overlay je Motiv, Drittel-Raster, Wasserwaage (Gravity-Sensor), Tap-to-Focus
- Prüfung nach jeder Aufnahme: zu dunkel/hell, Überbelichtung, Unschärfe (Laplace-Varianz), Neigung
- „Übernehmen & nächstes“ führt durch alle fehlenden Fotos
- Teilen aller Fotos in Inseratsreihenfolge (Titelbild zuerst)

**Preisfinder**
- Öffnet mobile.de bzw. AutoScout24 im WebView mit vorbelegter Suche (AutoScout24 mit EZ-/km-/kW-/Kraftstoff-/Getriebe-Filter,
  mobile.de über die Marke-Modell-Kraftstoff-Seite)
- „Seite übernehmen“ / „Auto (5 Seiten)“: liest die Angebotskarten layout-unabhängig aus (Preis, km, EZ, kW, Link),
  scrollt für Lazy-Loading und blättert selbst weiter
- Lokaler Vergleichsfilter: EZ ±2 J., km ±40 %, Leistung ±15 %, Ausreißer per IQR raus
- Schätzung: Regression Preis ~ km + Alter (ab 8 Angeboten), sonst gewichtete Nachbarn; Zustand + HU-Restlaufzeit als Faktor
- Ausgabe: Inseratspreis (VB), Schmerzgrenze, Schnellverkauf, Spanne, Preiseffekt je 10.000 km / Jahr, Streudiagramm

**Inseratstext** – Generator aus den Fahrzeugdaten, editierbar, kopieren/teilen.

Alles client-side, kein Backend. Daten in SharedPreferences, Fotos in `filesDir/photos`.

## Bauen

Android Studio öffnen → Sync → Run. Oder: `./gradlew assembleDebug`

## Hinweise

- Portal-Layouts ändern sich; der Parser hängt nur an Textmustern (€, km, MM/JJJJ), nicht an CSS-Klassen.
- Captchas / Cookie-Banner löst der Nutzer selbst im sichtbaren WebView.
- Die AGB von mobile.de/AutoScout24 untersagen automatisiertes Auslesen. Für den Eigengebrauch unkritisch,
  für eine Play-Store-Veröffentlichung vorher klären.
