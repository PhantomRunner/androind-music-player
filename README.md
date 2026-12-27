# Crimson Music

A music player for Android 8.0+ that plays your own files. No subscription, ads or account. It goes online only to get updates from GitHub, and you can turn that off.

## Features

- **Library:** tracks, albums, artists, search, playlists, favourites and rule-based smart playlists.
- **Mixes:** daily mixes from your listening history, local radio from any track, automatic queue continuation.
- **Sound:** gapless playback, equalizer with presets, speed and pitch, silence skipping, ReplayGain volume levelling, soft transitions.
- **Lyrics:** LRC/TXT files and embedded lyrics, synced line by line.
- **Statistics:** history, top lists for a period and a summary you can share.
- **Outside the app:** widget, shortcuts, Favourite and Shuffle buttons in the notification, Android Auto library, voice requests.
- **Moving your data:** one backup file for the collection and lyrics, relinking of moved tracks.

The app only reads your audio files and tags. It never changes them.

## Building

You need JDK 21 and Android SDK 36. Gradle 8.13 does not run on Java 25. The version is pinned in `gradle/gradle-daemon-jvm.properties`, but JDK 21 must be installed.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
./gradlew :app:testDebugUnitTest -PintegrationOnJvm   # also database and screen tests, no device needed
./gradlew :app:connectedDebugAndroidTest              # every instrumented test, needs a device or emulator
```

| Build | Signed with | Purpose |
| --- | --- | --- |
| `debug` | debug key | development |
| `personal` | project key | optimized build for phones and releases |
| `release` | project key | the same, for GitHub Actions |

## Releasing by hand

[UPDATING.md](UPDATING.md) (in Russian) describes the three steps. No setup is needed on the computer that holds the project key.

## Releasing with GitHub Actions

1. The project key is `crimson.keystore`, and its settings are in `keystore.properties`. Both stay out of git. Do not create a new key: installed versions would refuse updates signed with it.
2. Add four secrets once, under Settings → Secrets and variables → Actions.

   | Secret | Value |
   | --- | --- |
   | `KEYSTORE_BASE64` | `crimson.keystore` encoded as Base64 |
   | `KEYSTORE_PASSWORD` | `storePassword` from `keystore.properties` |
   | `KEY_ALIAS` | `keyAlias` from `keystore.properties` |
   | `KEY_PASSWORD` | `keyPassword` from `keystore.properties` |

   To copy the Base64 text to the clipboard in PowerShell:

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\crimson.keystore")) | Set-Clipboard
   ```

For each version:

1. Raise `appVersion` in `app/build.gradle.kts`, add a section to `CHANGELOG.md` and commit.
2. Push a tag with the same version, for example `git tag v1.2.3` and then `git push origin main v1.2.3`.

GitHub Actions checks the key, runs the unit tests, signs the APK and publishes the release. If something fails, the reason is shown on the run page. The `mapping.txt` file needed to read crash reports is kept with the run for 90 days.

## Automatic updates

Once a day the app looks up the latest release of this repository, downloads the APK and checks its checksum, signature and build number. It installs the update when the app is closed and no music is playing.

- Android 12+: installs without asking. The system may ask once to allow installs from this source.
- Android 8–11: a notification appears and you confirm the install. The system requires this.
- Drafts and pre-releases are skipped. The tag must look like `v1.2.3`, and the release must contain exactly one APK.
- Only a build signed with the same key is updated. `debug` builds are not.
- Remove this feature before publishing on Google Play. Its rules forbid apps from updating themselves outside the store.

## Compatibility between versions

The build and tests stop a release that could not be installed over the previous one:

- the key fingerprint is compared with `app/signing-certificate.sha256`, and a different key stops the build;
- the build number is calculated from `appVersion`;
- `UpgradeCompatibilityTest` opens the database of every earlier version and checks that its data survives and that released schemas have not changed;
- `CollectionArchiveTest` reads backups in every earlier format.

When you change the database, raise its version, add a migration and add a line to the test. Never change the old lines.

Do not replace the fingerprint in `app/signing-certificate.sha256` once the app has been handed out. Everyone would have to uninstall it and install it again.

## Code layout

- `core/database`: Room, with schemas in `app/schemas`. `core/data`: repositories.
- `core/playback`: Media3 service, queue, equalizer, library for external devices.
- `core/update`: updates from GitHub releases. `core/backup`: backup format. `feature/*`: Compose screens and the widget.
- Strings come in pairs, in `res/values` and `res/values-ru`.

[Updating (in Russian)](UPDATING.md) · [Changelog (in Russian)](CHANGELOG.md) · [Privacy](PRIVACY.md)
