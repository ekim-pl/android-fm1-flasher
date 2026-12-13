# Install FM-1 Flasher on an iPhone from Linux

The experimental app targets iOS 15 or later. GitHub Actions builds an unsigned device IPA on macOS. You sign it locally before installation. Start with the instrument disconnected. [Device testing is still pending](../verification.md#iphone). The X/Y controller, USB touch panel, SMK-37 writes and USB ROM recovery require Android.

## Download and verify the IPA

For **0.15.1 (58)**, download the [unsigned IPA](https://github.com/ekim-pl/android-fm1-flasher/releases/download/nightly-1000052/fm1-flasher-0.15.1-ios-unsigned.ipa), [IPA checksum](https://github.com/ekim-pl/android-fm1-flasher/releases/download/nightly-1000052/fm1-flasher-0.15.1-ios-unsigned.ipa.sha256) and [build manifest](https://github.com/ekim-pl/android-fm1-flasher/releases/download/nightly-1000052/ios-build.json).

For other builds, choose a [Nightly release](https://github.com/ekim-pl/android-fm1-flasher/releases) with an iPhone attachment. Always save all three files from the same release in an empty directory and open a terminal there.

```bash
sha256sum -c *.ipa.sha256 && unzip -tq *.ipa || exit 1
cat ios-build.json
```

Check the version, build, source revision and SHA-256 against the release. Stop if anything differs. The release's `SHA256SUMS` covers Android. Keep the IPA intact for signing.

### Optional build from Actions

Contributors can [run the FM-1 iOS workflow](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow) on a reviewed branch. Check macOS runner costs first. Confirm the full commit SHA before downloading the successful run's `fm1-ios-<SHA>-<run_attempt>` artifact. The workflow retains this ZIP for seven days. It can be public in a public repository.

```bash
read -r -p "Path to the Actions ZIP: " zip
out=$(mktemp -d)
unzip "$zip" -d "$out" && cd "$out" || exit 1
ls -la
cat build.json
sha256sum -c SHA256SUMS && unzip -tq FM1Flasher-unsigned.ipa || exit 1
unzip -l FM1Flasher-unsigned.ipa | head -20
```

Expect three files and one app directory inside the IPA, `Payload/FM1Flasher.app/`. Check the digest in the job summary, source SHA, run ID, attempt, version, build and iOS arm64 device platform. A simulator app cannot run on the phone.

## Pair the phone

1. Record the exact iOS version in **Settings → General → About**. Check [Apple's version history](https://support.apple.com/en-us/100100) and your signing tool's compatibility. The deployment target alone cannot guarantee successful signing.
2. On Ubuntu or Debian, check the computer architecture with `uname -m`. Install missing utilities with `sudo apt install usbmuxd libimobiledevice-utils`. Connect the unlocked iPhone to your own computer with a data cable and approve trust on the phone.
3. Run `idevicepair validate`. If needed, run `idevicepair pair`, confirm on the phone and validate again. Look for SUCCESS and keep identifiers private. If the device is missing, check the cable, port, permissions and `systemctl status usbmuxd`.
4. Download the correct package from [iloader releases](https://github.com/nab138/iloader/releases/latest). Match amd64 to x86_64 or arm64 to aarch64. The example below applies only to [iloader 2.4.3 for amd64](https://github.com/nab138/iloader/releases/tag/v2.4.3). For another package use its published digest. Check [reported provisioning issues](https://github.com/nab138/iloader/issues/583) if signing fails.

```bash
echo 'a743fc8d2a18bac0ed2563578f15ae64350db763d919e638958d949e9a0f434c  iloader-linux-amd64.deb' | sha256sum -c - &&
sudo apt install ./iloader-linux-amd64.deb
```

## Sign and launch

- iloader is a third-party tool. If you trust it with your Apple account, run it as a regular user and select your phone. Consider a separate test account. Complete two-factor authentication yourself. Keep credentials, pairing files and profiles out of chats, CI and online signing services.
- Choose the option to install your own IPA. Select the verified file and confirm the device. Record the resulting app ID and profile expiry privately. Stop if asked to remove an unrelated app or revoke a certificate.
- If prompted, trust your developer profile under **Settings → General → VPN & Device Management**. On iOS 16 or later check **Privacy & Security → Developer Mode**, restart and confirm if required. Disconnect the computer and launch the app. Distinguish pairing, sign-in, quota, signing and trust errors. Keep crash reports private.
- Check [Apple account limits](https://developer.apple.com/help/account/basics/about-your-developer-account/). Free provisioning expires quickly. Renew before expiry using the same account and resulting ID over the existing installation. Verify that saved data survives. Stop if reinstallation requires deletion. The app requests exclusion of local storage from system backups. Changing IDs or moving to TestFlight can isolate the old library.
- Consider [SideStore](https://docs.sidestore.io/docs/installation/prerequisites.html) only after checking its pairing requirements and app limits. A separate [internal TestFlight build](release.md) requires a paid developer team.

## Check the app without an instrument

1. Confirm the version, date, rotation, screen insets, tabs, licenses, themes and English, Polish and Simplified Chinese interfaces.
2. Check [source defaults and refresh limits](../user-guide.md#library-and-sources). The iPhone app accepts public HTTPS catalogs, GitHub releases and direct FWSC links. Source sign-in and background scheduling are unavailable.
3. Open a package, return to the same list position and check model and source filters. Change source priority and restart. Download a favorite and import a local FWSC from Files. Compare the digest. A filename cannot establish memory compatibility. Test removal and undo in the same session.
4. Enable offline mode, disconnect the network and restart. Check the library, favorites and theme. Repeat after renewing the signature.
5. Import a SYX bank, packed BIN and ZIP set. Share a SYX and ZIP, reopen both and check cancellation.

## Check one FM-1

Use a data cable and stable power, with a powered hub if needed. Refresh ports, select the FM-1 and compare its reported model and version with an independent reading. While idle, repeat disconnect, discovery and identification three times. Check that backgrounding and returning does not duplicate devices. Stop if identification is ambiguous or MIDI disappears.

Before approving an update, confirm the owner's authorization, backups, recovery route, memory, model, source, target version and package SHA-256. Keep the app in the foreground with USB and power connected. Confirm the returning port after restart. Check bootloader visibility in Core MIDI separately. Avoid forced compatibility and deliberate interruptions. A missing final identity or port leaves the result unconfirmed. Diagnose before retrying. Read the version independently and check that automatic sleep resumes.

## Further checks

- **Several FM-1 devices.** After a successful single-device check, identify each unit individually on a powered hub. Name it, confirm memory, assign a package and inspect the plan before starting. Relaunch requires fresh identity checks. Pending work is canceled and interrupted writes are unconfirmed.
- **Queue.** Apply the same checks to every instrument before approval. Updates run one at a time in the foreground. Stop if the returning port is uncertain.
- **MBOOT.** With a compatible bootloader already visible, check read-only diagnostics and ZIP export. The app compares two full reads, device CRC32 and a fresh identity. Store the archive separately and verify the image SHA-256. Restore requires Android.
- **DX7 and SMK-37.** Experimental MIDI reception supports bank dumps. Bank writes require Android. For SMK-37 Pro and Elite, check catalog browsing and identity only.
