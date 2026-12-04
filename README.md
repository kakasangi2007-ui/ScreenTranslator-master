# Lingua — Screen Translator 2.0

A privacy-focused Android screen translator built with Jetpack Compose, MediaProjection, Google ML Kit OCR, and on-device ML Kit translation.

## What's new in 2.0
- Redesigned dark premium interface with a dashboard and bottom navigation
- Dedicated Home, History, and Settings sections
- Draggable floating translation bubble when overlay permission is enabled
- Tap the floating bubble to request an immediate screen translation
- Automatic periodic screen capture with selectable refresh interval
- Per-line translation overlays positioned using OCR bounding boxes (approximate placement)
- Translation history, copy, and share actions
- Offline language-model download control

## Supported OCR scripts
Latin, Chinese, Devanagari, Japanese, and Korean. Translation language availability depends on ML Kit's supported language list.

## Privacy
Screen frames are processed on-device. There is no analytics or custom translation server. ML Kit models may need an internet connection for their first download. Translation history is stored locally and can be cleared in Settings.

## Requirements
- Android 8.0 / API 26 or newer
- Internet for initial ML Kit model downloads
- User approval for MediaProjection each time a capture session starts
- Android "Display over other apps" permission for the floating bubble and line overlays

## Build
```bash
./gradlew assembleDebug
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`

## GitHub Actions
Push to `main` or `master`, or manually run the workflow from **Actions**. Download the `ScreenTranslator-Debug-APK` artifact from the completed workflow.

## Known limitations
- Translation overlays cover the screen as separate Android windows; they do not modify the underlying app or game.
- OCR bounding boxes provide approximate placement. Font size, rotation, scaling, status bars, and game rendering can cause offsets.
- Automatic capture is periodic, not event-driven. Very short intervals can increase battery and processing use.
- Protected/secure app surfaces may appear blank to MediaProjection.
- OCR quality depends on contrast, font, language, and screen resolution.
