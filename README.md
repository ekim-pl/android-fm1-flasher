# FM-1 Flasher

![FM-1 Flasher for M-VAVE FM-1](assets/github-social-preview.png)

[![Get it on F-Droid](https://img.shields.io/badge/Get%20it%20on-F--Droid-1976D2?style=for-the-badge&logo=fdroid&logoColor=white)](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/)
[![F-Droid Nightly](https://img.shields.io/badge/F--Droid-Nightly-6E40C9?style=for-the-badge&logo=fdroid&logoColor=white)](https://ekim-pl.github.io/android-fm1-flasher/fdroid-nightly/repo/)
![Google Play — coming soon](https://img.shields.io/badge/Google%20Play-Coming%20soon-777777?style=for-the-badge&logo=googleplay&logoColor=cccccc)

[![Android CI](https://github.com/ekim-pl/android-fm1-flasher/actions/workflows/android-ci.yml/badge.svg?branch=main)](https://github.com/ekim-pl/android-fm1-flasher/actions/workflows/android-ci.yml)
![Android 14+](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE.md)

Browse, save and install firmware for **M-VAVE FM-1** from an Android phone. Android 0.12.0 adds experimental support for **SMK-37 Pro and Elite**. Keep an offline library and update instruments in sequence over USB OTG.

[GitHub releases and APKs](https://github.com/ekim-pl/android-fm1-flasher/releases) · [SMK-37 installation and recovery instructions](docs/user-guide.md#experimental-smk-37-pro-and-elite)

## Project manifesto

FM-1 Flasher is an independent initiative and will always remain independent, open source, transparent and free of charge. Its source code and development decisions will remain open to public review, and the application will remain free to use.

## Your firmware, available offline

- **Local firmware files:** download packages to your phone for later installation. Downloading never starts flashing.
- **Local library database:** saved catalog information, favorites and download records remain available between sessions. Previously downloaded packages can be installed without internet access.
- **Offline mode:** pause catalog checks and downloads while continuing to use your saved library. New releases and newly withdrawn firmware cannot be discovered offline.
- **Several instruments, one queue:** connect through an OTG hub, name each instrument and assign its own firmware. Installation runs **one instrument at a time**, with individual results. After an SMK-37 restart, confirm the returning instrument in Tasks. Android also checks the observed USB serial.
- **Model filters and labels:** open **Library → Filters & sort** and select the device model, then narrow the results by source or category. The model filter also applies to downloaded and favorite entries. Device cards retain the detected model after disconnection.
- **Instrument colors:** choose one of six accents in device Details, including for disconnected saved instruments. Colors persist across restarts and manual pairing, and identify devices in lists, tasks and progress bars.
- **Your interface:** English, Polish and Simplified Chinese, with light, dark or system appearance.

## Getting started

1. Install an APK on **Android 14 or newer**, with USB Host/OTG support. Use a data cable; for several instruments, a powered hub is recommended.
2. In **Library**, choose firmware and download it.
3. Connect the instrument, open **Devices** and read it. For FM-1, select its memory type. For SMK-37, check the Pro or Elite label on the case and select the matching official package.
4. Add it to **Tasks**, review the plan and start installation. Repeat for additional instruments before starting the queue.

Keep power and USB connections stable throughout installation. A normal firmware update does not create a device backup and may change instrument settings.

## Firmware sources — third-party, untrusted content

- **[M-VAVE OPEN](https://open.m-vave.com/)** is enabled by default on Android. Its reviewed catalog ships with the app and lists FM-1 OPEN V14 and the matched SMK-37 Pro / Elite V016 and OPEN V01 packages. Package downloads come directly from the official workbenches. Catalog revisions are delivered with app updates.
- **[The Firmware Hub](https://thefirmwarehub.com):** the built-in catalog, enabled by default.
- **[Awesome FM-1](https://github.com/ekim-pl/awesome-fm1):** a community directory of firmware projects, available as an optional source.
- **Your own sources:** add supported HTTPS catalogs, GitHub repositories with firmware releases or direct `.fwsc` links in **Settings → Firmware sources**. Private sources can use authentication.

Treat every source and firmware package as **untrusted third-party content**, including built-in catalogs. Inclusion is not an endorsement or a guarantee of safety. File-integrity checks do not prove an author's identity or firmware quality; check the publisher and hardware compatibility before installing. Unsafe or incompatible firmware can erase data or leave the instrument unable to boot. Read the [third-party firmware risk notice](docs/firmware-safety.md). Firmware retains its authors' licenses; The Firmware Hub catalog is credited under CC BY 4.0.

## Experimental SMK-37 support

Android 0.12.0 supports the four official transitions between V016 and OPEN V01, two for Pro and two for Elite. Start these updates from the regular Devices and Tasks screens. Tests exercised real pinned packages with a simulated transport. Hardware acceptance remains pending for both keyboards. A shared loader can report FM-1 or Pro. The app requires continuity with the original instrument before sending firmware to that loader.

The iOS catalog includes the official SMK-37 packages. SMK installation requires cross-mode device identity evidence that the current CoreMIDI backend does not supply. USB ROM and MBOOT backup tools are available on Android.

## Backups and experimental tools

On Android, open **Devices → MIDI and backups** for m-bootloader MIDI diagnostics and backup, or to import, inspect and export saved backups. Enable **Settings → Experimental features** to access USB download-mode tools under **Modes and flash chip**, as well as MIDI logging and operation-log export.

The experimental backup tool reads the **entire 1 MiB flash memory** of supported chips in USB ROM/download mode, compares two complete reads and stores the copy locally. You can export it as a ZIP archive. This is separate from downloading a firmware package.

**Flash inspection and recovery** offers the existing FM-1 operations and SMK-37 V016 recovery. The SMK path selects its own m-bootloader 3.0 and requires a recognized stock image and device UID. It can restore a verified same-unit V016 backup with or without its bootloader, or restore user data only. OPEN stores its workspace, DX7 banks and sample bank through a separate MIDI archive. Prepare the ROM plan, export its pre-write backup and confirm the reviewed write. Readback verifies the written bytes. Hardware boot acceptance remains pending. [Backup and recovery procedures](docs/user-guide.md#experimental-flash-inspection-and-writing)

## Acknowledgements

Thank you to **Julius Vitkauskas** for [M-Flasher](https://github.com/jvitkauskas/m-flasher) and [m-bootloader](https://github.com/jvitkauskas/m-bootloader). Their open-source code, protocol documentation and loaders made these flash diagnostics, bootloader and recovery tools possible. Adapted code and bundled binaries retain their MIT attribution; see the [component notice](third_party/m-flasher-NOTICE.md) and [license](third_party/m-flasher-LICENSE.txt).

## Privacy and more information

No app account or advertising. The library, device names and task history stay on your phone. Firebase-enabled builds collect usage statistics by default; turn them off in **Settings → Usage statistics**. External firmware services receive connection metadata. [Privacy policy](PRIVACY_POLICY.md).

[Detailed user guide](docs/user-guide.md) · [Project website](https://ekim-pl.github.io/android-fm1-flasher/) · [Polski](website/pl/documentation.md) · [简体中文](website/zh-CN/documentation.md) · [Development and tests](MIGRATION.md) · [Dependency licenses](third_party/README.md)

Questions, feedback or beta testing: [ekim.pl@gmail.com](mailto:ekim.pl@gmail.com).

## Distribution builds

- **Developer/debug:** `android-debug.yml` builds a signed APK with test Firebase and the persistent developer key.
- **F-Droid:** Add the [project repository](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/) to an F-Droid client for releases. `fdroid-release.yml` builds the signed APK without Firebase or Google Play services; `fdroid.yml` separately validates an unsigned APK. Providing the signed APK does not mean inclusion in the official F-Droid catalog.
- **F-Droid Nightly:** The [nightly repository](https://ekim-pl.github.io/android-fm1-flasher/fdroid-nightly/repo/) distributes the latest signed developer APK with test Firebase once the channel is enabled. It shares the stable app's application ID. [Nightly setup and switching channels](publication/fdroid/repository.md#nightly-channel).
- **Google Play:** `google-play.yml` builds a signed AAB with production Firebase. `google-play-upload.yml` uploads the verified bundle to internal testing; `promote-production.yml` promotes that same version.

`android-release.yml` builds all three distributions from one immutable stable tag and publishes the debug/F-Droid APKs, manifests and checksums on GitHub. The Play bundle is retained as an Actions artifact; upload and promotion remain separate steps. All distributions use the same application ID, so switching requires compatible signing certificates. [Build and publication instructions](publication/github-actions.txt).

## Screenshots

Screenshots are included in the [user guide](docs/user-guide.md#screenshots). Captured from version 0.10.0 on Android 16.

[<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" width="270" alt="FM-1 Flasher firmware library">](fastlane/metadata/android/en-US/images/phoneScreenshots/01.png)

Source refresh defaults are set at build time: release builds use 8 hours and debug builds use 1 hour. Override them with `-Pfm1RefreshHours=<hours>` and `-Pfm1DebugRefreshHours=<hours>` (1–168). Existing source intervals are preserved. In experimental mode, an explicit manual refresh can check a source again before its interval; server retry delays still apply. The Firmware Hub catalog retains its required 24-hour minimum in every mode.
