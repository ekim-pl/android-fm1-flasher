import unittest

from banks import compare, parse


def example(channel=0, changed=()):
    data = bytearray(4096)
    for position in changed:
        data[128 * position + 127] = 1
    return bytes([240, 67, channel, 9, 32, 0]) + data + bytes([-sum(data) & 127, 247])


class BanksTest(unittest.TestCase):
    def test_positions(self):
        self.assertEqual(compare(example(), example(10, (0, 7, 31))), ["01", "08", "32"])
        self.assertEqual(compare(example(), example(12)), [])

    def test_invalid_frame(self):
        raw = example()
        for bad in (raw[:-1], raw + raw, raw[:-2] + bytes([1, 247]), example(16),
                    raw[:6] + b"\x80" + raw[7:]):
            with self.assertRaises(ValueError):
                parse(bad)
