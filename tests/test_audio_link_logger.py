import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "code"))

import audio_link_logger as al  # noqa: E402

SINKS = (
    "0\talsa_output.platform-bcm2835_audio.digital-stereo\tmodule-alsa-card.c\ts16le 2ch 44100Hz\tSUSPENDED\n"
    "1\talsa_output.platform-bcm2835_audio.analog-stereo\tmodule-alsa-card.c\ts16le 2ch 48000Hz\tRUNNING\n"
    "2\tbluez_sink.00_11_22_33_44_55.a2dp_sink\tmodule-bluez5-device.c\ts16le 2ch 44100Hz\tIDLE\n"
)


class TestAudioLink(unittest.TestCase):
    def test_parse_sinks_hides_addresses(self):
        self.assertEqual(al.parse_sinks(SINKS),
                         {"hdmi": "SUSPENDED", "analog": "RUNNING", "bluetooth": "IDLE"})

    def test_changes(self):
        old = {"analog": "RUNNING", "bluetooth": "RUNNING"}
        new = {"analog": "RUNNING", "hdmi": "SUSPENDED"}
        self.assertEqual(al.changes(old, new), [("bluetooth", "GONE"), ("hdmi", "SUSPENDED")])
        self.assertEqual(al.changes(new, new), [])


if __name__ == "__main__":
    unittest.main()
