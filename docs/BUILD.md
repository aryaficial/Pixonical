# Build instructions

These steps have not been run on this version.

## Requirements

- Android Studio Ladybug 2024.2.1 or newer
- JDK 17 or 21 (the JDK bundled with Android Studio is suitable)
- Android SDK Platform 35
- Internet access for the first build, to download Gradle 8.14.3 and the libraries
  (the built app itself uses no network)
- A phone with Android 8.0 (API 26) or newer; a real phone is best for camera and codecs

## Android Studio

1. Unzip into a new folder. Do not unzip over an older copy of the project.
2. Choose **Open** and select the `Pixonical` folder.
3. Wait for the Gradle sync and install any SDK component it asks for.
4. Select a device and press **Run**.

If you changed anything in an earlier copy to make it build (versions, settings), apply the same
change here; this copy does not contain edits made on your computer.

## Command line

With `ANDROID_HOME` set, or `sdk.dir` in `local.properties`:

```
./gradlew assembleRelease        # the small APK; Windows: gradlew.bat assembleRelease
./gradlew testDebugUnitTest      # unit tests
```

The APK is in `app/build/outputs/apk/release/`. It is signed with the debug key so that it installs
directly. A debug build (`assembleDebug`) is not shrunk and is much larger.

## Installing over version 3

The application ID is unchanged. Android installs the update over version 3 only if both are signed
with the same key (the debug key of the same computer, for debug builds). Otherwise it refuses;
save the files you want from **History** before uninstalling the old app.

## Publishing

Use **Build > Generate Signed App Bundle / APK** with your own key. Only ARM builds are made.

## Rebuilding the emoji stickers (optional)

The pack is already included. `tools/make_emoji_pack.py` documents how it was converted from the
Twemoji artwork in the TeX Live `twemojis` package.
