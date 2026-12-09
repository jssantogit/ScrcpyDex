# Android TV final implementation/source audit — 2026-12-09

Scope: `feat/android-tv-client`, review of the Android-specific implementation through e6ddba4 and this audit commit. This document closes the initial implementation/source-review stage, not hardware validation or release clearance.

## Baseline and isolation

- Last fully validated baseline: dc3702a, Android workflow #48328658490 and desktop #48328658687 Green.
- Main comparison at e6ddba4: 21 commits ahead, 0 behind; 50 added files under android-tv, Android workflow and Android architecture documentation only. No existing desktop source or PR #1 changes.
- New validation required for this final block. Do not treat a Green from the previous commit as evidence for this one.

## Implementation and audit findings

| Area | Source evidence / review result | Remaining physical or release gate |
| --- | --- | --- |
| USB transport | ADB interface selection; bounded per-stream receive credit; idle vs partial-transfer handling; payload deadline and send failure closes connection. Fixed host-side zero-length packet termination (AOSP ZLP docs) and reduced read-call overhead on API 28+. | Mi Box host permission, actual ZLP behavior, sustained 24/40 Mbps, detach/idle and throughput. |
| Wireless | Manual ADB pairing via SPAKE2; STLS required, TLS 1.3, bounded shared multiplexer, private IPv4 only, no TCP/5555 downgrade. Already-paired connection option. | Pairing on Galaxy, changed connection port, encrypted connection and throughput. No independent server certificate identity in standard ADB; trusted private LAN only, no unattended wireless reconnect. |
| Activation and resolution | Existing shared helper, exact positive display marker; refusal of existing ScrcpyDeX display; resize/query only positive display ID. Default 1920x1080/60/24 Mbps, 720p/60/8, 1080p/60/16 and 1080p/60/40; custom up to 4K/60/60 H.264/H.265. | Verify actual Samsung display lifecycle and captured dimensions; no changes to display zero; actual codec throughput. |
| Server provenance | Official 5.0.1 exact byte length and SHA-256 in build and runtime, remote hash before launch. CI checks APK assets against official hash and existing helper bytes. | Helper reproducible-build provenance and distribution notices remain release checks. |
| Video | Protocol framing/dimensions and bounds; hardware decoder preference, retry without low-latency flag and type fallback; one frame handoff; first-frame deadline, aspect-fit Surface. No blind compressed frame dropping. | Decode capability, sustained frames and latency with actual Mi Box. |
| Audio/A-V | Raw stereo PCM at 48 kHz, nonblocking bounded AudioTrack, playback timestamp-derived clock, video hold capped at 60 ms; invalid/stale/discontinuous timestamp => immediate render. | Verify actual sound routing, audio underrun, measured lip-sync and game latency. Timing estimate is not measured lip-sync. |
| Input/UI | UHID reports, controller hotplug/neutral release; keyboard and mouse SDK input, normalized coordinates and button dedupe; full-screen menu, profiles and saved nonsecret settings. | EA FC gamepad behavior, pointer, keyboard, focus, disconnect, resolution scaling. |
| Recovery | Owned activator PID/name journal per local serial hash, targeted TERM and completion marker; foreground USB detach recovery with same authorized descriptor identity, 30s window, no auto-select ambiguous/different hardware; Wi-Fi re-entry manual. | App exit, process death, unplug, reconnect, permission reauthorization, stale process safety. No global kill. |
| Dependencies | Direct versions explicit; JitPack group allowlist; SHA-256 inventory of all resolved runtime artifacts in CI; documentation of direct licenses. | Independently verify resolved transitive artifact hashes and licenses, reproducible helper, vulnerability review before public distribution. Inventory does not establish trust or CVE clearance. |

References: [AOSP USB ZLP](https://android.googlesource.com/platform/packages/modules/adb/+/HEAD/docs/dev/zero_length_packet.md), [Android USB API](https://developer.android.com/reference/android/hardware/usb/UsbDeviceConnection), [scrcpy server and hash](https://github.com/Genymobile/scrcpy/blob/v5.0.1/doc/build.md), [audio PTS](https://github.com/Genymobile/scrcpy/blob/v5.0.1/server/src/main/java/com/genymobile/scrcpy/audio/AudioRecordReader.java), [ADB Wi-Fi](https://android.googlesource.com/platform/packages/modules/adb/+/HEAD/docs/dev/adb_wifi.md).

## CI gate

Compile, unit tests, lint, debug APK, runtime artifact inventory, APK asset verification. Upload `ScrcpyDeX-TV-Alpha` and `ScrcpyDeX-TV-Audit`. The latter includes tests, lint and dependency/APK hashes. Record final run and commit after Green. Any failure is a real gate; do not skip tests to produce a release.

## Final physical acceptance (one consolidated smoke)

1. Mi Box Android 13 + Galaxy S23, USB host/data cable; authorize USB and RSA. First run diagnostic, then start DeX. Verify independent DeX display, not mirror. Confirm dimensions from captured header; phone primary display size unchanged.
2. Default 1080p/60/24 Mbps H.264: 30 minutes active gameplay/motion (static screens need not emit 60 unique frames). Record decoded FPS (mean and low percentile from windows), actual bitrate, decoder name, audio, failures. Check 8/16/40 Mbps and H.265/custom profiles; don't infer frame rate from selected limit. Initial goal sustained near 60 during active motion, no repeatable stalls, no major quality degradation; if device limits arise, document before choosing a fallback.
3. 8BitDo USB/Bluetooth gamepad connected to TV: buttons, triggers, sticks, D-pad, hotplug, focus/menu, no stuck inputs, EA FC. Keyboard/mouse and pointer scaling.
4. Audio: verify game audio, system audio limitations and A/V sync with a synchronized visual/audio event; measure offset externally. Measure input-to-photon with high-speed camera, compare USB and Wi-Fi using same workload and profile; report median/p95, frame time and drop/stall behavior.
5. Ten start/stop/reconnect cycles; cable unplug/replug, permission revoked, stop via Back, app background/close, stale owned activator recovery; verify no other DeX session is affected. USB reconnect only with same authorized identity; manual fallback if OS revokes USB permission.
6. Wi-Fi pairing and already-paired reconnect on trusted LAN, invalid code/port, changed port, disconnect; no plain TCP or public addresses. Record performance separately from USB.
7. Verify no remote orphan process/active ScrcpyDeX display after successful teardown. No Main merge or release before user accepts physical results and release-specific dependency audit.

## Status

Initial implementation and source audit recorded. **Current final-block CI and physical smoke are not yet confirmed.** No claim of real 60 FPS, 24 Mbps delivery, measured latency, or Mi Box compatibility.

## 0.3.1-alpha visual follow-up

User approved reusing the desktop visual identity instead of a Google TV redesign. Android-native two-column layout and stateful device panel, original shared logo and device PNG files staged from desktop, charcoal/orange palette and desktop icon vectors, focused controls for D-pad, and a translucent session menu with explicit resume/stop actions. CI now verifies palette and icon parity and the original artwork inside the APK. No desktop changes. Actual TV layout, focus and overscan are physical smoke gates; QR pairing and AcrylicBlur are not ported. This does not change the prior hardware and dependency gates.
