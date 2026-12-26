# Choose a release channel

The [0.16.2 release](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/v0.16.2) includes a signed Android APK and an unsigned iPhone IPA. Choose the files for your platform and keep the matching checksums.

## Android 14 and later

For stable updates, add the [project’s F-Droid repository](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/) to your client or [download the stable APK](https://github.com/ekim-pl/android-fm1-flasher/releases/download/v0.16.2/fm1-flasher-v0.16.2-fdroid.apk). This repository is separate from the official F-Droid catalog. The APK contains no Firebase SDK.

Download `SHA256SUMS` and `fdroid-manifest.json` from the same release. Compare the package name and version, then check the APK in the download directory.

```sh
sha256sum --check --ignore-missing SHA256SUMS
```

Look for an `OK` result for the APK you plan to install. Follow the [first update checklist](../docs/user-guide.md#getting-started).

## iPhone with iOS 15 or later

Download the unsigned IPA, its `.ipa.sha256` file and `ios-build.json` together. The Android checksum file only covers Android artifacts. Follow the [iPhone guide](../docs/ios/iphone.md) to check and sign the IPA before installation.

## Nightly and Google Play

The [Nightly repository](https://ekim-pl.github.io/android-fm1-flasher/fdroid-nightly/repo/) distributes experimental Android builds. Nightly includes test Firebase analytics. Google Play availability is planned. In Firebase-enabled builds, you can turn off **Share usage statistics** in **Settings → Usage statistics**.

Stable and Nightly share an application ID. Back up your data before changing channels. A different signing certificate or a lower version code can require uninstalling the current app.

## Release history

See [GitHub Releases](https://github.com/ekim-pl/android-fm1-flasher/releases) for published files, [verification results](../docs/verification.md) for hardware coverage and the [distribution workflows](workflows.md) for build details. The [publication notes](../publication/README.txt) include older changes and store materials.
