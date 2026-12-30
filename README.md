# iOKoro-KoroTV

A remote-first Android TV karaoke application with an internal video player.

## Current implementation
- Minimum SDK: Android 4.0 (API 14).
- ExoPlayer 2.19.1 is selected for API 16+.
- Android framework MediaPlayer fallback is selected for API 14–15.
- Landscape interface with a horizontally scrollable top navigation bar and visible D-pad focus states.
- Karaoke search uses NewPipe Extractor. Search results are filtered into karaoke, instrumental, minus-one and backing-track categories.
- NewPipe is used only for search and stream resolution. Playback is handled by `PersistentPlayerPanel` and the shared `PlaybackManager`; no YouTube embedded player is used.
- Queue, favorites and playback history are stored in SQLite.
- Queue playback supports previous/next navigation and automatic progression when the current track completes.
- Search results are cached temporarily and duplicate videos are removed across search variations.

## Build and validation
Use JDK 17 and Gradle 8.7:
```bash
gradle :app:lintDebug :app:testDebugUnitTest :app:assembleDebug
```

GitHub Actions validates Android Lint, unit tests and the debug APK independently. The release workflow is gated behind a successful manually dispatched Android CI run.

## Legacy compatibility
The ExoPlayer implementation is loaded reflectively only on API 16+. API 14–15 use the framework MediaPlayer path. The manifest merger override is needed because ExoPlayer declares API 16 as its minimum.

The API 14–15 playback path and the selected stream/container/codec combinations still require tests on physical devices. A successful CI build does not establish runtime compatibility on every Android TV device.

## Third-party notices
NewPipe Extractor is included as a dependency. Review and include all applicable third-party license notices and distribution obligations before publishing a public release.
