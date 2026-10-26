# Android prototype

- [x] Read the Principles section of the poteto-mode skill.
- [x] Phase A: Frame.
- [x] Phase B: Design the workflow.
- [x] Phase C: Run the loop.
- [x] Build the Android native engine with the NDK.
- [x] Add the Kotlin settings, model storage, and recording flow.
- [x] Add accessibility insertion and a non-focusable Stop/Cancel overlay.
- [x] Run desktop regression tests, Android tests, lint, and APK assembly.
- [x] Phase D: Keep the audit trail.
- [x] Phase E: Verify and hand back. Phone-only checks are explicitly open.

Definition of done: retain the desktop service and build an arm64 Android APK that selects and loads a local speech model, records from a user action, and inserts the result after Stop. Device-only behavior is NOT VERIFIED until tested on Android.

Workflow: baseline desktop tests, compare native integration designs, prove the native cross-build, implement Android, run automated checks, document device checks. Keep the Kotlin app separate from Linux dependencies. No keyboard, voice commands, or automatic Send action.

Design criteria: preserve desktop behavior, minimize native glue, serialize model access, obey microphone start restrictions, and refuse insertion into a changed or protected target.

Throughput checkpoint: the native cross-build is the likely blocker. Android SDK and JDK 17 are already installed. No adb device is connected. Use the existing transcribe.cpp engine, not a replacement Android recognition service.

Final scope: an Android 15 x86_64 emulator was installed for runtime tests. A physical ARM phone is still unavailable. The full live-audio Stop-to-insert path and phone performance remain open checks, not a verified completion claim.
