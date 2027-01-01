FM-1 Flasher 0.31.0 — base versionCode 76
Application ID: pl.ekim.fm1_flasher. Android 14+; target/compile SDK 36.
Languages: English, Polish, Simplified Chinese, Japanese. Publisher: Ekim (ekim-pl).

See github-release-0.31.0.txt for stable release notes.
Android checks FM-1 memory and updater compatibility before installation.
The SHRUB editor supports Live and bank edits for detected controls and LFO drawings.

EARLIER DEVELOPMENT BUILDS
Version 0.21.0 adds Firmware Discovery in the Library. Open saved HTML
installers, search a public page or GitHub repository, check build records
and save individual packages for offline use.

Version 0.20.0 adds Recovery Assistant under Devices. Review supported
FM-1 loader transfers and staged installations from OPEN. Each write
requires separate confirmation in Tasks. Back up your data first.

Version 0.19.0 adds Flash Analyzer to the Library. Open firmware packages
and full flash backups offline, compare sectors and inspect data overlaps.
Analysis reads local files without sending USB or MIDI commands.

Version 0.18.0 adds Smart Flash to the FM-1 installation review. It checks
the embedded writer and image size, explains likely verification failures
and supports verified stock and OPEN targets from FM-1 OPEN.
See docs/user-guide.md and docs/verification.md for tested paths.

Version 0.17.0 adds Android sound libraries and bank transfers for InfeKt,
SUPER16 and SHRUB alongside DX7. Save a backup before writing to hardware.
Live control can load, edit and save individual InfeKt and SHRUB sounds.
Loading replaces unsaved edits. SUPER16 exposes mixer, tempo, JAM and panel
controls. Its sample parameters are edited in the bank file.
DanZai firmware downloads use the official installers, including STREETS.
Hardware verification of the new MIDI features is pending.

Version 0.16.0 adds the experimental Android MIDI Hub for up to three
USB or BLE outputs. ROM tools reject interrupted M-Flasher backups and
recheck the recovery copy before erasing. Firmware detection supports
longer FWSC identities and backup filenames include recognized firmware.

Version 0.15.1 adds an experimental X/Y MIDI controller for FM-1 on Android.
Open Devices → Touch panel → X/Y · MIDI CC. Choose a MIDI channel and
assign each axis by name for V15, V16 or Open, or enter CC numbers directly.

Version 0.15.0 adds an experimental USB touch panel on Android. Enable
Experimental features, open Devices and select Touch panel. The available
functions depend on the firmware. FOMAJAM 0.1.12 supports display only
over Big Screen v2. The USB panel is unavailable on iPhone.

Version 0.14.3 adds Popularity sorting for filtered firmware groups on Android
and iPhone. The last valid ranking and sort preference survive offline restarts.
Package details now show a square cover and a source dropdown with color markers.
Technical details separate package identifiers, SHA-256 and catalog license terms.

Version 0.14.2 opens https://ekim-pl.github.io/ when you tap the Ekim logo
on Android or iPhone. About now credits the projects behind firmware catalogs,
recovery tools, DX7 banks and the interface font.

Version 0.14.1 introduced full-page firmware posters, inline choices, source
priority and Awesome Mutant to the shared ekiM interface.
The experimental iPhone build 0.21.0 (66) is unsigned and needs local signing before installation.
It supports public catalogs, FWSC imports, FM-1 queues and DX7 bank files.
See docs/ios/iphone.md for installation and hardware acceptance steps.

Android 0.14.0 introduced the shared ekiM interface with light and dark themes,
a dedicated DX7 banks tab, library counters, language and theme dropdowns,
and an update icon. It also includes Awesome FM-1 and Mutant Cloud sources.

PREVIOUS VERSIONS
Android 0.13.2 adds one-hour and one-day retention options for flash history
and diagnostic logs. Each dropdown has a manual clear button with confirmation.
This build also removes the old Android Views interface and fixes tab selection
during startup.

Android 0.13.1 keeps the firmware count visible while scrolling. When search or
filters narrow the list, the header shows the number of matches and the total
for the current tab. A downloaded copy of a catalog entry counts once.

Android 0.13.0 adds offline DX7 bank management, voice editing, A–D sets and
community catalogs. USB MIDI bank transfers on FM-1 V016 remain experimental
pending hardware acceptance. See docs/dx7-verification.md.
ROM tools include firmware previews, Linux backup exchange, m-bootloader 3.1
and separate results for memory verification and instrument restart.

After merging the tested source, dispatch from main with
  gh workflow run android-nightly.yml --ref main
The workflow publishes 0.31.0-nightly.N with versionCode 1000000 + N and
triggers GitHub Pages to update the signed F-Droid Nightly repository.
Nightly includes test Firebase and shares the stable application ID. Back up
local data before switching channels. Returning to stable may require uninstalling.
Published artifacts and checksums are available at
https://github.com/ekim-pl/android-fm1-flasher/releases
Previous release validation: qa/0.10.1.txt.
Historical reports describe only the artifacts and checks recorded at their time.

DISTRIBUTIONS
- Debug: signed developer APK, test Firebase and persistent developer certificate.
- F-Droid: signed release APK without Firebase/Google Play services. The APK is
  published on GitHub; this does not mean inclusion in the official F-Droid catalog.
  Pages can publish a signed index when configured; see fdroid/repository.md.
- Google Play: signed AAB with production Firebase; upload to internal testing and
  promotion to production use separate workflows and existing bundle provenance.
Firebase-enabled builds default to usage statistics on, with a Settings opt-out.
The three Android distributions share an application ID and require compatible
signing for in-place upgrades. PR preview APKs have a separate application ID.
- iPhone: a separate macOS workflow builds an unsigned IPA. Download it from
  the matching Nightly release and sign locally. See docs/ios/iphone.md.

BUILD AND PUBLICATION
Use JDK 17, Android SDK 36, Build Tools 35.0.0 and the checked-in Gradle wrapper.
  python3 tools/sync-resources.py --check
  ./gradlew :shared:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
Production builds also run the pinned V15/V16 integration tests. See MIGRATION.md.
For a separately authorized stable release, wait for trusted API34/36 CI.
Set VERSION_NAME to the Gradle versionName, create the immutable v$VERSION_NAME
tag on the tested commit and dispatch from main with
  gh workflow run android-release.yml --ref main -f tag="v${VERSION_NAME:?}"
The combined workflow builds all three variants and publishes the debug/F-Droid
APKs with manifests and SHA256SUMS. The Play AAB remains in the Actions artifact.
Upload/promote that same verified AAB with google-play-upload.yml and
promote-production.yml. Detailed inputs/recovery: github-actions.txt.
Publication status is established by GitHub/Play results, not by this source file.

DOCUMENTATION AND STORE MATERIALS
See docs/user-guide.md, docs/dx7-banks.md and docs/verification.md for experimental features.
about/app*.md are bundled offline About documents; about/README.md serves the website.
Privacy text is synchronized across Markdown, Android resources and static HTML.
fastlane/metadata/android/{en-US,pl-PL,zh-CN}/ contains store listings and historical changelogs.
Store screenshots show 0.10.0. The X/Y guide shows 0.15.1 on an Android 14 emulator.
Build and check the website with scripts/build_site.py and scripts/check_site.py
using website/requirements.txt. Deployment occurs from main.

VALIDATION BOUNDARIES
ROM trials covered one physical FM-1 and selected firmware combinations.
Full Android reconnection, SMK-37 hardware, X/Y MIDI response and physical
iPhone tests remain open. See docs/verification.md for scope and evidence.
Store forms, signing continuity and any required physical connectedDevice service
video remain separate from CI. See test-checklist.txt and play-console.json.
