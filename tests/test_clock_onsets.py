import tempfile
import unittest
import wave
from pathlib import Path
from struct import pack

from tools.clock_onsets import analyze


class ClickTest(unittest.TestCase):
    def take(self, extra=None, skip=None):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "take.wav"
            audio = bytearray(48000 * 6 * 2)
            for channel, offset in enumerate((0, 96, 384)):
                for beat in range(4):
                    if skip != (channel, beat):
                        pos = 6 * (24000 * beat + offset) + channel * 2
                        audio[pos:pos+2] = pack("<h", 24000)
            if extra:
                audio[extra*6:extra*6+2] = pack("<h", 22000)
            with wave.open(str(path), "wb") as w:
                w.setparams((3, 2, 48000, 0, "NONE", ""))
                w.writeframes(audio)
            return analyze(path, 2, 1, 120, 4)

    def test_group_and_wired(self):
        report = self.take()
        self.assertEqual(2, report["usb"]["p95_ms"])
        self.assertEqual(8, report["group"]["max_ms"])

    def test_lost_or_extra(self):
        with self.assertRaises(ValueError):
            self.take(skip=(2, 1))
        with self.assertRaises(ValueError):
            self.take(extra=8000)

    def test_double_strike_after_80ms(self):
        with self.assertRaises(ValueError):
            self.take(extra=3840)
