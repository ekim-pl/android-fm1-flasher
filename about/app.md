# FM-1 Flasher

An independent firmware manager for **M-VAVE FM-1**. Requires Android 14 or newer, USB Host/OTG, MIDI, a data cable and stable power. A powered hub is recommended.

Download firmware in **Library** or choose **Import FWSC file…** to save a local package. Android checks the package contents and keeps a private copy for offline installation. SMK-37 Pro and Elite imports must match an official V016 or OPEN V01 package for that model.

Tap the Ekim logo to open the [publisher’s website](https://ekim-pl.github.io/). In **DX7 banks**, organize sounds, edit voices and save sets for banks A–D.

## Install firmware

1. Download a compatible package in [Library](app://library). Check its source and compatibility with the instrument's memory type.
2. Connect and read each instrument in [Devices](app://devices). Identify it physically, select its memory type and package, then add it to the plan.
3. Review names, versions and hashes in [Tasks](app://tasks), then start the plan. Firmware is written to one instrument at a time.

Keep power and USB connected until verification finishes. Firmware may change settings; an update does not automatically back up your instrument. **Stop after this instrument** finishes the active operation and leaves remaining tasks queued. After an interruption, an active task is unconfirmed and does not resume automatically.

## Multiple instruments

In **Devices → Details → Instrument color**, choose one of six colors, including for saved disconnected instruments. The accent identifies devices in lists, tasks and progress bars. Choosing a color remembers the device; restart and manual pairing preserve it. Queued tasks keep their original color in history. Editing is disabled while busy or while the device has a queued/running task. Colors do not prove hardware identity.

After a planned restart, pair the returning instrument on its task card. Other connections must remain continuous. Ambiguous devices or a lost connection stop further writing. Names and USB addresses do not prove physical identity. A successful result checks the returned firmware identity, not a complete flash-memory readback.

## Sources and tools

Awesome FM-1, Awesome M-VAVE, Awesome The Firmware Hub and Awesome Mutant are enabled by default. Other sources can be configured in [Settings → Firmware sources](app://settings/sources). Offline mode uses saved packages and cannot discover new withdrawals. Hashes alone do not establish publisher authenticity. Optional source credentials are stored encrypted on the device.

Enable [Mutant Cloud](https://mutant.cloud/) to load its catalog directly. Move sources up or down to set priority. The library shows each package once, using the first matching source. Open its details to select a different offer. We filter and group original catalog metadata by [Awesome FM-1 contributors](https://github.com/ekim-pl/awesome-fm1) and the firmware list by [The Firmware Hub](https://thefirmwarehub.com/), both under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

Enable **Settings → Experimental features** for flash diagnostics, a sector map, full backups, backup import and MIDI logging. ROM operations require exactly one supported instrument in download mode. MBOOT diagnostics and backups require a selected MIDI device with a supported bootloader.

Open **Devices → Instrument tools**. Choose **Install firmware**, **Back up**, **Restore backup** or **Bootloader**. Choose an FWSC on your phone or in the library. Review the board, hash, sector changes and resource warnings. Android verifies a private full backup before writing. Confirm once and keep power connected. Export ZIP or Linux BIN + JSON for safekeeping. Check both memory verification and the returning MIDI port, then test the sound.

Normal ROM firmware changes keep the current bootloader. Full restore includes the saved bootloader by default. Choose **Keep current bootloader** to exclude it. Check the UID and factory changes before restoring. Bootloader options include the board-specific 3.1 build, a custom .boot and stock boot from a compatible FWSC. A failed boot write may require hardware repair. Physical testing remains pending.

In **Settings → Firmware sources → Details → Source color**, choose one of eight colors or Automatic for each source. The dot beside the source name marks its firmware in the library, downloaded packages and package details. Colors are stored on this device and can be changed offline.

## Privacy and licenses

The app requires no account and contains no advertising. Stable F-Droid builds contain no analytics SDK. Android Nightly uses a test Firebase project. Nightly and Google Play builds collect usage statistics by default from the first online launch. You can turn statistics off at any time in Settings → Usage statistics. Library data, device names and task history are stored locally. Catalog and download servers receive connection metadata. See the [privacy policy](../PRIVACY_POLICY.md) and [MIT license](../LICENSE.md); firmware and third-party components retain their own licenses.

Optional analytics SDK terms: [Firebase notices](../third_party/firebase-analytics-NOTICE.md).

Publisher: [Ekim](https://ekim-pl.github.io/) · [Contact](mailto:ekim.pl@gmail.com) · [Third-party licenses](../third_party/README.md). Free and open source.

[Android (Apache 2.0)](../third_party/Apache-2.0.txt) · [m-flasher (MIT)](../third_party/m-flasher-LICENSE.txt)

## Acknowledgements

Thank you to **Julius Vitkauskas** for [M-Flasher](https://github.com/jvitkauskas/m-flasher) and [m-bootloader](https://github.com/jvitkauskas/m-bootloader). Their open-source code, protocol documentation and loaders made these flash diagnostics, bootloader and recovery tools possible. Adapted code and bundled binaries retain their MIT attribution; see the [component notice](../third_party/m-flasher-NOTICE.md) and [license](../third_party/m-flasher-LICENSE.txt).

Thank you to [Quixotic7](https://github.com/Quixotic7/MvaveFM1Unbricker) for the FM-1 V15 recovery reference and to [KingParamount](https://github.com/KingParamount/fm1-factory-presets) for recovering the factory DX7 banks. The [CC0 dedication](https://github.com/KingParamount/fm1-factory-presets/blob/04b34cabd69745cf3a549af588619108e2866c0d/LICENCE.md) covers the recovery work alone. The original voice parameters have separate origins.

Thank you to **Sven (zvenson)** and the contributors to [The Firmware Hub](https://thefirmwarehub.com/) for maintaining the firmware catalog, and to **David Konsumer (konsumer)** and the [Mutant Cloud](https://mutant.cloud/) team for publishing the FM-1 and SMK-37 catalog.

Thank you to [M-VAVE](https://open.m-vave.com/) for publishing OPEN and factory firmware, to [2bbb](https://github.com/2bbb/fm1-firmware-collection) and [aroum](https://github.com/aroum/fm1-custom-fw) for curating directories of community projects, and to the [Inter](../third_party/Inter-OFL.txt) team for the typeface.

Thanks to the firmware authors, maintainers, testers and musicians in the FM-1 and SMK-37 community who share releases, document fixes and help others get started.

## Experimental SMK-37 Pro and Elite

Use **Library → Filters & sort → Device model** and check the model label under **Devices**. Android supports the official V016 ↔ OPEN V01 transitions as an experimental feature. Confirm the model on the case, export a backup, start the queue and confirm the same returning keyboard in **Tasks**. The app checks continuity before sending blocks to the shared loader.

OPEN uses separate workspace, DX7 banks A–D and sample data files. Save a restored workspace to a project slot for persistence. The Pro and Elite workflows have passed simulation and still await physical acceptance.

[Installation and recovery guide](https://github.com/ekim-pl/android-fm1-flasher/blob/main/docs/user-guide.md#experimental-smk-37-pro-and-elite)
