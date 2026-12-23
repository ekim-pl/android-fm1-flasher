# FM-1 Flasher for Android and iPhone

<span id="fm-1-flasher-for-android"></span>

Manage firmware for the M-VAVE FM-1 on Android 14+ or try the experimental iPhone build.

Download firmware in **Library** or choose **Import FWSC file…** to save a local package. Android checks the package contents and keeps a private copy for offline installation. SMK-37 Pro and Elite imports must match an official V016 or OPEN V01 package for that model.

Android 14+ offers experimental support for **SMK-37 Pro and Elite**. See the [installation and recovery guide](../docs/user-guide.md#experimental-smk-37-pro-and-elite).


[Ekim](https://ekim-pl.github.io/) · [Read the current guide](../docs/user-guide.md) · [About](../about/README.md) · [Acknowledgements](../about/README.md#acknowledgements) · [Release history](https://github.com/ekim-pl/android-fm1-flasher/releases)

## Nightly 65 · 0.16.0

[Android APK](https://github.com/ekim-pl/android-fm1-flasher/releases/download/nightly-1000065/fm1-flasher-0.16.0-nightly.65-debug.apk) · [Unsigned iPhone IPA](https://github.com/ekim-pl/android-fm1-flasher/releases/download/nightly-1000065/fm1-flasher-0.16.0-ios-unsigned.ipa) · [Checksums and manifests](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/nightly-1000065)

The Android build requires Android 14+ and includes the experimental X/Y controller. On iOS 15+, [sign the IPA locally](../docs/ios/iphone.md) before installation.

## Getting started

[Installation and daily use](../docs/user-guide.md#getting-started)

## Devices · Library · Tasks

- **DX7 banks** lets you organize sounds and import or export bank files.
- **Devices** lets you read each instrument, name it and assign its own downloaded firmware.
- **Library** lets you search multiple sources, keep favorites and use verified local packages offline.
- **Tasks** lets you review one plan, install sequentially and keep individual results. Stop after the current instrument without interrupting its write.

<!-- end-quick-start -->

## Play two parameters with one finger

On Android, enable **Experimental features** and open **Devices → Touch panel → X/Y · MIDI CC** for your FM-1. Choose a firmware map and two controls, then drag across the grid. The last values stay in place when you lift your finger.

[![Landscape X/Y pad with MIDI channel, axis assignments and live values](../assets/xy/controller.png)](../docs/user-guide.md#xy-midi-controller)

[Configure the X/Y controller](../docs/user-guide.md#xy-midi-controller) · [Check firmware support](../docs/user-guide.md#usb-touch-panel) · [Test results](../docs/verification.md)

## Returning after a restart

Multiple instruments require inline pairing of the unique returning unit. A lost neighbor, ambiguous return or hub reset blocks further writing. USB addresses are not physical socket numbers, and automatic multi-device matching is disabled pending hardware tests. Interrupted writes never resume automatically.

Use data cables and stable power; a powered hub is recommended. The app cannot certify power quality.

## Experimental iPhone build

For iPhone (iOS 15+), choose an [experimental Nightly release](https://github.com/ekim-pl/android-fm1-flasher/releases) with an unsigned IPA. Follow the [iPhone installation guide](../docs/ios/iphone.md) to verify and sign it locally. The USB touch panel and X/Y controller require Android. Testing on a physical iPhone and FM-1 is still pending. Keep the app open during FM-1 transfers. SMK-37 installation and USB ROM recovery require Android.

## For developers

Building firmware for the M-VAVE FM-1? Submit your project to the Awesome FM-1 community catalog or share your own source directly with selected users.

To join Awesome FM-1, fork the repository, add a short project proposal and open a pull request. For private distribution, publish `.fwsc` files as GitHub Release assets and add the repository in **Settings → Firmware sources** using your own access token. Each recipient needs their own repository access and token.

[Submit a project to Awesome FM-1](https://github.com/ekim-pl/awesome-fm1#contributing) · [Developer guide](developers.md)

## Documentation

- [Several instruments through a hub](../docs/user-guide.md#multiple-instruments-on-a-hub)
- [Build and tests](../docs/user-guide.md#building-and-testing)
- [Architecture and platform boundaries](../MIGRATION.md)
- [DX7 banks and backups](../docs/dx7-banks.md)
- [Release notes and downloads](https://github.com/ekim-pl/android-fm1-flasher/releases)
- [Publication status and workflow limitations](../publication/README.txt)
- [Building this website](pages.md)

## Privacy and open source

No account or advertising. Stable F-Droid builds and the unsigned IPA contain no analytics SDK. Android Nightly uses a test Firebase project. Nightly and Google Play builds collect usage statistics by default. You can turn them off in Settings → Usage statistics. The library, instrument names, observed serials and task history remain local. External catalog/download services receive connection metadata.

[Privacy policy](../PRIVACY_POLICY.md) · [MIT license](../LICENSE.md) · [CommonMark license](../third_party/commonmark-LICENSE.txt)

Contact: [ekim.pl@gmail.com](mailto:ekim.pl@gmail.com).

## Latest video

<iframe src="https://www.youtube-nocookie.com/embed/VHEe8KECsPo" title="Latest video" loading="lazy" allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share" allowfullscreen style="width: 100%; max-width: 720px; aspect-ratio: 16 / 9; border: 0;"></iframe>

## Google Play

Coming soon to Google Play! I'm looking for beta testers — [get in touch](mailto:ekim.pl@gmail.com) if you'd like to join.

## F-Droid

For experimental builds, add the separate [F-Droid Nightly repository](https://ekim-pl.github.io/android-fm1-flasher/fdroid-nightly/repo/). Back up your data before switching channels.

[![Get it on F-Droid](https://img.shields.io/badge/Get%20it%20on-F--Droid-1976D2?style=for-the-badge&logo=fdroid&logoColor=white)](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/)
![Google Play — coming soon](https://img.shields.io/badge/Google%20Play-Coming%20soon-777777?style=for-the-badge&logo=googleplay&logoColor=cccccc)

Add the [project repository](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/) to an F-Droid client to install and update FM-1 Flasher. APKs are also available in [GitHub releases](https://github.com/ekim-pl/android-fm1-flasher/releases). This repository is separate from the official F-Droid catalog; switching distributions requires compatible signing certificates.
