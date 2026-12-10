# Release Notes

[English](ReleaseNotes.md) · **Deutsch**

Neueste Version oben. Die Version ist der Git-Tag des Releases (`vX.Y.Z`, siehe `appVersion` in
`gradle.properties`).

## Unveröffentlicht

## 2.0.0 – Home Assistant, Handbetrieb und Selbsttest (Dezember 2026)

- **Home Assistant als zweite Datenquelle** (neben der Homematic IP Cloud): Verbindung über
  Homematic(IP) Local per https mit Zugriffstoken; selbstsignierte Zertifikate werden erst
  vertraut, wenn du den Fingerabdruck bestätigst. „Im Netzwerk suchen“ findet Home Assistant im
  lokalen Netz. Einrichtung und „Zuordnung vorschlagen“ schlagen Heizkreise, Fensterkontakte und
  den Außensensor anhand der Home-Assistant-Bereiche und Kanalnamen vor; du prüfst und speicherst
  unter „Zuordnung“. Änderungen in Home Assistant erscheinen bei offener App innerhalb von
  Sekunden. Der Verlauf beginnt mit dem, was der Recorder schon hat (bis 30 Tage), Lücken werden
  später daraus gefüllt. Wochenprofile P1–P6 lassen sich auch über Home Assistant ansehen,
  bearbeiten und (wo der Thermostat es anbietet) aktivieren – mit derselben Bestätigung, Sicherung
  und Rückgängig; Umbenennen bleibt der Cloud vorbehalten.
- Einrichtung: „Cloud oder Home Assistant? ›“ erklärt beide Verbindungsarten, für wen sie passen
  und was vorzubereiten ist. Auch über die Hilfe erreichbar.
- **Handbetrieb:** einen Raum auf eine feste Temperatur stellen, die bleibt (das Heizprofil
  pausiert); mit einem Tipp zurück zum Profil. Beides mit Bestätigung, über Cloud und Home Assistant.
- **Raummodell lernt die Sonne:** die Sonneneinstrahlung (Open-Meteo, derselbe gerundete Standort)
  fließt ins Modell, Räume mit Süd- oder Westfenstern gelten nicht mehr fälschlich als schlecht
  heizend. Die Raummodell-Karte zeigt, wie stark die Sonne den Raum wärmt; Ausblick und Probelauf
  nutzen die vorhergesagte Sonne. Der Demo-Modus hat auch sonnige und trübe Tage.
- Raummodell: ein abgesenkter Sollwert (z. B. nachts bei offenem Fenster) zählt als „Heizung aus“,
  nicht als Zieltemperatur. Die Karte zeigt, wie warm der Raum am Ende der Absenkung noch ist
  (gemessen), und das Aufheizen von dort.
- **Info: Selbsttest** – Funk, Geräte, Heizkreise, Aufzeichnungslücken, Einstellungen und Raummodell
  auf einen Blick, mit Hinweisen und einem teilbaren Bericht. Nur lesend.
- Info: Störungshandbuch – jede Störung, die die App erkennt, mit Ursachen und Abhilfe.
- Komfortzeiten: in andere Räume kopieren, mit Auswahl der Wochentage (z. B. Mo–Fr auf einmal).
- Export/Import enthält auch die Komfortzeiten und die Home-Assistant-Zuordnung; ältere
  Exportdateien lassen die Komfortzeiten auf dem Telefon unverändert.
- Übersicht: „Ventil offen in n Räumen“ zählt Räume – ein Handtuchheizkörper zählt mit seinem Raum,
  nicht als eigener Raum.
- Diagramme: liegen Sollwertwechsel dicht beieinander, wird die Kurzform („21°“) gezeigt statt das
  Label wegzulassen.
- Raum-Reihenfolge: größere ↑/↓-Knöpfe.
- Aktualisierte Bibliotheken (Compose, AndroidX, OkHttp 5, Coroutines, Play Billing, ML Kit GenAI 1.0).

## 1.2.0 – Störungen und Komfortzeiten (November 2026)

- Störungen werden sofort angezeigt: ein Banner oben in der Übersicht und eine Zeile in der
  Raumkarte (z. B. Stellantrieb sitzt nicht auf dem Ventil, Ventil klemmt, Gerät nicht
  erreichbar, Batterie schwach, Notbetrieb). Antippen zeigt wahrscheinliche Ursachen und was zu
  tun ist.
- Benachrichtigung, wenn bei geschlossener App eine neue Störung auftritt (unter Info
  abschaltbar).
- Der Ventilzustand wird im Verlauf gespeichert; Stunden mit gestörtem Ventil fließen nicht mehr
  ins Raummodell ein.
- Die Reihenfolge der Räume ist jetzt ein Screen mit Karten (wie Hilfe und Info) statt eines
  Dialogs.
- „Info“ ist jetzt ein Screen mit Karten wie der Rest der App (Sprache, Benachrichtigungen, Daten,
  Unterstützen, Open Source).
- Neuer Screen „Komfortzeiten“ (aus dem Heizprofil): je Wochentag festlegen, wann ein Raum warm
  sein soll, mit Vorlagen und einem Entwurf aus dem aktuellen Profil. Nur auf dem Telefon
  gespeichert; an die Heizung wird noch nichts geschrieben.
- Komfortzeiten: eine Karte zeigt, was der Planer für deine Zeiten vorschlägt und wie er sich
  letzte Woche im Vergleich zum aktuellen Profil geschlagen hätte (Komfort gehalten,
  Ventilstunden, mittlere Temperatur, beide Kurven). „Im Profil-Editor öffnen“ übernimmt den
  Vorschlag in den Profil-Editor; gespeichert wird erst, wenn du die Änderungen prüfst und
  bestätigst.

## 1.1.0 – Raummodell aus allen Daten (November 2026)

- Übersicht: die Aufheiz-/Abkühlzeile jedes Raums kommt jetzt aus dem Raummodell über alle
  Daten und zeigt damit schon ab der ersten Woche Zeiten statt „lernt noch“. Zeigt der Probelauf,
  dass das klassische Modell für einen Raum deutlich genauer ist, wird dieses angezeigt.
- Raumdetail: das Temperaturdiagramm zeigt die nächsten 12 Stunden so, wie das Raummodell sie
  erwartet, und wann jedes Aufheizen sein Ziel erreichen soll. Raummodell-Karte überarbeitet:
  Zuverlässigkeits-Abzeichen, Kennzahlen, morgen mit deinem aktiven Profil; Details auf Wunsch.
  Probelauf als Trefferquote, Abweichungsdiagramm und nächste Prüfung.
- Raummodell-Karte: Diagramm eines simulierten Tages (Absenkung → Komfort → Absenkung) für beide
  Modelle; das Modell aus allen Daten mit seinen Vorhersagen, welche Werte gemessen oder nur
  geschätzt sind, und seine wöchentlichen Versionen mit dem Fehler der letzten Woche (auch als
  Diagramm).
- Probelauf: sobald es ein Raummodell aus allen Daten gibt (nach 7 Tagen), sagt es neben dem
  Physikmodell voraus; die Detailansicht zeigt seine eigene Trefferquote.
- Fenster offen: gilt nicht mehr als geschlossen, wenn die Heizung anläuft oder die Temperatur
  nur leicht schwankt; morgendliches Heizen gegen ein offenes Fenster fließt nicht ins Raummodell.
- Heizprofil: „Letztes Speichern rückgängig“ fragt jetzt vor dem Schreiben in die Cloud nach.
- Heizprofil-Editor: „Phase hinzufügen“ hängt die neue Phase direkt hinter die letzte an (statt
  in die größte Lücke, meist am frühen Morgen).
- Heizprofil speichern: die Auswahl weiterer Räume kommt zuerst, lange Änderungslisten sind
  eingeklappt; andere Räume bekommen nur die geänderten Tage (vorher: die ganze Woche).
- Info: die Sprachauswahl ist auf eine Zeile eingeklappt.
- Abmelden löscht auch den letzten Datenexport aus dem App-Cache.
- Profil-Editor: Screenreader sagen die −/+-Tasten mit dem Namen ihres Werts an.

## 1.0.0 – erste Veröffentlichung (November 2026)

**Anzeige**
- Übersicht je Raum: Ist/Soll, Luftfeuchte, Öffnung jedes Ventils (Heizkreis), Warnung bei
  „Ventil lange offen, Raum wird nicht wärmer“. Reihenfolge: Thermostate, deren Name einen
  Raumnamen enthält (z. B. Handtuchheizkörper), stehen hinter dem Raum; „Reihenfolge“ zum
  Selbst-Anordnen.
- 24-h-Verlauf je Raum mit Zeitmarken für Sollwert-Wechsel und erkannte Ereignisse; Detailansicht
  mit 24 h bis 60 Tagen, Außentemperatur, jedem Kanal und Luftfeuchte, Werten per Antippen; Datum
  und Wochenraster bei langen Zeiträumen; Bereiche über „Ansicht“ ausblendbar.
- Außentemperatur und Wetterprognose (Open-Meteo, Standort auf ~1 km gerundet).

**Lernen und Vorhersagen**
- Aufzeichnung im Hintergrund (15/30/60 min je nach Aktivität), 2 Jahre Aufbewahrung.
- Raummodell je Raum (Wärmeverlust k, Heizleistung P, Totzeit des Estrichs) mit
  Aufheiz-/Abkühlzeiten.
- **Fenster-offen-Erkennung** aus der Temperaturkurve, ohne Fensterkontakte: prüft, ob trockenere
  Außenluft hereinkam (absolute Luftfeuchte innen und außen), und kommt mit Sensoren zurecht, die
  nur größere Sprünge melden.
- **Duschen/Baden** wird in Bädern am schnellen Anstieg der Luftfeuchte erkannt.
- Offene Fenster und Duschen bleiben beim Lernen des Raummodells außen vor.
- Probelauf: tägliche Vorhersagen, wann Aufheizphasen ihr Ziel erreichen, mit Trefferquote.
- Raumeigenschaften per Text oder Diktat, erkannt mit KI auf dem Gerät (Gemini Nano) bzw.
  Stichwörtern; sie liefern die Startwerte des Modells und bestimmen, was erkannt wird (keine
  Fenster → keine Fenster-offen-Erkennung, keine Dusche/Wanne → keine Duschen-Erkennung).

**Heizprofile**
- Wochenprofile ansehen und bearbeiten (Ziehen, genaue Zeiten, Tage kopieren, auf andere Räume
  übertragen), umbenennen, aktivieren, letzte Speicherung rückgängig machen. Vor dem Speichern
  Liste aller Änderungen, Sicherung der alten Version und Prüfung nach dem Speichern.
- **Aus Beschreibung erstellen:** Woche in eigenen Worten schreiben oder diktieren, die KI auf dem
  Gerät macht daraus einen Vorschlag zum Prüfen und Speichern.

**Sonstiges**
- **Demo-Modus:** „Demo ausprobieren“ auf dem Einrichtungsbildschirm zeigt eine Beispielwohnung
  mit erfundenen Daten – ohne Access Point, offline; beenden mit „Abmelden“.
- **Export und Import:** alle Messwerte (CSV) und Einstellungen als ZIP – teilen oder als Datei
  speichern; Import z. B. auf einem neuen Telefon (Info → Daten).
- **Kaffee spendieren:** unter Info eine freiwillige Unterstützung von 1,99 € / 1,99 $ über
  Google Play. Sie schaltet nichts frei; der Bereich erscheint nur, wenn die App aus Google Play
  installiert wurde.
- 12 Sprachen (Deutsch, Englisch, Französisch, Spanisch, Italienisch, Portugiesisch,
  Niederländisch, Polnisch, Türkisch, Russisch, Japanisch, Chinesisch), Systemsprache oder eigene Wahl.
- Hilfe in der App, Hinweis zur Akku-Einstellung für lückenlose Aufzeichnung.
- Android 8 bis 16 (Ziel-API 36).
- Kostenlos und Open Source (Apache 2.0), ohne Werbung, ohne Tracking.
