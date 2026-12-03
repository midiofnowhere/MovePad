# MovePad – USB-MIDI controller for Ableton Move (Standalone) + Schwung bridge

## Build without installing anything (GitHub Actions)
1. Create a GitHub repo, upload this whole folder (keep `.github/workflows/build.yml`).
2. Open the Actions tab -> "Build debug APK" -> run (or just push).
3. Download the `MovePad-debug-apk` artifact, unzip, install `app-debug.apk` on the phone (allow unknown sources).

## Build locally
Needs JDK 17 + Android SDK (platform 34). Once, to create the wrapper:
    gradle wrapper --gradle-version 8.5
Then:
    ./gradlew assembleDebug
APK: app/build/outputs/apk/debug/app-debug.apk

## Use
Plug phone -> Move with a USB-C cable/OTG. Accept Android's USB permission prompt.
The app auto-picks the Move's input port (prefers one named "Standalone"); PORT lets you pick manually.
