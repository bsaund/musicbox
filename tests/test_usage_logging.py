"""Tests for usage logging: it must record scans and never break playback."""

import importlib
import json
import os
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest.mock import MagicMock, patch

_CODE = Path(__file__).resolve().parent.parent / "code"
if str(_CODE) not in sys.path:
    sys.path.insert(0, str(_CODE))

import usage_log  # noqa: E402


def _read(d, stream):
    p = Path(d) / (stream + ".jsonl")
    return [json.loads(l) for l in p.read_text().splitlines()] if p.exists() else []


class TestRecord(unittest.TestCase):
    def test_writes_json_lines(self):
        with tempfile.TemporaryDirectory() as d, patch.dict(os.environ, {"MUSICBOX_LOG_DIR": d}):
            self.assertTrue(usage_log.record("scans", "scan", barcode=570, folder="Kevin's Favorites/Raffi/Bananaphone"))
            usage_log.record("scans", "scan", barcode=1, kind="unknown")
            rows = _read(d, "scans")
        self.assertEqual([r["barcode"] for r in rows], [570, 1])
        self.assertEqual(rows[0]["folder"], "Kevin's Favorites/Raffi/Bananaphone")
        self.assertIsInstance(rows[0]["ts"], int)

    def test_never_raises_when_unwritable(self):
        with tempfile.TemporaryDirectory() as d:
            blocker = Path(d) / "file"
            blocker.write_text("x")  # a file where the directory should be
            with patch.dict(os.environ, {"MUSICBOX_LOG_DIR": str(blocker / "logs")}):
                self.assertFalse(usage_log.record("scans", "scan", barcode=1))

    def test_never_raises_on_odd_values(self):
        with tempfile.TemporaryDirectory() as d, patch.dict(os.environ, {"MUSICBOX_LOG_DIR": d}):
            self.assertTrue(usage_log.record("scans", "scan", obj=object()))


class FakeConfig:
    def __init__(self, mapping):
        self.mapping = mapping

    def lookup(self, barcode_id):
        return self.mapping.get(barcode_id)

    def __len__(self):
        return len(self.mapping)


def _import_player(music_dir):
    """Import barcode_player with evdev and the Mopidy client stubbed out."""
    fake_mp = MagicMock()
    stubs = {
        "evdev": types.ModuleType("evdev"),
        "mopidy_json_client": types.SimpleNamespace(MopidyClient=lambda: fake_mp),
    }
    with patch.dict(sys.modules, stubs), patch.dict(os.environ, {"MUSICBOX_MUSIC_DIR": music_dir}):
        sys.modules.pop("barcode_player", None)
        player = importlib.import_module("barcode_player")
    return player, fake_mp


class TestHandleScan(unittest.TestCase):
    """handle_scan must drive Mopidy exactly as the old inline loop did."""

    def setUp(self):
        self.music = tempfile.TemporaryDirectory()
        self.logs = tempfile.TemporaryDirectory()
        album = Path(self.music.name) / "Kevin's Favorites" / "Raffi" / "Bananaphone"
        album.mkdir(parents=True)
        for name in ["02 - Shake A Toe.mp3", "01 - Bananaphone.mp3", "._01 - Bananaphone.mp3", "cover.jpg"]:
            (album / name).write_bytes(b"")
        self.env = patch.dict(os.environ, {"MUSICBOX_LOG_DIR": self.logs.name})
        self.env.start()
        self.player, self.mp = _import_player(self.music.name)
        self.cfg = FakeConfig({570: "Kevin's Favorites/Raffi/Bananaphone", 100001: "Controls/Play"})

    def tearDown(self):
        self.env.stop()
        self.music.cleanup()
        self.logs.cleanup()

    def test_album_scan_plays_folder_in_order_and_logs(self):
        self.player.handle_scan(570, self.cfg)
        self.mp.tracklist.clear.assert_called_once()
        method, = self.mp.tracklist.mopidy_request.call_args[0]
        uris = self.mp.tracklist.mopidy_request.call_args[1]["uris"]
        self.assertEqual(method, "core.tracklist.add")
        self.assertEqual([u.rsplit("/", 1)[1] for u in uris], ["01%20-%20Bananaphone.mp3", "02%20-%20Shake%20A%20Toe.mp3"])
        self.mp.playback.play.assert_called_once()
        rows = _read(self.logs.name, "scans")
        self.assertEqual(rows[-1]["kind"], "album")
        self.assertEqual(rows[-1]["folder"], "Kevin's Favorites/Raffi/Bananaphone")

    def test_control_scan(self):
        self.player.handle_scan(100001, self.cfg)
        self.mp.playback.play.assert_called_once()
        self.mp.tracklist.clear.assert_not_called()
        self.assertEqual(_read(self.logs.name, "scans")[-1]["control"], "Play")

    def test_unknown_scan_does_nothing_but_log(self):
        self.player.handle_scan(42, self.cfg)
        self.mp.tracklist.clear.assert_not_called()
        self.mp.playback.play.assert_not_called()
        self.assertEqual(_read(self.logs.name, "scans")[-1]["kind"], "unknown")

    def test_scan_still_plays_when_logging_fails(self):
        with patch.dict(os.environ, {"MUSICBOX_LOG_DIR": "/proc/forbidden/logs"}):
            self.player.handle_scan(570, self.cfg)
        self.mp.playback.play.assert_called_once()


class TestPlaybackLogger(unittest.TestCase):
    def test_track_event_is_relative_path(self):
        stub = {"mopidy_json_client": types.SimpleNamespace(SimpleClient=object)}
        with tempfile.TemporaryDirectory() as d, patch.dict(sys.modules, stub), \
                patch.dict(os.environ, {"MUSICBOX_LOG_DIR": d, "MUSICBOX_MUSIC_DIR": "/home/pi/Dropbox/Music"}):
            sys.modules.pop("playback_logger", None)
            pl = importlib.import_module("playback_logger")
            uri = "file:///home/pi/Dropbox/Music/Kevin%27s%20Favorites/Raffi/Bananaphone/08%20-%20C-A-N-A-D-A.mp3"
            pl.on_event("track_playback_ended", tl_track={"tlid": 7, "track": {"uri": uri, "name": "C-A-N-A-D-A", "length": 150000}}, time_position=12000)
            pl.on_event("options_changed")  # ignored
            rows = _read(d, "playback")
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0]["path"], "Kevin's Favorites/Raffi/Bananaphone/08 - C-A-N-A-D-A.mp3")
        self.assertEqual(rows[0]["time_position"], 12000)


class TestUploader(unittest.TestCase):
    def test_many_events_one_upload(self):
        import threading
        import time
        stub = {"mopidy_json_client": types.SimpleNamespace(SimpleClient=object)}
        with patch.dict(sys.modules, stub):
            sys.modules.pop("playback_logger", None)
            pl = importlib.import_module("playback_logger")
        calls = []
        done = threading.Event()
        up = pl.Uploader(delay_s=0.2, run=lambda: (calls.append(1), done.set()))
        for _ in range(5):
            up.poke()
            time.sleep(0.02)
        self.assertTrue(done.wait(2))
        time.sleep(0.3)
        self.assertEqual(len(calls), 1)

    def test_failed_upload_is_swallowed(self):
        stub = {"mopidy_json_client": types.SimpleNamespace(SimpleClient=object)}
        with patch.dict(sys.modules, stub):
            sys.modules.pop("playback_logger", None)
            pl = importlib.import_module("playback_logger")
        def boom():
            raise RuntimeError("offline")
        pl.Uploader(delay_s=0, run=boom)._fire()  # must not raise


if __name__ == "__main__":
    unittest.main()
