# TextReader — قارئ النصوص

Native Android app (Java, Material 3) that reads text aloud with the system
text-to-speech voices, in Arabic, French and English.

## Features
- Paste or type text and listen with Arabic / French / English system voices
  (voice picker grouped by language, with preview).
- Import TXT, PDF and DOCX files.
- Offline OCR from image or camera (Tesseract, Arabic + French + English
  models bundled in the app).
- Light / dark Material 3 design with dense, lightweight native animations
  (no animation libraries).
- UI follows the system language: Arabic, French, or English fallback.
- Text is kept locally on the device; no account, no server.

## Build
Open in Android Studio or build from the terminal:

```bash
./gradlew assembleMinified   # shrunk, debug-signed test build (per-ABI splits)
./gradlew test               # unit tests
```

- minSdk 24, targetSdk 35, Java 17.
- Per-ABI APK splits (armeabi-v7a / arm64-v8a / x86_64) so a phone only
  installs its own OCR native libraries (~15 MB arm64).

## Stack
Java, AndroidX AppCompat, Material Components, pdfbox-android (PDF text),
Tesseract4Android (offline OCR).
