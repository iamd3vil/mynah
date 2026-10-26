# Run Mynah on Android

This prototype is a Kotlin app, not a keyboard. It uses transcribe.cpp 0.4.1 through a small C++ JNI bridge. The Rust KDE service builds as before.

## Build an APK

Use JDK 17, Python 3.12 or newer, and the Android SDK. The Kotlin compiler comes from Gradle. Set `JAVA_HOME` to your JDK 17 installation and `ANDROID_HOME` to your SDK directory.

Install the SDK components:

```sh
sdkmanager 'platforms;android-35' 'build-tools;35.0.0' 'ndk;28.2.13676358' 'cmake;3.22.1'
```

From this directory, run:

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

The first build downloads a checksum-pinned transcribe-cpp-sys source archive from crates.io. `prepare_native.py` extracts it into `.native/`. This is the same engine version as the desktop's `Cargo.lock`. Gradle packages its license notices as assets.

Install the debug APK on an Android 11 or newer arm64 phone:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Use `-PmynahAbi=x86_64` only for an x86 Android emulator. Build without that flag again before installing on a phone. Release signing is not configured.

## Set up dictation

1. Open Mynah and select a model. Whisper tiny English is a 78 MB first test. Parakeet Ultra is the desktop default, about 740 MB.
2. Tap **Download model**. Keep the app open until the download finishes. Interrupted downloads restart on the next attempt.
3. Tap **Load model**. The app retains the loaded model until you unload it, replace it, or Android ends the process.
4. Allow microphone access and recording notifications.
5. Tap **Enable accessibility shortcut**. Read the disclosure, enable Mynah, and enable its accessibility button shortcut in Android settings. Some sideloaded apps need **Allow restricted settings** in Android's app-info menu first.
6. Focus the test field, then tap **Test dictation**. In other apps, focus a field and tap the system's Mynah accessibility button.
7. Wait for the start panel to disappear and the **Listening** overlay to appear. Speak, then tap **Stop**. Tap **Cancel** to discard instead.

The second tap of the accessibility button also stops a recording. This build does not capture hardware keys, detect shakes, listen for spoken commands, press Enter, or send messages.

## Recover a transcript

If insertion fails, tap **Review** in the overlay. Copy the transcript from Mynah and paste it yourself. Mynah never changes your clipboard automatically.

Insertion requires the original field to be visible, focused, and unchanged, including its cursor selection. Mynah preserves the plain text outside the selected range, but Android's `ACTION_SET_TEXT` rewrites the whole field. Mynah refuses formatting spans it can detect. Rich editors can hide formatting from accessibility, so use this prototype with plain-text fields. Passwords and fields marked sensitive are excluded. Custom editors may not expose the accessibility actions Mynah needs.

## Run emulator checks

Start a dedicated Android 15 emulator with an x86_64 system image. Then run:

```sh
python3 verify_emulator.py --serial emulator-5554 --model-smoke
```

This builds the emulator APK, installs both APKs, and enables Mynah's accessibility service in that emulator. The model smoke test downloads Whisper tiny through the app and transcribes a public, checksum-verified audio fixture. It also tests insertion, changed-field refusal, password refusal, formatting refusal, and the recording-overlay Cancel path. Omit `--model-smoke` to run only the editor checks. The driver requires a passing result for each requested test and saves the raw result in `.audit/android-emulator.log` at the repository root.

The script rejects physical-device serials because it changes accessibility settings. It leaves the test app and accessibility service installed in the dedicated emulator.

## Check a real phone

Whisper tiny recording, Stop, and insertion have now been confirmed by the user on a Samsung arm64 phone after fixing empty-field selection handling. Phone speed and memory use have not been measured. Parakeet and Cohere still need device validation. Before relying on the app:

- Test the shortcut from another app, with microphone permission both granted and denied.
- Confirm the start panel returns to the original app and overlay taps do not move the text cursor.
- Record a sentence, tap Stop, and verify insertion at the cursor and replacement of a selection.
- Move the cursor, edit the text, switch fields, or change apps while recording. Verify no unintended field is overwritten.
- Try an empty field with a placeholder. An editor can expose cursor offsets of `-1, -1` until its first edit. Mynah treats that as position zero only for empty fields. It still refuses unknown cursor offsets for nonempty text.
- Tap Cancel during recording and inference. Verify no late result is inserted. During inference, cancellation discards the result but the CPU job finishes before another model operation can start.
- Try a password field. Mynah must refuse to capture it.
- Disable the accessibility service during a recording. Verify the recording ends.
- Try the selected model with airplane mode enabled after its download.

## Current limits

Recording uses 16 kHz mono PCM and stops after 60 seconds. Inference uses the CPU, at most four threads, and baseline ARMv8 instructions. Vulkan, streaming, vocabulary corrections, resumable downloads, assistant gestures, and hardware-key triggers are not included. English is pinned for transcription.

The app stores downloaded models and the selected-model preference in private app storage. It keeps audio and the last transcript in memory, without a recording history. Backups and device transfers exclude app data. Network requests fetch model files only. No analytics or cloud transcription is included.

Large models can exceed a phone's available memory. Cohere is offered for experimentation, not as a measured phone recommendation. Android can reclaim the app and its loaded model at any time.

## Maintainer notes

`ModelManager` serializes native load, inference, and unload calls on one executor. `DictationService` owns microphone capture and ignores callbacks from cancelled sessions. `DictationAccessibilityService` holds a one-use target snapshot and owns the non-focusable accessibility overlay.

`StartDictationActivity` is deliberately visible while starting the microphone foreground service. An overlay by itself is not a reliable exemption from Android's microphone start restrictions. See [Android's foreground-service start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).

The native CMake build supplies an explicit include directory because transcribe.cpp 0.4.1 resolves its public includes against the top-level project. Do not patch the downloaded source directory to fix builds.

Accessibility access is broad even though this app limits its use to dictation. Review Google Play's current accessibility policy before distribution. The app does not declare itself an accessibility tool to bypass protected-field restrictions. Model licenses are separate from the engine's license.
