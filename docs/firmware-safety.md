# Third-party firmware: risks and trust

Firmware offered through The Firmware Hub, Awesome FM-1, custom catalogs, GitHub releases or direct links is external content. Treat every package as **untrusted third-party firmware**, even when its source is included or enabled by default in FM-1 Flasher. Catalog inclusion is not a security review, endorsement or guarantee of compatibility.

## What can go wrong

Incorrect, incompatible, defective or malicious firmware can change or erase instrument settings and stored data, cause unexpected behavior or leave the instrument unable to boot. Recovery may require separate tools or hardware access and is not guaranteed by this app.

The app checks package integrity, product information and available compatibility declarations before installation. These checks cannot establish that the firmware is safe or that its publisher is authentic. A matching SHA-256 means the file matches the expected bytes; a source can publish a hash for unsafe firmware too.

## Before installing

- Check the original author's release notes, project history and known issues. Do not rely on a catalog listing alone.
- Confirm the physical model and the allowed firmware transition. For FM-1, also check the flash-memory variant. A version number or filename alone does not prove compatibility. Forcing unknown compatibility accepts additional risk; it does not make a package compatible.
- Back up important instrument data using tools supported by that firmware. Downloading an installation package is not a backup of your instrument, and a normal update does not create one automatically.
- Keep power and USB connections stable throughout the update.

Android ROM tools automatically save a verified full backup in private storage before writing. Export a copy for safekeeping. Full restore includes the bootloader unless you choose to keep it. Matching UIDs can replace factory data, including calibration. Different UIDs protect live factory ranges. When a UID is missing, the decision uses matching or empty live factory ranges. [Backup and recovery limitations](user-guide.md#full-flash-backups)

## Offline copies

A local copy remains third-party content. Offline mode cannot discover newly reported defects or firmware withdrawals. Previously known withdrawal and conflict checks still apply, but keeping a file locally does not certify its safety.

[User guide](user-guide.md) · [Project README](../README.md)

### Experimental ROM writes

Review the physical board, file hash, data replacements and skipped resources before confirming once. ROM checks board family, key, integrity and layout. Conflicting catalog declarations appear as warnings. Changing models within a family can change subsequent MIDI compatibility. A bootloader failure may require hardware repair. Each changed sector and the complete result are verified. MIDI return is a separate observation. Test sound and controls on the instrument.

### SMK-37 Pro and Elite

The Android preview accepts pinned official packages for the V016 ↔ OPEN V01 transitions. A filename, version, chip ID or shared loader reply cannot establish which keyboard returned. The app requires manual confirmation of the return and a matching USB serial before transfer continues. Hardware still needs to confirm cross-mode serial behavior for both models.

The ROM bootloader installer chooses the SMK build for an SMK board. Verify calibration and the backup UID before a full restore. OPEN uses its own MIDI workspace, voice-bank and sample archive. [Procedures and remaining hardware validation](user-guide.md#experimental-smk-37-pro-and-elite)
