# Implementation and verification

Current architecture of the Android 0.15.1 source tree (version code 56). Experimental unsigned iPhone builds are available through GitHub Releases. Physical device testing is pending. For operation instructions see the [user guide](docs/user-guide.md). Build results describe a particular commit/artifact, not every later change with the same version number: see the [publication audit](docs/reviews/2026-11-16-publication-audit.txt) and [repair plan](docs/reviews/2026-11-16-publication-repair-plan.txt). Historical reports under `publication/qa` remain unchanged.

## Modules and entry points

| Module | Responsibilities |
| --- | --- |
| `shared` | Protocol, firmware integrity/parser, compatibility, catalog/source models, shared repository, flash session, reconnect gate, fleet/job models and policy, bounded MIDI log |
| `composeApp` | Shared Compose UI, three-language resource dictionary, Devices/Library/Tasks screens, source settings, About/privacy, portable iOS controller |
| `app` | Android `ComposeActivity`, `FlasherService`, MIDI/USB attachment tracking, persistent fleet store, SQLite library/sources, WorkManager, foreground execution and raw USB recovery |
| `iosApp` | Swift Core MIDI, network, storage, document picker, sharing and lifecycle adapters for `PortableAppBackend` |

Android starts `ComposeActivity` and notifications return there. Both hosts use the Devices, Library and Tasks workspace. The portable controller manages its own fleet and queue. Normal Android writes enter the service through `QUEUE`. Recovery uses separate `RECOVERY_*` actions.

The Android ID is `pl.ekim.fm1_flasher`; the Kotlin/Android namespace remains `pl.ekim.fm1_flasher`. The Swift bundle ID is `pl.ekim.fm1-flasher`. Changing the package namespace is not necessary to update the installed fork. Updates require a matching signing certificate.

## Identity and reconnection

`Endpoint` contains MIDI ID, USB address and an attachment generation. `AndroidMidi` retires removed IDs, supplies new generations, checks availability before/after opening and closes late open callbacks. Multiple port pairs or multiple MIDI endpoints on the same USB address are rejected before a write.

`ReconnectGate` snapshots siblings and, on Android, other USB paths. USB detach/MIDI callbacks and polling preserve lost-neighbor evidence. Once continuity is lost, the gate cannot become valid again just because the same address returns. A candidate requires the previous endpoint to be absent, unchanged siblings and one eligible new endpoint; Android also checks the physical USB candidate set. `FlasherService` installs the gate before the session can change modes and validates continuity before upgrade/data sends and final confirmation.

The automatic path requires no MIDI siblings and exactly one USB device/eligible return. Multiple instruments require inline owner pairing; no validated cross-mode serial profile is enabled. Observed serials can reject a contradictory return but do not authorize automatic pairing. Firmware identity, USB address, VID/PID and JEDEC are not physical unit identifiers. Public API topology is not presented as a hub socket map. Human substitution of indistinguishable units cannot be ruled out without stronger physical identity evidence.

`ComposeActivity` serializes USB grants. Immutable PendingIntents retain a unique nonce and URI, matched by the receiver's data-scheme filter. The callback checks nonce, current device, USB attachment epoch and actual `UsbManager.hasPermission`; it does not trust immutable fill-in grant extras. Reconnect approval retains the complete MIDI endpoint generation. Activity recreation discards its pending callback closures; retry is explicit. Real OEM permission/rotation behavior still needs hardware tests.

## Fleet and job storage

`FleetStore` stores an atomically replaced `fleet.json` in private app storage. Device records contain local UUID, alias/color, observed serial, last identity and selected chip. Attachments are session-local and deliberately absent from restored records. A same serial/address/version does not merge new records. Explicit pairing of an offline name with a newly read instrument resets chip selection.

`FlashJob` freezes device ID, alias, endpoint/generation, expected identity, chip, package key/hash/title/version and outcome. A device may have only one queued/running job. Pinning prevents device configuration changes and package replacement/removal while referenced. Each job stores phase, progress, update time and up to 64 stage events. During transfer, progress and reconnect updates are memory-only; the worker persists RUNNING and a mandatory journal marker before opening the transfer, then commits the final result atomically. A failed final write stops subsequent jobs and leaves the outcome unconfirmed. The journal job ID is resolved only by the durable fleet confirmation receipt, which survives history cleanup.

`FleetPolicy.runPlan` prepares every queued package before executing the first job. The service then rechecks each target and reloads/revalidates its bytes. Jobs run on the serialized worker with `MidiSessionGuard`, foreground notification and a per-job wake lock. `FlashSession` bounds the session to 15 minutes; Android bounds each reconnect wait to three minutes within that deadline. Stop-after-current prevents the next job from starting, without interrupting the current write/verification.

A failure stops the run and records an unconfirmed result. A previously RUNNING job becomes UNCONFIRMED on load; queued jobs retain their old attachment references and cannot become ready until rebuilt. `FlashJournal` remains additional interrupted-session evidence. Neither file is a command to resume a partially completed write. Failed atomic writes roll back the store's in-memory mutation; unreadable fleet storage blocks fleet use and preserves the original file for diagnosis.

A CONFIRMED job records the expected firmware identity after return. It does not prove every flash byte was read back. Persistent history is local and does not include any cloud sync. Settings offers 7, 30 (default), 90 days or unlimited retention, and confirmed manual clearing. Age cleanup runs on load and durable results; queued/running jobs, backups and unresolved journal evidence are preserved. Fleet file I/O runs on the serialized worker. Unlimited retention can grow without bound; even bounded retention does not cap the number of recent jobs.

## Catalog, packages and documents

Android uses `CatalogDatabase`/`CatalogRepository`, immutable local blobs and migration from older library records. Sources use scoped identities, approved URL ranges, conditional requests and persisted 1–168 hour attempt intervals (Hub: at least 24 hours). Fresh Android installations enable Awesome FM-1, Awesome M-VAVE, Awesome The Firmware Hub and Awesome Mutant. Awesome Unstable, M-VAVE Open, The Firmware Hub, direct Mutant Cloud and background checking start disabled. Source configuration is saved separately from Check now. A failed source retains its previous snapshot. The worker checks catalogs only; installation always requires a user-approved plan.

Android imports local FWSC files through the system picker. LocalLibrary inspects the product and hash, reconciles matching catalog records and requires an official package match for SMK-37 imports. Package pinning is enforced in the service for removal and replacement. Undo retains the most recently removed valid package in the current service session; it is not a durable recycle bin. Known withdrawals/conflicts and compatibility are rechecked when loading packages. Offline state prevents network work but cannot reveal later withdrawals.

Android XML resources are authoritative for EN/PL/zh-Hans UI text. `tools/sync-resources.py` generates `ResourceKeys.kt` and `CoreStrings.kt`. `:app:bundleProjectDocs` copies `about/*.md`, `LICENSE.md`, `PRIVACY_POLICY.md` and third-party notices into generated assets. Android displays the installed version, build type and UTC build date in About.

The refresh crash regression keeps busy state visible while recycling catalog nodes. Favorite accessibility text is computed during composition, rather than observing the whole app state from a detached semantics node. Instrumentation also covers multilingual queue approval and invalidated targets.

## Experimental transports

The logger is bounded and stops before connection/flash work. ROM diagnostics do not bind a JEDEC result to a selected MIDI unit. The original hash-pinned V15 application recovery remains separate. The experimental `FlashWritePlan` operations now execute on supported Puya/UCUN devices after fresh backup/export and confirmation. The service binds plans to device/session tokens; the planner checks hardware, FM-1 evidence, input integrity and operation-specific boundaries. Restore additionally requires matching UID and factory bytes. `DeviceToolsWriter` rechecks the full source, writes only changed sectors, verifies each sector and checks the full target. No automatic OTA-to-ROM fallback, reboot or retry is added. Physical acceptance of the newly enabled writes remains outstanding.

## Android build and test commands

JDK 17, Android SDK platform 36, Build Tools 35.0.0. Application minSdk is 34 even though the reusable library modules have lower minimums. Use the checked-in Gradle wrapper.

```sh
python3 tools/sync-resources.py --check
./gradlew :shared:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

For one known, selected test device, replace `DEVICE_SERIAL` with its actual adb serial:

```sh
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s DEVICE_SERIAL shell am instrument -w -e class pl.ekim.fm1_flasher.FleetUiTest pl.ekim.fm1_flasher.test/android.test.InstrumentationTestRunner
```

Run the explicit classes separately: `ExperimentalFeaturesTest`, `CatalogDatabaseTest`, `BackgroundCatalogTest`, `FirmwareSelectionTest`, `UsbPermissionIntentTest`, `MainActivityLaunchTest`, `ComposeCatalogUpdatesTest`, `FleetUiTest`, `OperationLogServiceTest`, `SettingsUiTest`, `SourceAuthenticationTest` (all in `pl.ekim.fm1_flasher`). This avoids the legacy runner's unbounded discovery startup timeout and isolates service/preferences fixtures. The test runner's exit alone is insufficient: inspect the reported OK/failure result.

Ordinary JVM tests use synthetic firmware and do not require manufacturer downloads. Production integration is a separate gate using pinned V15/V16 bytes:

```sh
python3 scripts/release_fixtures.py prepare
./gradlew --no-daemon -Pfm1Analytics=false :app:firmwareIntegrationTest
python3 scripts/release_fixtures.py verify
python3 scripts/release_fixtures.py verify-integration
FM1_BUNDLE_INTEGRATION=1 python3 -m unittest discover -s scripts -p 'test_*.py'
```

The last command includes real locally signed AAB fixtures and needs Java 17 and the Android SDK. It never uploads an artifact. Test counts and hardware results belong in the report for the tested commit; a passing simulation does not establish physical acceptance.

## Android X/Y MIDI controller

The experimental FM-1 shortcut opens a MIDI-only panel session. The shared Compose pad maps touch positions to 7-bit coordinates. `XyBank` defines the firmware-specific parameter names and output ranges. Android persists the channel, map and two CC numbers locally. The panel worker sends both axes on first contact and suppresses repeated values after scaling. X/Y does not open a second MIDI connection or require a screen protocol. The iPhone backend has no panel service.

See the [controller guide](docs/user-guide.md#xy-midi-controller) and [verification results](docs/verification.md).

## iOS build boundary

The manual `FM-1 iOS` workflow uses the base XcodeGen project without Firebase. It validates Debug for a physical device and tests on an ARM64 simulator before exposing an unsigned IPA. See [Linux installation](docs/ios/iphone.md), [acceptance evidence](docs/ios/acceptance.md) and [private release gates](docs/ios/release.md).

On iOS, `PortableFleet` stores remembered devices and task history in `fleet.json`. Restoring a saved name never restores trust in a port. A restart marks running work unconfirmed and cancels pending work. The foreground FM-1 queue checks the approved plan, current endpoint generation, instrument identity and package hash before transfer. The app requests finite background time and disables automatic screen sleep during a session. Keep it foregrounded. SMK-37 support covers browsing and identification only.

`PortableFiles` connects the shared library to the iOS document picker and share sheet. Local FWSC imports validate the package and resolve compatibility by digest. A filename cannot establish chip compatibility. A single removal can be undone during the session. DX7 supports local files, sets, sources and MIDI reception, with file export and no instrument writes. MBOOT diagnostics and full backup export require a reachable MIDI bootloader. The backup checks two complete reads, device CRC32 and identity before export. Raw USB ROM access and restore remain Android-specific.

On a suitable macOS/Xcode development host with JDK 17, Android SDK and XcodeGen installed:

```sh
cd iosApp
xcodegen generate
open FM1Flasher.xcodeproj
```

Choose scheme `FM1Flasher`; configure a signing team for a physical device. The build phase invokes `:composeApp:embedAndSignAppleFrameworkForXcode` for `FM1Compose`. Configured targets are `iosArm64` and `iosSimulatorArm64`; no Intel simulator target is configured. Deployment target is iOS 15.0. These are project configuration facts, not verification that an older Mac or Xcode installation can build the project.

```sh
./gradlew :composeApp:compileIosMainKotlinMetadata
# Linux KLIB compilation catches native signature errors missed by metadata
./gradlew -Pkotlin.native.enableKlibsCrossCompilation=true :composeApp:compileKotlinIosArm64 :composeApp:compileKotlinIosSimulatorArm64 :shared:compileTestKotlinIosSimulatorArm64
# On a compatible macOS host, separately validate native tests/builds:
./gradlew :shared:iosSimulatorArm64Test
```

Linux metadata compilation does not compile Swift, link/sign an iOS application or produce an IPA. Native iOS validation must be recorded separately from Android and Linux metadata results.

## Release boundaries

Distribution builds use `pl.ekim.fm1_flasher`. Pull request previews use the separate `.preview` application ID. Building an artifact is separate from publishing it:

- `android-debug.yml` builds a signed debug APK.
- `fdroid.yml` validates an unsigned SDK-free release APK; `fdroid-release.yml` builds the signed distribution APK.
- `google-play.yml` builds a signed AAB with production Firebase; it does not upload.
- `android-release.yml` resolves a stable tag once, builds the three distributions, then invokes APK publication.
- `android-publish.yml` publishes existing APKs; `google-play-upload.yml` uploads an existing AAB to internal testing; `promote-production.yml` promotes the selected tested version.

Publish/upload/promote run from the default branch and use its trusted tooling. They require successful Android CI API34/36 results for the exact resolved source SHA, including matching workflow contents. A failed or missing latest trusted run blocks publication; a changed workflow can require a new candidate. Producer success, artifact hash, certificate provenance and pinned V15/V16 integration evidence remain separate checks. AAB validation uses a SHA-256-pinned bundletool to validate structure and compare the base manifest package/version/SDK with the source. Older AABs lacking this evidence require rebuilding.

Android CI and Pages build every branch; Pages deployment is limited to the default branch. The F-Droid submission recipe under `publication/fdroid` is explicitly archival and still needs replacement/validation before submission. A signed SDK-free APK alone is not evidence of F-Droid acceptance. See [publication notes](publication/README.txt).

Every rebuilt binary needs its own checksum and signing verification. Do not replace a historical report’s checksum with that of a new build.

Physical acceptance requires multiple FM-1 units, the intended powered/passive hubs and real phones; test mode descriptors, serial behavior, grant denial, missed/out-of-order events, safe reconnect faults, interruption and recovery separately. Emulator assertions establish software behavior, not electrical stability or hardware flash success.

## Operation diagnostics and cleanup

`OperationLog` stores daily JSON Lines files under `diagnostics/`, rotated by the local calendar day. Default retention is seven days (configurable to 7/14/30), with a 10 MiB total ceiling and a 256 KiB per-day bound; complete oldest records/files are pruned first. Maintenance runs when logs are written or accessed, so an unused app cleans up on its next activity. The legacy single log migrates by event date; exported copies are unaffected by retention. Callers serialize I/O: Android uses a dedicated executor, portable uses a coroutine dispatcher limited to one task. Diagnostic write failures never abort a transfer. Events use epoch-millisecond timestamps, level, stable event keys and bounded messages; URL queries/fragments are removed. Android records service lifecycle, dispatched actions (excluding high-frequency logger polling), USB/MIDI topology changes, status/transfer phases and caught failures. Portable records actions, statuses and task failures. This is an operational trace, not raw MIDI capture or an OS crash dump.

Experimental settings expose export through the native document picker/share UI and clearing with confirmation. Both Android service methods independently enforce experimental mode and idle state. Clear removes the stored log and recent in-memory display; new activity resumes logging. Exported copies are independent.

Android bulk cleanup clears SQLite download rows/selection and private library package/record files, including damaged/orphan files, then refreshes UI. It refuses all queued/running jobs before deletion. Favorites, source configuration, fleet/history, diagnostic logs and recovery backups use separate storage and are retained. Portable repository offers the corresponding package/record cleanup. Bulk removal deliberately has no Undo; ordinary single-package removal keeps its existing Undo. Partial filesystem failures are reported; retrying cleanup removes remaining files.

The owner confirmed successful physical-device testing of build 20. This does not replace acceptance of the new diagnostics/cleanup paths or of ROM recovery on each supported chip.


## Full-screen settings and source adapters

`SettingsScreen` and `SettingsPage` present settings, source editing, per-package compatibility and the settings privacy policy as full pages with hierarchical Back handling. Draft nonsecret fields and the previous workspace tab survive Activity recreation. Secret input fields are deliberately excluded from saved instance state. Destructive confirmations and the chip-detection result remain dialogs.

The public `shared.CatalogProvider` interface separates endpoint/response decoding from Android `CatalogRepository` transport, scheduling and storage. `CatalogProviders` registers `thefirmwarehub`, `awesome-fm1`, `repo-url` and `pkg-url`, retaining `catalog-json` for older custom sources. GitHub repositories import published releases/prereleases and `.fwsc` assets, bounded to 20 pages/5000 packages. Digest-less assets require full validation; digest-bearing assets need a header read, with full hash/product validation before local storage/installation. Manual compatibility is keyed by SHA-256; a new binary never inherits a previous file's declaration. Unknown compatibility blocks installation, while an unknown duplicate does not contradict another known declaration.

Source configuration stores nonsecret authentication metadata and an authentication revision. `SourceCredentialStore` encrypts credentials, tokens and pending PKCE state with Android Keystore AES-GCM and source-ID associated data. HTTP Basic, Bearer, custom API-key headers and OAuth 2.0 are supported. OAuth supports S256 browser PKCE and Client Credentials, client_secret_basic/client_secret_post, refresh tokens, single-use state with a ten-minute expiry, and the exact callback `pl.ekim.fm1-flasher://oauth/callback`. Token POSTs refuse redirects. Resource authorization is confined to the configured source origin; GitHub uses api.github.com, and CDN redirects receive no source credentials. Background/catalog/artwork token refresh is serialized; compare-and-write prevents stale exchanges from restoring deleted or replaced credentials. Deferred browser callbacks are encrypted with the original state expiry and survive Activity recreation or process restart before state consumption. Process-local claims prevent duplicate dispatch. A terminal failed handoff clears the matching attempt and requires fresh login; interruption after state consumption never replays token exchange. Error bodies and callback codes are not copied into logs. A singleton Android operation logger serializes foreground/background diagnostic writes.

`PortableSources` uses the same built-in defaults as Android, with public HTTPS JSON catalogs, GitHub releases and direct FWSC sources. The portable repository persists source snapshots and attempt times in private files. Refresh runs while the app is in use. The Android SQLite scheduler, Keystore credentials and OAuth callbacks have no iOS counterpart in this build.

Protocol references: [GitHub releases](https://docs.github.com/en/rest/releases/releases), [GitHub assets](https://docs.github.com/en/rest/releases/assets), [OAuth 2.0](https://www.rfc-editor.org/rfc/rfc6749), [PKCE](https://www.rfc-editor.org/rfc/rfc7636).
