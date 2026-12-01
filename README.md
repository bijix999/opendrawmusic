# Open Draw Music

Open Draw Music is an Android app for drawing notes on a musical grid, arranging them
across frames, playing the sequence with FluidSynth, and exporting it as WAV or MIDI.

> **Repository URL:** https://github.com/bijix999/opendrawmusic
>
> ```text
> https://github.com/bijix999/opendrawmusic
> ```

## Features

- 32-step by 48-pitch-line grid with square cells and vertical scrolling; legacy
  24 × 36 projects remain supported.
- Live brush note preview through FluidSynth, a real-time row indicator and canvas
  highlight, fast-swipe note interpolation, and naturally overlapping note decay.
- Free draw polyline and Block brush types, plus an eraser; Small, Medium, and Large
  sizes cover 1 × 1, 2 × 2, and 3 × 3 cells.
- 287 bundled GeneralUser GS presets across 17 instrument categories, plus support
  for importing additional `.sf2` SoundFonts.
- Key and musical-scale selection, tempo control, looped playback, and frame-based
  song arrangement.
- Unlimited instrument layers per frame, with visibility controls, reordering, and
  per-layer undo and redo.
- Standard MIDI (`.mid` / `.midi`) import as a new project or as a layer, and WAV or
  MIDI export for the frame sequence.
- Starter projects and a private on-device project library.
- Portrait and two-column Landscape layouts that preserve state across rotation, plus
  Light and Dark themes with a saved theme preference.

## Requirements

### Android device

- Android 7.0 (API 24) or newer.
- The app's native libraries are built for `arm64-v8a` and `x86_64`.
- For USB installation, enable Developer options and USB debugging, connect the device,
  and approve the computer's debugging prompt.

### Build computer

- Git.
- Android Studio with Android SDK Platform 36, Android NDK, and CMake 3.22.1.
- JDK 21. JDK 25 is incompatible with the Kotlin toolchain used by this project.
- The checked-in Gradle wrapper downloads Gradle 8.12 as needed.

The project uses Android Gradle Plugin 8.9.1, Kotlin 2.1.20, compile SDK 36, and Java /
Kotlin JVM target 17. The native FluidSynth library is built from `third_party/fluidsynth`
using CMake.

## Get the source from GitHub

Clone the app repository:

```powershell
git clone https://github.com/bijix999/opendrawmusic.git OpenDrawMusic
Set-Location OpenDrawMusic
```

FluidSynth is tracked as a Git submodule at `third_party/fluidsynth`; it also uses
submodules for some of its dependencies. Initialize it and its nested dependencies:

```powershell
git submodule update --init --recursive
```

Do not copy a machine-specific `local.properties` file from another computer. Android
Studio creates or updates it with the local Android SDK path. Do not commit that file.

## Configure Android Studio

1. Install Android Studio and open the cloned project root (the directory containing
   `settings.gradle.kts`).
2. In **Tools > SDK Manager**, install:
   - Android SDK Platform 36.
   - Android SDK Build-Tools offered for that platform.
   - Android NDK (Side by side).
   - CMake 3.22.1.
   - Android SDK Platform-Tools (includes `adb`).
3. In **Settings > Build, Execution, Deployment > Build Tools > Gradle**, choose a
   Gradle JDK 21.
4. Allow Android Studio to sync the project and download the declared dependencies.
5. Connect an Android device or start an emulator using `arm64-v8a` or `x86_64`.

The app's minimum SDK is API 24. It targets API 36. A device with another CPU ABI may
not be able to install this build.

## Build without Android Studio

Android Studio is optional. The build only needs the SDK *components* (Platform 36,
NDK, CMake 3.22.1, Platform-Tools) and a JDK — the IDE itself is never invoked by
Gradle. This section documents the command-line-only path; it has been verified on
this machine (build completed with `BUILD SUCCESSFUL`, native FluidSynth configured
and compiled for both ABIs, with no Android Studio running).

### Prerequisites

- JDK 21 (JDK 25 is incompatible with the Kotlin toolchain used by this project).
- Android SDK directory containing:
  - `platforms/android-36`
  - an NDK (Side by side) install — no `ndkVersion` is pinned in
    `app/build.gradle.kts`, so AGP resolves the installed default
    (verified: NDK `27.0.12077973`)
  - `cmake/3.22.1`
  - `build-tools/` for compile SDK 36 (verified: `35.0.0`)
  - `platform-tools/` (provides `adb`)
- The Gradle wrapper (`gradlew` / `gradlew.bat`) downloads Gradle 8.12 on first run.

If the components are missing, install them without the IDE using the bundled
command-line tools:

```powershell
C:\Android\cmdline-tools\latest\bin\sdkmanager.bat "platforms;android-36" `
  "ndk;27.0.12077973" "cmake;3.22.1" "build-tools;35.0.0" "platform-tools"
```

Adjust the SDK root to your install location. The verified environment on this
machine is:

| Item | Value |
|---|---|
| `ANDROID_HOME` | `C:\Android` (also set in `local.properties` as `sdk.dir`) |
| JDK (`JAVA_HOME`) | `C:\Program Files\Java\jdk-21` |
| NDK | `C:\Android\ndk\27.0.12077973` |
| CMake | `C:\Android\cmake\3.22.1` |
| `adb` | `C:\Android\platform-tools\adb.exe` |

Gradle finds the SDK through either `ANDROID_HOME` / `ANDROID_SDK_ROOT` or
`local.properties` (`sdk.dir=`). Keep `local.properties` machine-specific and
uncommitted, as described above.

### Build, install, and run from the command line

Windows (PowerShell):

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon

C:\Android\platform-tools\adb.exe devices -l
C:\Android\platform-tools\adb.exe install -r ".\app\build\outputs\apk\debug\app-debug.apk"
C:\Android\platform-tools\adb.exe shell am start -n com.opendrawmusic/.MainActivity
```

macOS or Linux:

```bash
export JAVA_HOME="/path/to/jdk-21"
export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME="/path/to/android-sdk"
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon

adb devices -l
adb install -r ./app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.opendrawmusic/.MainActivity
```

Notes:

- The first build compiles FluidSynth from `third_party/fluidsynth` for both ABIs and
  can take several minutes; later builds are incremental (a no-op rebuild of this
  project completed in about 9 seconds).
- The unit test, assemble, and lint tasks can be run individually; see the next
  section.
- Android Studio remains useful as an IDE and as a GUI for managing SDK components,
  but it is not required to build, install, or test the app.

## Build, test, and lint

Run these commands from the project root.

### Windows PowerShell

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon
```

### macOS or Linux

```bash
export JAVA_HOME="/path/to/jdk-21"
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon
```

The debug APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

To run each Gradle task separately, use `:app:testDebugUnitTest` for unit tests,
`:app:assembleDebug` to build the APK, or `:app:lintDebug` for Android lint.

## Install with ADB

1. Connect and unlock the device. Enable **USB debugging** and accept the authorization
   prompt.
2. From the project root, check the device serial:

   ```powershell
   adb devices -l
   ```

3. Install or update the debug APK. Replace the serial with the one reported above:

   ```powershell
   adb -s DEVICE_SERIAL install -r ".\app\build\outputs\apk\debug\app-debug.apk"
   ```

   `-r` reinstalls or updates the app while preserving its existing app data when the
   package signature is compatible.

   `".\app\build\outputs\apk\debug\app-debug.apk"` are the APK directory. You may download the APK from [Releases](https://github.com/bijix999/opendrawmusic/releases) and use the newly downloaded APK directory replacing `".\app\build\outputs\apk\debug\app-debug.apk"`

5. Launch the app:

   ```powershell
   adb -s DEVICE_SERIAL shell am start -n com.opendrawmusic/.MainActivity
   ```

For a single connected device, `-s DEVICE_SERIAL` may be omitted. If an update fails
because the installed APK was signed with a different key, uninstalling first may
resolve the signature conflict, but uninstalling removes the app's private projects
and imported SoundFonts.

The same ADB commands work in macOS/Linux terminals; use the corresponding APK path
separator for your shell.

## Use the app

### 1. Draw & Live Note Preview

![Draw on the grid with real-time pitch feedback and play the result](docs/assets/usage-draw-play.gif)

Drag on the grid to draw. The `Line X: <Note>` readout and active-row highlight follow
the brush; FluidSynth previews the note for each new row, interpolating fast sweeps.
Tap **Play** to hear the sequence.

### 2. Scroll & Navigate the 32 × 48 Pitch Grid

![Scroll vertically through the pitch grid](docs/assets/usage-grid-scroll.gif)

The 32 time steps use square cells. The 48 pitch lines contain 36 core lines in the
middle plus six higher lines above and six bass lines below. In the default C Pentatonic
mapping, line 11 is C6. Scroll vertically with the edge scrollbar or a two-finger pan.

### 3. Instrument, Key, & Musical Scale

![Choose an instrument preset, key, and musical scale](docs/assets/usage-instrument-scale.gif)

Open **Instrument** to browse 287 GeneralUser GS presets in 17 categories. Use the key
control and **Musical Scale** to change the pitches represented by the grid.

### 4. Brush Type, Brush Size, & Eraser

![Change brush type and size, then erase notes](docs/assets/usage-brush-settings.gif)

In **Settings**, choose **Free draw** for a polyline stroke or **Block** for cell-shaped
marks. **Brush size** selects Small (1 × 1), Medium (2 × 2), or Large (3 × 3); these
sizes also apply to the **Eraser**.

### 5. Tempo, Loop, & Playback

![Adjust tempo, enable Loop, and play the sequence](docs/assets/usage-tempo-loop.gif)

Use **−** and **+** beside BPM to change tempo in 5 BPM steps (40–240 BPM). Press and
hold the BPM value to open the 60–200 BPM slider. Enable **Loop** to repeat playback
through the frame sequence. **Settings > Volume** controls the app's playback and
preview output level.

### 6. Layers per Frame

![Manage instrument layers in a frame](docs/assets/usage-layers.gif)

The `Layer X/Y ▾` pill opens the layer panel. Add or delete layers (deletion requires
confirmation), choose one instrument per layer, toggle visibility with the eye control,
reorder layers, or clear the active layer. **Undo** and **Redo** are maintained per layer.

### 7. Frames & Sequence Arrangement

![Add frames, switch thumbnails, and open frame actions](docs/assets/usage-frames.gif)

Tap **+** beside the frame strip to add a frame and tap a thumbnail to switch frames.
Press and hold a thumbnail for **Add before**, **Add after**, **Copy**, **Paste**, or
**Delete**. Deleting a frame requires confirmation, and the final remaining frame
cannot be deleted. Frames play in sequence.

### 8. Import MIDI, Save, & Export

![Screens from importing a MIDI project, saving it to the Library, and opening export options](docs/assets/usage-import-export.gif)

Use **Library > Import MIDI** to import `.mid` or `.midi` as a new project, or choose
**Import MIDI** in the **Layer** panel to add it as a new layer. Tap **Save to library**
to store the project on-device. **Export** offers WAV and MIDI output for the sequence.
This GIF sequences genuine app screenshots rather than a continuous screen recording.

### 9. Additional SoundFonts, Landscape, & Dark Mode

![Import an additional SoundFont, switch instrument sources, and use Dark Mode](docs/assets/usage-soundfont-darkmode.gif)

Import `.sf2` files through **Settings > Import SoundFont** and manage them in
**Soundfont Configuration**. In **Instrument**, use the switch in the dialog header to
open **Additional Loaded Instrument**. The app also supports a two-column Landscape
layout and a saved **Dark mode** preference.

Saved projects and imported SoundFonts are held in private app storage. They are not
automatically backed up or exported with the APK. Uninstalling the app or clearing its
storage deletes them.

## Configure SoundFonts

### Bundled SoundFont

The app includes `app/src/main/assets/core.sf2`, identified in the app as GeneralUser GS
v2.0.3, with 287 presets across 17 categories. On startup, the app copies it into private
storage and loads it as the core SoundFont. It is the default instrument source and
cannot be removed from the app. Additional SoundFonts are not loaded into the default
Instrument list at startup.

The upstream GeneralUser GS project and its usage/redistribution information are at
[mrbumpy409/GeneralUser-GS](https://github.com/mrbumpy409/GeneralUser-GS). The upstream
project describes GeneralUser GS as a General MIDI SoundFont. Follow the terms and
attribution requirements published by its author when redistributing the SoundFont;
public availability does not by itself mean public-domain status.

FluidSynth's license text is included at
[`app/src/main/assets/FluidSynth-LGPL-2.1.txt`](app/src/main/assets/FluidSynth-LGPL-2.1.txt).
This file covers FluidSynth, not necessarily every other project asset.

### Import and select another SoundFont

1. Obtain a valid `.sf2` file that you are allowed to use.
2. In the app, tap **Settings** (gear) > **Import SoundFont**, then choose the file in
   Android's document picker.
3. Open **Settings > Soundfont Configuration** to review or remove imported SoundFonts.
   The bundled GeneralUser GS entry is protected.
4. Open **Instrument** and use the switch in the dialog header to change to
   **Additional Loaded Instrument**, then choose a preset from the imported SoundFont.
5. If you delete the currently selected imported SoundFont, the app returns to the
   bundled SoundFont.

Imported files are copied into the app's private `files/soundfonts` directory and
registered in private app data. They are not stored in a public shared folder. Import
the original file again after reinstalling the app or clearing its data.

The importer reads SoundFont `INFO` metadata, classifies presets into instrument
categories, and assigns deterministic brush colors to non-GeneralUser presets. It
supports valid SoundFont 2 (`.sf2`) files that FluidSynth can load and whose presets can
be read by the app. SoundFont 3 (`.sf3`) is not supported by the preset reader. Large
SoundFonts may take time and use substantial memory and storage.

## Troubleshooting

### Gradle cannot find the Android SDK

- Open the project in Android Studio and let it configure `local.properties`, or set
  `ANDROID_HOME` to your installed Android SDK directory.
- Confirm SDK Platform 36, NDK, and CMake 3.22.1 are installed.
- Do not use another machine's `local.properties`.

### Native build fails

- Confirm `third_party/fluidsynth` exists and contains its CMake project files.
- Confirm Android NDK and CMake 3.22.1 are installed in Android Studio's SDK Manager.
- Use JDK 21 and rerun Gradle sync. JDK 25 is incompatible with the Kotlin toolchain.

### ADB does not list the phone

- Check the USB cable and select a data-transfer USB mode if required by the device.
- Enable USB debugging, unlock the phone, and accept its authorization dialog.
- Run `adb devices -l` again. The device should be listed as `device`, not `unauthorized`.

### No sound or imported preset is missing

- Confirm the app has finished loading the core SoundFont.
- Select an instrument from **Instrument** and draw notes before playback.
- For an imported SoundFont, confirm the file is a valid `.sf2` with readable presets,
  then import it again if necessary. Imported presets are under **Additional Loaded
  Instrument**, selected with the switch in the **Instrument** dialog header.
- Check the device media volume and the app's **Settings > Volume**.

## Credits and licenses

- **Bundled SoundFont:** GeneralUser GS v2.0.3, by S. Christian Collins
  ([mrbumpy409/GeneralUser-GS](https://github.com/mrbumpy409/GeneralUser-GS)). The
  SoundFont is bundled as `app/src/main/assets/core.sf2` and is credited here to its
  original project. Consult the upstream repository for its current license and
  attribution/redistribution terms; retain this credit when redistributing it.
- **Synthesizer:** FluidSynth. Its included license text is
  [`app/src/main/assets/FluidSynth-LGPL-2.1.txt`](app/src/main/assets/FluidSynth-LGPL-2.1.txt).
- **User-imported SoundFonts:** Users are responsible for having permission to use
  imported files and for following each file's license and attribution requirements.
- Review the license and attribution notices for every dependency and asset before
  redistributing a build.

## Current build scope

This repository is configured for Android debug builds and personal testing. The
instructions above build and install a debug APK; they do not configure Play Store
publishing, signing keys, ads, billing, or premium features.
