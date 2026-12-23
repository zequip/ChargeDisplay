# BatteryPeep

Peek at what your battery is doing. BatteryPeep is an always-on charging screen for Android:
a big clock, the charging power, the battery details and a live graph, all on a black screen.

**Status: beta.** It has been tested on one phone only (Poco X7 Pro, HyperOS). Other phones may
show odd values or behave differently. Please report what you find (see *Feedback*).

## Download
Go to the **Releases** page (right side of this page) and download the `.apk` file of the latest version.
Open it on your phone and allow installing from this source if Android asks.

## How to use
1. Open BatteryPeep. It waits for a charger.
2. Plug in. The screen stays on and shows the charging details.
3. Unplug. The app closes by itself.

Things to try:
- **Double tap** anywhere: turns the screen off (needs Shizuku to do it right away).
- **Long-press the green bar** (percentage, bolt or watts): sets the overheating limit, and has a
  "low battery boost" box (needs Shizuku).
- **Long-press the clock**: shows technical info. Please include it when you report a problem.
- Turn the phone: everything rotates in place, even if your rotation lock is on.
- A yellow, taller bolt appears when your phone charges at "top speed" (above about 40 W).

## What you may need to allow
- **Show on lock screen** (HyperOS: App info -> Other permissions). Lets the app stay visible when the phone is locked.
- **Shizuku** (optional): https://shizuku.rikka.app. Only used to turn the screen off right away and to change the low battery boost setting.

## Privacy
BatteryPeep has no internet access and collects nothing. It only reads your battery's state and
a few phone settings, and keeps one number (your overheating limit) on the phone.

## Feedback
Open an **Issue** on this page and fill in the form. The most useful thing you can add is the text
from the debug window (long-press the clock).

## For developers
Building: every commit builds a test app by itself (Actions tab -> Build APK -> Artifacts).
Source files are in `app/src/main/java/com/zequi/chargedisplay` ... see the table below.

| File | What it does |
|---|---|
| `Config.kt` | All the numbers you may want to tweak (brightness, delays, thresholds, colors) |
| `MainActivity.kt` | Connects everything; the once-per-second loop; double tap; closing on unplug |
| `BatteryReader.kt` | Reads the battery (percentage, power, health, time to full) |
| `ChargeLogic.kt` | The rules: overheating, top speed, fully charged, when sounds play |
| `Screen.kt` | What you see: texts, colors, animations |
| `Placement.kt` | Where everything goes, and the turning when the phone is rotated |
| `Dialogs.kt` | The settings window and the debug window |
| `Sounds.kt` | Plays the sounds |
| `AppSettings.kt` | The saved overheating limit, and reading phone settings |
| `ShizukuHelper.kt` | Optional Shizuku features |
| `GraphView.kt` | The current / temperature graph |

(The Kotlin package is still `com.zequi.chargedisplay`, the app's old working name; the app id is `com.zequi.batterypeep`.)

### Your own sounds
Put sound files in the `sounds` folder: `overheat.mp3` (overheating limit reached) and
`battery_full.mp3` (10 minutes after the battery is full). Without them the phone's default sounds play.

### Releasing
One-time setup: add four secrets (Settings -> Secrets and variables -> Actions): `KEYSTORE_BASE64`,
`KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Then, for each release:
**Actions tab -> Release -> Run workflow -> type the version** (for example `0.1.0-beta`).
The signed `.apk` appears on the Releases page. Never commit the key file or its passwords.
