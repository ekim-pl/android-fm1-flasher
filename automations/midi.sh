#!/usr/bin/env bash
# Linux host only. The Android emulator is filtered to the ROM device.
set -euo pipefail
cd "$(dirname "$0")/.."
port=${1:?Supply the physical USB port, e.g. 3-5}
[[ $port =~ ^[0-9]+-[0-9]+(\.[0-9]+)*$ ]] || exit 2
p=/sys/bus/usb/devices/$port
locate_fm1() {
    local node card
    node=$(printf '%03d/%03d' "$(<"$p/busnum")" "$(<"$p/devnum")")
    [[ $(amidi -l | grep -c 'hw:') == 1 ]] || { echo "Expected one MIDI port" >&2; return 1; }
    card=$(amidi -l | sed -nE 's/^IO +hw:([0-9]+),0,0 +.*/\1/p')
    [[ $card =~ ^[0-9]+$ && $(<"/proc/asound/card$card/usbbus") == "$node" ]] || return 1
    printf '%s: %s:%s %s\n' "$node" "$(<"$p/idVendor")" "$(<"$p/idProduct")" "$(<"$p/product")"
    device=hw:$card,0,0
}
locate_fm1
first=$device
number=$(<"$p/devnum")
stdlib=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}"/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib -name 'kotlin-stdlib-2.2.21.jar' -print -quit)
packet=$(timeout 4 amidi -p "$device" -S 'F0 00 32 45 00 00 00 40 7F F7' -d -t 1.2 |
    grep -E '^F0 00 32 45 (.. )+F7$') || { echo 'No MIDI identity' >&2; exit 1; }
identity=$(java -cp "shared/build/libs/shared-jvm.jar:$stdlib" automations/Fm1MidiIdentity.java "$packet")
echo "$identity"
if [[ $# == 1 ]]; then exit 0; fi
[[ $# == 3 && $2 == --enter-rom && $3 =~ ^FM-1_[0-9]+$ && "$identity" == "MIDI identity: $3" ]] ||
    { echo "Expected --enter-rom FM-1_<current version>" >&2; exit 2; }
locate_fm1
[[ $first == "$device" && $number == "$(<"$p/devnum")" ]]
amidi -p "$device" -S 'F0 22 24 35 7D F7'
for ((i=0;i<60;i++)); do
    sleep 0.3
    if [[ -r "$p/idVendor" && $(<"$p/idVendor") == 4c4a && $(<"$p/idProduct") == 8057 && $(<"$p/devnum") != "$number" ]]; then
        echo 'ROM 4c4a:8057'
        exit 0
    fi
done
echo 'No new ROM endpoint on this port' >&2
exit 1
