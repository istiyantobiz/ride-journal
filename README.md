# Ride Journal

Personal Android cycling journal and GPS tracker.

## Tech stack
- Native Android: Kotlin, Jetpack Compose, Material 3
- Architecture: single-activity, MVVM-ready
- Local persistence: Room (planned)
- GPS tracking: Android Location APIs + foreground service (planned)
- Map: MapLibre/OpenStreetMap integration (planned; no Google Maps API key required)
- CI: GitHub Actions builds a debug APK

## Build locally
Open this project in Android Studio (latest stable), sync Gradle, then run the app.

## Build APK
Every push to `main` triggers **Android CI**. Download `ride-journal-debug-apk` from a successful workflow run.

## Privacy
Do not commit personal ride history, GPS traces, photos, signing keys, or API secrets.
