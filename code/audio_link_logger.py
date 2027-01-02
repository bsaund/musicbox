#!/usr/bin/env python3
"""Record when the Bluetooth speaker connects/disconnects and when audio output
opens/closes (listen-only), to find out why the speaker drops after music stops.

Writes <log_dir>/audio_link.jsonl via usage_log:
  {"event": "bt_connected" | "bt_disconnected", "device": "<speaker name>"}
  {"event": "sink_state", "sink": "bluetooth" | "analog" | "hdmi" | "other",
   "state": "RUNNING" | "IDLE" | "SUSPENDED" | "GONE"}
Together with playback.jsonl (track ended times) this shows how long after the
music stops the speaker disconnects, and whether the audio stream closed first.

Device addresses are never logged, only the speaker's name.

It only watches: BlueZ signals on the system D-Bus and `pactl subscribe`. It
never changes audio or Bluetooth settings, so if it fails music is unaffected;
systemd restarts it. Logs go to Dropbox with the same debounced upload as the
playback logger.

Python 3.7 compatible (the Pi).
"""

import logging
import os
import subprocess
import sys
import threading

from usage_log import record

logging.basicConfig(level=logging.INFO, stream=sys.stderr,
                    format="%(asctime)s %(levelname)s %(message)s")
logger = logging.getLogger("audio_link_logger")

STREAM = "audio_link"


def sink_kind(name):
    """Map a PulseAudio sink name to a short kind, without any device address."""
    if name.startswith("bluez_sink."):
        return "bluetooth"
    if "hdmi" in name or "digital" in name:
        return "hdmi"
    if "analog" in name:
        return "analog"
    return "other"


def parse_sinks(text):
    """`pactl list short sinks` output -> {kind: state}."""
    states = {}
    for line in text.splitlines():
        cols = line.split("\t")
        if len(cols) >= 5:
            states[sink_kind(cols[1])] = cols[-1].strip()
    return states


def changes(old, new):
    """[(kind, state)] for sinks whose state changed; removed sinks are GONE."""
    out = []
    for kind in sorted(set(old) | set(new)):
        state = new.get(kind, "GONE")
        if old.get(kind, "GONE") != state:
            out.append((kind, state))
    return out


class SinkWatcher:
    """Follows `pactl subscribe` and logs sink state changes."""

    def __init__(self, poke):
        self.poke = poke
        self.states = {}
        self.env = dict(os.environ)
        self.env.setdefault("XDG_RUNTIME_DIR", "/run/user/%d" % os.getuid())

    def check(self):
        try:
            out = subprocess.run(["pactl", "list", "short", "sinks"], env=self.env,
                                 stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                 timeout=10).stdout.decode(errors="replace")
        except Exception:
            logger.exception("pactl list failed")
            return
        new = parse_sinks(out)
        for kind, state in changes(self.states, new):
            record(STREAM, "sink_state", sink=kind, state=state)
            self.poke()
        self.states = new

    def run(self):
        while True:
            self.check()
            try:
                p = subprocess.Popen(["pactl", "subscribe"], env=self.env,
                                     stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
                for line in p.stdout:
                    if b" sink " in line or b"on server" in line:
                        self.check()
                p.wait()
            except Exception:
                logger.exception("pactl subscribe failed")
            threading.Event().wait(30)  # PulseAudio restarted or missing; retry


def watch_bluetooth(poke):
    """Log BlueZ Device1 Connected changes (runs the GLib main loop)."""
    import dbus
    from dbus.mainloop.glib import DBusGMainLoop
    from gi.repository import GLib

    DBusGMainLoop(set_as_default=True)
    bus = dbus.SystemBus()

    def name_of(path):
        try:
            props = dbus.Interface(bus.get_object("org.bluez", path), "org.freedesktop.DBus.Properties")
            return str(props.Get("org.bluez.Device1", "Alias"))
        except Exception:
            return "unknown"

    def on_change(interface, changed, invalidated, path=None):
        if interface != "org.bluez.Device1" or "Connected" not in changed:
            return
        event = "bt_connected" if bool(changed["Connected"]) else "bt_disconnected"
        record(STREAM, event, device=name_of(path))
        poke()

    bus.add_signal_receiver(on_change, dbus_interface="org.freedesktop.DBus.Properties",
                            signal_name="PropertiesChanged", path_keyword="path")

    # Starting point: which devices are connected right now.
    try:
        om = dbus.Interface(bus.get_object("org.bluez", "/"), "org.freedesktop.DBus.ObjectManager")
        for path, ifaces in om.GetManagedObjects().items():
            dev = ifaces.get("org.bluez.Device1")
            if dev is not None and bool(dev.get("Paired", False)):
                record(STREAM, "bt_at_start", device=str(dev.get("Alias", "unknown")),
                       connected=bool(dev.get("Connected", False)))
    except Exception:
        logger.exception("could not list Bluetooth devices")

    GLib.MainLoop().run()


def main():
    from playback_logger import Uploader
    uploader = Uploader()
    record(STREAM, "logger_started")
    uploader.poke()
    threading.Thread(target=SinkWatcher(uploader.poke).run, daemon=True).start()
    watch_bluetooth(uploader.poke)


if __name__ == "__main__":
    main()
