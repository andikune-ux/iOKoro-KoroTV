# iOKoro-KoroTV

A remote-first Android TV karaoke application.

## Current implementation baseline
- Minimum SDK: Android 4.0 (API 14).
- ExoPlayer 2.19.1 is selected for API 16+.
- Android MediaPlayer fallback is selected for API 14–15.
- Landscape-first interface with a sticky top navigation bar and D-pad focus.
- YouTube search/resolution is intentionally isolated behind a provider interface; it is not yet connected. The project does not fabricate search results or stream URLs.

## Build
Use JDK 17 and Gradle 8.2.1:
```bash
gradle :app:lintDebug :app:testDebugUnitTest :app:assembleDebug
```

## Compatibility note
The playback engines accept resolved media URLs. YouTube extraction, service-policy review, dependency compatibility and licensing review must be completed before enabling a production YouTube resolver. API 14–15 MediaPlayer support depends on the stream/container/codec supplied by the source and device firmware.

## License
Project licensing and third-party notices must be finalized before public distribution. NewPipe Extractor is not bundled in this initial foundation.
