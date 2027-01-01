# FM-1 Flasher user guide

Use this guide to set up Android, import firmware, manage several instruments and try experimental tools. For iOS, start with the [iPhone guide](ios/iphone.md). Run build commands from the repository root.

Android supports MIDI installation tasks, a local library and experimental USB ROM tools. Check the physical model before choosing a package or a backup.

[Project overview](../README.md) · [USB and installation FAQ](faq.md) · [Privacy](../PRIVACY_POLICY.md)

**Quick links** · [Getting started](#getting-started) · [Instrument sets](#instrument-sets) · [Local files and offline use](#local-files-and-offline-use) · [Firmware sources](#library-and-sources) · [Several instruments](#multiple-instruments-on-a-hub) · [MIDI Hub](#midi-hub-experimental-android-14) · [USB touch panel](#usb-touch-panel) · [X/Y controller](#xy-midi-controller) · [Banks](#import-and-export-banks) · [DX7 banks](#dx7-banks) · [iPhone](#ios-development) · [SMK-37 setup and recovery](#experimental-smk-37-pro-and-elite) · [Full-flash backups](#full-flash-backups) · [Experimental tools](#settings-and-experimental-tools) · [Build and tests](#building-and-testing)

## Platform support

**0.31.0 stable** · [Android APK](https://github.com/ekim-pl/android-fm1-flasher/releases/download/v0.31.0/fm1-flasher-v0.31.0-fdroid.apk) · [Checksums and manifests](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/v0.31.0)

Android requires version 14 or later, USB Host/OTG and MIDI. For iPhone, see [iPhone installation](ios/iphone.md).

The Android application ID is `pl.ekim.fm1_flasher`. English, Polish, Simplified Chinese and Japanese interfaces and light/dark/system themes are available.

## Finding your way around

Use **Library** for firmware. **Banks** has its own keyboard tab between **Library** and **Devices** on supported hosts. The badge by each title shows how many items you can see. With a filter, **3 / 12** means three matches out of twelve. **Downloads** and **Favorites** can be combined. **All** clears these two filters. Use **Filters** to reset the other criteria.

Open the gear to select **App language** and **App theme** from separate expandable lists. On wider screens the navigation panel moves to the side. In single-instrument mode **More** opens additional destinations. **Continue to confirmation** shows the final dialog for the selected instrument.

## Getting started

[![F-Droid repository](https://img.shields.io/badge/F--Droid-Repository-1976D2?logo=fdroid)](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/)

Add the [project repository](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/) to an F-Droid client to install and update the app, or download an APK from [GitHub releases](https://github.com/ekim-pl/android-fm1-flasher/releases). The project repository is separate from the official F-Droid catalog. Switching distributions requires compatible signing certificates.

1. Install the APK on Android 14 or newer. Updating requires the same signing certificate; a Google Play build may use a different certificate from local test builds.
2. Open **Library**, download firmware from its detail screen or choose **Tools → Import FWSC file…** to select a local package.
3. Connect instruments with data-capable cables and an OTG hub. A separately powered hub is recommended. The app cannot measure or certify hub power quality.
4. In **Devices**, use **Read instrument** on each card and grant Android USB access when requested. Android offers experimental installation for recognized SMK-37 Pro and Elite models with a matching supported package.
5. Open **Details** to set a useful instrument name. Choose a local package for that instrument. For FM-1, select the memory type based on known hardware information. A package compatible with both supported memory types can be allowed even when memory type is unknown; explicitly incompatible packages remain blocked; unknown compatibility requires the separate force confirmation described below.
6. Open **Before installation** and check the instrument, package version and memory type. **Add to plan** queues the package. Writing starts only after approval in **Tasks**. Each device can have one pending/running job. Package assignments may differ between devices.
7. Open **Tasks**, review names, versions and hashes, then choose **Install on N instruments**. SMK plans also ask you to confirm the model on the case and that you made a backup.

Preserve power and USB connections until verification finishes. Use firmware-specific tools to back up instrument data when available; an OTA update is not an automatic backup. Firmware can change instrument settings.

**Android USB access:** Some FM-1 firmware exposes an audio input alongside MIDI. If Android denies USB access or a plan stays queued after you start it, turn on **Microphone access** in Android Quick Settings. Keep it on until verification finishes for every instrument. See the [USB and installation FAQ](faq.md).

To check for updates to saved packages, select **Downloads** in **Library**, then choose **Tools → Update packages**. This action refreshes the catalog and downloads available updates.

## Instrument sets

1. Open **Library → Tools → Instrument sets → New set**, or choose **Add to set** on a local firmware package, a sound copy, an expanded DX7 bank or a saved MIDI profile. **From last confirmed install** fills in the package and instrument hint when the exact file is available. Choose banks and the profile separately.
2. Enter a name, optional notes and a hint. Select the FWSC by source, product and hash. Assign each bank a different destination. Android supports InfeKt A–F and SUPER16 for the recognized firmware hashes, and DX7 A–D for FM-1_016. The shared SHRUB 901 identifier cannot establish the exact build, so SHRUB banks stay in the bank library. iOS supports local DX7 checks. Panel profiles and bank writes require Android.
3. Save and open **Check local files**. This checks the FWSC and bank contents against the saved revision. The catalog can only report withdrawals it has already received. Refresh sources online for current information. Replace missing items explicitly in **New revision**. Reusing the same filename or editing a panel profile does not update a saved revision.
4. Choose the connected instrument and read it again. A matching MIDI version cannot prove the device contains the exact firmware or sounds. Review the FM-1 plan in Recovery Assistant. For SMK-37, the normal review requires the exact active download. After a confirmed restart, reopen the set and read the device again. If the previous install is unconfirmed, check Recovery Assistant first.
5. Review each bank destination and overwrite warning. DX7 planning requires experimental tools and a single connected port. To use the saved MIDI mappings, enable the experimental panel, choose a current port pair and explicitly load the profile. You can stop after any step. Opening a set never sends a write or starts a queue.

**New revision** keeps older versions. Select two revision numbers to compare them. **Duplicate** starts a separate history. Clearing downloads preserves files referenced by any revision. Deleting the set releases these references for future cleanup and leaves sound copies and manual firmware pins intact. Sets are local to the app. A set is not a full-flash backup.

## Watching firmware

Open a firmware offer in **Library** and select **Watch**. If several sources list the same package, select the desired offer first. Watching works before downloading. Your favorites and selected firmware stay independent.

- **This offer only** tracks the source and its entry ID. Another ID with the same name starts a different offer.
- **Repository** tracks the repository identifier supplied by that source, including new offer IDs. Choose all channels, beta only or non-beta. Non-beta includes offers without a beta flag. Without a repository identifier, only the exact offer is available.
- **Library → Tools → Watching → My watches** shows source status, last successful check and controls for stopping a watch. Stopping leaves earlier messages in the inbox. On Android you can enable notifications here. The inbox works without notification permission. Background catalog refresh is a separate setting. On iOS refresh the catalog in the foreground.

The badge on **Tools** shows the number of unread changes. The current catalog snapshot supplies the initial baseline. Later successful refreshes record changes. A version label is descriptive and does not guarantee upgrade order. The same label with different bytes triggers a warning with both SHA-256 values. Compare the files before deciding what to install. Changes to descriptions or source priority produce no new release alert.

**Changes** keeps the latest 200 events across watches. Unread blocks appear first. A catalog can explicitly mark an offer with a boolean `withdrawn` or `blocked` flag. Missing entries alone do not generate withdrawal alerts. Existing installation safeguards still apply to missing files. Opening a current offer may show a more recent version than the recorded event. Marking a change as read leaves downloads and installation plans untouched.

Watching reuses configured catalogs, refresh limits and offline mode. It never schedules a Discovery scan, saves new packages or starts an install. For direct package and GitHub release sources, use the normal Library refresh. Those providers may need to read FWSC data to identify releases. The watch screen only offers its own refresh shortcut when no such provider is active.

## Device Inspector

Open **Devices → Device Inspector** or use the shortcut on a connected instrument. Opening the page sends no commands. The app keeps the latest 16 readings across devices in memory. Restarting the process clears them.

1. In **Now**, choose the instrument and tap **Read instrument · MIDI**. Check the alias and color against your own settings. A response such as `FM-1_529` identifies the reported firmware. Multiple units can return the same value.
2. On compatible firmware, select **Read MBOOT diagnostics** for the current MIDI target. This requests identification without dumping flash. On Android, existing ROM operations in Instrument tools can also supply a separate reading. The inspector never switches modes or joins ROM data to an alias. Opening a backup does not create a reading.
3. Check JEDEC and capacity. The app maps `0x856014` to OLD and `0xB36014` to NEW. Other IDs stay unknown. A mismatch leaves your selection unchanged. Resolve it before installing firmware. The 1 MiB diagram describes sector boundaries only. It cannot verify the contents or integrity of flash.
4. Use **Previous reading** to compare earlier values. The default comparison uses the same device entry. Choose other records explicitly, including ROM readings. A missing value can mean that the selected transport did not provide it. Check timestamps and sources before interpreting differences.
5. In **Report**, review the entire JSON before selecting **Export JSON**. The report includes timestamps, session status, app version, platform, source, recognized firmware, available memory information and diagnostic codes. It omits aliases, serial numbers, UIDs, paths, raw MIDI, flash bytes and error text. The operation log is separate.

After a disconnect or a port change, take another reading. A historical record cannot authorize a write, recovery or installation.

## Backup Manager

Open **Devices → Backup Manager**. Opening this screen reads local files in the background without connecting to an instrument. **Check integrity again** repeats the scan. The timestamp describes that scan. The list is rebuilt from the existing stores. Opening the manager does not move, repair or delete files.

- Android checks full flash images, user-data archives, sound copies and individual DX7 banks. On iPhone the local list covers stored DX7 banks. Select an exported MBOOT ZIP explicitly to inspect it again.
- **Filters** offers type, integrity, instrument and creation date. Choose the past 24 hours, 7 days or 30 days relative to the scan. If current diagnostics include a UID matching existing copies, that instrument is selected initially. Choose **All** to include unidentified copies. Search accepts a name, displayed date, source or part of a SHA-256. Equal payloads of the same kind are marked as duplicates. The total counts each listed payload separately.
- **Details** separates the integrity check from recorded verification and the comparison of available device identifiers. A matching UID and JEDEC still require fresh checks in the recovery tool. A missing file, incorrect length, invalid metadata or failed digest prevents export and recovery from this view.
- **Inspect ZIP or BIN** checks a selected file without importing it. Supported files include full Android and MBOOT archives, user-data ZIPs, SMK-37 OPEN workspace archives and raw 1 MiB BIN images. OPEN checks the manifest and six payloads. Its displayed digest covers the ZIP. Full and user-data archives show the payload digest. A raw BIN has no reference checksum, so the displayed digest is only a baseline. External files appear for the current session only.
- **Export** previews the contents before opening the system picker. A recovery ZIP includes the image, backup metadata and a result record when present. Keep exports private. A saved copy can contain sounds and hardware identifiers. Cancelling leaves the original intact.
- Use **Flash Analyzer** on a local full image, **Banks** for sound operations or **Inspect** for the existing experimental Android recovery tools. The manager never starts a hardware write. Firmware packages and rollback history remain in **Firmware archive**.

## Firmware history and rollback

1. Open **Devices → History and rollback** on the instrument card, or **Library → Tools → Firmware archive**. Select an instrument to filter its tasks. The archive below the history is shared by all instruments. A task records the expected starting identity, intended target, date and result. Only a confirmed task received the expected response after restart.
2. **Pin** a downloaded FWSC to keep it through updates and download cleanup. When a download replaces a different file under the same offer, the app retains the two most recent unpinned previous downloads plus pinned revisions. Older tasks may have only a digest. Choose **File missing** to import the original FWSC. A different SHA-256 is rejected even if the filename matches.
3. **Compare** opens Flash Analyzer. When a newer download exists under the same key it opens as A and the selected historical revision as B. Otherwise select another file manually. Check the addresses that both files actually contain.
4. Identify the connected FM-1 and choose **Review rollback**. Check the physical instrument, flash memory, product and full digest. Recovery Assistant checks the selected revision and any required intermediate package. Confirm each step separately in Tasks. Stop after an unconfirmed restart and identify the instrument again.
5. A rollback installs firmware only. Save your sounds and settings before starting. Use the appropriate bank or recovery tools to restore data separately.

The archive counts unique FWSC bytes and prompts for review above 128 MiB. Unpin an archived version before removing it. Files shared with another download or archived offer remain in storage. Queued and running plans protect their packages. Clearing task history keeps archived files. Existing 0.21 downloads participate on the next update. An upgrade cannot recover bytes already deleted by an older build.

## Firmware Discovery

Open **Library → Tools → Firmware Discovery**. You can inspect firmware without connecting an instrument or adding a catalog source.

- **Open HTML file** reads a saved installer offline. For example, [M-VAVE Workbench V14](https://github.com/m-vave/fm1_open/releases/tag/V14) contains both OPEN V14 and stock V15. The app scans for Base64 packages and checks their internal format and checksums. Duplicate packages appear once. Relative links in a local file have no website address to resolve against.
- **Find firmware** accepts a public HTTPS page, a direct FWSC link, a GitHub repository URL or a name such as `m-vave/fm1_open`. On GitHub it lists FWSC files on the default branch and `gh-pages`, and FWSC and HTML assets from up to 30 recent releases. Repository files use a specific commit. GitHub may limit anonymous requests.
- **Fetch and inspect** downloads the selected result for preview. Check the source address, product, file size, MIDI writer and SHA-256. A link can be broken or point to an unrelated file. The app never runs scripts from a page. An installer that assembles its firmware at runtime may need a direct FWSC link.
- **Check build on GitHub** sends the package SHA-256 to the originating public repository. Where available, the app shows the source ref, commit and workflow from a matching GitHub build record. This lookup does not verify the signature or establish hardware compatibility. A missing record is inconclusive. The known OPEN V14 build ID is available offline from its exact package hash.
- Choose **Save to library** to import the inspected bytes. Catalog withdrawals, conflicting declarations and model checks still apply. Saving leaves your device, current selection and installation queue unchanged. Use **Devices** for a separate installation review.

HTML input is limited to 12 MiB, FWSC files to 4 MiB, and each results view to eight embedded packages and 100 links. Offline mode allows opening local HTML while disabling network lookups. Discovery uses public requests without saved source credentials. Use the final HTTPS address if a site redirects.

## Recovery Assistant

1. Back up your sounds and settings before writing. A MIDI installation can erase user data and does not create a backup. Keep the instrument powered until the final version check.
2. Save the desired FM-1 package in **Library**. If necessary, enable **Awesome M-VAVE** for official releases. Open **Devices**, read the instrument, then open **Recovery Assistant** on its card. You can also start from the most recent unconfirmed task.
3. Check the physical instrument, flash memory type, proposed firmware and SHA-256. The assistant uses downloaded files and checks both files in a two-step plan. Unknown memory types, unrecognized writers, withdrawn packages and unsafe image sizes block the plan. Recovery runs alone in the queue.
4. Choose **Add current step to Tasks**. In **Tasks**, review the instrument and confirm the write. After the instrument restarts the app checks the firmware identity. If the result is unconfirmed, reconnect and identify the instrument before deciding whether another transfer is needed.

| Instrument state | Recommended action |
| --- | --- |
| Running FM-1 firmware | Review a direct MIDI installation. A previous size refusal on the same connection can lead to an intermediate official V15 installation. |
| FM-1 OPEN and a community target | Download compatible official V15 or V16 first. Confirm the stock installation. After verification, choose **Review second step** in **Tasks** and confirm the final package separately. |
| MBOOT (`ota-FM-1_900`) | Select the intended compatible package and send the full image again. |
| OPEN loader (`ota-FM1C_…`) | Use the exact supported package matching its tag. The app recognizes official V15, V16 and the published OPEN V14 build. Resuming sends the full image again. |
| Ambiguous loader such as `ota-FM-1_015` | Stop and check the physical model. An SMK keyboard can report the same identity. A standalone connection with this reply cannot authorize MIDI recovery. |
| FM-1 answers identification but requests no firmware data | Check power, USB and the selected chip. ChoralRoot 0.23-j6 and 386DX 2.0 only start MIDI updates on the older chip. On a newer FM-1, use the Android USB ROM procedure below. |
| No MIDI response, loader rejection or startup-code rejection | Check power, cable and package compatibility. On Android, review [USB ROM tools](#experimental-flash-inspection-and-writing) with experimental features enabled. ROM recovery has its own backup, verification and confirmation steps. |

On Android, **Read instrument** also sends a read-only MBOOT query to a recognized FM-1. A supported reply selects the memory type for this connection and shows its JEDEC ID. A missing reply leaves the type unknown unless you selected it manually. Packages that support both chips can still use MIDI with a compatible updater. A live chip reading expires on reconnection.

For **ChoralRoot 0.23-j6** or **386DX 2.0** with unknown or newer memory, enable **Settings → Experimental features** on Android. Connect one FM-1, read it in **Devices** and choose a compatible saved package. Leave the memory selector alone. The device card offers **Switch to USB ROM, back up and preview** directly. This switches the instrument to download mode, reads the chip and saves a verified backup. The automatic route requires a confirmed FM-1 board and a supported memory chip. A file with unknown compatibility still needs independent verification by the user. Review the device, file hash, affected sectors and resources before pressing **Write reviewed plan**. Keep the USB cable and power connected. A package marked for older chips only remains incompatible with that selection.

If a publisher replaces the download at a fixed URL, the catalog hash can become stale. Refresh the source. If the hash still differs, wait for the updated catalog or verify the new release independently and use **Library → Tools → Import FWSC file**. For SHRUB, confirm that the ROM plan includes `res.bin` and review any data it will replace.

A second step is only a suggestion. The app never starts it on its own. If the process exits, reconnect, identify the instrument and plan again from the current firmware. A queued recovery approval does not survive a restart.

## Flash Analyzer

Open **Library → Tools → Flash Analyzer**, or choose **Flash Analyzer** in the details of a downloaded package to start with that saved version in A. No instrument or experimental setting is required. The analyzer reads files locally. Closing it clears the comparison and leaves the library and installation queue unchanged.

1. Choose **Open file A** for a local FWSC, a raw 1 MiB BIN or a full backup ZIP exported by this app. You can also pick downloaded firmware. Android offers **Saved backups** for full copies on the phone. User-data archives and sound banks are outside the scope of this tool.
2. Check the application and boot area, SHA-256, address ranges and sector map. Each square represents 4 KiB. Tap one or use the slider to read its address, region and available bytes. A faded sector has no bytes in this file. Unknown areas may still contain important data. For ZIP backups, the displayed digest covers the extracted flash image. For firmware it covers the entire FWSC.
3. Optionally add B. Compare two backups, two packages or one of each. Select **Map A** or **Map B** to view the same differing sectors in each layout. Red means that at least one byte differs. Addresses present in just one file are counted separately. In particular, zero differences over a partial range cannot prove that two entire files match.
4. For two packages, B is the proposed replacement. **Swap A and B** reverses the check for overlap with data regions. When comparing a backup and a package, the backup always supplies the original layout.

The comparison includes boot bytes in the files, `flash.bin` and unambiguous addressed type-101 resources. It skips absent bytes and ambiguous resources. Actual writes, including bootloader preservation, depend on the installer. Check the installation plan and back up the instrument before making changes. File checks cannot establish whether a backup belongs to your instrument or is safe to restore.

## Smart Flash

**Blues Box 2.4.2 → SHRUB on Android.** Enable **Settings → Experimental features**, connect one instrument and choose **Read instrument** in **Devices**. Select the saved SHRUB package. The app checks its embedded update loader and offers **Switch to USB ROM, back up and preview** before any MIDI upgrade. Grant USB access when prompted. Check the memory type, backup, affected sectors and `res.bin` in the preview. Only **Write reviewed plan** starts writing.

The app checks the actual package for M-VAVE and Felucca loaders when the running updater is Blues Box 2.4.2, 386DX 2.0 or a positively identified ChoralRoot 0.23-j6. With other loaders these updaters require USB ROM. A loader or startup refusal during MIDI verification also offers USB ROM for the same device, connection, firmware version and file. Android keeps the ROM button unavailable when the port is ambiguous, a job is pending or the package conflicts with known hardware. This route never retries a failed write automatically.

Select a saved FM-1 package under **Devices → Before installation**. Smart Flash reads the local file without sending MIDI. The card shows the package writer, hexadecimal size of `flash.bin`, target identity, selected memory type and integrity checks. The writer comes from `ota.bin`. It can differ from the installed bootloader. Back up your instrument before any update. A MIDI installation does not make a backup.

- **M-VAVE** identifies the vendor writer by SHA-256. A V15 instrument may lose data when a larger image is installed.
- **Felucca** identifies the loader marker. Smart Flash blocks images extending past the standard application boundary at `0x93000` unless a reviewed release has its own larger slot. The two LOOM 0.31 variants are recognized by exact package hash. On Android you can review a separate [USB ROM plan](#experimental-flash-inspection-and-writing) with automatic backup.
- **Unrecognized loader** means the app cannot predict its write range. Confirm the firmware author's instructions. All FM-1 MIDI packages are subject to the factory-region limit. Forcing unknown chip compatibility does not override these limits.

From **FM-1 OPEN**, select a verified official V15, V16 or OPEN V14 file compatible with the memory chip. Before transfer, the app checks that OPEN is idle and asks the instrument to approve the exact target. OPEN V14 uses its published build ID. If OPEN refuses, the transfer stops. The app checks the returning loader and final firmware, including the build ID for the pinned OPEN V14 package. Returning to stock does not include restoring factory voices. No intermediate firmware is installed automatically.

If verification stalls on community firmware, the message can suggest a size, loader or startup-code mismatch. The request count is a clue. A broken MIDI connection can cause the same symptom. Check power, cable and package compatibility before retrying. The app never applies those guesses to a write-stage failure.

## Local files and offline use

On Android, open **Library → Tools → Import FWSC file… → Downloads** and select the file saved by your browser. The app reads the product and version from the file, computes its SHA-256 and checks for matching catalog records. It keeps a private copy identified by that hash. You can delete the browser download and use the copy offline after restarting the app.

In **Devices**, select the package for the matching instrument. A custom FM-1 package marked **User file** can have unknown flash-memory compatibility. Check memory compatibility with the firmware author before confirming. The confirmation applies to that instrument and package hash. For SMK-37 Pro and Elite, the MIDI queue supports V016 ↔ OPEN V01 and the specific synth packages listed below. Open **Tasks**, review the instruments and versions, and start installation when ready.

Downloaded firmware packages are stored as local `.fwsc` files in the application's private storage. The local library database keeps catalog entries, source settings, favorites and download records. Device names and task history are also stored locally. These records survive app restarts; they do not require an app account or cloud storage.

To use a package directly from the online catalog, download it in **Library** before going offline. Merely viewing a catalog entry or checking a source does not make its firmware available offline. Saved packages are checked again when loaded for installation.

Enable **Settings → Offline mode** to stop catalog, artwork and firmware-download requests and pause background checking. You can browse cached catalog information, use favorites and install already downloaded packages. Offline mode cannot discover new releases or newly withdrawn packages. Previously known withdrawal and conflict information still applies.

Local files remain available while kept in app storage. Clearing downloaded firmware removes the package files; clearing app data or uninstalling removes locally stored app data. Export recovery backups separately if you need to retain them outside the app.

### DanZai and InfeKt-FM1 sounds

Choose **Download** in the firmware details to save the FWSC from DanZai. For installers that embed the package, FM-1 Flasher reads the data from the official page, checks the product and version, and verifies the package hash and CRCs. **Open installer in browser** opens the publisher’s full installation flow.

On Android, downloading [SUPER16 1.0.2](https://danzaimusic.com/firmware/super16/), [BANG BANG 2.0.3 (The Crew)](https://danzaimusic.com/firmware/bangbang/install/) or BANG BANG 1.2.1 (The Puppet) also saves the matching sound pack when available. If an older download lacks the sounds, download it again. In **Tasks → Review & install**, select the sound transfer for each instrument that should receive it. The option starts unchecked. SUPER16 replaces the current bank with 200 factory sounds. BANG BANG keeps a user sample in slot 1 and skips the vocals if the slot is occupied by that sample.

On Android, download **InfeKt-FM1 1.32.2** again if you saved it before bank support was added. FM-1 Flasher checks the two factory banks from [J0KERPACK’s editor](https://j0kerpack.github.io/InfeKt-FM1/app.html) and saves them for offline installation. The factory sounds are by Manuel Schleis (Vengeance Sound), Alan Marcero and Sete.

Back up your patches in the editor first. In **Tasks → Review & install**, select **A**, **B**, both or neither for each FM-1. Both options start unchecked. Each selected bank replaces 128 slots. The transfer leaves banks C–F alone. The app checks each acknowledgement and reads back the names after writing each bank. An interruption can leave a partly written bank.

Keep USB connected after the restart. Transfer starts once the FM-1 reports the expected firmware. Task history shows the sound result separately. If the device fails to confirm the sounds, the queue stops and the verified firmware installation stays recorded.

### Import and export banks

Open **Banks** and choose the firmware. On Android, use **Read instrument** to identify the connected FM-1 and select its bank format automatically. If several instruments are connected, choose the port first. InfeKt, SUPER16, SHRUB, JPT-8 and Jr-106 transfers require Android. Select Jr-106 manually because its USB product code is shared with JPT-8 on the SMK-37 Pro. Select SHRUB manually because several firmwares share its FM-1 identifier. Importing or exporting your own banks works offline without downloading or installing firmware.

Use **Import from file** to add a bank to the local library. You can import, edit and export banks without connecting an instrument. Importing a file leaves the instrument unchanged.

Use **Export to file** to choose a source and **Read from FM-1** to start a USB MIDI backup. Keep the app open and USB connected. After verification, choose **Save file** and pick a destination. The app also saves successful reads in **My copies**. If the library cannot save an InfeKt or SUPER16 copy, use **Save file** before closing the app to keep the temporary backup.

| Firmware | Export | Restore |
| --- | --- | --- |
| DX7 (FM-1 V016) | One bank A–D as SYX or all four as ZIP. Enable experimental features and use Bank Export on the instrument for each letter. | Import into the library and follow the [DX7 transfer steps](#dx7-banks). You can also export a local bank or set without connecting an instrument. |
| InfeKt-FM1 1.32.2 | One or more banks A–F in a single SYX file. Empty slots are skipped. | Choose one source and destination bank per transfer. Missing slots stay unchanged. |
| SUPER16 1.0.2 | One S16BANK file with 200 slots and their samples. Songs are separate. Built-in sounds alone do not form an exportable bank. | All 200 slots are replaced, including empty slots. |
| [Jr-106 0.7](#jr-106-patches-and-banks) | Read U11–U48 or extract one patch as Felucca JSON. | Replace one U slot or restore all 32 with backup and readback. |
| [JPT-8 1.8](#jpt-8-patches-and-performances) | Read all 64 USER slots as JSON or extract a single .jpt8 patch or performance. | Replace one slot or restore all 64 with backup and readback. |
| SHRUB 2.75, 2.91 and compatible later 2.x releases | Read 128 slots, user wavetables, MIDI assignments and drums as a SHRUBBANK. | Send a complete bank or choose one destination for a SHRUB patch. |

### Move sounds between InfeKt banks on Android

Open **Banks → InfeKt → My copies → Move sounds**. You need two separate local copies using the InfeKt 1.32.2 SYX format with bank letters A–F. You can import files, use a previously captured bank or copy factory sounds. A file without an A–F bank address cannot be used here. File compatibility alone does not establish which firmware produced a dump.

1. Choose the source copy and bank, then the destination copy and bank. The destination may be an unused bank letter. Each bank has 128 positions. Only stored source programs are listed.
2. Select individual sounds or **Select all**, then **Review mapping**. Initially each selected program keeps its slot number in the destination bank. An identical program is flagged even if it is stored at a different address.
3. For each occupied slot, choose **Skip** or a free position. With multiple conflicts, **Assign free slots** uses available positions in order. Resolve any remaining conflicts or choose **Skip all conflicts**. **Reset mapping** restores the original proposal. At least one sound must be assigned, and each target position must be free and unique.
4. Name the result and select **Save new copy**. Both originals stay intact. The app reads back the new file and verifies all programs and extensions, including untouched banks. If either original changes or verification fails, the new file is discarded.

For example, when copying A001–A004 into bank B with B003 occupied, skipping the conflict adds three sounds. Redirecting A003 to B005 adds all four and keeps B003 unchanged.

Free positions describe the local copy. To use the result on hardware, back up the instrument first. Choose **Send to FM-1** on the new copy and review the source and hardware destination separately. Sending a bank can replace every program present in that bank in the result, including retained programs. Omitted positions on the instrument stay unchanged.

This operation does not convert between firmware versions or engines. Use the existing editors for DX7, SUPER16 and SHRUB. SUPER16 writes all 200 positions with their samples. A SHRUB copy may refer to custom wavetables. The app lists referenced tables missing from that copy when it can identify them.

### Edit InfeKt and SUPER16 copies on Android

1. In **Banks**, select **InfeKt** or **SUPER16**. Import a file, read the FM-1 or choose **Copy factory sounds to My copies** if you have downloaded the matching sound pack.
2. In **My copies**, search by bank or sound name. Choose **Edit a copy**. Pick a sound from the current draft or another copy for the same firmware, then choose a destination slot. **Copy voice** replaces that slot in the draft. **Swap slots** exchanges two positions in the draft. Swap with an empty slot to move a sound.
3. You can rename a sound, clear a slot or undo the last change. InfeKt names use up to 10 printable ASCII characters. SUPER16 uses up to 19 and displays them in uppercase. SUPER16 copies include samples and loop settings. The editor checks the total size before saving.
4. Choose **Save as new bank**. The original stays in the library. You can export the new copy or select **Send to FM-1** to review the transfer. Deleting a local copy leaves exported files and the instrument unchanged.

InfeKt saves patches and their extensions in SYX, including when you import a MIDI file. Clearing a slot omits it from the file and leaves the corresponding hardware slot untouched. SUPER16 restores the entire bank, so clearing a slot also clears that position on the instrument when you send it.

### Edit synthesis parameters on Android

In **Banks → InfeKt** or **Banks → SUPER16**, choose **Edit a copy**. Select a filled **Destination position** and tap **Synth parameters**. Swipe the row of sections to browse them. Use the sliders, step buttons or lists to change settings. A dot marks a changed parameter or section.

- **InfeKt 1.32.2** includes the oscillators, filters, envelopes, LFOs, modulation matrix, arpeggiator and effects. Delay and reverb share several parameters. Select the mode before setting the depth or room size. The editor adds the Shimmer extension when a patch needs it.
- **SUPER16 1.0.2** includes sample level, drum mode, root note, pitch and the ADSR or GAIN envelope. Changing the root compensates the pitch where the hardware range allows it. Use the cent buttons to retune the sample. Editing keeps the BRR sample data and loop settings intact.

**Apply** adds the changes to the draft as one undo step. **Save as new bank** stores that draft in **My copies**. The editor works offline. To hear the result on the instrument, review and send the saved copy to the matching FM-1.

### SHRUB banks

Select **Banks → SHRUB** on Android. Use **Import from file** for a `.shrubbank` (version 1) or a `.shrub` preset (version 2). You can also choose **New SHRUB bank**, select **Edit a copy** and create an INIT sound in a free slot. Factory slots in a backup refer to sounds stored in firmware. They do not contain editable synthesizer data. Creating INIT at a factory position starts a new user preset there.

Choose **Synth parameters** for a filled slot. The sections include oscillator wavetables, filters, envelopes, LFOs, modulation matrix, effects and arpeggiator. **Apply** changes the draft locally. **Save as new bank** keeps the whole draft. **Save slot as .shrub** saves only the selected sound in **My copies**. Use **Export** on a saved copy to create a file. Keep the whole bank for older single-pattern drum records that cannot be converted losslessly.

On Android, use **Read instrument**. When the FM-1 confirms a compatible SHRUB editor, **Banks** automatically selects SHRUB and displays the detected version. Live checks again when it connects. The shared FM-1_901 identity alone cannot confirm SHRUB. If another tab is selected, choose **SHRUB** to retry the check when opening Live or starting a transfer.

The editor supports 2.75 and 2.91. Later numeric 2.x releases work automatically when they report protocol 8, 128 writable slots and the same 517-parameter layout as 2.91. The app accepts older identification replies without a unit ID and ignores extra fields appended after the complete unit ID introduced in 2.93. If the ID is incomplete, the protocol changes or the layout is incompatible, the app stops before sending edits. New controls may require an editor update.

**Detected** appears in **Synth parameters** and **Live control** when a SHRUB preset contains additional fields. The editor shows the field ID and a label when known. A preset can omit parameters set to their default values. An empty INIT patch may have no additional fields.

Drag a slider in **Detected** or tap **−** and **+** to move one step at a time. Recognized fields have their full range even if a bank contains only one example. LFO shape parameters and Chaos rate use codes from 0 to 65,535. Matrix curves run from −127 to +127. AUX offers all valid source choices. The list above a numeric slider provides shortcuts to values already in the bank. Standalone presets also support recognized ranges.

Some records need several controls. In **Detected**, choose the group at the top if more than one is present. The same controls work in a draft and in Live.

- **FX · 1–7** lets you select a slot and assign an effect or EMPTY. Choosing a module already in the rack swaps the two positions. AUX INPUT and MERGE depend on the bus configuration and stay in place.
- **Harmonics** shows the 24 levels for the selected oscillator. Use the arrows to select a harmonic, then adjust its level and phase independently.
- **LFO · Shape** appears when the preset already contains a drawing. In Live or a bank copy, select a point with the arrows and adjust Y, the X position between its neighbours and the curve leading to the next point. The first and last X positions are fixed. The preview connects points with straight lines and the instrument applies the curve. Basic shape controls and SKEW are locked for that LFO to preserve the drawing.

  Choose **Add point** to insert and select a point halfway between the selected point and the next one. The new segment starts straight, so inserting a point can change a curved section. **Remove point** deletes the selected interior point. **Restore shape** returns the whole drawing to its state at the start of editing.

  A drawing can have 2 to 33 points. Each added point needs five free bytes in the preset. To add a point at the end, select the point just before the last one. An empty INIT patch has no drawing to edit.

For unknown fields the editor only offers values from the original bank and the starting sound. These sliders skip gaps between observed codes. Unsupported structures, ambiguous encodings and unknown fields without alternatives stay read-only. See the [SHRUB Operation Guide](https://shrub.audio/guide/) for LFO drawing and modulation details.

In **Live control → Detected**, the editor reads the connected FM-1’s preset bank the first time a sound has potentially editable scalar fields. It reuses that list during the session, even when you load a sound from a file. Choose a value to change the working sound immediately. The editor reads the field or complete group back to confirm the change. **Revert** restores the value from when you opened or loaded that sound. A value labelled **Live** comes from the starting sound. The stored presets stay unchanged. If the bank cannot be read, fields requiring that scan remain read-only.

**Export to file → Read from FM-1** creates a local backup. **Send to FM-1** first saves another backup, writes changes, then reads them back for verification. Keep USB connected and close other MIDI editors during transfer.

A single preset replaces one destination, adding required user wavetables if they fit and their names do not conflict. A full restore includes all 128 positions, including factory or empty slots, and replaces the user wavetable banks. An included MIDI map or drum bank also replaces the corresponding device data. A slot can hold up to 1,536 bytes including sequence and drum data. See the [SHRUB Operation Guide](https://shrub.audio/guide/) and [publisher’s editor](https://shrub.audio/editor/) for additional formats and live auditioning.

### Live control over USB MIDI

On Android, connect the instrument, open **Banks**, select its port and choose **Read instrument**. Select **SHRUB** manually if needed. Open **Live control** with the sound you want to play already selected. Close other MIDI editors first. You can use this mode without a bank file or a firmware download.

- **Jr-106 0.7** on SMK-37 Pro uses the built-in JUNO editor. Select Jr-106 manually and turn off recording. Live reads track 1 and verifies each change. Loading a patch keeps the current sequence, arpeggiator, routing and global settings.
- **JPT-8 Live v1.8-L1** on SMK-37 Pro or Elite edits the part selected on the keyboard. Close WRITE and COMPARE first. Load a single patch from the library to audition its sound on that part. Select performances on the keyboard before opening Live. The original JPT-8 1.8 supports bank transfers only. The Live build is experimental and has only been tested in simulation. Export the USER bank and make a full backup before switching. From stock V016, install the matching JPT-8 Live package from Awesome FM-1 through **Tasks**.
- **[InfeKt-FM1 1.32.2](https://j0kerpack.github.io/InfeKt-FM1/app.html)** opens the selected part’s edit buffer. Adjust the synth, modulation and effects while playing. Available controls follow the extensions reported by the instrument.
- **[SHRUB](https://shrub.audio/editor/)** reads the working patch and sends individual synth parameters. Category belongs to the saved preset and stays in the file editor.
- **[SUPER16 1.0.2](https://danzaimusic.com/firmware/super16/midi-mapper/)** supports four mixer levels, tempo and seven relative knobs. The knobs act on the page displayed on the FM-1. Enable JAM on the FM-1 before connecting to access part selection, part volume, loop length and loop selection. A dash means the current value is unknown. Moving a slider sends its absolute MIDI value. Sample ADSR and GAIN remain in the bank editor.

For InfeKt, SHRUB, JPT-8 Live and Jr-106, choose **Load** in Live. Search **My copies** by bank, sound name or program number. Select one sound and confirm. Loading replaces the current edit buffer, so save any changes you want to keep first. Stored slots and library files stay unchanged. After the instrument responds, the controls show the values read back from the instrument. Loading the same sound again discards edits made since the last load.

InfeKt loads the selected program and its extension into the current part. SHRUB loads synthesis parameters from either a preset or a filled bank slot. Sequences, drum patterns and wavetable banks remain untouched. If a custom wavetable is missing or differs, Live stops before replacing the sound. Use the regular preset transfer separately if you want to install the table. SUPER16 has no single-sound Live loader.

For InfeKt, SHRUB, JPT-8 Live or Jr-106, tap **Save to library**, enter the sound name and confirm. Flasher sends pending edits, reads the current sound back over USB and adds a new entry to **My copies**. Keep the instrument connected until the confirmation appears. You can continue playing and save another variation under the same name. Each copy is independent.

- JPT-8 Live saves the selected part as a single .jpt8 patch with a name up to 14 characters. Jr-106 saves the sound and its first 16 steps in a JUNO JSON patch with a name up to 12 characters. Use WRITE on the keyboard to store changes in its user memory. A panel change can end the current session. Reconnect to read the new values.
- InfeKt saves a single program in a `.syx` file. Choose A001–A128 for its position in the file. Choose the destination bank later if you send it to the instrument.
- SHRUB saves a `.shrub` preset with the sound category, synthesis parameters and any referenced user wavetables. Use a bank backup for patterns and drum data.
- SUPER16 provides live controls without a readable sample edit buffer. Use **Export to file → Read from FM-1** to back up the sample bank. This does not capture mixer or JAM settings.

Saving a copy leaves hardware slots unchanged. **Disconnect** ends the session and leaves applied changes in place. Use SAVE on the FM-1 to store a preset on the instrument. Reopen live control to refresh values after editing on the instrument, changing sounds or switching JAM mode. Moving the app to the background ends the session.

### Send banks without reinstalling firmware

On Android, download the matching package once to cache its factory sounds. Connect the FM-1 running **InfeKt-FM1 1.32.2** or **SUPER16 1.0.2**, open **Banks → Read instrument → Send factory sounds**, select the banks and confirm. This also works offline. If the device is already identified, use **Send factory sounds** directly. Finish or remove any pending firmware job for that device first.

The app checks the full running version before writing. It leaves the firmware in place. InfeKt lets you replace A, B or both. SUPER16 replaces all 200 sounds together. BANG BANG uses a sample slot and shares its firmware ID with unrelated builds, so vocal transfer remains part of its verified installation. STREETS 1.0 bundles its tapes and sounds with the firmware. Its CRATE sampler records temporary USB audio.

### Load a custom bank on Android

Import the file in **Banks**, connect the matching instrument and choose **Read instrument**. Select **Send to FM-1** on the saved copy. This works without a downloaded firmware package. Review the slot numbers and names before choosing **Send selected**. Keep the USB cable connected through verification.

- **InfeKt-FM1 1.32.2** accepts single-patch dumps and bank files from [the patch manager](https://j0kerpack.github.io/InfeKt-FM1/app.html) as raw SysEx (`.syx`) or single-track MIDI type 0 (`.mid`) with SysEx events. For a multi-bank backup, select one source bank at a time. Choose destination A–F. Each patch keeps its slot number. Slots missing from the file stay untouched. DX7 banks and MIDI songs are incompatible.
- **SUPER16 1.0.2** accepts a nonempty `.s16bank` backup from FM-1 Flasher or one created with **Back up the bank as a file** in [SUPER16 Companion](https://danzaimusic.com/firmware/super16/companion/). All 200 slots are replaced, including empty slots in the file. Back up the current bank before sending. Song files are separate.

## Library and sources

**Library** combines search, favorites and local downloads. **Only downloaded** and **Favorites** are filters, not separate Android navigation tabs. **Filters & sort** shows **Device model** first, followed by **Filter by source** when catalog sources are available. **Category** and **Sort by** appear below. When the downloaded filter is active, the package-update action is available.

A package appears once even when several sources list it. The library groups identical SHA-256 hashes for the same full product ID. Different builds and versions with different bytes remain separate. The first source matching all active filters supplies the row. The count compares matching packages with all distinct packages in this view. A source's own entry count still includes its individual offers.

Tap a row to open the full firmware screen. The square poster uses approved artwork when available. Otherwise the app draws a local pattern from the package hash and shows the model. The title, author, description when supplied and package actions follow the poster. Back returns to the same search and list position. Open the **Package offers** dropdown to select the exact source for a download or a favorite. A star or saved label beside an alternative belongs to that offer. Changing priority preserves these choices. A blocked download never silently switches to another source.

Open **Technical details** to compare the saved package with the catalog version. Different builds have separate cards with the version, product ID, flash chip compatibility and selectable SHA-256. Catalog license information appears below, including attribution and terms when supplied by the source. Selecting a saved package returns to Devices; it does not write firmware. Ordinary removal has **Undo** during the current app session for a valid package. A package referenced by a queued or running job cannot be deleted or replaced: remove its pending task first. Favorites survive package removal.

Treat all firmware sources, including built-in catalogs, as **untrusted third-party content**. Inclusion is not an endorsement or a guarantee of safety. Hash checks verify file integrity, not publisher identity or firmware quality. Unsafe or incompatible firmware can cause data loss or leave the instrument unable to boot. Check the author and hardware compatibility before installing, and read the [third-party firmware risk notice](firmware-safety.md).

Open **Settings → Firmware sources**:

- Only Awesome FM-1 is enabled by default. It combines reviewed projects with packages from The Firmware Hub, Mutant Cloud and third-party sources. Enable Awesome M-VAVE separately for official OPEN and factory packages.
- Use **Move up** and **Move down** to set priority, including while offline. Restoring defaults resets this order. Open **Details** to see a source’s address, download hosts, check schedule and color.
- **Awesome Mutant** loads package metadata from Awesome FM-1. **[Mutant Cloud](https://mutant.cloud/)** is optional. Its [catalog](https://mutant.cloud/catalog.json) loads directly from the service, with a default interval of 24 hours. The source settings show how many entries the app excluded by product or package size. GitHub releases matching the listed repository can be downloaded directly. Other hosts need an explicit package scope. Review the publisher before adding a scope.
- Awesome Unstable contains unverified firmware. It starts disabled, along with M-VAVE Open and The Firmware Hub.
- A custom source can use a supported HTTPS catalog, GitHub releases repository or direct FWSC URL, with a name, a 1–168 hour interval and the applicable package/artwork URL scopes. **Save** records the configuration; **Check now** is a separate action. Newly configured sources start disabled.
- Scheduled refreshes follow the source interval, including after failed attempts. Release builds default to 8 hours and debug builds to 1 hour; each source keeps its configured interval. Manual checks in experimental mode can bypass the interval for sources other than The Firmware Hub, while server retry delays still apply. The Firmware Hub always keeps a 24-hour minimum. The source screen shows errors and the next allowed check.
- Disabled sources make no automatic requests. An explicit Check now may check a disabled source. A failed source retains its cached snapshot; other sources can still update.
- Removing a custom subscription preserves packages, favorites, provenance and known withdrawals. Restoring defaults restores the built-in source configuration without removing custom subscriptions.
- Optional background catalog checking starts off. It checks enabled catalogs when network conditions allow; some providers fetch firmware bytes for identification, but saving offline packages and installing firmware require explicit actions.

Offline mode suppresses catalog, package and artwork network requests and pauses background checking. Saved packages can be flashed without a network request. Offline use cannot discover a withdrawal that has not yet reached the local catalog. Catalog declarations and hashes do not by themselves establish publisher authenticity.

In **Settings → Firmware sources → Details → Source color**, choose one of eight colors or Automatic for each source. The dot beside the source name marks its firmware in the library, downloaded packages and package details. Colors are stored on this device and can be changed offline.

## Catalog providers and authentication

Android has adapters behind the shared `CatalogProvider` interface:

| Provider | Behavior |
| --- | --- |
| `thefirmwarehub` | Built-in Firmware Hub JSON catalog and its existing package policy |
| `awesome-fm1` | Built-in Awesome FM-1 JSON catalog and approved URL scopes |
| `repo-url` | GitHub.com repository URL, published releases/prereleases and `.fwsc` assets; drafts are excluded |
| `pkg-url` | A direct HTTPS `.fwsc` URL, identified and hashed from the actual package |

The `catalog-json` adapter preserves existing custom JSON subscriptions. Adding providers does not discard old source IDs, favorites, local packages or history. Save a manual source, use **Check now**, and enable it to make its offers available. Checks are bounded; a failed/incomplete import preserves the previous snapshot. GitHub pagination and asset responses respect retry delays. Large repositories may need authentication to fit GitHub rate limits.

For repository assets, GitHub SHA-256 digests are used when available; the app reads a package prefix for its product identity. Older assets without a digest require fetching and validating the package to compute its hash. A direct package check also fetches and validates the package. These checks may transfer binary bytes without marking a package as downloaded for offline use. Choose **Download** to save a catalog package, or **Tools → Import FWSC file…** to save a file you already have.

Manual providers do not infer supported flash chips from filenames. After checking a source, open **Edit → Package compatibility**, confirm the publisher information for each SHA-256, return and save. The declaration updates metadata for matching bytes, including a matching local copy; it does not apply to another binary at the same URL or another release. Unknown compatibility blocks normal installation; forcing requires a separate warning and risk confirmation. An unknown declaration does not contradict known metadata; contradictory explicit identities/chip declarations still block use.

The source form offers None, HTTP Basic, Bearer, API key in a chosen safe header, and OAuth 2.0. Basic takes username/password; Bearer takes the token without the `Bearer` prefix. API key sends the entered header value literally (including an explicit prefix if using `Authorization`). Passwords, tokens and client secrets are encrypted with Android Keystore, separate from SQLite source metadata, and are not logged. Empty secret fields keep a saved secret only for unchanged source/provider/authentication identity; a different URL cannot inherit it. Source deletion and restoring built-in defaults remove the relevant saved secrets.

Register the redirect below with your provider before authorizing. When upgrading an older installation, verify its registered redirect and restart any pending sign-in.

OAuth supports browser Authorization Code with **PKCE S256** and service **Client Credentials**. Configure your issuer, client ID, scope, token endpoint and, for browser sign-in, authorization endpoint. Register `pl.ekim.fm1-flasher://oauth/callback` with the issuer. Client Credentials needs a client secret; a public PKCE client does not. Select `client_secret_basic` or `client_secret_post` as required by the issuer. Save, then choose **Authorize OAuth 2.0** on the source card. Tokens are refreshed when expired if the server supplies a refresh token; Client Credentials can obtain another token. Browser state is one-use, source/revision-bound and expires after ten minutes. No universal OAuth client ID or secret is bundled.

Authenticated requests are limited to the configured source origin (GitHub API origin for `repo-url`). Authorization is stripped on cross-origin redirects, including CDNs; token POST redirects are refused. HTTPS and existing public-address/URL-scope restrictions remain. Source intervals can be set from 1 to 168 hours. Release builds default to 8 hours and debug builds to 1 hour. In experimental mode, a manual check can bypass the interval for non-Hub sources; server retry delays still apply and The Firmware Hub keeps a 24-hour minimum. Explicitly replacing credentials or completing authorization permits a new check so a previous authentication failure does not force a wait for the configured interval.

<a id="multiple-fm1-devices-on-a-hub"></a>

## Multiple instruments on a hub

A device card has a local record, name/color, observed firmware identity, memory selection and current attachment. **USB addresses are not physical hub socket numbers.** Model/version, VID/PID and JEDEC chip type do not uniquely identify an instrument. Observed USB serials stay local.

Only one job changes modes at a time. After a planned restart, Android tracks USB/MIDI events, excludes unchanged neighbors and requires a single eligible return. All other observed attachments must remain continuous. With several instruments, use the **inline pairing action in Tasks** only for the instrument being updated. There is no override to guess among multiple candidates. Do not swap indistinguishable devices during a transition.

Automatic multi-device pairing is disabled. The older conservative automatic path is available only when there are no MIDI siblings and Android reports one eligible MIDI endpoint and one USB device. An observed serial never independently authorizes automatic matching. System USB permission may be required again after disconnect/re-enumeration.

A lost neighbor, hub reset, changed attachment generation, contradictory serial or ambiguous port arrangement stops further writing. Android selects a unique SMK Private pair for update traffic and rejects ambiguous MIDI endpoints. A confirmed result includes the checks for the selected firmware transition.

Saved names and model labels survive restart. A process restart or an untrusted disconnect invalidates the live binding. Pair only devices with matching models. Read and physically identify the instrument again, remove affected pending jobs, then use **Saved instruments → Assign this saved name**. Pairing resets the old memory-type selection; choose it again before rebuilding the plan.

## MIDI Hub (experimental, Android 14+)

Enable experimental tools and open **Devices → MIDI Hub → Outputs**. The phone generates a shared 24 PPQN MIDI clock at 40–240 BPM. Prepare the sequences on your FM-1 instruments and set JIANT **GLO → GLOBAL → CLOCK → USB +BT**.

1. For three wired FM-1s, connect a powered USB OTG hub to the phone and select one port per instrument. Use the USB and MIDI identifiers to distinguish identical names. For Bluetooth LE MIDI, tap **Scan BLE** and allow Nearby devices. USB works if you decline. A new scan replaces the previous Bluetooth list.
2. Select one to three instruments in any combination. With mixed connections, confirm that each output reaches a different instrument. Selecting one FM-1 over both USB and Bluetooth can double its tempo.
3. Return to **MIDI Hub** and open each instrument to set its name, color and mode. Enable **Clock** and **Start/Stop** for normal synchronized playback. Turn off **Start/Stop** for clock only or disable **Clock** for channel controls only. Bluetooth labels apply to the current discovery results.
4. Use **Connect** for silent setup or **Start** to open all selected outputs and play. Approve USB access for each device. Change tempo with − and +. Keep the app visible. **Stop** closes the session. Leaving the Hub, backgrounding the app or detecting a lost output also stops the group. Recheck the selection before restarting. Disconnect before using the USB panel, monitor or updater.

Open a connected instrument to adjust **CH 1–16**, choose two different CC numbers and use the X/Y pad. **Full-screen X/Y** works in portrait and landscape. **Back** returns to the controls and **Stop** remains accessible during playback. Clock and transport are independent of CH. On JIANT channels 1–6 address tracks 1–6, with tracks 5 and 6 available in six-track mode. An armed track can record the 250 ms test note.

**Program Change** uses 0–127. Only **Send** transmits the selected value. CH 16 stays available with a warning. On JIANT, PC 0–3 can select section A–D and PC 16–23 can load project 1–8 while stopped. Save work before testing. The sending indicator and timing statistics describe the phone's output. Actual synchronization depends on the instruments and transport. See [verification](verification.md#experimental-midi-hub).

<span id="panel-dotykowy-usb"></span>

## USB touch panel

On Android 14 or later, enable **Experimental features** in Settings. Open **Devices → Touch panel** on the connected instrument card. If the model is unknown, select the physical model. Check the USB path before selecting the two MIDI directions. **To instrument** sends from the phone and **From instrument** receives the screen and MIDI. On a hub, names alone may be ambiguous. A flasher port named Private may not carry the display. For the [X/Y controller](#xy-midi-controller), use its shortcut instead of **Connect**. For other modes select the protocol, press **Connect** and allow USB access. Auto tries v2 and then v1 for three seconds each. If you rotate the phone during a USB permission request, reconnect.

| Instrument and firmware | Selection | Evidence |
| --- | --- | --- |
| FM‑1 Big Screen v1 with Remote Panel | FM‑1 Remote Panel for buttons, keys, encoders and MASTER | Synthetic test |
| FM‑1 screen-only v1 or FOMA v2 | Auto, Big Screen v1 or Big Screen v2 | Synthetic test, no panel input in these modes |
| FM‑1 fm1-base, SMK‑37 Pro or Elite FRASIL 3.4.1 and 3.5 | fm1-base / FRASIL with mirror enabled | Source and replay tests. SMK supports a subset of controls |
| FM‑1 V016, SMK‑37 Pro or Elite V016 or OPEN V01 | MIDI only with your own confirmed bindings | Requires a custom MIDI profile |

A physical FM-1 running FOMAJAM 0.1.12 streamed a static LCD image over Big Screen v2 to an Android emulator. AURA-1 0.0.3 gave no display response. See [hardware and emulator results](verification.md#usb-panel). A firmware version alone never enables remote buttons. Only confirm a remote profile that matches the installed firmware. Actions such as SAVE may change instrument data.

**Display only** means the LCD is available. Enlarge it, pinch to zoom, drag and use Fit to return. The image does not send controls. A sent message does not confirm that the instrument acted on it. With remote input enabled, hold GLO while dragging SELECT vertically or use −/+ for a single step. **Release** ends active contacts. Disconnect before switching instruments. After unplugging, select the new attachment and both ports again. A cable removal can prevent a final Note Off from reaching the instrument.

For **MIDI only**, select **MIDI profiles**, enter a profile name and firmware variant, then choose a control. Set the channel and message manually or select **MIDI Learn**, play a note or move a controller, and apply the proposal. Set velocity or range as appropriate. Relative CC uses two’s complement. Readback is optional and does not send messages back. **Save and use** activates the mapping locally. Choose a saved profile explicitly after reconnecting. If the display times out, check both ports, retry with the known protocol or switch to MIDI only. No account, update or network connection is required for the panel.

### X/Y MIDI controller

The FM-1 controller uses standard MIDI Control Change messages. No display protocol or saved panel profile is required.

1. Enable **Experimental features** in Settings. Connect your FM-1 and open **Devices → Touch panel**. Select FM-1 if the model is unknown.
2. Select both MIDI directions for the same instrument. Choose **X/Y · MIDI CC** and grant USB access. If already connected in **MIDI only**, tap **X/Y**.
3. Open **Settings**. Select your firmware and engine from the menu at the top right. This changes the parameter names and ranges on the phone. It keeps both CC numbers and leaves the instrument’s firmware and engine unchanged.
4. Set one receive channel (1–16) for both axes. Choose two different parameters by name or enter CC numbers from 0 to 119. **OK** saves the map, channel and numbers on this phone. **Cancel** discards your edits.

[![Landscape settings with channel 1, X set to Cutoff and Y to Resonance on Open 303](../assets/xy/settings.png)](../assets/xy/settings.png)

| Map | Suggested starting point |
| --- | --- |
| Open · 303 (default) | On channel 1, try X Cutoff (CC74) and Y Resonance (CC71) on a 303 track. |
| Open · FM, PSG, Pluck, 808 / Sampler | Match the track input channel. CC74 is Noise on PSG and Brightness on Pluck. |
| V15 · FX | Match **Effect Ch** on the instrument. Try Filter Cutoff (CC2) and Filter Q (CC3). |
| V16 · FX | Match **Effect Ch**. Use Filter Cutoff (CC72) and Filter Q (CC73). CC74 switches reverb on or off. |
| V15 · Note or V16 · Note | Use the note channel for modulation and sustain. V16 also offers volume and expression. |
| MIDI CC · 0–127 | Enter your own CC numbers and use the full value range on both axes. |

For the factory FX maps, the pad scales values to the selected control. For example, cutoff runs from 0 to 107 and Q from 0 to 10. See the [factory FX chart](https://www.boog.ie/guides/fm-1/effects) and [Open V14+ MIDI map](https://midi.guide/d/m-vave/fm1-community/).

[![Touch position on the X/Y grid with live channel and CC values](../assets/xy/controller.png)](../assets/xy/controller.png)

Touch sends both values. Drag right to increase X and up to increase Y. Only changed values are sent during the drag. Lifting your finger holds the last position. The readouts show outgoing values, without feedback from the FM-1.

If you hear no change, check the selected output port, the channel, the active engine and whether the effect is enabled. Recheck both assignments after switching maps. **Back** returns to the MIDI panel. Select **Disconnect** before moving to another instrument.

## Instrument colors

In **Devices → Details → Instrument color**, choose one of six named colors. The selection saves immediately; you can also change a disconnected saved instrument. Names and a selection mark make the picker usable without relying on color alone.

The accent appears beside the instrument name in connected/saved device lists, queued tasks and history, and on its flashing progress bar. Error and warning colors retain their usual meaning. Color editing is disabled while the app is busy or the device has a queued/running task.

Choosing a color remembers the device even if its name is still the default. It survives app restarts and explicit pairing with the returning instrument. Colors are visual labels, not hardware identities; they do not enable automatic matching. Each task keeps the color from when it was queued, so changing a device later does not recolor its history.

## Tasks, stopping and failures

Jobs freeze the target record/attachment, expected identity, memory selection, package key and hash. All plan packages are checked before the first write; each job is checked again before its transfer. Changing the UI's selected package cannot redirect an active job.

- **Stop after this instrument** finishes the current write and return verification. Remaining jobs stay queued. There is no button that abruptly cancels a live firmware write.
- A failed job stops the run. Inspect the instrument and the task's details before a new attempt; the app does not silently move its package to another device.
- Progress and results remain in Tasks. Details show the full package hash and recorded stage times. Persistent stage history is bounded to 64 entries per job.
- After process interruption, an active job becomes **unconfirmed**. No transfer resumes automatically from a saved percentage. Pending jobs remain visible but their old live bindings must be rebuilt.
- If the plan no longer matches current connections/packages, remove affected tasks, read the instruments and add fresh tasks. A rejected USB request does not authorize writing.

The Android foreground service and time-limited wake lock support an active transfer while the screen is off or another app is foregrounded. They cannot guarantee USB power or prevent every system/process interruption. Return to the app when an inline pairing or system grant is needed.

## Full-flash backups

A downloaded firmware package is an installation file. A recovery backup is a copy read from the instrument's flash memory. Normal MIDI firmware installation does not automatically create this backup.

For a USB ROM backup, enable **Settings → Experimental features**, open **Devices → Instrument tools → Back up** and connect one instrument in USB ROM/download mode or choose its MIDI port.

The tool reads the entire **1 MiB flash memory twice** and saves a backup only if both reads match. It stores the image (`full-flash-before.bin`), a checksum and device metadata locally. Use **Devices → MIDI and backups** to export a ZIP archive through Android's file picker; the archive includes the full image, metadata and any recorded recovery result.

**Import backup** accepts current and older Android ZIPs, Linux BIN and JSON files selected together, and raw 1 MiB BIN files for inspection. Select just the original Linux JSON to repair an earlier import with missing JEDEC. The SHA-256 must match. A new record retains the corrected metadata and the original stays intact. [Review the restore rules](#experimental-flash-inspection-and-writing) before writing.

The backup and recovery logic has unit tests with simulated flash memory. One [FM-1 restore](verification.md#rom-and-backups) was tested. A saved backup cannot guarantee recovery on another board or after a failure.

## Settings and experimental tools

Settings contains language/theme, offline mode, sources, About and privacy. **Experimental features** is off by default. Enabling it exposes MIDI Logger and the recovery tools; it cannot be changed during a busy operation. Regular Android installation uses Devices and Tasks.

The receive-only MIDI logger has bounded buffers and selected inputs. It stops automatically when connecting/flashing; simultaneous logging and flashing are not promised.

ROM tools read JEDEC automatically. The shared B36014 ID alone cannot distinguish the two board families. Check the evidence in the preview. Limited V15 application recovery remains separate and never starts automatically.

## Full-screen settings

**Settings** is a full screen with Interface, Firmware library, Experimental features and Application cards. Language and theme choices expand within the page. Sources, source editing, per-package compatibility and privacy open as full pages. The header and system Back return one level; the original Library/Devices/Tasks tab and non-secret source drafts survive activity recreation. Password/token inputs are intentionally not saved in activity state. JEDEC appears in instrument details.

## Diagnostics and storage cleanup

The app always records a bounded local operation log (daily files, seven days by default; up to 256 KiB per day and 10 MiB total). It survives app restarts and includes timestamps, actions, USB/MIDI port changes, firmware-transfer stages and caught errors. Raw MIDI traffic and firmware bytes are not recorded. Open **Settings → Experimental features** to access **Export operation log** (JSON Lines, `.jsonl`) and **Clear operation log**. Export uses the system file picker; no log is uploaded automatically. Clearing requires one confirmation and does not delete copies you already exported. New events continue to be logged. The separate MIDI Logger remains a live raw-MIDI diagnostic tool.

In **Settings → Clear downloaded firmware**, confirm once to remove active download records and unreferenced package files. Archived and pinned revisions remain available in Firmware archive. The selected package and single-package Undo are cleared. Favorites, catalog sources, device names, task history and recovery backups remain. Remove queued tasks first; cleanup is blocked during work and while any queued/running job owns a package. For offline use, download any required files that are absent from the archive again.

**Devices → Instrument tools** shows the board evidence, bootloader, firmware and sector map after a ROM read. USB changes invalidate the current plan. Device names, colors and queued targets remain available.

## Building and testing

Use JDK 17, Android SDK platform 36 and Build Tools 35.0.0. The project pins Gradle through its wrapper, AGP 8.13.2, Kotlin 2.2.21 and Compose 1.9.3. Configure the SDK through the local environment or Android tooling.

```sh
python3 tools/sync-resources.py --check
./gradlew :shared:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

APK: `app/build/outputs/apk/debug/app-debug.apk`. Test APK: `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`. Local distribution copies in `dist/` are ignored by Git.

Android XML under `app/src/main/res/values*` is authoritative for UI translations. Run `python3 tools/sync-resources.py` after changing it. Android uses `about/app*.md` for About. The iPhone screen uses the localized `ios_about` string. Android bundles the Markdown files with license/third-party documents through `:app:bundleProjectDocs`. The root README is not the in-app About document.

See [implementation and reproducible test commands](../MIGRATION.md), [acceptance checklist](../tests/android14-acceptance.txt) and [website build instructions](../website/pages.md). The [publication guide](../website/workflows.md) covers signing, upload to internal testing and promotion.

## iOS development

For iPhone (iOS 15+), check the [GitHub release](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/v0.31.0) for the unsigned IPA. Sign it locally before installation. See the [installation guide](ios/iphone.md). Keep the app in the foreground during FM-1 updates. You can import FWSC files, use saved packages offline and receive DX7 banks over MIDI. Writing DX7 banks to the instrument, USB ROM recovery and authenticated sources require Android.

## Privacy and attribution

No application account or advertising; optional Firebase builds provide default-on statistics with a Settings opt-out (see [analytics setup](../docs/ANALYTICS.md)); optional source authentication uses the account or service credentials you configure. The library, names, observed serials, memory selections and task history are local. External catalog/artwork/download servers receive connection metadata; instrument identities are not attached to those requests. See the [privacy policy](../PRIVACY_POLICY.md).

App code: [MIT](../LICENSE.md). Original metadata from [Awesome FM-1](https://github.com/ekim-pl/awesome-fm1) and [The Firmware Hub](https://thefirmwarehub.com) firmware list are available under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Firmware retains its own licenses. See the [acknowledgements](../about/README.md#acknowledgements). Dependency licenses and attribution are in [third_party](../third_party/README.md). Contact: [ekim.pl@gmail.com](mailto:ekim.pl@gmail.com).


## Forced installation when compatibility is unknown

The memory selector uses descriptions: **Older memory** supports older firmware; **Newer memory** needs firmware with explicit support for the newer chip. **Unknown** means the instrument memory has not been identified. Firmware version alone does not identify the memory.

If the instrument memory is unknown and a package requires older memory, use the USB ROM preview on Android to check it first. When a MIDI override is available for unknown compatibility, **Force installation (unknown compatibility)** opens a separate review. Review the instrument, package version and SHA-256, read the additional warning and tick the risk acknowledgement before confirming. On Android this adds a visibly marked task; review the plan in **Tasks** and explicitly start installation. The approval is saved only with that task, never as a global setting. On iOS the usual installation confirmation follows the additional warning.

Wrong firmware can leave the instrument unable to boot and require hardware recovery. Check with the firmware author and back up data first. Explicit incompatibility (older-only firmware on known newer memory), unsupported packages, withdrawn/conflicting packages, hash/product validation and device/reconnection checks cannot be bypassed. Removing the task requires a new approval for another forced attempt.

License links in About open a full-screen **License** page. The header and system Back return to About; the license text is bundled for offline reading.

## Screenshots

The store images below show Android 0.10.0. For the current controller, see [X/Y setup and screenshots](#xy-midi-controller).

[![Library — search, source colors and firmware cards](../fastlane/metadata/android/en-US/images/phoneScreenshots/01.png)](../fastlane/metadata/android/en-US/images/phoneScreenshots/01.png)

[![Devices — no instrument connected](../fastlane/metadata/android/en-US/images/phoneScreenshots/02.png)](../fastlane/metadata/android/en-US/images/phoneScreenshots/02.png)

[![Tasks — an empty installation plan](../fastlane/metadata/android/en-US/images/phoneScreenshots/03.png)](../fastlane/metadata/android/en-US/images/phoneScreenshots/03.png)


Completed task history is kept for 30 days by default; Settings lets you change retention or clear completed history. Queued/running jobs, backups and unresolved-session evidence are protected. Diagnostic log retention can be set to one hour, one day, or 7, 14 or 30 days. Expired logs are removed when logs are written or accessed; an unused app cleans up on its next activity. Manual log clearing removes retained daily files, not exported copies.

## Experimental flash inspection and writing

Enable **Settings → Experimental features** and open **Devices → Instrument tools**. Keep the phone powered and connect a single test instrument with a data cable. Allow USB access when prompted. Hardware coverage is [limited to specific FM-1 checks](verification.md#rom-and-backups).

1. Choose its MIDI port, checking the port even for an unrecognized name, or connect it directly in ROM mode. The MIDI route waits for the selected device to leave and one new download endpoint to stabilize. Disconnect other instruments if the selection is ambiguous.
2. Select **Install firmware** and a phone file or library entry. The app copies local firmware to its private library. ROM can use a valid flash image without a catalog, an OTA payload or a functioning installed application. A catalog conflict is shown for review. Known withdrawals remain blocked. The MIDI task queue still requires the OTA checks, including the correct SMK model.
3. Review the board, firmware, SHA-256, affected ranges, resource warnings and backup location. An uncertain board requires manual selection and repeating the file choice. FM-1 and MiniFM share a ROM family, as do SMK Pro and Elite. A model change affects subsequent MIDI updates. Layout changes or skipped resources may affect presets and sound. Ordinary ROM firmware installation keeps the bootloader.
4. The app reads the entire flash twice, saves a private full backup and verifies it from disk. Insufficient space or a mismatch stops the operation. Export a ZIP or Linux BIN + JSON for safekeeping before deleting app data. Export is optional. Identical images finish without erasing.
5. Press **Write reviewed plan** once. The app rechecks the connection, source and baseline, verifies each changed sector with at most one retry on mismatch, then reads the entire image. Keep USB and power connected. Memory verification and return after restart are reported separately. A new MIDI port alone cannot prove identity or correct sound. Check the instrument and its controls.

**Restore backup** includes the saved bootloader by default. Select **Keep current bootloader** to exclude it. Matching UIDs allow factory bytes to be restored. Different UIDs retain the live calibration and key/MAC. If either UID is missing, every protected range must already match or be blank on the instrument for the app to restore factory bytes. Check factory changes carefully, particularly on SMK. User-data archives have stricter matching rules and never replace the bootloader. OPEN uses the separate MIDI archive described below.

**Bootloader** accepts the board-specific m-bootloader 3.1, a validated custom .boot file or the boot area of a compatible FWSC with a valid bootloader. A failed boot write may require hardware repair. Existing 2.4 and 3.0 installations can be retained. Limited **Recovery V15** only repairs its designated application range and rejects V016.

## Experimental SMK-37 Pro and Elite

### Select and install firmware

Use the regular Devices and Tasks screens for MIDI installation. Enable **Experimental features** for the USB ROM tools described below.

1. Use Android 14+ and install FM-1 Flasher 0.12.0 or a newer build with SMK-37 support. Check [GitHub releases](https://github.com/ekim-pl/android-fm1-flasher/releases) for APKs or build from source using the [commands above](#building-and-testing). The earlier PR preview uses the separate `pl.ekim.fm1_flasher.preview` application ID. Export any backups you need from that preview and import them into the regular app.
2. Connect one keyboard by USB and choose **Devices → Read instrument**. Check **Pro** or **Elite** on the case against the displayed model. A saved model remains visible offline. A loader that reports FM-1, Pro or a build tag does not establish a model by itself.
3. In **Library → Filters & sort → Device model**, choose the matching model. Download official **OPEN V01** for an instrument running V016, or official **V016** for one running OPEN V01. The Android file picker also supports importing the four pinned official packages. The filter works for saved packages and favorites.
4. Export the backups you need. Add the package to **Tasks**, review the selected model and file, then confirm the model and backup when starting. Grant USB permission if prompted.
5. After each planned restart, confirm the same returning keyboard in **Tasks**. Android requires the original serial to agree and a single eligible endpoint. A missing serial, ambiguous return or interrupted process leaves the operation stopped or unconfirmed.

With stock **V016**, you can also download **JPT-8 1.8** (Pro or Elite) or **Jr-106 0.7** (Pro) from Awesome FM-1 and install it through **Tasks**. Both are beta. The publisher reports that the Elite build is untested. Save a full backup first. The first start clears shared settings. To return to V016 from these synths use M-UPGRADE with the original package for your keyboard. [JPT-8](https://fabiolopesmusic.github.io/JPT-8/) · [Jr-106](https://github.com/fabiolopesmusic/Jr-106)

For OPEN, completion requires the corresponding family code (Pro 8, Elite 9), the expected build, a ready application and a verified bank status. An existing valid bank stays intact, including intentionally empty slots. Use the M-VAVE workbench to initialize uninitialized sample storage. For V016, the app verifies the returning firmware and writes and reads back the official USR resource. If that USR step fails, reconnect the same keyboard and retry official V016 recovery in the workbench. [M-VAVE workbench](https://open.m-vave.com/smk37-workbench)

For live editing on either model, refresh **Awesome FM-1** in **Library** and download **JPT-8 Live 1.8-L1** for your exact keyboard. Install it through **Tasks** from stock V016. Both [unofficial Live builds](https://github.com/ekim-pl/awesome-fm1/releases/tag/jpt8-live-v1.8-L1) have only been tested in simulation. Export your USER bank and make a full backup before switching.

### JPT-8 patches and performances

On Android, open **Banks → JPT-8**. Use **Export → JPT-8 · USB MIDI** to read the 64 USER slots into a local copy. Export it as a JSON bank compatible with the [publisher’s patch page](https://fabiolopesmusic.github.io/JPT-8/patches.html). The app checks for the JPT-8 editor protocol each time. If the keyboard still has another firmware’s data, review the first WRITE prompt on its panel before using the editor.

Import a bank, a single 160-byte `.jpt8` record or a SYSTEM-8 JUPITER-8 plug-out `.s8p` file. S8P conversion approximates the synth parameters with unity trim. Effects, velocity and automatic loudness matching are omitted. Use **Edit** to copy, rename, rearrange or extract a patch or performance. Sending a single record replaces the chosen slot. Sending a full bank replaces all 64 slots, including empty ones. The app saves a local copy before writing and checks each written slot by reading it back.

### Jr-106 patches and banks

On Android, connect the SMK-37 Pro with Jr-106 0.7, identify the keyboard and select **Banks → Jr-106**. Choose **Export → Jr-106 · USB MIDI → Read from Jr-106** to save the 32 user slots in **My copies**. The app checks the JUNO engine and parameter layout before each transfer. Factory groups A–D stay on the keyboard.

Use **New Jr-106 bank → Edit** to create an INIT patch, edit parameters, rename sounds or copy them from another Jr-106 file. Select a filled slot and **Save patch as JSON** to extract it. The app reads and writes JUNO bank and patch files in the [Felucca editor](https://github.com/fabiolopesmusic/Jr-106/blob/v0.7/web/editor.html) library v1 JSON format. It also imports current-track JSON from **Save to file**. A U slot holds a 12-character name, 111 parameters and the first note of each of the first 16 steps. Global settings stay on the device.

Stop playback before sending. **Send to Jr-106** replaces the selected slot for a single patch. A full restore clears any U slots missing from the file. The app saves the previous bank, skips identical slots and verifies each change by reading it back. The keyboard saves each change immediately. If interrupted, read the bank again and restore the saved copy if needed.

### Choose a backup and recovery path

| Task | Android procedure |
| --- | --- |
| Full 1 MiB image | Use **Read and back up ROM flash** after entering USB download mode. Use **Back up through MBOOT MIDI** if the current bootloader responds to the MBOOT handshake. Both compare two reads; MIDI also checks the device CRC32. |
| Restore a V016 backup | Choose a verified full image under **Restore backup**. Check the UID decision, factory changes and bootloader choice below the preview. |
| V016 settings and user data | In ROM tools, back up only user data and restore to the same keyboard with matching firmware. This covers the supported stock VM and USRFLASH partitions. |
| Install m-bootloader | Choose **Bootloader → m-bootloader 3.1**. The SMK board selects its dedicated image and retains the chip-key record. Review the boot area carefully. |
| OPEN workspace, voices and samples | In **MIDI and backups**, export the OPEN archive. It contains the current workspace, DX7 banks A–D and a separate audio sample bank. Load other saved projects one at a time to back them up. |
| Restore OPEN files | Select **Restore OPEN backup** on the matching OPEN model and build. Confirm replacing the workspace and banks. Save the verified workspace to a project slot to retain it after reboot. Older banks above the 446,464-byte write limit must be reduced in the workbench first. |

To use ROM tools, enable **Experimental features** and open **Devices → Instrument tools**. On a recognized SMK application connection Android checks the device identity, then sends the ROM-entry message through an unambiguous first MIDI port. If no ROM device appears, check the supported download-mode procedure for that instrument. JEDEC identifies the flash chip and remains separate from the instrument model and UID. [Upstream download-mode instructions](https://github.com/jvitkauskas/m-bootloader#install)

### Verification status

FM-1 regressions, all four SMK MIDI transitions, same-device V016 ROM backups and restoration, SMK m-bootloader installation and reversal, and the OPEN archive round trip were exercised in simulation.

On iOS, the catalog and package handling are available in the shared backend. SMK writes are blocked pending a reliable cross-mode identity from CoreMIDI. The macOS workflow builds the device IPA and runs simulator tests. Android provides USB ROM recovery. iPhone supports read-only MBOOT diagnostics and backup export.

## DX7 banks

Open **Banks** and select **DX7** on Android. Use **Import from file** for one SYX bank, a 16,384-byte DX7 packed BIN or an A–D ZIP. Search downloaded voices by name, assign banks to slots and save a named set. Use **My copies → Export ZIP** to keep an independent copy. **Restore factory voices** prepares the recovered KingParamount banks on the phone. Select the desired letters and start a separate backup and preview for a hardware transfer.

Experimental USB MIDI requires one FM-1 V016. Save edits on the instrument. Use Bank Export for each requested letter and keep a separate full backup for other settings. After preview approval, export the current bank again before each send. Select and save the actual destination on FM-1, report the letter and perform a fresh control export. Stop if echo is possible. Matching data cannot prove the selected letter. Reset restores the latest import. [DX7 guide and hardware acceptance](dx7-banks.md)
