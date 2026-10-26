#!/usr/bin/env python3
"""Build and run Android integration tests on a dedicated emulator."""

import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import urllib.request

ROOT = Path(__file__).resolve().parent
WAV_URL = "https://raw.githubusercontent.com/ggml-org/whisper.cpp/v1.7.5/samples/jfk.wav"
WAV_SHA256 = "59dfb9a4acb36fe2a2affc14bacbee2920ff435cb13cc314a08c13f66ba7860e"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--model-smoke", action="store_true", help="Download Whisper tiny and transcribe a public sample")
    parser.add_argument("--report", type=Path, default=ROOT.parent / ".audit/android-emulator.log")
    args = parser.parse_args()
    if not args.serial.startswith("emulator-"):
        parser.error("Use a dedicated emulator. This test enables the Mynah accessibility service.")
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "Android/Sdk"))
    adb = [str(sdk / "platform-tools/adb"), "-s", args.serial]

    def run(command, **kwargs):
        kwargs.setdefault("text", True)
        return subprocess.run(command, cwd=ROOT, check=True, **kwargs)

    abi = run(adb + ["shell", "getprop", "ro.product.cpu.abi"], capture_output=True).stdout.strip()
    if abi not in ("x86_64", "arm64-v8a"):
        parser.error(f"Unsupported emulator ABI: {abi}")
    run(adb + ["shell", "input", "keyevent", "KEYCODE_WAKEUP"])
    run(adb + ["shell", "wm", "dismiss-keyguard"])
    run([str(ROOT / "gradlew"), f"-PmynahAbi={abi}", "assembleDebug", "assembleDebugAndroidTest", "--console=plain"])
    run(adb + ["install", "-r", str(ROOT / "app/build/outputs/apk/debug/app-debug.apk")])
    run(adb + ["install", "-r", str(ROOT / "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk")])
    command = adb + ["shell", "am", "instrument", "-r", "-w", "-e", "enableService", "true"]
    required = {
        ("dev.mynah.app.DeviceTest", name) for name in (
            "insertsIntoTheOriginalEditorAtItsCursorOnlyOnce",
            "refusesToOverwriteAnEditorChangedDuringDictation",
            "refusesAnEditorWhoseCursorMoved",
            "refusesPasswordFields",
            "refusesRichTextInsteadOfStrippingItsFormatting",
            "insertsIntoAnEmptyHintFieldWithoutAnExposedCursor",
            "refusesNonemptyFieldsWithoutAnExposedCursor",
        )
    }
    if args.model_smoke:
        cache = ROOT / ".native" / "smoke.wav"
        if not cache.exists() or hashlib.sha256(cache.read_bytes()).hexdigest() != WAV_SHA256:
            with urllib.request.urlopen(WAV_URL, timeout=60) as response:
                data = response.read()
            if hashlib.sha256(data).hexdigest() != WAV_SHA256:
                raise RuntimeError("Audio fixture checksum mismatch")
            cache.parent.mkdir(parents=True, exist_ok=True)
            cache.write_bytes(data)
        remote = "/data/user/0/dev.mynah.app/files/smoke.wav"
        run(adb + ["shell", "run-as", "dev.mynah.app", "mkdir", "-p", "files"])
        run(adb + ["shell", "run-as dev.mynah.app sh -c 'cat > files/smoke.wav'"],
            input=cache.read_bytes(), text=False)
        command += ["-e", "modelSmoke", "true", "-e", "wavFile", remote]
        required |= {
            ("dev.mynah.app.NativeSmokeTest", "downloadsLoadsAndTranscribesUsingTheRealNativeEngine"),
            ("dev.mynah.app.RecordingTest", "visibleStartPanelReturnsToAnOverlayAndCancelDiscardsTheSession"),
        }
    else:
        command += ["-e", "class", "dev.mynah.app.DeviceTest"]
    command += ["dev.mynah.app.test/androidx.test.runner.AndroidJUnitRunner"]
    lines = []
    status = {}
    passed = set()
    with subprocess.Popen(command, cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT) as process:
        for line in process.stdout:
            print(line, end="", flush=True)
            lines.append(line)
            if line.startswith("INSTRUMENTATION_STATUS: ") and "=" in line:
                key, value = line.removeprefix("INSTRUMENTATION_STATUS: ").strip().split("=", 1)
                status[key] = value
            if line.startswith("INSTRUMENTATION_STATUS_CODE:"):
                if line.strip().endswith(": 0") and "class" in status and "test" in status:
                    passed.add((status["class"], status["test"]))
                status = {}
            if "MYNAH_CONNECT_ACCESSIBILITY" in line:
                run(adb + ["shell", "settings", "put", "secure", "enabled_accessibility_services", "null"])
                run(adb + ["shell", "dumpsys", "accessibility"], capture_output=True)
                run(adb + ["shell", "settings", "put", "secure", "enabled_accessibility_services",
                           "dev.mynah.app/dev.mynah.app.DictationAccessibilityService"])
                run(adb + ["shell", "settings", "put", "secure", "accessibility_enabled", "1"])
        if process.wait() != 0:
            raise RuntimeError("Android instrumentation command failed")
    output = "".join(lines)
    report = args.report
    report.parent.mkdir(parents=True, exist_ok=True)
    report.write_text("Android integration test output\n" + output)
    if required - passed or "FAILURES" in output or "INSTRUMENTATION_FAILED" in output:
        raise RuntimeError(f"Android integration tests failed or skipped: {sorted(required - passed)}")
    print(f"Verified {len(required)} Android checks. " + (
        "Includes native inference and microphone cancellation." if args.model_smoke
        else "Model inference and microphone tests were not requested."))


if __name__ == "__main__":
    main()
