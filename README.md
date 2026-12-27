# RAVAN AI Camera

An Android camera prototype built with CameraX and Jetpack Compose.

## Features
- Camera and portrait-look modes
- Ten post-capture colour looks
- CameraX maximum-quality capture mode and JPEG quality setting
- Saves processed photos to Pictures/RAVAN AI
- Front/back camera switching
- GitHub Actions builds a debug APK and publishes it as RAVAN.apk

## Important limitations
- Image results depend on the phone camera, sensor, lens, lighting and Android camera implementation.
- Portrait mode currently applies a portrait-oriented colour look; it does not promise AI subject segmentation or DSLR optical bokeh.
- The filters are post-capture colour adjustments, not generative AI or recovery of missing detail.
- Debug APK is for testing, not a signed production release.

## Download
The GitHub Pages site reads the latest GitHub Release and exposes the APK after a successful build.
