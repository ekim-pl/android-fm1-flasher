# Preparing an iPhone build for TestFlight or the App Store

The public [unsigned IPA](iphone.md) uses a separate build process. No signed release candidate, team configuration, store approval or physical acceptance is recorded here. The private workflow does not submit an app for review or publish it.

## Team preparation

1. After enrolling in the Apple Developer Program, check availability of `pl.ekim.fm1-flasher`, register an explicit App ID and create the iOS app record in App Store Connect. Resolve conflicts before signing. An ID change requires another check of code, profiles and stored data.
2. Review agreements, territories, publisher status and [Apple's submission requirements](https://developer.apple.com/support/upcoming-requirements/). The workflow targets Xcode 26 and iOS SDK 26. The app deployment target is iOS 15.0. Device family 1 targets iPhone. Check compatibility mode on iPad separately. Native iPad support requires additional testing and materials.
3. On Linux, create a private directory outside the repository. Enter passwords locally. Run the first three commands. Submit only the CSR to Apple for an Apple Distribution certificate. Download the certificate as `distribution.cer` before running the final two commands.

```bash
umask 077
openssl genrsa -aes256 -out distribution.key 2048
openssl req -new -key distribution.key -out distribution.certSigningRequest
openssl x509 -inform DER -in distribution.cer -out distribution.pem
openssl pkcs12 -export -inkey distribution.key -in distribution.pem -out distribution.p12
```

4. Choose that certificate for the App Store Connect provisioning profile for this ID. Use a team API key with the minimum permissions to read the record and upload builds. Keep backups outside Git. Record the owner, certificate and profile expirations and API key rotation date privately before first use. A local iloader profile is unsuitable for distribution.

## Private workflow

**FM-1 iOS Release** rejects public repositories. Keep the public project's visibility unchanged. With owner approval, use a trusted private copy at the identical commit with restricted Actions access and controlled artifact transfer. Readers of that copy may be able to access artifacts. Keep it private after the run.

- Protect main and require review. Limit both environments to main and require owner approval for each secret-bearing step. If these controls are unavailable, leave secrets unconfigured. Set repository variables `IOS_TEAM_ID` and numeric `ASC_APP_ID`.
- Only `ios-sign` receives `IOS_P12_BASE64`, `IOS_P12_PASSWORD` and `IOS_PROFILE_BASE64`. Only `ios-upload` receives `ASC_KEY_P8_BASE64`, `ASC_KEY_ID` and `ASC_ISSUER_ID`. Base64 provides no confidentiality. Keep values out of commands, issues and logs.
- In the same private repository, run **FM-1 iOS** on main and verify the successful device build, simulator tests and artifact for the approved commit. For **FM-1 iOS Release**, provide the full `source_sha` and an unused positive `build_number`. XcodeGen supplies the marketing version. Android uses separate numbering. Leave `upload` off for rehearsal. Use a fresh number and obtain specific approval before a real upload.
- The first `ios-upload` approval checks the [app record and build number](https://developer.apple.com/documentation/appstoreconnectapi/get-v1-builds) before signing. Any occupied number blocks the run regardless of commit. The `ios-sign` job uses a temporary keychain on an ephemeral runner, verifies the profile and signature, then archives and exports the app. Recheck `xcodebuild -help` after Xcode changes.
- Download the private package within two days. Verify the IPA SHA-256 and store the IPA, manifest and dSYM in an encrypted archive with the run and build number.
- Before the second `ios-upload` approval, compare the commit, version, build number and digest with the signing summary. The job checks the digest and number again, validates with altool and attempts one [Transporter upload](https://developer.apple.com/help/app-store-connect/manage-builds/upload-builds/). If the result is unclear, check App Store Connect and upload history first. Allow time for processing. Never repeat an accepted upload or restart the whole run blindly. Changed binaries require a fresh number and another acceptance pass.

## Acceptance and review

Answer the encryption questions based on the actual binary. For [internal TestFlight](https://developer.apple.com/help/app-store-connect/test-a-beta-version/add-internal-testers/), add the owner and assign the correct build to the group. Leave TestFlight Internal Only off for a store candidate. Do not assume the private library migrates. Repeat [acceptance](acceptance.md) on the same phone with an FM-1. Hold publication if a write remains unconfirmed.

| Version and build | Source SHA | IPA SHA-256 | TestFlight | FM-1 | Approval |
| --- | --- | --- | --- | --- | --- |
| Unassigned | — | — | Pending | Pending | None |

Review the [submission guidelines](https://developer.apple.com/app-store/review/guidelines/) and rights to firmware, artwork, manufacturer names and other materials. Resolve rights before distribution. Provide genuine screenshots, an iOS-specific description, category, age rating, support URL and public privacy policy.

Compare the archive privacy report and dependencies with the manifest, HTTPS access to catalogs, GitHub, package and image hosts, connection metadata, local library, task history, logs, file imports and sharing of firmware, DX7 banks and MBOOT backups. Establish third-party purposes and retention. Android disclosures and the absence of Firebase are insufficient to complete App Privacy.

### Draft review notes

Confirm screen labels and hardware setup before sending these notes.

> Browse public catalogs, import a local FWSC file and inspect the saved library without hardware. For identity checks, connect one powered M-VAVE FM-1 over USB MIDI with a data cable. Refresh ports, select the instrument and read its model and version. Firmware runs only on the external instrument. After verifying compatibility, backups and recovery, choose a matching package, review the queue in Tasks, confirm the update and keep the app in the foreground. Confirm the new port when prompted and independently check the final version.

Supply a demonstration video and make hardware available if requested. The owner checks the build against the report, chooses manual release and separately submits it for review. A binary change starts another cycle. After manual publication, verify store installation, cold start, library and identity reads before adding public links. If a write risk appears, pause distribution, warn users and prepare a fix. Removing the listing does not remove existing installations.

## Assets and privacy checks

The iPhone and 1024 px RGB icons come from `assets/icon.svg`. Check their appearance and rights. In `Platform.ios.kt`, the monotonic timer uses `NSProcessInfo.systemUptime` for timeouts and intervals. The manifest declares [reason 35F9.1](https://developer.apple.com/documentation/bundleresources/app-privacy-configuration/nsprivacyaccessedapitypes/nsprivacyaccessedapitype). Export only permitted differences. Review Core MIDI timestamps and the final privacy report, including static Kotlin/Native and Compose dependencies. Earlier host and iosMain review found no direct use of UserDefaults, modification dates or free-space measurement. NativeStorage reads individual file sizes. Recheck dependencies and server-side data before completing the questionnaire.
