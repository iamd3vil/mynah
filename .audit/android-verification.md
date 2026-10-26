# Android prototype verification

Branch: `feature/android-app`.

This report records the initial prototype verification. Later phone testing and the empty-field fix are recorded in [android-target-fix.md](android-target-fix.md).

## Result

The Kotlin app and native engine build for arm64 Android. Seven integration checks pass on an Android 15 API 35 x86_64 emulator. The Rust desktop sources and dependency files are unchanged.

The arm64 native library has been compiled but never run. Real native inference was tested only on x86_64. The complete physical-phone flow from live recording through Stop, inference, and insertion is **NOT VERIFIED**. Phone performance, microphone quality, OEM shortcut behavior, and compatibility with other apps remain device checks. This is a sideloadable prototype, not a release-ready app.

## Checks

| Command | Result |
| --- | --- |
| `python3 verify_emulator.py --serial emulator-5580 --model-smoke` | Seven tests pass. Real Whisper inference, cursor insertion, changed-text refusal, moved-cursor refusal, password refusal, formatting refusal, visible microphone start and overlay cancellation. |
| `./gradlew testDebugUnitTest lintDebug assembleDebug --console=plain` | Six unit tests pass. Lint has zero errors and 12 warnings. The APK contains only `lib/arm64-v8a/libmynah.so`. |
| `cargo test --locked` | Nine desktop tests pass. |
| `cargo build --release --locked` | Desktop release build passes. |
| `cargo fmt --check` | Fails on existing import ordering in unchanged `src/main.rs` and `src/overlay.rs`. Left untouched to avoid unrelated changes. |
| `git diff --check` | Passes. |
| `zipalign -c -P 16 4 app/build/outputs/apk/debug/app-debug.apk` | Passes the 16 KB page-alignment check. |
| `apksigner verify --verbose app/build/outputs/apk/debug/app-debug.apk` | Debug APK signature verifies. |

Run Android commands from `android/`, and Rust and Git commands from the repository root. The SDK supplies `zipalign` and `apksigner`.

Sanitized evidence is saved in [android-checks.log](android-checks.log) and [android-emulator.log](android-emulator.log). Color escapes and trailing whitespace were removed, and host paths replaced with placeholders. The emulator had no host microphone attached. Its recording test proves successful `AudioRecord` startup and Cancel handling, not audio quality. The inference test uses a known public WAV file separately.

The final arm64 APK is 6,238,139 bytes. Its SHA-256 is `8d5048588001aacff8d3ef84af8f5d546bd047a67d356fce9367fec1d9f7a29b`.

## Review follow-up

A read-only review by `claudeAgent/claude-opus-5-5` found plain-text replacement could strip formatting, the test driver could mistake skipped tests for success, and the audit had not yet recorded all runs. The app now refuses formatting spans it can detect. The driver requires each requested test to report success. Test setup no longer depends on class ordering. The final logs record passing runs and the pre-existing formatting failure.

Formatting hidden by a custom editor still cannot be detected reliably. The README explicitly limits the prototype to plain-text editors. No automated fallback changes the clipboard or chooses a different field.

Model the Domain led to explicit recording and model states and a one-use editor snapshot. Prove It Works led to native inference and Android accessibility tests, rather than treating an APK build as proof of runtime behavior.

## Design and dispatch

The alternatives were a shared Rust core with Rust JNI, and an independent Kotlin app with direct C++ JNI. Direct JNI leaves the desktop dependency graph unchanged and avoids a second Android cross-compilation toolchain. Both platforms use transcribe.cpp 0.4.1. Android model metadata is intentionally separate because Android adds checksum pins and a smaller test model.

For microphone startup, an accessibility-service-only design loses to a visible launch activity and a microphone foreground service. The extra activity avoids relying on an undocumented overlay exemption. The accessibility service owns only the shortcut, target snapshot, and overlay.

- Native design ran on `claudeAgent/claude-opus-5-5`.
- Interaction design ran on `opencode/cliproxy/gpt-6.1-sol`.
- Correctness and audit review ran on `claudeAgent/claude-opus-5-5`.
- Final evidence audit ran on `claudeAgent/claude-opus-5-5`. It matched the pass claims and identified wording and evidence gaps corrected in this report.
- Implementation and verification ran in-thread. The app is small enough for one writer, and Android lifecycle changes cross its few components.

## Suggested change description

### Why

Add offline Android dictation without replacing the user's keyboard or changing the KDE service.

### What changed

- Add Kotlin model settings, verified downloads, microphone capture, and an accessibility Stop/Cancel overlay.
- Bind the existing speech engine through C++ JNI and serialize all model operations.
- Refuse changed, protected, and visibly formatted insertion targets. Keep failed insertions available for explicit copying.

### Scope and tradeoffs

This covers batch English transcription on Android 11 and newer arm64 devices. It does not add hardware-key triggers, shakes, streaming, vocabulary corrections, GPU acceleration, automatic sending, or release signing. Direct JNI avoids refactoring the desktop app but keeps small platform-specific model catalogs.

### Blast radius

The desktop executable and its Rust dependencies are unchanged. Android accessibility permission is broad, and custom editors can expose incomplete field information. Real-phone testing remains necessary before regular use.

### Verification

Six Android unit tests and seven Android 15 emulator checks pass. The arm64 APK builds, lint reports no errors, and its signature and 16 KB alignment verify. Nine desktop tests and the desktop release build pass. Existing Rust formatting differences remain.
