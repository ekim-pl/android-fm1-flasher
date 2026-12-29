# JPT-8 Live v1.8-L1

Experimental unofficial modification of [JPT-8 v1.8](https://github.com/fabiolopesmusic/JPT-8/tree/v1.8) by Fabio Lopes Music (FLM Firmware Lab). Changes made for FM-1 Flasher on 2026-12-29. The firmware remains GPL-3.0-only. See the upstream LICENSE, LICENSING.md, NOTICE-JPT8.md and LICENSES directory included in the source package.

## Installation

This build has been tested with the firmware simulator only. Back up the entire keyboard and export the USER bank before changing firmware. Keep the matching original V016 package available. Transitions through stock firmware can clear the settings and user data.

1. Choose only the FWSC matching the physical SMK-37 model. If the device is already running a custom synth, return to its original V016 with M-UPGRADE first. FM-1 Flasher allows installing these packages from V016 only.
2. On Android, refresh **Awesome FM-1** in **Library** and download **JPT-8 Live** for your model. You can also import the FWSC from the [release page](https://github.com/ekim-pl/awesome-fm1/releases/tag/jpt8-live-v1.8-L1). Select the matching keyboard in Tasks, review the file and install with USB connected. The standard catalogue entry remains the upstream build.
3. On the keyboard, select a patch and the part to edit. Close WRITE and COMPARE. In **Banks → JPT-8 → Live control**, changes affect the selected part. Use **Load** to audition a single patch. Performance recall stays on the keyboard. **Save to library** captures just the selected part as a new local patch. WRITE on the keyboard controls permanent storage.

## Source and build

Download the [complete firmware source archive](https://github.com/ekim-pl/awesome-fm1/releases/download/jpt8-live-v1.8-L1/jpt8-live-v1.8-L1-source.zip) and [checksums](https://github.com/ekim-pl/awesome-fm1/releases/download/jpt8-live-v1.8-L1/SHA256SUMS). The archive contains the modified source, jpt8-live.patch and check_live.py. If starting with an unmodified v1.8 checkout, apply the included patch once with `git apply /path/to/jpt8-live.patch`. Follow BUILDING.md for toolchain and SDK setup. The local builds used Linux x86-64, JieLi toolchain 20260730.1, the three AC79 SDK files verified by the upstream build, Pillow 10.2.0 and fontTools 4.69.1.

```sh
export FELUCCA_SLICE=0 FELUCCA_JUNO=1 BOARD=smk37
MODEL=pro ./build.sh
MODEL=elite ./build.sh
```

The build produces build/felucca-smk37.fwsc and build/felucca-smk37-elite.fwsc. Only the exact model and SHA-256 pairs in InstallPolicy.kt are enabled. Compare against SHA256SUMS before importing. Other environments can produce different binaries.

## Protocol

Changes cover firmware/src/core.h (version), editor.c (sequence USB frame acquisition before dispatch), jp8_midi.c (two commands) and jp8_uedit.c (smooth edits including tone and trim). The existing USER and loader protocols are unchanged.

The editor checks INFO for v1.8-L1 and uses the existing JP framing and sequence byte. Command 7 returns a 160-byte patch in the same packing and CRC-32 format as GET. Bytes 1 and 3 indicate keyboard mode and selected part. Command 8 takes the old CRC, packed desired patch and new CRC, and replies with a fresh snapshot. Only the selected part’s synthesis bytes can change. A stale snapshot, different metadata, bad CRC, COMPARE, WRITE or staged bank transaction prevents editing. The commands never call PUT, COMMIT or flash storage. Reload Live after using the physical controls.

For host verification after a build, compile jp8/ensaio.c as in jp8/ensaio.sh and run `python3 check_live.py build/host/ensaio`. The test uses the simulated keyboard and memory.
