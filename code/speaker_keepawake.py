#!/usr/bin/env python3
"""Keep the Bluetooth speaker awake, so the Bluetooth link stays up for good.

The speaker goes to standby after 30 minutes of silence (measured 2027-01-01: music
stopped 20:39:29, speaker dropped 21:09:44), and then someone has to press its power
button before the box can play again. While nothing is playing, this plays a short,
very faint low tone to the speaker every INTERVAL_S, so it never sees 30 silent minutes.

It never controls Mopidy or the scanner: it only reads Mopidy's playback state and
plays its own sound through PulseAudio beside Mopidy's stream. If it fails, music is
unaffected; systemd restarts it.

Loudness: the speaker's idea of "silence" is unknown, so the level starts near
inaudible (START_DB). If the speaker still drops while only this tone was keeping it
awake, the level goes up STEP_DB, at most to MAX_DB. The level is kept in STATE_FILE
(outside the rclone-synced music folder); edit "level_db" there to set it by hand.

Each tone and level change goes to <log_dir>/audio_link.jsonl (see audio_link_logger.py).

Python 3.7 compatible (the Pi).
"""

import io
import json
import logging
import math
import os
import struct
import subprocess
import sys
import tempfile
import time
import urllib.request
import wave
from pathlib import Path

from usage_log import record

logging.basicConfig(level=logging.INFO, stream=sys.stderr,
                    format="%(asctime)s %(levelname)s %(message)s")
logger = logging.getLogger("speaker_keepawake")

STREAM = "audio_link"
INTERVAL_S = int(os.environ.get("KEEPAWAKE_INTERVAL_S", "600"))  # well under the speaker's 30 min
TONE_HZ = 40
TONE_S = 3.0
START_DB = -30.0  # -50 was too quiet (speaker still slept, 2027-01-01); -30 held (2027-01-02)
STEP_DB = 6.0
MAX_DB = -24.0
STATE_FILE = Path(os.environ.get("KEEPAWAKE_STATE", "/home/pi/.local/state/musicbox/keepawake.json"))
MOPIDY_RPC = "http://127.0.0.1:6680/mopidy/rpc"


def tone_wav(level_db, hz=TONE_HZ, seconds=TONE_S, rate=44100):
    """A mono 16-bit WAV of a sine at level_db dBFS, with 0.5 s fades (no clicks)."""
    amp = 32767 * (10 ** (level_db / 20.0))
    n = int(rate * seconds)
    fade = int(rate * 0.5)
    frames = bytearray()
    for i in range(n):
        env = min(1.0, i / fade, (n - 1 - i) / fade) if fade else 1.0
        frames += struct.pack("<h", int(round(amp * env * math.sin(2 * math.pi * hz * i / rate))))
    buf = io.BytesIO()
    w = wave.open(buf, "wb")
    w.setnchannels(1)
    w.setsampwidth(2)
    w.setframerate(rate)
    w.writeframes(bytes(frames))
    w.close()
    return buf.getvalue()


def next_level(level_db):
    return min(MAX_DB, level_db + STEP_DB)


def load_level():
    try:
        return float(json.loads(STATE_FILE.read_text())["level_db"])
    except Exception:
        return START_DB


def save_level(level_db):
    try:
        STATE_FILE.parent.mkdir(parents=True, exist_ok=True)
        STATE_FILE.write_text(json.dumps({"level_db": level_db}) + "\n")
    except Exception:
        logger.exception("could not save level")


def bluetooth_sink(env):
    """Name of the Bluetooth speaker's PulseAudio sink, or None if it isn't connected."""
    out = subprocess.run(["pactl", "list", "short", "sinks"], env=env, stdout=subprocess.PIPE,
                         stderr=subprocess.DEVNULL, timeout=10).stdout.decode(errors="replace")
    for line in out.splitlines():
        cols = line.split("\t")
        if len(cols) > 1 and cols[1].startswith("bluez_sink."):
            return cols[1]
    return None


def mopidy_playing():
    """True if Mopidy is playing; also True if it can't be asked (then stay out of the way)."""
    try:
        req = urllib.request.Request(
            MOPIDY_RPC, data=b'{"jsonrpc":"2.0","id":1,"method":"core.playback.get_state"}',
            headers={"Content-Type": "application/json"})
        with urllib.request.urlopen(req, timeout=5) as r:
            return json.loads(r.read().decode()).get("result") == "playing"
    except Exception:
        return True


class KeepAwake:
    def __init__(self, env):
        self.env = env
        self.level = load_level()
        self.tone_was_last = False  # the last thing the speaker heard was our tone, not music
        self.had_speaker = None

    def tick(self):
        sink = bluetooth_sink(self.env)
        if sink is None:
            if self.had_speaker and self.tone_was_last and not mopidy_playing():
                # It dropped with only our tone keeping it awake: the tone is too quiet.
                old, self.level = self.level, next_level(self.level)
                save_level(self.level)
                record(STREAM, "keepawake_level_up", old_db=old, level_db=self.level)
            if self.had_speaker is not False:
                record(STREAM, "keepawake_waiting", note="speaker not connected")
            self.had_speaker = False
            self.tone_was_last = False
            return
        self.had_speaker = True
        if mopidy_playing():
            self.tone_was_last = False
            return
        with tempfile.NamedTemporaryFile(suffix=".wav") as f:
            f.write(tone_wav(self.level))
            f.flush()
            r = subprocess.run(["paplay", "-d", sink, f.name], env=self.env, stdout=subprocess.DEVNULL,
                               stderr=subprocess.PIPE, timeout=30)
        ok = r.returncode == 0
        record(STREAM, "keepawake_tone", level_db=self.level, ok=ok)
        if not ok:
            logger.warning("paplay failed: %s", r.stderr.decode(errors="replace")[-200:])
        self.tone_was_last = ok


def main():
    env = dict(os.environ)
    env.setdefault("XDG_RUNTIME_DIR", "/run/user/%d" % os.getuid())
    k = KeepAwake(env)
    record(STREAM, "keepawake_started", level_db=k.level, interval_s=INTERVAL_S)
    while True:
        try:
            k.tick()
        except Exception:
            logger.exception("tick failed")
        time.sleep(INTERVAL_S)


if __name__ == "__main__":
    main()
