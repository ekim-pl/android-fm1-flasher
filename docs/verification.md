# FM-1 Flasher 0.15.1 verification

[Download Nightly 52](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/nightly-1000052) · [Source revision](https://github.com/ekim-pl/android-fm1-flasher/commit/6fc131e4cfbe88539c32c5699b80e5b1cf1d1b96) · [User guide](user-guide.md)

Both packages were checked against their manifests and the digests reported by GitHub after publication.

| Nightly 52 package | SHA-256 |
| --- | --- |
| Android APK | `cffdef26eed55cf1c793bf1abe91edd0d05d4e3e7ab2e5a0f9231a9fa45537b6` |
| Unsigned iPhone IPA | `0d4ea4370313b07cd34174762fbb97875e067d3f2bf21c58543d7c5de95fbe4f` |

## Android

[Android CI](https://github.com/ekim-pl/android-fm1-flasher/actions/runs/49147839748) passed the release tooling checks and platform jobs for API 34 and 36. The [Nightly workflow](https://github.com/ekim-pl/android-fm1-flasher/actions/runs/49147850412) published version `0.15.1-nightly.52`, version code `1000052`. The downloaded APK matched the release manifest and SHA-256 file.

Download the APK, `debug-manifest.json` and `SHA256SUMS` from the same release. In their directory, run `sha256sum -c SHA256SUMS`. Check the version and commit in the manifest before installation. Developer builds use test Firebase. Back up your library before changing distribution channels.

## USB panel

| Feature | Evidence | Still to check |
| --- | --- | --- |
| [X/Y MIDI controller](user-guide.md#xy-midi-controller) | Android 14 emulator with a simulated FM-1. Tests cover landscape layout, manual assignment, map selection, value scaling and outgoing CC bytes. | Response, latency and long gestures on a physical FM-1 with each target firmware. |
| Big Screen v2 | A physical FM-1 running FOMAJAM 0.1.12 showed its LCD through USB passthrough to an Android emulator. A captured frame matched the reference decoder. | Live refresh, LEDs and sustained operation. The emulator process exited during testing. The display test did not exercise remote controls. |
| AURA-1 0.0.3 | Auto received no display response. | Compatibility with other builds. |
| Remote Panel and fm1-base / FRASIL | Source review, replay and simulated input. | Hardware control behavior on supported FM-1 and SMK-37 models. |

See the [protocol sources and replay vectors](big-screen/protocol.md). A display response alone does not establish support for buttons or MIDI assignments. Check the installed firmware before enabling remote controls.

## ROM and backups

The Android ROM comparison used 18 pinned packages and 104 comparisons against reference plans. These checks cover simulated flash layouts. A matching plan cannot establish the board, memory type or recovery path of a connected instrument. On 12 December 2026 a physical FM-1 with JEDEC `0xB36014` was tested through Android emulator USB passthrough. Tests included community firmware, factory V016, m-bootloader 3.1 and restoration of the device’s own V016 backup. The ROM-only passthrough required separate MIDI checks after restart. A complete MIDI → ROM → MIDI session in Android, audio and control checks, and coverage of other boards remain open.

Read the [ROM instructions](user-guide.md#experimental-flash-inspection-and-writing) and export a verified backup before replacing data.

## DX7 banks

The app can compare 4,096 bytes of voice data. A standard dump does not identify a physical bank letter. An identical echo can leave verification unresolved. See the [backup and hardware checklist](dx7-banks.md#echo-and-hardware-checks).

## iPhone

The [iPhone workflow](https://github.com/ekim-pl/android-fm1-flasher/actions/runs/49147852980) built 0.15.1 (58) for arm64 devices. The first runner had no available iPhone simulator. The second attempt passed the Kotlin/Native and Swift simulator tests and verified the device package. The IPA requires [local signing](ios/iphone.md). Testing on a physical iPhone with a connected FM-1 remains pending. The Android touch panel is unavailable on iPhone.

## Experimental MIDI Hub (unreleased)

Automated tests cover the clock timeline, all nine USB/BLE counts, stale callbacks, port rollback, channel messages, and simulated X/Y traffic. An Android 14 Compose fixture exercises the CH 16 warning, explicit Program Change, portrait and landscape full-screen controls and Stop. A separate test recreates the Android activity while connected to the service, simulates a late grant and cancellation during open, then checks that playback starts once and the service rejects competing work until the last port closes. These checks do not measure transport latency or physical playback.

**Hardware acceptance pending.** Test three FM-1s on a powered USB OTG hub, three over BLE and both mixed groups, then repeat with smaller groups. Record short dry clicks, one per quarter note, into one PCM16 WAV channel per instrument on a common recorder, USB first. Keep background noise below −24 dBFS and every click above that threshold. The detector requires 10 ms below threshold to distinguish successive attacks. For a ten-minute 2 USB + 1 BLE take, run

```sh
python3 tools/clock_onsets.py take.wav --usb 2 --ble 1 --bpm 120 --beats 1200
```

Check the first beat, median, p95 and worst spread, pair offsets and drift. Verify MIDI counts with an independent monitor. Repeat at 240 BPM while moving X/Y and test cable removal, hub power loss, radio loss, rotation, backgrounding and manual restart. See the [acceptance matrix and thresholds](superpowers/plans/2026-12-23-midi-clock.md).
