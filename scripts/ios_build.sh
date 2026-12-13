#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:-}
case "$mode" in
  check|simulator|device) ;;
  *) echo 'Usage: ios_build.sh check|simulator|device' >&2; exit 2 ;;
esac
trap 'echo "iOS $mode failed at line $LINENO" >&2' ERR
[[ $(uname -s) == Darwin && $(uname -m) == arm64 ]] || { echo "Requires macOS arm64" >&2; exit 1; }
for tool in java xcodebuild xcodegen xcrun python3 shasum unzip; do
  command -v "$tool" || { echo "Missing $tool" >&2; exit 1; }
done
if [[ $mode == check ]]; then
  java -version
  java -version 2>&1 | grep 'version "17\.'
  ./gradlew --version
  xcodebuild -version
  xcrun --sdk iphoneos --show-sdk-version
  xcodegen --version
  [[ -f ${ANDROID_HOME:?}/platforms/android-36/android.jar ]] || { echo "Missing Android SDK 36" >&2; exit 1; }
  exit 0
fi

(cd iosApp && xcodegen generate --spec project.yml)
project=iosApp/FM1Flasher.xcodeproj
xcodebuild -list -project "$project"
xcodebuild -list -json -project "$project" | python3 -c '
import json,sys
if "FM1Flasher" not in json.load(sys.stdin)["project"]["schemes"]: sys.exit("Missing FM1Flasher scheme")'
temp=$(mktemp -d "${RUNNER_TEMP:?}/fm1-$mode.XXXXXXXX")
build=(xcodebuild -project "$project" -scheme FM1Flasher -configuration Debug -derivedDataPath "$temp/DerivedData")
if [[ $mode == simulator ]]; then
  ./gradlew :shared:iosSimulatorArm64Test --stacktrace
  python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
reports = Path("shared/build/test-results/iosSimulatorArm64Test").glob("TEST-*.xml")
suites = (ET.parse(report).getroot() for report in reports)
count = sum(int(s.get("tests")) - int(s.get("skipped", "0")) for s in suites)
if not count:
    raise SystemExit("No Kotlin/Native tests ran")
print(f"Kotlin/Native tests: {count}")
PY
  "${build[@]}" -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' ARCHS=arm64 build
  xcodebuild -project "$project" -scheme FM1Flasher -showdestinations | tee "$temp/destinations"
  simulator=$(python3 - "$temp/destinations" <<'PY'
import re,sys
for line in open(sys.argv[1]):
    match = re.search(r'\bid:\s*([A-Fa-f0-9-]{36})', line)
    if match and "platform:iOS Simulator" in line and "name:iPhone" in line and "x86_64" not in line:
        print(match[1])
        break
else:
    sys.exit("No available iPhone Simulator")
PY
)
  "${build[@]}" -destination "platform=iOS Simulator,id=$simulator" -only-testing:FM1FlasherTests \
    -resultBundlePath "$temp/Tests.xcresult" test
  xcrun xcresulttool get test-results tests --path "$temp/Tests.xcresult" > "$temp/tests.json"
  python3 - "$temp/tests.json" <<'PY'
import json,sys
def passed(nodes):
    for node in nodes:
        if node.get("result") == "Passed":
            yield node["name"].split("(")[0]
        yield from passed(node.get("children", []))
missing = {"testBackgroundWithoutFinalReply", "testExpiredBackgroundTime"} - set(passed(json.load(open(sys.argv[1]))["testNodes"]))
if missing:
    sys.exit(f"Missing XCTest passes: {missing}")
PY
else
  "${build[@]}" -sdk iphoneos -destination 'generic/platform=iOS' ARCHS=arm64 \
    ENABLE_DEBUG_DYLIB=NO CODE_SIGNING_ALLOWED=NO build
  header="composeApp/build/xcode-frameworks/Debug/iphoneos$(xcrun --sdk iphoneos --show-sdk-version)/FM1Compose.framework/Headers/FM1Compose.h"
  test -s "$header"
  grep -E 'PortableAppBackend|initWithMidi:|backgroundTimeExpired|SysExAssembler' "$header"
  app="$temp/DerivedData/Build/Products/Debug-iphoneos/FM1Flasher.app"
  python3 scripts/ios_package.py "$app" "$RUNNER_TEMP/ios-out"
  (cd "$RUNNER_TEMP/ios-out" && unzip -tq FM1Flasher-unsigned.ipa && shasum -a 256 -c SHA256SUMS)
fi
