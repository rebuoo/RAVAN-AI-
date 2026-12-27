# RAVAN — Personal Voice Assistant

RAVAN is an Android-first personal assistant project. This repository is a clean, separate project and does not touch the AZAD Tyres & Transport website.

## Current starter capabilities
- Hindi/English speech input using Android's speech recognition service (tap-to-talk).
- Spoken replies using Android TextToSpeech.
- Basic voice commands: open supported settings, tell the time/date, and search the web.
- Optional floating RAVAN bubble using Android's overlay permission.
- GitHub Actions build that produces an installable **debug APK** artifact.

## Important limitations
- This is an early, buildable foundation—not a finished commercial AI assistant.
- A true always-listening wake word needs an on-device wake-word model and careful battery/privacy testing. This starter does not pretend tap-to-talk is wake-word detection.
- Voice enrollment is not yet biometric speaker verification. A recorded sample alone must never be treated as secure identity proof. Use Android device credential/biometric for sensitive actions.
- Online search opens the browser. A conversational AI backend needs a separately configured provider and may have usage costs.
- Android requires explicit permissions for microphone, overlays, notifications, and privileged actions. RAVAN cannot silently control every phone feature.
- Updates are user-approved through Android's package installer; Android does not permit silent APK installation for ordinary apps.

## Build
Push to GitHub. Open **Actions → Android APK Build**. Download the generated `ravan-debug-apk` artifact and install the APK on your Android phone. Enable “Install unknown apps” for the browser/file manager you use, then approve Android's installer prompt.

The APK from this workflow is a debug build for testing. Before public distribution, configure a private signing key in GitHub Actions secrets and keep the same key for every update.

## App identity
- Name: RAVAN
- Package: `com.ravan.assistant`
- Version: 0.6.0 (early access)

## Roadmap
1. On-device wake-word engine with opt-in foreground service and battery tests.
2. Real speaker verification with liveness/anti-replay safeguards, while keeping biometric/device credential for sensitive operations.
3. Optional AI backend with privacy controls, rate limits, and clear provider-cost disclosure.
4. Signed release APKs, release-based version enforcement, and in-app update flow.
5. Accessibility actions only where genuinely needed, user-enabled explicitly, and with clear explanations.

## Privacy
Speech recognition may use the Android device's configured recognition provider. Do not speak passwords, OTPs, or payment details. Review Android permissions before enabling optional features.
