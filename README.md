# Recy

Recy is an Android screen recorder and video editor project.

## Current scope

The first milestone is a stable XRecorder-style Android foundation: a home screen, recording library entry point, settings entry point, and the Android recording architecture. No extra/experimental features are included in this milestone.

## Platform

- Android first
- Kotlin
- Jetpack Compose
- MediaProjection + MediaCodec for screen capture/encoding
- Minimum Android version: Android 6.0 (API 23), subject to feature-specific platform limits

## Build

The project uses Gradle. A GitHub Actions workflow will compile the debug APK on pushes and pull requests.

## Development order

1. App foundation and navigation
2. Screen-capture permission flow and recording foreground service
3. Audio capture and recording controls
4. Recording library and playback
5. Basic video trimming/export

Advanced features are intentionally out of scope until the base recorder is working reliably.
