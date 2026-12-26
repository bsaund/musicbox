# Music box phone app

A personal Android music player for the same library the
music box plays (`~/Dropbox/Music`). It's also a remote for the box. This folder
is for prototypes; nothing here runs on the Pi.

Background research and data:
- usage data and rethink: `.../2026-12-25-music-app-rethink.md`, mockup `.../2026-12-25-music-app-mockup.html`

## Decisions (2026-12-25)

- **Music lives on the phone.** No streaming over cell data.
  The app copies the *original* files (no re-encoding) from Dropbox **over Wi-Fi only**
  into its own storage, and plays them from there.
  - The phone copy is managed only by the app: you pick categories or albums to keep, and the app adds, updates or removes files to match Dropbox.
  - There is no second library to organise by hand.
  - About 30 GB is free on the phone.
- **Never break the music box.** Any Pi change goes through `scripts/deploy_pi`.
- **Log usage.** The phone records every play, skip and pause from day one.
  The box already logs scans and playback (`code/usage_log.py`, `code/playback_logger.py`).

## Shape

- **Kotlin + Jetpack Compose**, Media3 (ExoPlayer in a `MediaLibraryService`).
  Media3 provides the lock screen, headset buttons, pause when the headset disconnects, and resume after reboot.
- **Library = the Dropbox folder tree.**
  - The app lists `/Music` recursively with the Dropbox API (about 13k entries, a few paged calls).
  - It shows category → band → album exactly like the binder, with barcode numbers from `/Music/.barcode_config`.
  - Tags and durations are read on the phone from downloaded files.
  - It skips `._*` macOS junk files.
  - It groups `Disc N` / `CD N` folders into one album.
- **Sync:** WorkManager job, unmetered network only (optionally only while charging). It downloads the chosen set and shows a size meter against free space.
- **Play by name** (`MEDIA_PLAY_FROM_SEARCH`), so the Worker app's headset voice assistant can say "play Juno".
  The app's media library is also open to the Worker app (`com.bsaund.workerteam`), so voice can ask what's on the phone.
- **Box remote (step 2):**
  - a `MopidyPlayer` (`SimpleBasePlayer`) over Mopidy's WebSocket JSON-RPC, so the lock screen and buttons control the box;
  - an output chip "This phone / Music box";
  - "start at track";
  - "stop after this album".
  - The box is found by mDNS (`_mopidy-http._tcp`, name "musicbox"), with a saved address as the fallback.
- **Usage log:** Room table of play events (start, end position, skip, source: phone or box).

## Open

- **Dropbox app key** (Brad registers a Dropbox app once).
- **Cover art:** 53% of albums have no cover file. Fetch from MusicBrainz / Cover Art Archive into the app's own cache, or into the Dropbox folders? Unanswered.
