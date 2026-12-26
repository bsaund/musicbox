"""Append-only usage log for the music box (scans, playback events).

Each stream is a JSON-lines file in the log directory, one event per line:
  {"ts": 1795916007353, "event": "scan", ...}

The directory is MUSICBOX_LOG_DIR, else /home/pi/musicbox-logs when that
exists (the Pi), else ~/.local/share/musicbox/logs. It must stay OUTSIDE the
music folder: the Pi's hourly `rclone sync` deletes anything not in Dropbox.

record() never raises. Logging must never stop music from playing.
Keep this file Python 3.7 compatible (the Pi runs 3.7).
"""

import json
import os
import threading
import time
from pathlib import Path

_PI_DIR = Path("/home/pi/musicbox-logs")
_lock = threading.Lock()


def log_dir():
    override = os.environ.get("MUSICBOX_LOG_DIR", "").strip()
    if override:
        return Path(override).expanduser()
    if _PI_DIR.is_dir():
        return _PI_DIR
    return Path.home() / ".local" / "share" / "musicbox" / "logs"


def record(stream, event, **fields):
    """Append one event to <log_dir>/<stream>.jsonl. Returns True if written."""
    try:
        entry = {"ts": int(time.time() * 1000), "event": event}
        entry.update(fields)
        line = json.dumps(entry, ensure_ascii=False, default=str) + "\n"
        d = log_dir()
        with _lock:
            d.mkdir(parents=True, exist_ok=True)
            with open(str(d / (stream + ".jsonl")), "a", encoding="utf-8") as f:
                f.write(line)
        return True
    except Exception:
        return False
