# SS Player

A fast Android video player with original code and branding, inspired by the
general feature set of popular mobile players (library, gestures, subtitles,
track selection, PiP). Not affiliated with MX Player.

## Download / Install
Get the latest APK from
[GitHub Releases](https://github.com/sajibsarder109/ss-player/releases).
Most phones need the `arm64-v8a` APK
(`SSPlayer-v<version>-arm64-v8a.apk`). Download it, open it, and allow
"install unknown apps" for your browser/file manager if Android asks.
Updates also arrive inside the app (Settings → Check for updates).

## Features
- Video library from MediaStore: folders, all videos, recent, favorites,
  search, sort, thumbnails/cover art, NEW tag, finished/last-watched state,
  watched progress, rename/delete
- Media3 ExoPlayer playback: speed 0.25x-4x, aspect modes, resume, PiP,
  background audio (long-press play), next/previous, A-B repeat,
  loop off/one/all + shuffle (long-press next), elapsed/remaining toggle,
  clock & battery overlay, keyboard shortcuts, network stream (HTTP/HTTPS
  MP4/HLS/DASH) with link-handling setting
- Decoder HW / SW-prefer toggle, volume boost up to 200%, audio delay
  -2000..+2000 ms
- Gestures: swipe up/down on the left for brightness, on the right for
  volume; swipe right/left to seek forward/back with time HUD;
  double-tap +/-10s, pinch zoom. Playback speed is the 1X button only,
  long-press 2x
- Kids Lock (tap 4 corners clockwise) and normal lock modes
- Subtitles: embedded tracks + external SRT, ASS/SSA, WebVTT, SAMI (.smi),
  MicroDVD/SubViewer (.sub), MPL2, PJS, TMPlayer (.txt); multi-subtitle
  (2 tracks), delay, speed, size, color, border/shadow, custom TTF/OTF font
- Audio track selection
- 5 Liquid Glass themes (Ocean/Violet/Teal/Sunset/Light), EN/BN strings
- Playback error fallback: exact error detail shown; automatic retry
  without audio delay/boost, then opposite decoder, then without audio
- In-app updates directly from GitHub releases
- v1.2.0: Music (audio library), Privacy (PIN-hidden videos, in-app hiding
  only — files stay in device storage; PIN reset unhides everything),
  SS Share (share video/app link), Video Playlists (create/add/remove/
  play all), list/grid view, folder new-video count badge, big resume
  play button, player quick-action toolbar with Customise Items, Night
  Mode, Mute, Sleep Timer, Equalizer (presets + bands), Screenshot to
  Pictures/SSPlayer, Screen Rotation lock, aspect STRETCH/CROP/100%/
  FIT TO SCREEN with pinch-zoom percent, resume "START OVER" prompt,
  battery/clock + HW/SW badge in the player top bar

Not included: online subtitle search (no free no-key source; would need an
API key), deinterlace (no real effect path in Media3 pipeline here).

## Build
GitHub Actions builds split APKs named `SSPlayer-v<version>-<abi>.apk`
(Java 21, Gradle 8.9). Package `com.sajibsarder.ss_player`, min SDK 24.

## License
MIT. Media3/ExoPlayer is Apache-2.0 (AndroidX).
