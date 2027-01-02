# Phone app status (v0, 2026-12-25)

Debug APK: `phone/app/build/outputs/apk/debug/app-debug.apk`
(build: `cd phone && JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew assembleDebug`).
Unit tests: `./gradlew testDebugUnitTest`. 31 pass, including a smoke test over the whole
`~/Dropbox/Music` when it's on the machine: 464 albums, 6,478 tracks, 463 with barcodes.

## Works (checked on a Pixel 8a emulator with demo data)

These were tested with a library index from the test fixture and six real MP3s placed in the app's storage. Dropbox was not involved.

- **Binder:** booklet category tabs, band headers, cover art, barcode numbers (#0570), and a partly-on-phone mark.
- **Album screen:** tap a track to play from it. The queue holds only the tracks on the phone, starting at the right one.
- **Playback** through a Media3 `MediaLibraryService`. It shows a system media session, and the media keys work (play, pause, next).
- **Now playing:** art, progress, seek, previous/next. Plus a mini player.
- **Play by name:** `MEDIA_PLAY_FROM_SEARCH` with "play juno" plays Juno, and "shake a toe" starts Bananaphone at that track.
  On the emulator, a chooser appeared when the intent had no target, because other apps also handle it.
  The Worker app should address `com.bsaund.musicbox` directly.
- **Usage log (Room):** start, end (natural), skip (with position and duration), pause, resume.
  Buffering stalls are not counted as pauses. Export to `Android/data/com.bsaund.musicbox/files/usage.jsonl`, in the same shape as the box's `playback.jsonl` (ts, event, path).
- **Resume after force-stop:** the Continue card plays from the saved track and position.
- **No app key:** shows "needs a Dropbox app key" instead of crashing.

## Built but untested (needs a Dropbox app key and/or the real phone)

- **Dropbox sign-in:** PKCE with an offline refresh token, using the official SDK 8.0.2.
- **Library listing:** recursive `/Music`, plus reading `.barcode_config`.
- **Keep-on-phone sync** (WorkManager):
  - unmetered network only, and it stops if the network becomes metered;
  - re-plans if the choices change mid-sync;
  - downloads into a `.part` file and then renames;
  - fetches a file again when its content hash or size changed;
  - deletes unchosen files at once;
  - keeps 1 GB free;
  - a daily refresh runs on Wi-Fi while charging.
  - It runs as a data-sync foreground job. Android may refuse that from the background, and then the work runs in 10-minute slices.
- **Every album's cover** (≤3 MB) is fetched so the binder has art.
- **Bluetooth headset buttons and pause on headset disconnect:** wired the standard Media3 way, but not tested with a real headset.
- **The system's resume card after a reboot** (`onPlaybackResumption`).

## What Brad must do

1. **Create a Dropbox app**, once:
   - Go to https://www.dropbox.com/developers/apps and click **Create app**.
   - Choose **Scoped access**, then **Full Dropbox**. Name it something like `bsaund-musicbox-phone`.
   - On the **Permissions** tab, tick `files.metadata.read` and `files.content.read`, then click **Submit**.
   - On the **Settings** tab, copy the **App key**. It is not a secret: it ships in the APK, and there is no app secret.
2. Put the key in `phone/local.properties` as `dropboxAppKey=...` and rebuild.
3. Plug in the Pixel to install. (Not the Primer tablet.)

## Known gaps / next

- **Box remote: done (2027-01-02).** It's the Music box tab plus "Play on music box" on each album (`box/MusicBoxRemote.kt`).
  It doesn't cover the lock screen or media buttons yet. For those, a switching player plus a `MopidyPlayer` goes in `PlaybackService.createPlayer()`.
- **TODO, on hold (Brad 2027-01-02: "not sure if I want this yet"): voice "play X on the music box".**
  Don't build it until he asks. The plan:
  - Music Box accepts a "play on box" flag on its play-from-search entry (`PlayFromSearchActivity`). It runs the same `MediaCatalog.search` and starts the best match with `MusicBoxRemote.playAlbum`.
  - The Worker voice assistant, in the general_ai `android/` app, spots "on the music box" and passes the flag. It says the result, or "can't find the music box".
  - Home Wi-Fi only.
- **Tags are not read from files.** Titles and track numbers come from file names, which is the order the box plays them in.
- **Debug build only.** It's unminified, about 85 MB because of the Dropbox SDK, Jackson, and Compose icons. It's signed with the debug key.
- **Slow first frame:** the emulator showed main-thread jank, partly from the emulator itself. Check on the real phone.
