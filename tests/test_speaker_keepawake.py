import io
import os
import sys
import tempfile
import unittest
import wave
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "code"))

import speaker_keepawake as ka  # noqa: E402


class TestKeepAwake(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        os.environ["MUSICBOX_LOG_DIR"] = self.tmp.name
        ka.STATE_FILE = Path(self.tmp.name) / "state" / "keepawake.json"

    def tearDown(self):
        os.environ.pop("MUSICBOX_LOG_DIR", None)
        self.tmp.cleanup()

    def test_tone_is_faint_and_fades(self):
        w = wave.open(io.BytesIO(ka.tone_wav(-50.0)))
        self.assertEqual((w.getnchannels(), w.getsampwidth(), w.getframerate()), (1, 2, 44100))
        import array
        s = array.array("h", w.readframes(w.getnframes()))
        self.assertLessEqual(max(abs(x) for x in s), 104)  # -50 dBFS of 32767
        self.assertGreater(max(abs(x) for x in s), 90)
        self.assertEqual(s[0], 0)

    def test_level_steps_up_and_caps(self):
        self.assertEqual(ka.next_level(-30.0), -24.0)
        self.assertEqual(ka.next_level(-26.0), ka.MAX_DB)
        self.assertEqual(ka.load_level(), ka.START_DB)
        ka.save_level(-44.0)
        self.assertEqual(ka.load_level(), -44.0)

    def test_plays_only_when_idle_and_steps_up_after_a_drop(self):
        k = ka.KeepAwake({})
        played = []
        run = lambda cmd, **kw: played.append(cmd) or type("R", (), {"returncode": 0, "stderr": b""})()
        with patch.object(ka, "bluetooth_sink", return_value="bluez_sink.x"), \
             patch.object(ka, "mopidy_playing", return_value=True), patch.object(ka.subprocess, "run", run):
            k.tick()
        self.assertEqual(played, [])  # music playing: no tone
        with patch.object(ka, "bluetooth_sink", return_value="bluez_sink.x"), \
             patch.object(ka, "mopidy_playing", return_value=False), patch.object(ka.subprocess, "run", run):
            k.tick()
        self.assertEqual(len(played), 1)
        with patch.object(ka, "bluetooth_sink", return_value=None), \
             patch.object(ka, "mopidy_playing", return_value=False):
            k.tick()
        self.assertEqual(k.level, -24.0)
        self.assertEqual(ka.load_level(), -24.0)
        with patch.object(ka, "bluetooth_sink", return_value=None), \
             patch.object(ka, "mopidy_playing", return_value=False):
            k.tick()
        self.assertEqual(k.level, -24.0)  # still gone: no second step


if __name__ == "__main__":
    unittest.main()
