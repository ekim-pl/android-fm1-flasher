# iPhone build and hardware acceptance

## 0.15.1 (58)

[Build and simulator tests](https://github.com/ekim-pl/android-fm1-flasher/actions/runs/49147852980) · [Verification summary](../verification.md#iphone) · [Local signing and test procedure](iphone.md)

The public build targets iPhone arm64 on iOS 15 or later. A successful CI run verifies the device package and exercises Kotlin/Native and Swift tests in the simulator. The unsigned IPA still needs a local signature. This is separate from the [private distribution process](release.md).

## Outstanding hardware checks

Record each run independently. Keep the date, distribution, source SHA, run URL, version, build, digest, phone and system version, cable, power, model, expected result, actual result and last verified step in a private record. Distinguish the unsigned digest from the locally signed or Apple-processed digest. Keep identifiers, account material and raw logs out of the repository.

| Area | Acceptance criteria |
| --- | --- |
| iPhone 15 | Confirm the exact OS, data cable, adapter and power. Pair, sign, install and cold start. Check three interface languages, rotation, themes, licenses, and renewal without library loss. |
| Library | Verify built-in and custom public sources, filters, FWSC imports, SHA-based compatibility, undo, favorites, source order and offline restart. |
| Core MIDI | Identify one FM-1 and repeat idle reconnection three times. Check the monitor across background transitions. Verify distinct ports, remembered names and queue history on a powered hub. |
| Firmware update | Confirm owner approval, backups, recovery, memory, package and SHA-256 first. Start with one FM-1. Confirm bootloader visibility, returning port and independent final identity. Check every queued port and hash before confirmation. |
| DX7 | Pick and cancel files, import SYX/BIN/ZIP, export SYX/ZIP and receive MIDI without writing to hardware. |
| MBOOT | Verify both reads and CRC32, export ZIP and independently check the image digest. |
| SMK-37 | Browse and read identity. Installation must remain unavailable. |
| TestFlight | A signed candidate, controlled private workflow and separate acceptance are pending. |

## Reproduce the local checks

```bash
./gradlew :shared:jvmTest :composeApp:compileIosMainKotlinMetadata --stacktrace
./gradlew -Pkotlin.native.enableKlibsCrossCompilation=true :shared:compileKotlinIosArm64 :composeApp:compileKotlinIosArm64 :composeApp:compileKotlinIosSimulatorArm64 :shared:compileTestKotlinIosSimulatorArm64
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
python3 tools/sync-resources.py --check
python3 -m unittest discover -s scripts -p 'test_ios_*.py'
bash -n scripts/ios_build.sh
bash -n scripts/ios_release.sh
actionlint .github/workflows/ios-build.yml .github/workflows/ios-release.yml
git diff --check
git status --short --untracked-files=all
```

Linux compilation checks metadata and Kotlin libraries. Xcode must still generate the project, compile Swift against the framework header, link the app, validate the minimum OS and run tests. Check the [macOS runner image](https://github.com/actions/runner-images/blob/main/images/macos/macos-15-arm64-Readme.md) and [Kotlin compatibility](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html) when changing toolchains. The workflow pins Xcode 26.0.1 and uses [direct framework integration](https://kotlinlang.org/docs/multiplatform/multiplatform-direct-integration.html).

## Earlier evidence from 13 December 2026

[0.14.1 (52)](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/nightly-1000044) came from [run 49058248873](https://github.com/ekim-pl/android-fm1-flasher/actions/runs/49058248873), commit `306ed0f2260a13dc27c5168c2820118bfe7722b4`. Xcode 26.0.1 and SDK 26.0 built an unsigned arm64 Debug IPA. The simulator passed 155 Kotlin/Native tests and six XCTest cases. The downloaded IPA matched SHA-256 `2098b4c1d3edc347b72885105d66e146dff11621b76f877f1b65e8d70441209f`.

Earlier Linux work used Ubuntu 24.04 x86_64, JDK 17.0.21.1, Gradle 8.13, Android SDK 36, Kotlin 2.2.21 and Compose 1.9.3. Pairing and sign-in were not attempted. The initial local baseline was based on `d47b19c6d9c50ef166d9c8b442028a5c7e78b7cb` with uncommitted changes. The first 131 JVM tests and both metadata builds passed. Tests exposed missing packaging and release tooling, session expiry, stale port observations, model filtering, changing port generations and lost selection. The fixes included aligning the Kotlin and Swift close contracts after an @Throws conflict.

- After the first fixes, 134 shared JVM and 231 Android tests passed, including 28 portable tests. Android lint recorded 30 warnings and no errors. Linux Swift 6.2.3 ran four tests in Swift 5 mode. The full Python suite passed 53 checks, including 18 iOS cases for package contents, simulator rejection, provenance and repository visibility.
- On the extended tree based on `15fb08b`, 156 shared JVM tests, 244 Android tests, 18 iOS tooling tests and six Linux Swift tests passed. Two simulated FM-1 units with identical names needed four separate port confirmations. Backgrounding left the second device unchanged. Tests covered history storage failure, a version change before the second update and migration of a malformed catalog.
- After integration with `f229f4c`, 160 shared JVM tests, 252 Android tests and 18 iOS tooling tests passed. Debug and test APKs, device and simulator libraries and the simulator test library built successfully. Android lint recorded 30 warnings and no errors. Interface resources passed synchronization checks.

The [original engineering record](https://github.com/ekim-pl/android-fm1-flasher/blob/6fc131e4cfbe88539c32c5699b80e5b1cf1d1b96/docs/ios/acceptance.md) preserves the historical checkout and environment details.
