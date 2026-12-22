# Charge Display

An always-on charging screen for Android (made for the Poco X7 Pro on HyperOS).
Open it before you plug in, and it shows the clock, the charging power, the battery
details and a live graph. It closes by itself when you unplug.

## Building
Every time you commit to this repo, GitHub builds the app by itself:
**Actions tab -> the latest "Build APK" run -> Artifacts -> ChargeDisplay-APK**.
Unzip it and install `app-debug.apk`.

## Your own sounds
Put sound files in the `sounds` folder. The file names decide what they are used for
(upper or lower case and spaces do not matter):
- `overheat.mp3`: played when the battery reaches the overheating limit
- `battery_full.mp3`: played 10 minutes after the battery is full

Without them, the phone's default sounds are used.

## Where things are (app/src/main/java/com/zequi/chargedisplay)
| File | What it does |
|---|---|
| `Config.kt` | All the numbers you may want to tweak (brightness, delays, thresholds, colors) |
| `MainActivity.kt` | Connects everything; the once-per-second loop; double tap; closing on unplug |
| `BatteryReader.kt` | Reads the battery (percentage, power, health, time to full) |
| `ChargeLogic.kt` | The rules: overheating, top speed, fully charged, when sounds play |
| `Screen.kt` | What you see: texts, colors, animations |
| `Placement.kt` | Where everything goes, and the turning when the phone is rotated |
| `Dialogs.kt` | The settings window (long-press the green bar) and the debug window (long-press the clock) |
| `Sounds.kt` | Plays the sounds |
| `AppSettings.kt` | The saved overheating limit, and reading phone settings |
| `ShizukuHelper.kt` | Optional Shizuku features (turning the screen off right away, low battery boost) |
| `GraphView.kt` | The current / temperature graph |
| `Util.kt` | A tiny helper (dp to pixels) |

Layout and drawings: `app/src/main/res/` (the screen layout is `layout/activity_main.xml`).
