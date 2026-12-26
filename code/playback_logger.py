#!/usr/bin/env python3
"""Record what the music box plays, for usage stats (listen-only).

Subscribes to Mopidy's WebSocket events and appends them to
<log_dir>/playback.jsonl via usage_log. It never sends playback commands,
so if it crashes or hangs, music keeps playing; systemd restarts it.

Events kept: track started/ended (ended has time_position in ms, which tells
a skip from a full play), paused/resumed, seeked, state, tracklist and volume
changes. Track paths are relative to the music folder, e.g.
"Kevin's Favorites/Raffi/Bananaphone/08 - C-A-N-A-D-A.mp3".

Python 3.7 compatible (the Pi).
"""

import logging
import signal
import sys
import threading
import urllib.parse

from mopidy_json_client import SimpleClient

from musicbox_paths import music_root
from usage_log import record

logging.basicConfig(level=logging.INFO, stream=sys.stderr,
                    format="%(asctime)s %(levelname)s %(message)s")
logger = logging.getLogger("playback_logger")

ROOT_URI = "file://" + urllib.parse.quote(music_root().as_posix().rstrip("/") + "/")

KEEP = {
    "track_playback_started", "track_playback_ended", "track_playback_paused",
    "track_playback_resumed", "seeked", "playback_state_changed",
    "tracklist_changed", "volume_changed", "stream_title_changed",
}


def track_fields(tl_track):
    """Small, stable description of a track: relative path, name, length."""
    if not isinstance(tl_track, dict):
        return {}
    track = tl_track.get("track") or {}
    uri = track.get("uri") or ""
    if uri.startswith(ROOT_URI):
        path = urllib.parse.unquote(uri[len(ROOT_URI):])
    else:
        path = urllib.parse.unquote(uri)
    out = {"path": path, "tlid": tl_track.get("tlid")}
    if track.get("name"):
        out["name"] = track["name"]
    if track.get("length"):
        out["length_ms"] = track["length"]
    return out


def on_event(event, **data):
    if event not in KEEP:
        return
    fields = {}
    if "tl_track" in data:
        fields.update(track_fields(data["tl_track"]))
    for key in ("time_position", "old_state", "new_state", "volume", "title"):
        if key in data:
            fields[key] = data[key]
    record("playback", event, **fields)


def on_connection(connected):
    record("playback", "logger_connected" if connected else "logger_disconnected")
    logger.info("Mopidy %s", "connected" if connected else "disconnected")


def main():
    record("playback", "logger_started")
    SimpleClient(event_handler=on_event, connection_handler=on_connection,
                 retry_max=None, retry_secs=10)
    stop = threading.Event()
    signal.signal(signal.SIGTERM, lambda *a: stop.set())
    stop.wait()


if __name__ == "__main__":
    main()
