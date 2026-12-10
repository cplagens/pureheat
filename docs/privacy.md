# Datenschutzerklärung für PureHeat / Privacy policy for PureHeat

Stand / Last updated: 2026-12-10

[Deutsch](#deutsch) · [English](#english)

## Deutsch

Verantwortlich: Christian Plagens. Kontakt: über die Issues des Projekts auf GitHub,
<https://github.com/cplagens/pureheat/issues>.

PureHeat ist eine kostenlose Open-Source-App ohne Werbung und ohne Tracking. Die App überträgt
Daten nur an folgende Stellen:

1. **Homematic IP Cloud (eQ-3 AG)** – um den Zustand deiner Heizung abzurufen und, nur auf deinen
   ausdrücklichen Wunsch und nach Bestätigung, Heizprofile oder den Handbetrieb zu ändern. Dabei werden die SGTIN deines
   Access Points und ein Zugangstoken übertragen. Es gilt die Datenschutzerklärung von eQ-3.
   **Oder**, wenn du statt der Cloud **Home Assistant** wählst: dein eigener Home-Assistant-Server
   (Adresse und Zugriffstoken gibst du selbst ein, nur https). Die App liest dort Zustand und
   Verlauf deiner Heizung und schreibt nur auf deinen ausdrücklichen Wunsch und nach Bestätigung
   (Heizprofile, Handbetrieb). „Im Netzwerk suchen“ fragt nur in deinem lokalen Netz (mDNS) nach
   Home Assistant. Die Daten bleiben zwischen deinem Telefon und deinem Server.
2. **Open-Meteo** (open-meteo.com) – für Wetter und Vorhersage. Übertragen wird nur der Standort
   deines Zuhauses, auf etwa 1 km gerundet. Kein Konto, keine weiteren Daten.
3. **Google Play** – nur wenn du freiwillig „einen Kaffee spendierst“: Die Zahlung läuft vollständig
   über Google Play (Google Play Billing); es gilt die Datenschutzerklärung von Google. Die App
   erfährt nur, ob der Kauf geklappt hat, und speichert dazu nichts. Der Entwickler sieht nur die
   Bestelldaten, die Google in der Play Console anzeigt, und nutzt sie nur für die Abrechnung.

Alle Messwerte, Raumbeschreibungen und Einstellungen werden **nur auf deinem Telefon** gespeichert
(bis zu 2 Jahre). Raumbeschreibungen und Beschreibungen von Heizprofilen werden mit KI **auf dem
Gerät** ausgewertet (Gemini Nano über Android AICore); sie verlassen das Telefon nicht. Beim
Diktieren nutzt die App die Spracheingabe deines Systems; deren Anbieter kann die Sprache online
verarbeiten. Exportierst du Daten, entscheidest du selbst, wohin sie gehen.

Der Entwickler erhält keine Daten. Beim Abmelden in der App werden Zugangsdaten, Messwerte,
Raumbeschreibungen und Sicherungen gelöscht; beim Deinstallieren alle Daten der App.

## English

Controller: Christian Plagens. Contact: via the project's issues on GitHub,
<https://github.com/cplagens/pureheat/issues>.

PureHeat is a free open-source app without ads and without tracking. The app only sends data to:

1. **Homematic IP Cloud (eQ-3 AG)** – to read the state of your heating and, only when you
   explicitly ask for it and confirm, to change heating profiles or manual mode. The SGTIN of your access point and
   an access token are sent. eQ-3's privacy policy applies.
   **Or**, if you choose **Home Assistant** instead of the cloud: your own Home Assistant server
   (you enter its address and access token yourself, https only). The app reads the state and
   history of your heating there and writes only when you explicitly ask for it and confirm
   (heating profiles, manual mode). "Search the network" only asks within your local network
   (mDNS) for Home Assistant. The data stays between your phone and your server.
2. **Open-Meteo** (open-meteo.com) – for weather and forecast. Only the location of your home,
   rounded to about 1 km, is sent. No account, no other data.
3. **Google Play** – only if you voluntarily "buy me a coffee": the payment is handled entirely by
   Google Play (Google Play Billing); Google's privacy policy applies. The app only learns whether
   the purchase succeeded and stores nothing about it. The developer only sees the order details
   Google shows in the Play Console and uses them only for accounting.

All measurements, room descriptions and settings are stored **only on your phone** (up to 2 years).
Room descriptions and heating profile descriptions are analysed with AI **on the device** (Gemini
Nano via Android AICore); they do not leave the phone. For dictation the app uses your system's
speech input, whose provider may process speech online. If you export data, you decide where it
goes.

The developer receives no data. Signing out in the app deletes credentials, measurements, room
descriptions and backups; uninstalling deletes all of the app's data.
