# Phone app feedback (Brad trying it on the Pixel)

## 2027-01-01, first real run
- [open] **Copy is slow.** Measured 4.7 MB/s on a 585 Mbps Wi-Fi link (RSSI -56). The sync copies one file at a time,
  so each Dropbox request's start-up delay caps it. Fix: 3-4 downloads in parallel (keep Wi-Fi-only and the 1 GB floor).
  10 GB at the current rate takes about 35 min.
- [no bug] The app found 6,478 tracks, not the ~8,900 I first quoted. Those 8,900 included 2,463 macOS `._` junk files;
  the desktop has 6,461 real audio files, so the app's count is right.
- [ok] Sign-in to Dropbox and reading /Music worked (464 albums, in about 15 s).
