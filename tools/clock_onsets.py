"""Measure simultaneous dry click tracks in one interleaved PCM16 WAV file."""
import argparse
import array
import json
import math
import statistics
import sys
import wave


def clicks(wav):
    channels = wav.getnchannels()
    rate = wav.getframerate()
    quiet = max(1, round(rate * .010))
    last_loud = [-quiet - 1] * channels
    attacks = [[] for _ in range(channels)]
    start = 0
    while True:
        pcm = array.array("h", wav.readframes(rate))
        if not pcm:
            break
        if sys.byteorder != "little":
            pcm.byteswap()
        for i, times in enumerate(attacks):
            for frame, sample in enumerate(pcm[i::channels], start):
                # Rearm after 10 ms below -24 dBFS, including across chunk boundaries.
                if abs(sample) >= 2048:
                    if frame - last_loud[i] > quiet:
                        times.append(frame)
                    last_loud[i] = frame
        start += len(pcm) // channels
    return attacks


def analyze(path, usb, ble, bpm, beats):
    if min(usb, ble) < 0 or not 1 <= usb + ble <= 3 or not 40 <= bpm <= 240 or beats < 1:
        raise ValueError("Expected 1–3 outputs, 40–240 BPM and a positive beat count")
    with wave.open(str(path), "rb") as wav:
        if wav.getnchannels() != usb + ble or wav.getsampwidth() != 2:
            raise ValueError("Use PCM16 WAV with one channel per instrument, USB first")
        rate = wav.getframerate()
        times = clicks(wav)
    origin = min((t[0] for t in times if t), default=0)
    for i, t in enumerate(times):
        if len(t) != beats:
            raise ValueError(f"Channel {i+1}: expected {beats} attacks, found {len(t)}")
        for j, frame in enumerate(t):
            if abs((frame - origin) * bpm / (60 * rate) - j) >= .5:
                raise ValueError(f"Channel {i+1}: missing, extra or displaced attack near beat {j+1}")

    def summary(tracks):
        spread = [1000 * (max(group) - min(group)) / rate for group in zip(*tracks)]
        return dict(first_ms=spread[0], median_ms=statistics.median(spread),
                    p95_ms=sorted(spread)[math.ceil(.95 * beats)-1], max_ms=max(spread))

    report = {"beats": beats, "group": summary(times), "pairs": {}}
    if usb:
        report["usb"] = summary(times[:usb])
    if ble:
        report["ble"] = summary(times[usb:])
    for i in range(len(times)):
        for j in range(i+1, len(times)):
            delta = [1000 * (b-a) / rate for a, b in zip(times[i], times[j])]
            drift = None
            if beats >= 2*bpm:
                drift = statistics.median(delta[-bpm:]) - statistics.median(delta[:bpm])
            report["pairs"][f"{j+1} minus {i+1}"] = dict(median_ms=statistics.median(delta),
                                                         drift_ms=drift)
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("path")
    for option in ("usb", "ble", "bpm", "beats"):
        parser.add_argument("--"+option, type=int, required=True)
    print(json.dumps(analyze(**vars(parser.parse_args())), indent=2))
