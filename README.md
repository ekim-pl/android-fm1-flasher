# FM-1 Flasher

![FM-1 Flasher for M-VAVE FM-1](assets/github-social-preview.png)

[![Get it on F-Droid](https://img.shields.io/badge/Get%20it%20on-F--Droid-1976D2?style=for-the-badge&logo=fdroid&logoColor=white)](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/)
![Google Play — coming soon](https://img.shields.io/badge/Google%20Play-Coming%20soon-777777?style=for-the-badge&logo=googleplay&logoColor=cccccc)

[![Android CI](https://github.com/ekim-pl/android-fm1-flasher/actions/workflows/android-ci.yml/badge.svg?branch=main)](https://github.com/ekim-pl/android-fm1-flasher/actions/workflows/android-ci.yml)
![Android 14+](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE.md)

FM-1 Flasher manages firmware for the **M-VAVE FM-1** on Android 14 and newer. Save packages on the phone, assign one to each connected instrument and install them one at a time over USB OTG. Android also includes experimental support for **SMK-37 Pro and Elite**.

[Ekim](https://ekim-pl.github.io/) · [Download an APK](https://github.com/ekim-pl/android-fm1-flasher/releases) · [User guide](docs/user-guide.md) · [日本語](website/ja/documentation.md)

## 0.31.0 stable

[Android APK](https://github.com/ekim-pl/android-fm1-flasher/releases/download/v0.31.0/fm1-flasher-v0.31.0-fdroid.apk) · [Checksums and manifests](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/v0.31.0)

The Android build requires Android 14+ and includes the experimental X/Y controller. On iOS 15+, [sign the IPA locally](docs/ios/iphone.md) before installation.

Android can identify the FM-1 memory chip and offer USB ROM when the running MIDI updater cannot install the selected package. The SHRUB editor recognizes compatible 2.x versions and lets you edit detected parameters, effects, harmonics and LFO points in Live or a bank copy.

[What changed since the previous stable release](publication/github-release-0.31.0.txt)

## 0.29.0 development build

On Android, refresh **Awesome FM-1** to install **JPT-8** or **JPT-8 Live** on SMK-37 Pro and Elite, or **Jr-106** on Pro. Open **Banks** to back up, edit and restore patches and banks. Live control requires JPT-8 Live or Jr-106. The original JPT-8 supports bank transfers only.

These installations require stock **V016** and have been tested in simulation only. Back up your instrument and export your USER bank before switching. [Installation guide](docs/user-guide.md#experimental-smk-37-pro-and-elite) · [Verification](docs/verification.md#smk-37-synths-0290-development-build)

## 0.28.3 development build

Refresh your sources to reuse a saved firmware copy after its catalog ID changes. When the source, repository, firmware identity and SHA-256 match, the current offer can use the existing download in Flash Analyzer and Devices. [SOL-1 example](docs/faq.md#why-does-sol-1-036-appear-withdrawn) · [Verification](docs/verification.md#renamed-firmware-offers-0283-development-build)

## 0.28.2 development build

Firmware thumbnails can use images from the project's GitHub repository, GitHub Pages or a publisher website listed in a built-in catalog. Refresh Mutant Cloud to see covers for firmware such as Alpha DCO and ANDROMEDA. [Verification](docs/verification.md#firmware-artwork-0282-development-build)

## 0.28.1 development build

On Android, download **BANG BANG 2.0.3 (The Crew)** and select vocals in **Tasks → Review & install**. If you already downloaded the firmware, download it again to get the vocal pack. The app preserves your own sample in slot 1. [Sound installation](docs/user-guide.md#danzai-and-infekt-fm1-sounds) · [Verification](docs/verification.md#bang-bang-vocals-0281-development-build)

## 0.27.0 development build

Open **Library → Tools → Instrument sets** to keep an exact firmware revision, bank destinations and a MIDI profile together. Check the files offline, compare revisions and review each hardware step separately. [Instrument sets](docs/user-guide.md#instrument-sets) · [Verification](docs/verification.md#instrument-sets-0270-development-build)

## 0.26.0 development build

On Android, open **Banks → InfeKt → My copies → Move sounds** to combine programs from two local copies. Review occupied slots and duplicates, then save a verified third copy offline. [Moving sounds](docs/user-guide.md#move-sounds-between-infekt-banks-on-android) · [Verification](docs/verification.md#infekt-bank-migration-0260-development-build)

## 0.25.0 development build

Select **Watch** in firmware details, then open **Library → Tools → Watching** to review changes from your existing sources. Track a specific offer or a repository, check replacement hashes and see explicit blocks. Android alerts are optional. [Watching guide](docs/user-guide.md#watching-firmware) · [Verification](docs/verification.md#watching-firmware-0250-development-build)

## 0.24.0 development build

Open **Devices → Device Inspector** to review MIDI identity, compare readings and check the reported flash ID against your selection. Preview a diagnostic JSON file before sharing it. [Inspector guide](docs/user-guide.md#device-inspector) · [Verification](docs/verification.md#device-inspector-0240-development-build)

## 0.23.0 development build

Open **Devices → Backup Manager** to check local copies, filter by instrument and integrity, inspect external ZIP or BIN files and preview exports. Damaged files remain visible for diagnosis. [Backup Manager guide](docs/user-guide.md#backup-manager) · [Verification](docs/verification.md#backup-manager-0230-development-build)

## 0.22.0 development build

Open **Devices → History and rollback** or **Library → Tools → Firmware archive** to review previous installations, pin an exact FWSC and compare versions offline. Review an FM-1 rollback in Recovery Assistant and confirm each step in Tasks. Back up sounds and settings separately. [History and retention](docs/user-guide.md#firmware-history-and-rollback) · [Verification](docs/verification.md#firmware-history-and-rollback-0220-development-build)

## 0.21.0 development build

Open **Library → Tools → Firmware Discovery** to inspect saved HTML installers, find FWSC links on a public HTTPS page, or browse GitHub releases and repository files. Review each package and choose whether to save it for offline use. [Discovery and build information](docs/user-guide.md#firmware-discovery) · [Verification](docs/verification.md#firmware-discovery-0210-development-build)

Open **Devices → Recovery Assistant** to review a recovery plan for an FM-1. The assistant can finish a supported loader transfer, suggest a compatible stock package before a community installation, or direct you to Android USB ROM tools. Each MIDI step needs separate confirmation in **Tasks**. [Recovery instructions](docs/user-guide.md#recovery-assistant) · [Verification and limits](docs/verification.md#recovery-assistant-0200-development-build)

Open **Library → Tools → Flash Analyzer** to inspect local FWSC packages and full BIN or ZIP backups without connecting an instrument. Compare two files, check the sector map and see which data regions overlap a firmware image. [Flash Analyzer guide](docs/user-guide.md#flash-analyzer) · [Verification](docs/verification.md#flash-analyzer-0190-development-build)

[Smart Flash](docs/user-guide.md#smart-flash) checks the embedded MIDI writer and image size on the installation review screen. It also handles FM-1 OPEN update approval and explains likely causes of verification timeouts. [Hardware test and limitations](docs/verification.md#smart-flash-0180-development-build)

## X/Y MIDI controller for FM-1

Move one finger to adjust two parameters over USB MIDI. You can use it without installing firmware or setting up a remote display.

1. Connect the FM-1 with a USB data cable and enable **Settings → Experimental features**.
2. Open **Devices → Touch panel**, check both MIDI ports and choose **X/Y · MIDI CC**.
3. In **Settings**, select the map for your firmware, set the channel and choose a parameter for each axis. Tap **OK**.

![FM-1 X/Y pad in landscape with the last touch at CC74 value 89 and CC71 value 80](assets/xy/controller.png)

[Parameter maps and setup](docs/user-guide.md#xy-midi-controller) · [Test results](docs/verification.md)

## Install firmware over MIDI

1. **Library** — Download a package from its details or choose **Tools → Import FWSC file…** to open a local file. Android checks its contents and keeps a private copy for offline use.
2. **Devices** — Connect the instrument with a USB data cable and OTG adapter. Read the instrument, grant USB access and select the saved package. For FM-1, check the flash-memory type. For SMK-37, match the Pro or Elite marking on the case to the selected package.
3. **Tasks** — Add each instrument to the plan, review names, versions and hashes, then start installation. Use a powered hub for several instruments. Keep power and USB connected through verification. If prompted after a restart, confirm the returning instrument on its task card.

Back up instrument data before updating over MIDI. MIDI updates can change settings and do not automatically create a backup.

## Install firmware over ROM (experimental)

For one connected instrument, enable **Experimental features** and open **Devices → Instrument tools → Install firmware**. Choose a local FWSC or a saved package, review the ROM plan and confirm once. Android saves a verified full backup automatically. [ROM instructions](docs/user-guide.md#experimental-flash-inspection-and-writing) · [Verification and limitations](docs/verification.md#rom-and-backups)

## Supported instruments

| Instrument | Android support |
| --- | --- |
| FM-1 | MIDI updates and queue, experimental USB touch panel, X/Y controller, ROM installation, backup, restore and bootloader tools. |
| MiniFM | Experimental ROM plans in the FM-1 family. Check the physical model before changing the reported model. |
| SMK-37 Pro and Elite | Official V016 ↔ OPEN V01, V016 → JPT-8 1.8 or JPT-8 Live 1.8-L1 (both models) or Jr-106 0.7 (Pro), OPEN MIDI archives and experimental ROM plans in the SMK family. |

[Android SMK-37 installation and recovery](docs/user-guide.md#experimental-smk-37-pro-and-elite) · [JPT-8 patches and banks](docs/user-guide.md#jpt-8-patches-and-performances) · [Jr-106 patches and banks](docs/user-guide.md#jr-106-patches-and-banks) · [JPT-8 Live build](firmware/jpt8-live/README.md)

## iPhone

For iPhone (iOS 15+), check the [GitHub release](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/v0.31.0) for the unsigned IPA. Sign it locally before installation.

The [iPhone guide](docs/ios/iphone.md) covers installation from Linux and the first checks. See [build verification](docs/verification.md#iphone). The iOS app uses the Devices, Library and Tasks screens. It can queue several FM-1 instruments over Core MIDI and update them one at a time. Keep the app in the foreground. Start with one instrument and verify its identity again after reconnecting.

The iPhone library supports public firmware sources, local FWSC import and offline use. DX7 tools manage banks, receive MIDI dumps and share files. MBOOT diagnostics and backup export are read-only. SMK-37 support covers catalog browsing and identity checks. SMK-37 installation, DX7 writes to the instrument, USB ROM recovery, authenticated sources and scheduled background checks remain Android features.

## Choose a firmware source

Android and iPhone enable only **Awesome FM-1** by default. It combines reviewed projects with automatically inspected packages from The Firmware Hub, Mutant Cloud and third-party sources. You can enable **Awesome M-VAVE**, **Awesome The Firmware Hub** and **Awesome Mutant** separately. **[Mutant Cloud](https://mutant.cloud/)**, **Awesome Unstable**, **M-VAVE Open** and **The Firmware Hub** start disabled. In **Settings → Firmware sources**, you can add an HTTPS catalog, GitHub releases repository or direct FWSC URL. Move a source up or down to change its priority. **Library** counts each product and SHA-256 pair once. The first offer that matches all filters supplies the row. Open the row to select another offer. See [Library and sources](docs/user-guide.md#library-and-sources).

In **Library → Sort**, **Name A–Z** is the default. Choose **Popularity** to rank the first matching offer in each group by the score published by Awesome FM-1. It combines GitHub stars, release downloads when measurable, and forks. A measured zero ranks above missing data. Ties use the name and then the group key. Changing filters or source priority can change the matching offer. Sorting leaves download permissions and verification unchanged.

Android and iPhone remember your choice. A full online sync with Awesome FM-1, Awesome The Firmware Hub, Awesome Mutant or Awesome Unstable enabled checks the [public index](https://raw.githubusercontent.com/ekim-pl/awesome-fm1/main/popularity.json) once 24 hours have passed since the last successful fetch. Offline or after a failed check, the library keeps the last valid ranking. Without one, **Popularity** stays selected and uses alphabetical order.

Treat packages as third-party firmware. Check the publisher and hardware compatibility before installation. SHA-256 identifies the package bytes. Offline mode lets you use saved packages, but cannot discover a new withdrawal. The Firmware Hub catalog is credited under CC BY 4.0. [Firmware safety](docs/firmware-safety.md) · [Source setup and authentication](docs/user-guide.md#catalog-providers-and-authentication)

## Build from source

Use JDK 17, Android SDK 36 and Build Tools 35.0.0. From the repository root run:

```sh
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. [Build and test commands](docs/user-guide.md#building-and-testing) · [Architecture](MIGRATION.md)

### Test FM-1 firmware on a computer

With Python 3.8+ installed, run the following from the repository root. The optional installer downloads [fm1-emu 0.6.0](https://github.com/joakimeriksson/fm1-emu/releases/tag/v0.6.0), verifies SHA-256 and installs both tools in `emu/`. It supports Linux (x86-64 and ARM64), macOS (Intel and Apple silicon) and Windows (x86-64). The archive is cached in `build/fm1-emu/` for offline reinstalls.

```sh
python3 scripts/install_fm1_emu.py
cd emu
./fm1-emu --version
```

From inside `emu/`, use a trusted FM-1 package. Replace the sample path with your own file, or run `python3 scripts/release_fixtures.py prepare` from the repository root to download the project test packages.

```sh
# Run a short CPU test
./fm1-emu --fwsc ../build/firmware-fixtures/v16.fwsc --ms 20 --quiet
# Capture the display after three emulated seconds in work/lcd.ppm
./fm1-live --fwsc ../build/firmware-fixtures/v16.fwsc --shot 3000 --lcd-only
# Open the interactive synth
./fm1-live --fwsc ../build/firmware-fixtures/v16.fwsc
```

On Windows use `py -3` for Python and append `.exe` to the program names. See `emu/README.txt` for desktop dependencies. These tools run firmware locally. Testing Android USB detection, installation and recovery still requires hardware.

## Project manifesto

FM-1 Flasher is independent, open source and free of charge. Its source code and development decisions will remain open to public review.

## Acknowledgements

Thank you to **Julius Vitkauskas** for [M-Flasher](https://github.com/jvitkauskas/m-flasher) and [m-bootloader](https://github.com/jvitkauskas/m-bootloader). Their open-source code, protocol documentation and loaders made these flash diagnostics, bootloader and recovery tools possible. Adapted code and bundled binaries retain their MIT attribution; see the [component notice](third_party/m-flasher-NOTICE.md) and [license](third_party/m-flasher-LICENSE.txt).

Thank you to [Quixotic7](https://github.com/Quixotic7/MvaveFM1Unbricker) for the FM-1 V15 recovery reference and to [KingParamount](https://github.com/KingParamount/fm1-factory-presets) for recovering the factory DX7 banks. The [CC0 dedication](https://github.com/KingParamount/fm1-factory-presets/blob/04b34cabd69745cf3a549af588619108e2866c0d/LICENCE.md) covers the recovery work alone. The original voice parameters have separate origins.

Thank you to **Sven (zvenson)** and the contributors to [The Firmware Hub](https://thefirmwarehub.com/) for maintaining the firmware catalog, and to **David Konsumer (konsumer)** and the [Mutant Cloud](https://mutant.cloud/) team for publishing the FM-1 and SMK-37 catalog.

Thank you to [M-VAVE](https://open.m-vave.com/) for publishing OPEN and factory firmware, to [2bbb](https://github.com/2bbb/fm1-firmware-collection) and [aroum](https://github.com/aroum/fm1-custom-fw) for curating directories of community projects, and to the [Inter](third_party/Inter-OFL.txt) team for the typeface.

Thanks to the firmware authors, maintainers, testers and musicians in the FM-1 and SMK-37 community who share releases, document fixes and help others get started.

## Privacy and more information

No app account or advertising. The library, device names and task history stay on your phone. Firebase-enabled builds collect usage statistics by default; turn them off in **Settings → Usage statistics**. External firmware services receive connection metadata. [Privacy policy](PRIVACY_POLICY.md).

[Detailed user guide](docs/user-guide.md) · [Project website](https://ekim-pl.github.io/android-fm1-flasher/) · [Development and tests](MIGRATION.md) · [Dependency licenses](third_party/README.md)

Questions or feedback: [ekim.pl@gmail.com](mailto:ekim.pl@gmail.com).

## Distribution builds

- **Developer/debug:** `android-debug.yml` builds a signed APK with test Firebase and the persistent developer key.
- **F-Droid:** Add the [project repository](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/) to an F-Droid client for releases. `fdroid-release.yml` builds the signed APK without Firebase or Google Play services; `fdroid.yml` separately validates an unsigned APK. Providing the signed APK does not mean inclusion in the official F-Droid catalog.
- **F-Droid Nightly:** The [nightly repository](https://ekim-pl.github.io/android-fm1-flasher/fdroid-nightly/repo/) distributes the latest signed developer APK with test Firebase. It shares the stable app's application ID. [Nightly setup and switching channels](publication/fdroid/repository.md#nightly-channel).
- **Google Play:** `google-play.yml` builds a signed AAB with production Firebase. `google-play-upload.yml` uploads the verified bundle to internal testing; `promote-production.yml` promotes that same version.

`android-release.yml` builds all three distributions from one immutable stable tag and publishes Android APKs, manifests and checksums on GitHub. The Play bundle is retained as an Actions artifact; upload and promotion remain separate steps. All distributions use the same application ID, so switching requires compatible signing certificates. [Build and publication instructions](publication/github-actions.txt).

## Screenshots

The [X/Y screenshots](docs/user-guide.md#xy-midi-controller) show 0.15.1 on an Android 14 emulator. The older [store screenshots](docs/user-guide.md#screenshots) below show 0.10.0 on Android 16.

[<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" width="270" alt="FM-1 Flasher firmware library">](fastlane/metadata/android/en-US/images/phoneScreenshots/01.png)
