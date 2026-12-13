# FM-1 Flasher

An independent firmware manager for **M-VAVE FM-1**. Android organizes several instruments connected through an OTG hub into **Devices · Library · Tasks**, with one firmware write at a time.

Download firmware in **Library** or choose **Import FWSC file…** to save a local package. Android checks the package contents and keeps a private copy for offline installation. SMK-37 Pro and Elite imports must match an official V016 or OPEN V01 package for that model.

## X/Y MIDI controller

On Android, enable **Experimental features** and choose **Devices → Touch panel → X/Y · MIDI CC** for an FM-1. [Assign a parameter to each axis](../docs/user-guide.md#xy-midi-controller) and control both with one finger. The experimental iPhone build supports library and MIDI tasks but has no touch panel.

## Your instruments

Read each instrument in **Devices**, give it a name in **Details**, choose its memory type from known hardware information and select a downloaded package. **Add to plan** keeps that device and package together. Names and colors help organize the workspace; they are not proof of physical identity.

## One installation plan

In **Tasks**, review device names, versions and package hashes, then choose **Install on N instruments**. This approves the plan without another ordinary confirmation popup. Each job is checked before transfer. **Stop after this instrument** finishes the active operation and keeps the remaining tasks queued.

History records each job’s result and stages. After process interruption, an active task is unconfirmed; writing never resumes automatically from a saved percentage. Keep USB and power connected until verification finishes. Firmware may change instrument settings; OTA does not create a backup automatically.

## Returning through a hub

With several instruments, pair the returning unit **on the task card** after its planned restart. Other connections must remain continuous and only one candidate may return. A hub reset, lost neighbor, contradictory serial or ambiguous MIDI ports blocks further writing.

USB addresses are not physical hub socket numbers. Firmware model/version is not a unique instrument identifier, and USB serial uniqueness across modes has not been hardware-verified. Automatic multi-device pairing remains disabled. The conservative automatic path only applies when Android sees one eligible MIDI endpoint and one USB device, with no MIDI siblings. System USB permission can be needed again after a restart.

Saved names require explicit pairing after a lost connection or app-process restart. Read and physically identify the instrument, remove affected pending tasks, then assign its saved name; select the memory type again. A successful result verifies the returned firmware identity, not a full flash-memory readback. Real FM-1/hub acceptance is still required.

## Shared firmware library

**Library** combines search, favorites and downloads. **Filters & sort** shows the device model first, then the source filter when catalog sources are available. Category and sorting appear below. Saved firmware can be used offline. A task pins its package against deletion/replacement. Removing an ordinary valid package offers Undo during the current app session.

In **Settings → Firmware sources**, Awesome FM-1, Awesome M-VAVE, Awesome The Firmware Hub and Awesome Mutant are enabled by default. Custom HTTPS catalogs use the supported JSON format, approved package/image URL scopes and a 1–168 hour interval. Save configuration first; **Check now** is separate. Checks respect the interval even after failure (release default: 8 hours; debug: 1 hour). Experimental manual checks may bypass it except for Firmware Hub, which retains a 24-hour minimum; server retry delays still apply; a failed source retains its previous cache. An explicit check is possible on a disabled source, while automatic requests are not.

Background catalog checks are optional and initially off. Some providers fetch firmware bytes for identification; saving an offline library copy and installing it remain explicit actions. Offline mode stops network fetching and background checks; it cannot discover withdrawals that have not reached the local catalog. Catalog hashes do not independently authenticate publishers.

## Awesome FM-1

[Awesome FM-1](https://github.com/ekim-pl/awesome-fm1) is a community directory of FM-1 firmware projects, descriptions and links to their publishers. Firmware files remain with their authors. Report outdated entries or contribute projects in the repository.

## Tools and platforms

Settings provides English, Polish and Simplified Chinese, light/dark/system themes, offline mode, About and privacy. Experimental features start off. On Android they include the touch panel, X/Y controller, MIDI Logger and recovery tools. The receive-only logger pauses for connection/flashing.

Enable **Settings → Experimental features** for flash diagnostics, a sector map, full backups, backup import and MIDI logging. ROM operations require exactly one supported instrument in download mode. MBOOT diagnostics and backups require a selected MIDI device with a supported bootloader.

Open **Devices → Instrument tools**. Choose **Install firmware**, **Back up**, **Restore backup** or **Bootloader**. Choose an FWSC on your phone or in the library. Review the board, hash, sector changes and resource warnings. Android verifies a private full backup before writing. Confirm once and keep power connected. Export ZIP or Linux BIN + JSON for safekeeping. Check both memory verification and the returning MIDI port, then test the sound.

Normal ROM firmware changes keep the current bootloader. Full restore includes the saved bootloader by default. Choose **Keep current bootloader** to exclude it. Check the UID and factory changes before restoring. Bootloader options include the board-specific 3.1 build, a custom .boot and stock boot from a compatible FWSC. A failed boot write may require hardware repair. Physical testing remains pending.

Android requires **14+**, USB Host/OTG, MIDI, a data cable and stable power. A powered hub is recommended. For iPhone (iOS 15+), choose an [experimental Nightly release](https://github.com/ekim-pl/android-fm1-flasher/releases) with an unsigned IPA. Sign it locally before installation. Testing on a physical iPhone and FM-1 is still pending. The iPhone app supports public catalogs, FWSC imports, queued FM-1 updates and DX7 bank reception. Keep it open during transfers.

## Privacy and licenses

The app requires no account and contains no advertising. Stable F-Droid builds contain no analytics SDK. Android Nightly uses a test Firebase project. Nightly and Google Play builds collect usage statistics by default from the first online launch. You can turn statistics off at any time in Settings → Usage statistics. Device names, observed serials and task history stay locally with the library. External catalog/download servers receive connection metadata, not instrument identities attached by the app. Read the full [privacy policy](../PRIVACY_POLICY.md).

Original metadata from [Awesome FM-1](https://github.com/ekim-pl/awesome-fm1) and the firmware list from [The Firmware Hub](https://thefirmwarehub.com) are licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Authors retain rights to their descriptions, artwork and firmware. App: [MIT](../LICENSE.md). Markdown: [CommonMark, BSD-2-Clause](../third_party/commonmark-LICENSE.txt). Networking/background libraries: [Apache 2.0](../third_party/Apache-2.0.txt), [notices](../third_party/android-libraries-NOTICE.txt).

[Ekim](https://ekim-pl.github.io/) · [ekim.pl@gmail.com](mailto:ekim.pl@gmail.com).

## Diagnostics and storage cleanup

The app always records a bounded local operation log (daily files, seven days by default; up to 256 KiB per day and 10 MiB total). It survives app restarts and includes timestamps, actions, USB/MIDI port changes, firmware-transfer stages and caught errors. Raw MIDI traffic and firmware bytes are not recorded. Open **Settings → Experimental features** to access **Export operation log** (JSON Lines, `.jsonl`) and **Clear operation log**. Export uses the system file picker; no log is uploaded automatically. Clearing requires one confirmation and does not delete copies you already exported. New events continue to be logged. The separate MIDI Logger remains a live raw-MIDI diagnostic tool.

In **Settings → Clear downloaded firmware**, confirm once to delete all downloaded package files and metadata, including damaged/orphan files. The selected package and single-package Undo are cleared. Favorites, catalog sources, device names, task history and recovery backups remain. Remove queued tasks first; cleanup is blocked during work and while any queued/running job owns a package. Offline installation requires downloading packages again.

**Devices → Instrument tools** shows JEDEC and board evidence after reading ROM. Disconnecting invalidates the plan.

## Full-screen settings

**Settings** is a full screen with Interface, Firmware library, Experimental features and Application cards. Use the language and theme menus to change the interface. Sources, source editing, per-package compatibility and privacy open as full pages. The header and system Back return one level; the original Library/Devices/Tasks tab and non-secret source drafts survive activity recreation. Password/token inputs are intentionally not saved in activity state.


You can add an HTTPS catalog, a GitHub releases repository or a direct FWSC URL. The first matching source in priority order supplies each library entry. Open the entry to choose another offer. Source editing supports Basic, Bearer, API-key headers and OAuth 2.0 (browser PKCE or Client Credentials). Credentials are encrypted locally. Manual package compatibility applies only to its SHA-256. Both platforms support public catalogs. Authenticated sources and scheduled background checks require Android.


Completed task history is kept for 30 days by default; Settings lets you change retention or clear completed history. Queued/running jobs, backups and unresolved-session evidence are protected. Choose one hour, one day, or 7, 14 or 30 days for diagnostic logs. Expired logs are removed when logs are written or accessed; an unused app cleans up on its next activity. Manual log clearing removes retained daily files, not exported copies.

## Acknowledgements

Thank you to **Julius Vitkauskas** for [M-Flasher](https://github.com/jvitkauskas/m-flasher) and [m-bootloader](https://github.com/jvitkauskas/m-bootloader). Their open-source code, protocol documentation and loaders made these flash diagnostics, bootloader and recovery tools possible. Adapted code and bundled binaries retain their MIT attribution; see the [component notice](../third_party/m-flasher-NOTICE.md) and [license](../third_party/m-flasher-LICENSE.txt).

Thank you to [Quixotic7](https://github.com/Quixotic7/MvaveFM1Unbricker) for the FM-1 V15 recovery reference and to [KingParamount](https://github.com/KingParamount/fm1-factory-presets) for recovering the factory DX7 banks. The [CC0 dedication](https://github.com/KingParamount/fm1-factory-presets/blob/04b34cabd69745cf3a549af588619108e2866c0d/LICENCE.md) covers the recovery work alone. The original voice parameters have separate origins.

Thank you to **Sven (zvenson)** and the contributors to [The Firmware Hub](https://thefirmwarehub.com/) for maintaining the firmware catalog, and to **David Konsumer (konsumer)** and the [Mutant Cloud](https://mutant.cloud/) team for publishing the FM-1 and SMK-37 catalog.

Thank you to [M-VAVE](https://open.m-vave.com/) for publishing OPEN and factory firmware, to [2bbb](https://github.com/2bbb/fm1-firmware-collection) and [aroum](https://github.com/aroum/fm1-custom-fw) for curating directories of community projects, and to the [Inter](../third_party/Inter-OFL.txt) team for the typeface.

Thanks to the firmware authors, maintainers, testers and musicians in the FM-1 and SMK-37 community who share releases, document fixes and help others get started.

## Experimental SMK-37 Pro and Elite

Use **Library → Filters & sort → Device model** and check the model label under **Devices**. Android supports the official V016 ↔ OPEN V01 transitions as an experimental feature. Confirm the model on the case, export a backup, start the queue and confirm the same returning keyboard in **Tasks**. The app checks continuity before sending blocks to the shared loader.

OPEN uses separate workspace, DX7 banks A–D and sample data files. Save a restored workspace to a project slot for persistence. The Pro and Elite workflows have passed simulation and still await physical acceptance.

[Installation and recovery guide](../docs/user-guide.md#experimental-smk-37-pro-and-elite)

## DX7 banks

Open the **DX7 banks** tab to import SYX, DX7 packed BIN or set ZIP, search voices and export copies. The [recovered FM-1 voices](https://github.com/KingParamount/fm1-factory-presets/tree/04b34cabd69745cf3a549af588619108e2866c0d) are available on demand. KingParamount limits the CC0 declaration to the recovery work. On Android, experimental FM-1 V016 transfers require manual Bank Export and destination selection. Reset restores the latest import. Save your own banks and a separate full backup first.
