# Fix empty Android editor capture

## Reproduction

The user reproduced the error in a focused empty editor on the connected Samsung phone. A metadata-only diagnostic build reported:

```text
D/MynahTarget: Invalid selection -1..-1; hint=true
```

The app had already accepted the node as editable, enabled, non-password, non-sensitive, and capable of setting text. It failed only the selection bounds check. No field text or audio was logged.

## Cause and fix

An empty editor can expose its placeholder through accessibility while leaving both cursor offsets unset. The original adapter constructed an invalid `EditSnapshot` and showed a generic non-password-field error.

`DictationAccessibilityService.snapshot` now normalizes `-1, -1` to `0, 0` only when the captured user text is empty. The placeholder remains excluded from user text. Nonempty unknown selections, passwords, sensitive fields, rich formatting, and changed-target refusal retain their original checks. Both initial capture and pre-insertion validation use the same normalization.

Fix Root Causes kept the change at the accessibility metadata boundary instead of removing selection validation. Prove It Works required checking the original phone field as well as the synthesized regression.

## Verification

- The user confirms the installed fix records and inserts into the same original field. Their exact confirmation was `Listening and insertion work`.
- Nine Android 15 emulator tests pass, including empty-hint insertion without an exposed cursor and refusal of nonempty fields with unknown cursor offsets. See [android-target-after.log](android-target-after.log).
- With only the production fix temporarily removed, the seven editor checks report exactly one failure, `insertsIntoAnEmptyHintFieldWithoutAnExposedCursor`. The other six pass. See [android-target-before.log](android-target-before.log). The fix was then restored unchanged.
- Six Android unit tests and Android lint pass. Lint has no errors and retains its existing warnings.
- Desktop tests still pass without changing any Rust source. Final build output and artifact inspection are saved in [android-target-build.log](android-target-build.log).
- The phone's downloaded models and preferences were preserved by an in-place APK update.
- The final APK was rebuilt for arm64 after emulator checks. The phone disconnected after the user's successful test, so no final on-device APK checksum comparison was possible. The verified phone build and final APK use the same production fix.
- The temporary USB awake setting was restored to its original value, zero. Other accessibility services were not reconfigured.

The initial emulator attempts were blocked by an unrelated System UI ANR dialog. Those no-focus results were not treated as evidence about the editor bug. After dismissing the emulator dialog, the expanded suite passed.

## Scope

This fixes the empty-field rejection. It does not add a new hardware shortcut or establish Parakeet performance on the phone. The final app contains no temporary target-diagnostic logging.

## Suggested change description

Accept focused empty Android editors that expose a placeholder but no cursor selection. Preserve refusal for nonempty unknown selections and all protected-field checks. Add positive and negative Android regressions, plus a configurable test-report path so later checks do not overwrite initial verification evidence.

Dispatch ledger: investigation, implementation, and device verification ran in-thread. One confirmed boundary condition required a single-function fix, and physical-phone control needed one operator. No subagents or remote publication were needed.
