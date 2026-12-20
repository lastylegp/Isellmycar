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

## Anonymisierung (on-device)

Nach jeder Aufnahme bzw. jedem Galerie-Import:
- **Kennzeichen**: ML Kit Texterkennung + DE/EU-Kennzeichenmuster, Fallback: helles Rechteck mit Text im unteren Fahrzeugbereich → stark verpixelt/weichgezeichnet
- **Umweltplakette**: runde grüne Fläche im oberen Fahrzeugbereich → verpixelt
- **Fremdfahrzeuge**: MediaPipe-Objekterkennung (EfficientDet-Lite2); alles außer dem Hauptfahrzeug wird aus der Umgebung aufgefüllt, das eigene Auto bleibt unberührt
- Jeder Bereich per Antippen an/aus, eigene Bereiche aufziehbar, Vorschau vor dem Übernehmen
- Original wird privat aufbewahrt (`filesDir/originals`) → später erneut bearbeitbar; geteilt wird nur die bearbeitete Version (ohne EXIF/GPS)

Das Modell `efficientdet_lite2.tflite` lädt Gradle beim ersten Build automatisch nach `app/src/main/assets/`.

## Galerie-Import

In der Foto-Liste „Galerie“ bei jedem Motiv bzw. in der Kamera. Importierte Bilder laufen durch dieselbe Prüfung + Anonymisierung.

## Fahrzeugschein-Import

Fahrzeugdaten → „Fotografieren“ / „Aus Galerie“: ML-Kit-Texterkennung liest D.1 (Marke), D.3 (Handelsname), B (EZ), P.2 (kW) und P.3 (Kraftstoff).
Halter, Adresse, FIN werden nicht übernommen; die temporäre Kopie in der App wird nach der Erkennung gelöscht (Galerie-Original bleibt).

## Galerie-Ordner

Jedes bearbeitete Foto landet zusätzlich in **Bilder/Ich verkaufe mein Auto**, nummeriert in Inseratsreihenfolge
(`01_Titelbild_Front_links.jpg` …). Häkchen in der Foto-Liste exportiert alle erneut.
