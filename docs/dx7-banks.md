# DX7 banks in FM-1 Flasher

## Organize sounds offline

1. Open **Banks** between Library and Devices. Select **DX7** on Android. Use **Import from file** for a SYX bank, a 16,384-byte packed BIN or an A–D ZIP. The app detects the format automatically. The app keeps a private copy. Full ROM images and OPEN archives use separate tools.
2. Download a bank to search its 32 voices offline. Slot numbers distinguish identical names. Check the SHA-256, revision and source in Details. Star favorites to find them later.
3. Assign banks to A–D, name the set and choose **Save new set**. You can reuse one bank. In **My copies**, open **Use set** to change assignments and save another version. Each letter shows the changed slots. A dash means the sounds match.
4. Export a SYX or ZIP outside the app and test reimport. Uninstalling removes the private library. A ZIP contains A.syx through D.syx and manifest.json with schema 1, a name and a slots map containing file and sha256. The uncompressed limit is 64 KiB.
5. **Restore factory voices** prepares one letter or the full set on the phone. The app fetches [KingParamount's recovered banks](https://github.com/KingParamount/fm1-factory-presets/tree/04b34cabd69745cf3a549af588619108e2866c0d/banks) on demand. The [CC0 declaration](https://github.com/KingParamount/fm1-factory-presets/blob/04b34cabd69745cf3a549af588619108e2866c0d/LICENCE.md) covers the recovery contribution. Factory revisions may differ. The [catalog and hashes](../app/src/main/assets/dx7-catalog.json) also include a test BIN.

## Edit a copy and add community banks

Select **Edit copy** on a local bank. Choose the source bank, voice and destination. Each copy replaces one 128-byte record. Undo reverses the last change. **Save as new bank** keeps both originals. Closing the editor discards unsaved work.

Add a public HTTPS JSON manifest in source settings and refresh manually. Follow the [built-in catalog](../app/src/main/assets/dx7-catalog.json), using SYX records only. Use numeric `schema` 1 and a `banks` array of up to 256 entries. Each needs a unique `id`, plus `name`, `author`, `tags`, `revision`, `format` set to `syx`, numeric `size` 4104, `url`, `origin`, `license` and lowercase hexadecimal `sha256`.

Host files in or below the manifest directory on the same server. Credentials, queries, fragments and percent encoding are rejected. Downloads do not reuse firmware credentials. The manifest limit is 256 KiB. Change the revision when bytes change. A failed refresh keeps the last valid catalog. Removing a source preserves downloads. Editing and synchronization do not open MIDI.

## Experimental USB MIDI

Use one FM-1 with factory V016. Enable experimental features and save edits on the instrument. A SYX contains 32 saved DX7 voices. Back up additional envelopes, effects, parts, sequences, arrangements and global settings separately. **Bank reset restores the last import.** iPhone supports receiving banks. Sending a bank to the instrument requires Android.

1. Choose one bank or A–D. Start reception on the phone and wait for the prompt before running **Bank Export** for each requested letter on the FM-1. Writing requires a fresh A–D backup. Export an independent copy and verify the manifest and all four files.
2. Prepare assignments and choose **Back up A–D and show plan**. Compare letters, versions, digests and changed slots. Each changed bank replaces slots 01–32. Identical banks are skipped. Approval covers only the displayed plan.
3. After approval, export the current bank again to verify its state. If it matches, Android sends one SYX with channel field 0. Select and save the correct target on the FM-1. Report the actual letter on the phone. Wait for the new input to open and manually export again. Only confirm a fresh export you initiated.
4. Sending, reporting a letter and matching 4,096 voice bytes are separate results. Standard SYX cannot prove the physical letter. If verification fails, inspect all four banks and prepare a new plan from the backup. There is no automatic retry, resume, reboot or rollback.

## Echo and hardware checks

An exact copy of the transmitted frame can be a delayed echo even after the port reopens. The app stops with an unverified result and retains the backup. This can also happen with a genuine export using the same header and payload. Do not change the channel to bypass the check.

Use a USB Host phone or an emulator with MIDI passthrough. The ROM filter `4c4a:8057` does not forward MIDI. Close competing clients and monitors. Agree on the profile, letters, risks, verified backup and recovery plan with the owner before any write. Firmware testing alone does not authorize bank changes.

1. Store a full image separately and export each letter twice. Run `python3 automations/banks.py first.syx second.syx` for each pair. Exit codes 0, 1 and 2 mean match, changed slots and error respectively.
2. On a dedicated V016 device, check a recognizable bank, confirm the target, compare all four exports and verify playback after restart. Restore the original bank through a new plan and compare A–D.
3. Separately check all 128 recovered voices in order, playback, persistence and unrelated settings. Investigate every difference before allowing normalization. Restore and compare the owner's full set.

[Verification and limitations](verification.md)
