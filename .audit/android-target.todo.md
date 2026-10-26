# Fix Android focused-field rejection

- [x] Reproduce it yourself on the matching surface via the control skill. The own-app test works after text entry; the user's failing empty field was captured with metadata-only diagnostics because injected Samsung shortcut keys do not dispatch the configured shortcut.
- [x] Binary-search the cause. The failing field reports selection -1..-1 and hint=true. Other eligibility checks pass.
- [x] Plan the fix. One existing function at the accessibility boundary normalizes only missing offsets on an empty snapshot. Implemented in-thread because the change is seven lines and does not introduce an interface.
- [x] Verify on the same surface. The user confirms Listening and insertion work in the original field after installing the fix.
- [x] Stage the commits so the failing repro lands before the fix in git history. Regression coverage is commit dc2389c, before the production change.
- [x] Run Wrap up. Regression coverage precedes the fix. Save passing checks and phone confirmation, keep the final APK arm64, and leave changes on the existing Android branch without pushing.

Scope: diagnose the existing non-password-field rejection on the connected Samsung phone, preserve password and changed-target protection, add a regression test, and reinstall a verified fix. Use Mynah's own test editor to avoid reading unrelated app contents. Do not change the phone's other accessibility services.

Throughput checkpoint: app and model already installed, arm64 builds are cached, and adb is authorized. The device-panel integration is disabled and the agent-device binary is absent from PATH, so use the official version-pinned agent-device npm CLI against adb. If the phone is locked, request an unlock rather than attempting authentication.

Data shape: captured editor node plus text/selection snapshot. Candidate failures include focus pointing to a system shortcut window, invalid empty-field selection, sensitivity flags, or formatting spans from the keyboard. Record metadata only, never field contents or audio.

Confirmed mechanism: the empty editor's placeholder is not user text. Android can expose no selection until actual text is entered. Normalize both missing offsets to zero only for an empty text snapshot. Keep rejecting unknown offsets for nonempty text.

Physical-phone control required two unlocks and a temporary USB awake setting. The original value, zero, was restored after the user confirmed the fix. Other accessibility services were not reconfigured. Temporary metadata diagnostics were removed from the final app.
