# SS Player

A fast Android video player with original code and branding, inspired by the
general feature set of popular mobile players (library, gestures, subtitles,
track selection, PiP). Not affiliated with MX Player.

## Features
- Video library from MediaStore: folders, all videos, search, sort, thumbnails
- Media3 ExoPlayer playback: speed 0.25x-4x, aspect modes, resume, PiP,
  background audio, next/previous
- MX-style gestures: brightness (left), volume (right), seek (horizontal),
  double-tap +/-10s, pinch zoom
- Embedded + external subtitles (.srt/.ass), subtitle delay/size, audio tracks
- Recent, favorites, Liquid Glass dark theme, EN/BN strings
- In-app updates directly from GitHub releases

## Build
GitHub Actions builds split APKs named `SSPlayer-v<version>-<abi>.apk`
(Java 21, Gradle 8.9). Package `com.sajibsarder.ss_player`, min SDK 24.

## License
MIT. Media3/ExoPlayer is Apache-2.0 (AndroidX).
