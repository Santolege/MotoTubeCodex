# MotoTubeCodex 1.6.8 (18) — local release candidate

This ARM Android build uses the existing development certificate for in-place upgrades.
It is a non-debuggable release variant for local testing. Keep the installed app and its data.
Do not uninstall or downgrade to recover an old profile. Older builds cannot read encrypted preferences.

- Stream sessions ignore late callbacks and recover from connection loss with bounded retries.
- Adaptive bitrate and thermal limits reduce load. Chat history and overlay buffers are bounded.
- Audio stall and timestamp warnings, MP4 track checks and disk thresholds protect recordings.
- Chat recovers after interruptions and skips stale speech. Search and video requests ignore stale results.
- Tap the studio status for diagnostics and filtered export. Stream profiles and app cookies use Android Keystore.
- Disable key retention in stream settings to keep the key in the current studio session only.

## Installation

Verify the APK hash in SHA256SUMS.txt. Extract the USB ZIP and run Install-MotoTubeCodex.cmd
with one authorized Android phone attached, or use adb install -r MotoTubeCodex-1.6.8.apk.
The source ZIP excludes signing keys. Rebuilding elsewhere requires the original certificate to upgrade.

## Validation scope

Automated tests use synthetic media and simulated network events. Real capture, BRB privacy,
network handover, hour-long recording and a two-hour private broadcast remain field tests.
The device already ran 1.6.8. Legacy preference fixtures and certificate comparison cover
parts of the 1.6.7 upgrade path, not a direct installation over that version.
