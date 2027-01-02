# Phone app feedback (Brad trying it on the Pixel)

## 2027-01-01, first real run
- [fixed, not installed yet] **Copy is slow.** Measured 4.7 MB/s on a 585 Mbps Wi-Fi link (RSSI -56). The sync copied
  one file at a time, so each Dropbox request's start-up delay capped it. Now 4 downloads at once (PARALLEL_DOWNLOADS),
  still Wi-Fi-only with the 1 GB floor. Installs after the running copy ends (don't reinstall mid-copy).
- [fixed, not installed yet] **No way to search for a song.** Brad: "the home needs a search at the top." Home now
  has a search bar; results update as you type (albums, bands, songs; word prefixes in any order; "canada" finds
  C-A-N-A-D-A). Tap a song on the phone to play its album from there; otherwise it opens the album.
- [no bug] The app found 6,478 tracks, not the ~8,900 I first quoted. Those 8,900 included 2,463 macOS `._` junk files;
  the desktop has 6,461 real audio files, so the app's count is right.
- [ok] Sign-in to Dropbox and reading /Music worked (464 albums, in about 15 s).
