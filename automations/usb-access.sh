#!/usr/bin/env bash
# Run as the emulator user. Grant an ACL only on the current ROM node.
set -euo pipefail
port=${1:?Supply physical port, e.g. 3-5}
[[ $port =~ ^[0-9]+-[0-9]+(\.[0-9]+)*$ && $EUID != 0 ]] || exit 2
p=/sys/bus/usb/devices/$port
last=''
deadline=$((SECONDS + 2700))
while (( SECONDS < deadline )); do
    if [[ -r $p/idVendor && $(<"$p/idVendor") == 4c4a && $(<"$p/idProduct") == 8057 ]]; then
        dev=$(<"$p/devnum")
        node=$(printf '/dev/bus/usb/%03d/%03d' "$(<"$p/busnum")" "$dev")
        if [[ $node != "$last" && -c $node && ! -w $node ]]; then
            sudo -v
            [[ $(<"$p/devnum") == "$dev" && $(<"$p/idVendor") == 4c4a && $(<"$p/idProduct") == 8057 ]]
            sudo -n /usr/bin/setfacl -m "u:$EUID:rw" "$node"
            echo "ROM $port $node"
            last=$node
        fi
    fi
    sleep 0.25
done
