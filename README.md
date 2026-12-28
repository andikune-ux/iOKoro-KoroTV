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

## Legacy compatibility
The ExoPlayer library declares API 16 as its own minimum. The app keeps API 14 and uses a narrowly scoped manifest merger override because the ExoPlayer implementation is loaded reflectively only on API 16+. API 14–15 use the framework MediaPlayer path. This split must be verified on real API 14–15 hardware before claiming full playback support.

## Compatibility note
The playback engines accept resolved media URLs. YouTube extraction, service-policy review, dependency compatibility and licensing review must be completed before enabling a production YouTube resolver. API 14–15 MediaPlayer support depends on the stream/container/codec supplied by the source and device firmware.

## License
Project licensing and third-party notices must be finalized before public distribution. NewPipe Extractor is not bundled in this initial foundation.
