"""Compare two local Yamaha VMEM dumps. No MIDI access or file writes."""
import argparse
from pathlib import Path


def parse(raw: bytes) -> bytes:
    if (len(raw) != 4104 or raw[:2] != b"\xf0\x43" or raw[2] > 15 or
            raw[3:6] != b"\x09\x20\x00" or raw[-1] != 247 or max(raw[6:-1]) > 127
            or sum(raw[6:-1]) & 127):
        raise ValueError("Invalid 4104-byte Yamaha DX7 bank or checksum")
    return raw[6:-2]


def compare(first: bytes, second: bytes) -> list[str]:
    a, b = parse(first), parse(second)
    return [f"{i // 128 + 1:02d}" for i in range(0, 4096, 128) if a[i:i+128] != b[i:i+128]]


def read(path):
    with path.open("rb") as file:
        return file.read(4105)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("before", type=Path)
    parser.add_argument("after", type=Path)
    args = parser.parse_args()
    try:
        changed = compare(read(args.before), read(args.after))
    except (ValueError, OSError):
        parser.error("Cannot read two valid DX7 SYX banks")
    print(" ".join(changed) if changed else "OK")
    return int(bool(changed))


if __name__ == "__main__":
    raise SystemExit(main())
