#!/usr/bin/env bash
# Launch a dedicated AVD. Do not select devices by bus/device number across resets.
set -euo pipefail
port=${1:?Supply the USB port from sysfs, e.g. 3-5}
[[ $port =~ ^([0-9]+)-([0-9]+(\.[0-9]+)*)$ ]] || exit 2
bus=${BASH_REMATCH[1]}
route=${BASH_REMATCH[2]}
[[ -d /sys/bus/usb/devices/$port ]] || { echo 'Connect FM-1 first' >&2; exit 1; }
[[ ${ANDROID_SERIAL:-} =~ ^emulator-([0-9]+)$ ]] || { echo 'Set ANDROID_SERIAL' >&2; exit 2; }
console=${BASH_REMATCH[1]}
(( console >= 5554 && console <= 5682 && console % 2 == 0 )) || exit 2
if adb devices | grep -q "^$ANDROID_SERIAL[[:space:]]"; then
    echo "$ANDROID_SERIAL already in use" >&2
    exit 1
fi
exec "${ANDROID_HOME:?}/emulator/emulator" -avd "${FM1_AVD:-FM1_USB_API36}" -port "$console" \
    -no-snapshot -no-audio -no-metrics -gpu auto -no-boot-anim -writable-system \
    -usb-passthrough "vendorid=0x4c4a,productid=0x8057,hostbus=$bus,hostport=$route"
