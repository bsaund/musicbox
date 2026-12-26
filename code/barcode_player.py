#!/usr/bin/env python3

import evdev
import json
import logging
import pathlib
import sys
import time
import urllib.parse
from os import path

from mopidy_json_client import MopidyClient

from musicbox_paths import music_root, scanner_device_path

try:
    from usage_log import record as _record_usage
except Exception:  # logging is optional; never let it stop the scanner
    def _record_usage(*args, **kwargs):
        return False

if not logging.root.handlers:
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s %(levelname)s %(message)s",
        datefmt="%Y-%m-%dT%H:%M:%S",
        stream=sys.stderr,
    )
logger = logging.getLogger(__name__)

BARCODE_SCANNER_FILEPATH = scanner_device_path()

BASE_FP = music_root()
CONFIG_FILENAME = ".barcode_config"
MUSIC_EXTENSIONS = [".mp3", ".m4a"]

try:
    mp = MopidyClient()
except Exception:
    logger.exception("Failed to create Mopidy client (is Mopidy running?)")
    raise

BARCODE_CONTROLS = {
    "Pause": lambda playback: playback.pause(),
    "Play": lambda playback: playback.play(),
    "Previous": lambda playback: playback.previous(),
    "Next": lambda playback: playback.next(),
}


def load_config_file():
    fp = pathlib.Path(BASE_FP) / CONFIG_FILENAME
    if not fp.exists():
        logger.warning("Config file does not exist: %s", fp)
        return {}
    with fp.open() as f:
        cfg = json.load(f)
    out = {int(k): v for k, v in cfg.items()}
    logger.info("Loaded %d barcode entries from %s", len(out), fp)
    return out


class BarcodeConfig:
    """Barcode-to-folder mapping that reloads when the synced config file changes."""

    def __init__(self):
        self._fp = pathlib.Path(BASE_FP) / CONFIG_FILENAME
        self._mtime = None
        self._cfg = {}
        self.refresh()

    def _current_mtime(self):
        try:
            return self._fp.stat().st_mtime
        except OSError:
            return None

    def refresh(self):
        mtime = self._current_mtime()
        if mtime == self._mtime:
            return
        try:
            self._cfg = load_config_file()
            self._mtime = mtime
        except (json.JSONDecodeError, OSError):
            # A partially-synced file can be unreadable; keep the old mapping
            # and retry on the next scan.
            logger.exception("Could not reload config file %s; keeping %d entries",
                             self._fp, len(self._cfg))

    def lookup(self, barcode_id):
        self.refresh()
        return self._cfg.get(barcode_id)

    def __len__(self):
        return len(self._cfg)


def add_all_songs_from_folder(folder):
    d = pathlib.Path(BASE_FP) / folder
    # Specific handling for radio streams
    if (d / "stream.txt").exists():
        with (d / "stream.txt").open() as f:
            mp.tracklist.mopidy_request('core.tracklist.add', uris=[f.readline()])
        return

    uris = sorted(['file://' + urllib.parse.quote(fp.as_posix()) for fp in d.glob('[!._]*')])
    uris = [uri for uri in uris if pathlib.Path(uri).suffix in MUSIC_EXTENSIONS]
    mp.tracklist.mopidy_request('core.tracklist.add', uris=uris)


class Scanner:
    def __init__(self, device_path):
        self.input = evdev.InputDevice(device_path)
        self.input.grab()

    def __del__(self):
        self.input.ungrab()

    def read_scan(self):
        chars = ''
        for event in self.input.read_loop():
            if event.type == evdev.ecodes.EV_KEY:
                e = evdev.categorize(event)
                if e.keystate != e.key_down:
                    continue
                # print(f"keys are {e.keystate}, {e.key_down}, {e.key_up}, {e.keycode}, {e.event}, {e.scancode}")
                key = e.keycode[4:]
                if key == "ENTER":
                    return int(chars[:-1])  # remove checksum key
                chars += key


def handle_control_scan(command):
    logger.info("Control command: %s", command)
    try:
        BARCODE_CONTROLS[command](mp.playback)
    except KeyError:
        logger.error(
            "Unknown control command %r; expected one of %s",
            command,
            sorted(BARCODE_CONTROLS),
        )


def handle_scan(barcode_id, cfg):
    """Act on one scanned barcode: play its folder, or run a control."""
    barcode_command = cfg.lookup(barcode_id)
    if barcode_command is None:
        logger.error(
            "Unknown barcode id %s — not in config %s (%d entries loaded)",
            barcode_id,
            pathlib.Path(BASE_FP) / CONFIG_FILENAME,
            len(cfg),
        )
        _record_usage("scans", "scan", barcode=barcode_id, kind="unknown")
        return
    if barcode_command.startswith("Controls/"):
        barcode_command = barcode_command.lstrip("Controls/")
        _record_usage("scans", "scan", barcode=barcode_id, kind="control",
                      control=barcode_command)
        handle_control_scan(barcode_command)
        return
    logger.info("Playing folder: %s", barcode_command)
    _record_usage("scans", "scan", barcode=barcode_id, kind="album",
                  folder=barcode_command)
    mp.tracklist.clear()
    add_all_songs_from_folder(barcode_command)
    mp.playback.play()


def play_latest_scan():
    logger.info(
        "Starting barcode scanner service (music_root=%s, scanner_device=%s)",
        BASE_FP,
        BARCODE_SCANNER_FILEPATH,
    )
    while not path.exists(BARCODE_SCANNER_FILEPATH):
        time.sleep(0.1)

    scanner = None
    while scanner is None:
        try:
            scanner = Scanner(BARCODE_SCANNER_FILEPATH)
        except Exception:
            logger.exception(
                "Could not open scanner device %s; retrying",
                BARCODE_SCANNER_FILEPATH,
            )

    logger.info("Scanner device ready: %s", BARCODE_SCANNER_FILEPATH)
    _record_usage("scans", "scanner_ready")

    cfg = BarcodeConfig()
    while True:
        try:
            barcode_id = scanner.read_scan()
            handle_scan(barcode_id, cfg)
        except KeyboardInterrupt:
            raise
        except Exception:
            logger.exception("Error while handling scan")


if __name__ == "__main__":
    try:
        play_latest_scan()
    except KeyboardInterrupt:
        logger.info("Exiting on keyboard interrupt")
        raise
    except Exception:
        logger.exception("Fatal error; scanner service exiting")
        raise
