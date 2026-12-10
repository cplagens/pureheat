<p align="center">
  <img src="docs/assets/logo.svg" width="128" height="128" alt="PureHeat logo">
</p>

<h1 align="center">PureHeat</h1>

<p align="center">
  <b>English</b> · <a href="README.de.md">Deutsch</a>
</p>

<p align="center">
  <b>See what your floor heating is really doing.</b><br>
  Android app for Homematic IP floor heating – shows what the official app doesn't,
  and learns how each room behaves.
</p>

<p align="center">
  <a href="LICENSE.md"><img src="https://img.shields.io/badge/License-Apache%202.0-blue.svg" alt="License: Apache 2.0"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose">
  <img src="https://img.shields.io/badge/Languages-12-14B8A6" alt="12 languages">
  <img src="https://img.shields.io/badge/Ads%20%26%20tracking-none-0B3B5B" alt="No ads, no tracking">
</p>

<p align="center">
  <a href="https://paypal.me/ChristianPlagens"><img src="https://img.shields.io/badge/PayPal-donate-00457C?logo=paypal&logoColor=white" alt="Donate via PayPal"></a>
</p>

<p align="center">
  <a href="#join-the-beta"><img src="https://img.shields.io/badge/Google%20Play-join%20the%20beta-01875F?logo=googleplay&logoColor=white" alt="Join the beta on Google Play"></a>
</p>

> [!TIP]
> <a id="join-the-beta"></a>**Join the beta:** 1) Join the Google Group
> [pureheat-test](https://groups.google.com/g/pureheat-test), 2) opt in on
> [Google Play](https://play.google.com/apps/testing/de.cplagens.pureheat) and install the app with the
> same Google account. Please keep it installed for 14 days and report bugs and ideas as
> [issues](https://github.com/cplagens/pureheat/issues). No Homematic IP system? The demo mode works too.

---

| <img src="docs/screenshots/dashboard.png" width="200" alt="Overview with valve opening per circuit, detected shower and open window"> | <img src="docs/screenshots/room-detail.png" width="200" alt="Room detail with temperature, outdoor temperature, valve and humidity"> | <img src="docs/screenshots/room-model.png" width="200" alt="Learned room model and probe run with hit rate"> | <img src="docs/screenshots/heating-profile.png" width="200" alt="Weekly heating profile"> |
|:-:|:-:|:-:|:-:|
| Which circuit is heating | Detected open window | Learned room model and probe run | Heating profiles |

<sub>Screenshots from the built-in demo mode with invented data.</sub>

## Why PureHeat?

The official app shows target and current temperature – but not **what is happening at the heating
manifold**. With floor heating in a slow-reacting screed, that is exactly what matters: Which circuit
is heating right now? How far is the valve open? How long does the bathroom take to warm up in the
morning? PureHeat answers these questions from the data your system already provides.

## Features

### 🔥 Heating circuits at a glance
- See instantly **which heating circuit is open** and how far each valve actuator is open.
- Warning when a valve has been open for a long time but the room is not getting warmer – e.g. a
  stuck valve pin.
- **Faults** (actuator not seated, valve stuck, unreachable, low battery …) right away, with likely
  causes and fixes – optionally as a notification.
- Current and target temperature, humidity, outdoor temperature and weather forecast.
- **Self check**: radio signal, devices, heating circuits and recording gaps at a glance.

### 📈 History
- Recorded in the background (every 15–60 minutes, battery-friendly) and kept for **2 years**.
- Detail view per room for up to 60 days with temperature, valve opening and events.
- Export and import of measurements and settings.

### 🧠 Learning room model
- A physical model for every room: **heat loss**, **heating power** and **dead time** of the screed.
- It also learns how much the **sun** warms each room (solar radiation from Open-Meteo).
- From that, heat-up and cool-down times: "How long does it take from 19 to 22 °C?"
- A **probe run** checks the predictions against reality every day – so you see how good the model
  really is.

### 🪟 Event detection
- **Open windows** and **showering/bathing** are detected from temperature and humidity.
- Describe **room properties** by text or dictation ("bathroom with shower, no window") – evaluated
  by AI **on the device** (Gemini Nano), no cloud. The description sharpens the detection.

### 🗓️ Convenient heating profile editing
- Edit, rename, activate and undo profiles.
- Get a heating profile suggestion from a description in your own words.
- **Comfort times**: say when each room should be warm; the planner suggests a profile and compares
  it with yours. Copy them to other rooms, by weekday.
- **Manual mode**: a fixed temperature until you switch back to the profile.
- Before every save a **list of changes** and a confirmation, a **backup** beforehand, and a
  **read-back check** afterwards that the cloud applied everything correctly.

### 🏠 Cloud or Home Assistant
- Connect via the **Homematic IP Cloud** (access point HmIP-HAP) or your own **Home Assistant**
  with the Homematic(IP) Local integration (e.g. a CCU/OpenCCU) – local, https only.
- With Home Assistant: network search, suggested assignment of circuits/rooms, live updates and the
  history its recorder already holds (up to 30 days).

### 🌍 And also
- 12 languages (English, German, French, Spanish, Italian, Portuguese, Dutch, Polish, Turkish,
  Russian, Japanese, Chinese).
- Detailed help right in the app.

## Privacy and safety

### What is recorded

PureHeat stores only what it needs for the history and the room model, in a database **on your
device**:

| Data | Purpose |
|---|---|
| Current and target temperature, humidity and valve opening per room | History, room model, window and shower detection |
| Valve opening per heating circuit | Which circuit is heating, valve warnings |
| Outdoor temperature, outdoor humidity, hourly forecast and solar radiation | Heat loss in the model, heat-up predictions, window detection |
| Predictions of the probe run and their results | Checking how good the model is |
| Your room descriptions and view settings | Detection rules, layout |

The history is kept for 2 years (about 120 KB per day, roughly 90 MB after 2 years) and is deleted
automatically after that. Export and import only happen when you trigger them.

### Why your data is safe

- **No ads, no tracking, no analytics, no own server** – there is no PureHeat backend that could
  collect anything.
- **Almost no permissions** – no access to location, contacts, camera, microphone or files. The only
  one you are asked for is notifications (optional, for faults). Otherwise only system permissions
  granted at install: internet, network state, start after a reboot and wake lock (background
  recording via WorkManager), and Google Play billing (optional coffee).
- The auth token and all measurements stay in the app's private storage; Android backup is
  switched off, so nothing ends up in a cloud backup.
- Data goes only to the Homematic IP Cloud (which your system uses anyway) – or, if you choose it,
  to your own Home Assistant server instead – and to
  [Open-Meteo](https://open-meteo.com) for the weather forecast – with the home location rounded to
  ~1 km and without any identifier. Only if you buy a coffee: Google Play handles the payment.
- AI runs **on the device** (Gemini Nano); room descriptions never leave the phone.
- **Writes only for heating profiles and manual mode**, and only after your confirmation. PureHeat
  never sets temperatures on its own; the AI and the planner only make suggestions.
- Open source: you can check all of this in the code.
- Details: [Privacy policy](docs/privacy.md#english)

## Requirements

- Homematic IP with Access Point **HmIP-HAP** and cloud connection, **or** Home Assistant with the
  Homematic(IP) Local integration (CCU/OpenCCU),
  reachable via https
- Floor heating actuator (e.g. HmIP-FAL) with wall thermostats
- Android 8.0 or newer; for the AI features a device with Gemini Nano (otherwise keyword detection)

## Setup

1. Install the app from [Google Play](https://play.google.com/store/apps/details?id=de.cplagens.pureheat)
   (from version 1.0.0) or build it yourself: `./gradlew installDebug`
2. Enter the SGTIN of the Access Point in the app (printed on the sticker under the device).
3. When the app asks for it, press the blue button on the Access Point.

With Home Assistant instead: choose "Home Assistant" on the setup screen, enter the https address
(or "Search the network") and a long-lived access token, confirm the certificate fingerprint if it
is self-signed, then check the suggested assignment. "Cloud or Home Assistant? ›" explains both.

Done – from now on PureHeat records in the background and the room model learns more every day.

**No access point at hand?** Tap **“Try demo mode”** on the setup screen: a sample flat with three
weeks of invented history, a learned room model, an aired bedroom and showers in the bathroom. It
works offline, sends nothing anywhere and is left via “Log out”.

### Battery setting for a complete history

Android slows down background jobs of apps that are rarely opened – on the real system this left
gaps of up to 9 hours. For continuous measurements set **App info → Battery → “Unrestricted”**
(as long as the app is restricted, it shows a hint card with a direct link to this setting).

The battery drain stays minimal anyway:

- PureHeat only fetches the state every **15 minutes** while something is changing, otherwise every
  30 minutes and every 60 minutes at night – one short request each time, about 100 KB.
- No permanent connection, no foreground service, no GPS. The jobs run via Android's WorkManager,
  which bundles them with other apps' work, and they pause when the battery is low.

> **Note:** Unofficial project, not affiliated with eQ-3. The cloud API is not officially documented
> and may change.

## Support

PureHeat is and will stay free, without ads and without tracking. If you like the app, you can
support its development voluntarily:

- ☕ In the app: **Info → “Buy me a coffee”** (1.99 € / $1.99 via Google Play, unlocks nothing)
- 💙 [PayPal](https://paypal.me/ChristianPlagens)

A ⭐ for the repository, bug reports and suggestions help too – see
[CONTRIBUTING.md](CONTRIBUTING.md).

## Documentation

| File | Content |
|---|---|
| [ReleaseNotes.md](ReleaseNotes.md) | What changed in which version |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Reporting bugs, building, testing, contribution rules |
| [LICENSE.md](LICENSE.md) | Apache License 2.0 |
| [NOTICE](NOTICE) | Copyright and notices |
| [docs/privacy.md](docs/privacy.md#english) | Privacy policy |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Structure, data flow, database, API quirks |

German versions: [README.de.md](README.de.md) and the matching `*.de.md` files; the privacy policy
contains both languages.

## License

Copyright 2026 Christian Plagens. Released under the [Apache License 2.0](LICENSE.md).

"Homematic IP" is a trademark of eQ-3 AG. PureHeat is an independent project.
