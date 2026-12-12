#!/usr/bin/env bash
# Optional for Google APIs userdebug AVDs lacking USB Host. Never target a phone.
set -euo pipefail
[[ ${ANDROID_SERIAL:-} =~ ^emulator-[0-9]+$ ]] || exit 2
target=(adb -s "$ANDROID_SERIAL")
has_host() {
    "${target[@]}" shell pm list features | grep -Fx 'feature:android.hardware.usb.host'
}
if has_host; then exit 0; fi
if [[ ${1:-} != --enable || $("${target[@]}" shell getprop ro.build.type) != userdebug ||
      $("${target[@]}" shell getprop ro.boot.qemu.avd_name) != "${FM1_AVD:-FM1_USB_API36}" ]]; then
    echo 'Missing USB Host. Use --enable only on the dedicated userdebug AVD before testing.' >&2
    exit 1
fi
"${target[@]}" root
"${target[@]}" wait-for-device
trap '"${target[@]}" unroot' EXIT
"${target[@]}" shell -T 'sh -e' <<'ANDROID'
src=/vendor/etc/permissions/extra_feature.xml
test -f "$src"
tmp=$(mktemp /data/local/tmp/fm1-usb.XXXXXX)
sed '/<\/permissions>/i\    <feature name="android.hardware.usb.host" />' "$src" > "$tmp"
grep -q 'android.hardware.usb.host' "$tmp"
chmod 0644 "$tmp"
chcon "$(ls -Z "$src" | awk '{print $1}')" "$tmp"
mount --bind "$tmp" "$src"
stop
start
ANDROID
for ((i=0;i<30;i++)); do
    sleep 2
    if has_host; then exit 0; fi
done
echo 'USB Host missing after service restart. Check the AVD image.' >&2
exit 1
