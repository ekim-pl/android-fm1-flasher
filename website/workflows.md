# Build and publish FM-1 Flasher

The [Actions dashboard](https://github.com/ekim-pl/android-fm1-flasher/actions) shows the revision and result for each build. Use the [workflow reference](../publication/github-actions.txt) for inputs, environment settings and recovery commands.

## Android builds

| Workflow | Output |
| --- | --- |
| `android-ci.yml` | Tests and release tooling checks |
| `android-nightly.yml` | A numbered prerelease for testers |
| `fdroid-release.yml` | A signed APK without Firebase |
| `google-play.yml` | A signed Android App Bundle |
| `android-release.yml` | The combined release build |

For a stable release, verify CI on the intended commit and create the version tag there. Dispatch the release workflow from the default branch and supply the existing tag. Tag creation alone does not publish an app.

## Publish existing artifacts

Use `android-publish.yml` with the original build run IDs to publish verified APKs. Check the commit, tag, signing identity and checksums before retrying a failed publication. Google Play internal upload and production promotion are separate operations.

## iPhone builds

The macOS workflow `ios-build.yml` creates an unsigned device IPA. Attach the IPA, its checksum and iOS build manifest to the release for the same commit. See [local verification and signing](../docs/ios/iphone.md).

## Website and F-Droid

The [Pages workflow](pages.md) publishes documentation and both configured F-Droid indexes in one deployment. A documentation update leaves the app version unchanged.
