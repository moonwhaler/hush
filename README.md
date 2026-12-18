<p align="center"><img src="art/logo.svg" width="128" alt="Hush logo"></p>

# Hush

*Stories on their way*

Hush is an Android app for mixing ambient sounds into calm sound environments
for sleep, focus and relaxation. Sounds play side by side at individual volumes,
mixes can be saved, and a sleep timer and alarms control playback.

Hush contains no accounts, subscriptions, analytics, crash reporting or Google
Play services.

<p align="center">
  <img src="art/screenshots/sounds.png" width="200" alt="Sounds">
  <img src="art/screenshots/player.png" width="200" alt="Player">
  <img src="art/screenshots/presets.png" width="200" alt="Mixes">
  <img src="art/screenshots/packs.png" width="200" alt="Sound packs">
</p>

## Install

Every [release](https://github.com/moonwhaler/hush/releases) has the APK attached.
The [changelog](CHANGELOG.md) lists what each one contains.

## Requirements

- Android 12 (API level 31) or later
- JDK 21 and the Android SDK (platform 37) to build

## Build

```sh
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`.

`./gradlew assembleRelease` builds an unsigned release APK. The releases are built
and signed with the Hush release key by a script, which describes the files it
needs:

```sh
scripts/build-release.sh
```

## Checks

```sh
./gradlew spotlessCheck lintDebug testDebugUnitTest
./gradlew connectedDebugAndroidTest   # needs a connected device or emulator
```

## Contributing

[CONTRIBUTING.md](CONTRIBUTING.md) describes how to report problems and propose
changes. Sound packs live in [hush-sounds](https://github.com/moonwhaler/hush-sounds).

## License and origin

Copyright © 2026 moonwhaler. Hush is released under the [GNU GPL v3](LICENSE).

Hush is an independent project based on
[Noice for Android](https://github.com/trynoice/android-app), © 2019–2024 the
Noice Authors, also released under the GNU GPL v3, and modified since
December 2026. [NOTICE.md](NOTICE.md) has the details.
