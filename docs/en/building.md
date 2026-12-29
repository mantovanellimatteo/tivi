<p align="right"><a href="../compilare.md">🇮🇹 Italiano</a> · <b>🇬🇧 English</b></p>

# Building and releasing

## Requirements

- JDK 17
- Android SDK, with its path in `local.properties`:

```properties
sdk.dir=/path/to/android-sdk
```

`local.properties` is ignored by git: **keys and passwords belong only there**.

## Building

```bash
./gradlew assembleRelease
```

The APK is in `app/build/outputs/apk/release/`. Without a signing key it uses the development one: fine for testing, but it can't update an official version that's already installed.

`scripts/deploy.sh <TV-IP>:<PORT>` builds, installs and precompiles the app on the TV. The JDK and `adb` paths in the script are Homebrew's on a Mac: change them elsewhere.

> [!TIP]
> Only judge smoothness on a precompiled release build: debug builds stutter on any TV.

## Optional keys

| In `local.properties` | What it's for | In public builds |
|---|---|---|
| `tmdb.key`, `omdb.key` | Posters and ratings without entering them in the app | Left out |
| `google.clientId`, `google.clientSecret` **(beta)** | Google Drive | Included: they identify the app, not a person |
| `release.storeFile`, `release.storePassword`, `release.keyAlias`, `release.keyPassword` | Signing releases | Used only to sign |

For Google Drive in your own build, create an OAuth client of type “TVs and Limited Input devices” in the Google Cloud console. Without it the app works, but Drive isn't available.

## Gradle options

| Option | Effect |
|---|---|
| `-PpublicBuild` | For distribution: strips personal keys and development tools |
| `-PdevSigning` | Signs with the development key even if there is a dedicated one |
| `-PforceTouch` | Phone interface on the TV too |
| `-PupdateApi=URL` | Looks for updates elsewhere, to test them |
| `-PversionNameOverride=…`, `-PversionCodeOverride=…` | Change the version, to test updates |

## Languages (beta)

Text in the code is in Italian and is the key: `tr("Passo {0} di {1}", step, total)`. The other languages are in `app/src/main/assets/i18n/<code>.json`, as Italian → translation; a missing phrase stays in Italian. A test checks that every phrase is translated, with the same placeholders.

**Never use `tr` on anything that is saved or compared** (groups, ids, file names on the share): it would change with the language.

To add a language, add its file and its entry in [`Lang`](https://github.com/mantovanellimatteo/tivi/blob/beta/app/src/main/java/com/iptvapp/tv/i18n/Lang.kt).

## Tests

```bash
./gradlew testDebugUnitTest
```

These are local tests, no TV needed. Remote focus, playback and smoothness must be tried on a real device.

## Releasing

There are two branches: `main` for the stable version, `beta` for features being tested. `versionCode` must grow with every release and is unique across both branches, otherwise Android refuses to switch from one to the other.

1. Update `versionCode` and `versionName` in `app/build.gradle.kts`, `CHANGELOG.md` and the news in the README.
2. Run the tests and make the public build:

   ```bash
   ./gradlew testDebugUnitTest assembleRelease -PpublicBuild
   ```

3. Copy the APK to `dist/TiVi-<version>.apk` and check that it contains no personal keys.
4. Create the compilation profile:

   ```bash
   scripts/make-dm.sh dist/TiVi-<version>.apk
   ```

5. Publish a `v<version>` release with **both the APK and the `.dm`**. Betas must be marked as *pre-release*, otherwise everyone gets them.

The `.dm` makes the app install already precompiled (Android 12 and later): without it, the first launches after an update are slow.

Release notes are in Italian first, down to the line starting with `**Installazione**`, then in English under a heading containing `English`. The TV shows only the part in its own language.

Before installing, the app compares the SHA-256 checksum published by GitHub, and the signature with that of the installed version. **Look after the signing key**: if it's lost, anyone who has TiVì must uninstall it to update.
