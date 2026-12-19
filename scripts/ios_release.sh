#!/usr/bin/env bash
# Run only on an ephemeral, protected macOS runner. Never enable xtrace.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
mode=${1:?guard | verify DIRECTORY | archive | export | available | upload}
if [[ $mode == verify ]]; then
  exec python3 scripts/ios_release.py verify "${2:?release directory}"
fi
[[ ${GITHUB_REF:-} == refs/heads/main && ${GITHUB_EVENT_NAME:-} == workflow_dispatch &&
   ${GITHUB_RUN_ATTEMPT:-} == 1 && ${PRIVATE_RELEASE:-} == true &&
   ${SOURCE_SHA:?} == "${GITHUB_SHA:?}" && $(git rev-parse HEAD) == "$SOURCE_SHA" ]] ||
  { echo "Expected first dispatch from private main at approved SHA" >&2; exit 1; }

if [[ $mode == guard ]]; then
  [[ $(gh api "repos/${GITHUB_REPOSITORY:?}" --jq .private) == true &&
     $(gh api "repos/$GITHUB_REPOSITORY/commits/main" --jq .sha) == "$SOURCE_SHA" ]] ||
    { echo "Private main or approved SHA changed" >&2; exit 1; }
  exit 0
fi

tmp=$(mktemp -d "${RUNNER_TEMP:?}/sign.XXXXXXXX")
out="$RUNNER_TEMP/release"
keychain="$tmp/sign.keychain-db"
installed=
cleanup() {
  if [[ -n $installed ]]; then rm -f "$installed"; fi
  if [[ -e $keychain ]]; then security delete-keychain "$keychain"; fi
  rm -rf "$tmp"
}
trap cleanup EXIT

if [[ $mode == available || $mode == upload ]]; then
  [[ ${ASC_KEY_ID:?} =~ ^[A-Z0-9]{10}$ && -n ${ASC_ISSUER_ID:?} ]]
  export API_PRIVATE_KEYS_DIR="$tmp/private_keys"
  mkdir "$API_PRIVATE_KEYS_DIR"
  export ASC_KEY_PATH="$API_PRIVATE_KEYS_DIR/AuthKey_$ASC_KEY_ID.p8"
  printf '%s' "${ASC_KEY_P8_BASE64:?}" | base64 -D > "$ASC_KEY_PATH"
  unset ASC_KEY_P8_BASE64
  python3 scripts/ios_release.py available
  if [[ $mode == available ]]; then exit 0; fi
  python3 scripts/ios_release.py verify "$out"
  ipa="$out/FM1Flasher.ipa"
  auth=(-apiKey "$ASC_KEY_ID" -apiIssuer "$ASC_ISSUER_ID")
  xcrun altool --validate-app -f "$ipa" -t ios --apiKey "$ASC_KEY_ID" --apiIssuer "$ASC_ISSUER_ID"
  python3 scripts/ios_release.py available
  python3 scripts/ios_release.py verify "$out"
  if ! (cd "$tmp" && xcrun iTMSTransporter -m upload -assetFile "$ipa" "${auth[@]}"); then
    echo "Upload uncertain. Check processing status manually. Never retry automatically." >&2
    python3 scripts/ios_release.py available
    exit 1
  fi
  exit 0
fi

[[ $mode == archive || $mode == export ]] || exit 2
pass=$(openssl rand -hex 32)
security create-keychain -p "$pass" "$keychain"
security set-keychain-settings -lut 3600 "$keychain"
security unlock-keychain -p "$pass" "$keychain"
security list-keychains -d user -s "$keychain" "$HOME/Library/Keychains/login.keychain-db"
printf '%s' "${IOS_P12_BASE64:?}" | base64 -D > "$tmp/sign.p12"
security import "$tmp/sign.p12" -k "$keychain" -P "${IOS_P12_PASSWORD:?}" -T /usr/bin/codesign
security set-key-partition-list -S apple-tool:,apple:,codesign: -s -k "$pass" "$keychain" >/dev/null
identity=$(security find-identity -v -p codesigning "$keychain" | awk '/"Apple Distribution: / {print $2}')
[[ $identity =~ ^[A-F0-9]{40}$ ]] || { echo "Expected one Apple Distribution identity"; exit 1; }
# Xcode uses the identity selector. Verify the profile and signed products against
# the single distribution certificate from the isolated signing keychain.
security find-certificate -a -c "Apple Distribution:" -p "$keychain" > "$tmp/distribution.pem"
[[ $(grep -c '^-----BEGIN CERTIFICATE-----' "$tmp/distribution.pem") == 1 ]] ||
  { echo "Expected one Apple Distribution certificate"; exit 1; }
openssl x509 -in "$tmp/distribution.pem" -outform DER -out "$tmp/distribution.der"
printf '%s' "${IOS_PROFILE_BASE64:?}" | base64 -D > "$tmp/sign.mobileprovision"
unset IOS_P12_BASE64 IOS_PROFILE_BASE64 IOS_P12_PASSWORD
security cms -D -i "$tmp/sign.mobileprovision" > "$tmp/profile.plist"
PROFILE_UUID=$(python3 scripts/ios_release.py options "$tmp" "$identity")
export PROFILE_UUID
profiles="$HOME/Library/Developer/Xcode/UserData/Provisioning Profiles"
mkdir -p "$profiles"
[[ ! -e "$profiles/$PROFILE_UUID.mobileprovision" ]]
installed="$profiles/$PROFILE_UUID.mobileprovision"
cp "$tmp/sign.mobileprovision" "$installed"
archive="$RUNNER_TEMP/FM1Flasher.xcarchive"
if [[ $mode == archive ]]; then
  (cd iosApp && xcodegen generate --spec project.yml)
  xcodebuild archive -project iosApp/FM1Flasher.xcodeproj -scheme FM1Flasher \
    -configuration Release -destination 'generic/platform=iOS' -archivePath "$archive" \
    CODE_SIGN_STYLE=Manual CODE_SIGN_IDENTITY="Apple Distribution" DEVELOPMENT_TEAM="$IOS_TEAM_ID" \
    PROVISIONING_PROFILE_SPECIFIER="$PROFILE_UUID" CURRENT_PROJECT_VERSION="$BUILD_NUMBER"
fi
python3 scripts/ios_release.py inspect "$archive/Products/Applications/FM1Flasher.app" "$tmp/distribution.der"
if [[ $mode == archive ]]; then exit 0; fi
xcodebuild -exportArchive -archivePath "$archive" -exportPath "$tmp/export" \
  -exportOptionsPlist "$tmp/ExportOptions.plist"
mkdir "$out"
cp "$tmp/export/FM1Flasher.ipa" "$out/"
ditto -x -k "$out/FM1Flasher.ipa" "$tmp/unpacked"
python3 scripts/ios_release.py inspect "$tmp/unpacked/Payload/FM1Flasher.app" "$tmp/distribution.der" "$out"
test -d "$archive/dSYMs/FM1Flasher.app.dSYM"
ditto -c -k --keepParent "$archive/dSYMs" "$out/dSYMs.zip"
