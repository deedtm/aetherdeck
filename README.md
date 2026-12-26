# AetherDeck

An ultra-lightweight, borderless **Android TV** launcher (~73 KB APK, zero dependencies, no ads) designed for low-RAM TVs (1 GB and below) — with a built-in one-click **App Freezer**, **on-demand Live TV**, full sideloaded APK support, and **English / Russian** localization.

## Screenshots

| Home | App Freezer | Settings |
| --- | --- | --- |
| ![Home](docs/screenshots/home.png) | ![App Freezer](docs/screenshots/freeze.png) | ![Settings](docs/screenshots/settings.png) |

## Features

- **Borderless 10-foot UI**: Calm tvOS-inspired layout with floating rounded cards, concentric white focus ring, subtle neutral edge outlines, and solid pill focus states — readable from across the room.
- **Shows every installed APK**: Discovers both Android TV (`LEANBACK_LAUNCHER`) and sideloaded mobile (`LAUNCHER`) apps.
- **Featherweight footprint**: Pure Android framework Java (no Gradle, no AndroidX, no Flutter, no WebView). ~73 KB APK, ~25 MB private RAM, bounded image caches cleared automatically when hidden.
- **One-click App Freezer**: Built-in pure-Java local ADB client (`127.0.0.1:5555`) to freeze (`pm disable-user`) or re-enable apps straight from your remote. Critical system components are protected.
- **On-demand Live TV**: Keeps the heavy TV tuner app frozen in the background, enables it only when opened from Settings, and freezes it back automatically when you return Home.
- **Clean settings**:
  - Language switcher (**System** / **English** / **Русский**)
  - Font size scaling (`Small` / `Normal` / `Large` / `Extra large`)
  - Grid columns (`4` / `5` / `6`), tile size, background theme (`Graphite`, `Night`, `OLED Black`, `Warm Dark`)
  - Toggles for clock, free RAM readout, app labels, and the *More apps* section
  - System animation speed (`Off` / `0.5x` / `1.0x`), background RAM cleanup, hidden app restore, and one-tap restore for the stock Google/Android TV launcher.

## Requirements

- Android TV / Google TV **9.0+** (API 28+)
- USB/Network Debugging enabled in **Developer options** (only required for App Freezer, animation toggle, and on-demand Live TV — the launcher itself runs without ADB).

## Install & Set as Default Home

Download the latest `AetherDeck.apk` from [Releases](https://github.com/deedtm/aether-deck/releases/latest) (or [build from source](#build-from-source)).

1. Connect over ADB:
   ```bash
   adb connect <TV_IP>:5555
   adb install -r AetherDeck.apk
   ```
2. Set AetherDeck as the default Home activity:
   ```bash
   adb shell cmd package set-home-activity com.aetherdeck.launcher/.MainActivity
   ```
3. *(Optional)* Disable the heavy stock launcher & recommendations (reversible anytime in **Freeze** or **Settings → Restore stock launcher**):
   ```bash
   adb shell pm disable-user --user 0 com.google.android.tvlauncher
   adb shell pm disable-user --user 0 com.google.android.tvrecommendations
   ```

### First-time App Freezer authorization

The first time you freeze/unfreeze an app or toggle animations from the TV, AetherDeck sends its generated RSA key to the local ADB daemon (`127.0.0.1:5555`). Android TV will show a standard *"Allow debugging?"* prompt — check **Always allow** and press **Allow**. After that, freezing works in one click with no PC.

## Restore Stock Launcher

Either use **Settings → Restore stock launcher** inside AetherDeck, or run:

```bash
adb shell pm enable com.google.android.tvlauncher
adb shell pm enable com.google.android.tvrecommendations
```

## Build from Source

No Gradle or external libraries needed — only a JDK and Android SDK (`build-tools` + `platform`):

```bash
./build.sh --test
```

The script automatically locates `$ANDROID_SDK_ROOT` / `$ANDROID_HOME` / `~/Android/Sdk`, runs the `LocalAdbClient` unit tests, compiles resources with `aapt2`, builds bytecode with `javac` + `d8`, aligns with `zipalign`, and signs `build/AetherDeck.apk`.

Custom signing can be provided via environment variables:

```bash
KEYSTORE_PATH=my.jks KEY_ALIAS=myalias KEYSTORE_PASS=... KEY_PASS=... ./build.sh
```

## Project Layout

```text
AndroidManifest.xml
build.sh                        # Dependency-free aapt2 + javac + d8 + apksigner build
res/
  drawable/                     # Icon, banner, focus ring, pill, and row selectors
  values/strings.xml            # English strings (default)
  values-ru/strings.xml         # Russian localization
  values/styles.xml
src/com/aetherdeck/launcher/
  MainActivity.java             # Home grid, focus motion, clock/RAM, context actions
  AppManagerActivity.java       # One-click App Freezer (Disabled / User / System tabs)
  SettingsActivity.java         # Appearance, font scale, on-demand Live TV, system links
  AppLoader.java                # Dual Leanback+Launcher discovery, RGB_565 bitmap cache
  LocalAdbClient.java           # Pure-Java ADB v1 client + RSA key management
  LocaleHelper.java             # Runtime locale switcher (System / EN / RU)
  Prefs.java                    # SharedPreferences wrapper
  AppEntry.java
test/
  LocalAdbClientTest.java       # Crypto struct, signature, sanitizer, and mock adbd test
.github/workflows/ci.yml        # GitHub Actions build & test workflow
.github/workflows/release.yml   # Automated GitHub Release on v* tags
```

## License

[GNU GPL v3.0](LICENSE)
