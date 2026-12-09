# ScrcpyDeX TV — technical foundation (2026-12-09)

Status: research and proposed architecture; no Android implementation, build or physical validation yet.

## Scope and constraints
Native Android TV client, first target Mi Box Android 13 (API 33) + Galaxy S23. USB first, Wi-Fi with authenticated Android Wireless Debugging second. No root, intermediary computer, Miracast or Chromecast. Native Samsung DeX, not just screen mirroring or generic virtual display. Gaming, physical gamepad, keyboard/mouse, audio and stable low latency. Preserve existing desktop and PR #1; this branch starts from main independently. Proposed Android Kotlin/Gradle project under android-tv/ with separate CI.

## Existing repository evidence
- [AdbService.cs](https://github.com/jssantogit/ScrcpyDex/blob/feat/gamepad-uhid-forwarding/src/ScrcpyDex.Core/Services/AdbService.cs): DeployAndActivateDeXAsync uploads scrcpydex-server.jar to /data/local/tmp, invokes the existing helper using app_process and retains the activator shell; parses DEX_ACTIVATED_DISPLAY_ID / dumpsys display; StopDeXSessionAsync performs disconnect and fallback cleanup. Keep helper source/build shared; do not rewrite Samsung activation as a generic scrcpy new-display.
- [ScrcpyExecutionService.cs](https://github.com/jssantogit/ScrcpyDex/blob/feat/gamepad-uhid-forwarding/src/ScrcpyDex.Core/Services/ScrcpyExecutionService.cs): desktop starts separate official executable; gamepad=uhid requires >=3.1, not a custom gamepad protocol. TV must implement the wire protocol instead of calling desktop binary.
- [Third-party notices](https://github.com/jssantogit/ScrcpyDex/blob/feat/gamepad-uhid-forwarding/docs/THIRD_PARTY_NOTICES.md): desktop release pins official 5.0.1. Align TV client/server to this exact version; verify official artifact and SHA-256 independently before bundling. Do not merge desktop changes as a prerequisite. Desktop UHID physical smoke remains pending per project state.

## Candidate assessment
| Reference | Reported capability | Reuse decision |
|---|---|---|
| [dhun2666/scrcpy-client-for-android](https://github.com/dhun2666/scrcpy-client-for-android) | Apache-2.0; exact 5.0.1 protocol, MediaCodec, audio, displayId, TLS pairing, diagnostics | Leading reference for streaming/protocol; USB not advertised. Audit source, tests and licenses before importing. |
| [feggaa/scrcpy-android](https://github.com/feggaa/scrcpy-android) | MIT; USB and Wi-Fi, built-in ADB | Candidate for USB transport and flow control; verify compatibility and license of dependencies. |
| [Ernest-su/ascrcpy](https://github.com/Ernest-su/ascrcpy) | Apache-2.0 reported; USB Host and wireless TLS through AdbClient | Alternative unified transport; verify library source, version and provenance before selection. |
| [sw3gmach1n3/Scrcpy_for_Android](https://github.com/sw3gmach1n3/Scrcpy_for_Android) | USB + wireless, scrcpy 3.3.4 | Reference for USB lifecycle; license of app not confirmed, no code import until verified. |
| [zwc456baby/ScrcpyForAndroid](https://github.com/zwc456baby/ScrcpyForAndroid) | USB + TCP, GPL-3.0 | Behavioral reference only; avoid copying GPL implementation into Apache-2.0 project. |

README claims are not hardware validation. Do not combine arbitrary code from multiple stacks; select one transport after source-level assessment. Upstream libadb-android USB support is not established; do not assume it from TCP support. Retain third-party attributions and pin versions/commits.

## Proposed architecture
- Transport: common ADB session interface with shell (persistent and one-shot), sync push, remote socket streams, cancellation, close. USB backend uses UsbManager permission, ADB interface class 0xff/subclass 0x42/protocol 0x01, bulk IN/OUT, explicit detach handling, ADB authentication and stream multiplexing. Wi-Fi uses TLS pairing, secure persistent identity, mDNS connect endpoint discovery. No exposure of legacy port 5555 by default. USB host and cable capability must be probed.
- DeX session: authenticate -> inspect target -> deploy existing helper -> keep its shell open -> wait for a positive, verified DeX display ID -> negotiate display size/DPI if needed -> push/start official scrcpy server -> connect video/audio/control streams. Explicit mirroring mode only; never report display 0 as successful DeX. Stop owned streams, release HID, stop scrcpy, disconnect owned helper; avoid indiscriminate pkill and interference with other sessions. Reconnect bounded and explicit on loss.
- Scrcpy: implement exact 5.0.1 server option/framing and control messages; use ADB localabstract stream connections with forward-tunnel server mode, verify order/metadata/dummy byte against pinned protocol. No desktop ADB binary required. Bound packet sizes, partial reads and queues; handle codec config/keyframes and resolution changes. Separate control traffic from decoder work.
- Video: hardware MediaCodec -> SurfaceView/Surface, capability probe for H.264/H.265 and low latency; request low latency only if supported. Default experimental H.264, 1080p60 ceiling, 8–12 Mbps initial test profile; 720p60 / 1080p30 fallback. No unconditional frame drops of inter-dependent compressed frames; recover at keyframe if needed. Track decode/render throughput, dropped frames, queue depth, client p50/p95 latency.
- Audio: scrcpy audio stream -> decoder if necessary -> AudioTrack; measure buffer/underruns and A/V sync, allow disabling for diagnosis.
- Input: Android InputDevice, KeyEvent and MotionEvent to upstream UHID_CREATE/INPUT/DESTROY equivalents. Port pinned upstream HID descriptor and normalized report mapping, digital buttons, D-pad, triggers and axes. Handle deadzones, key-up, neutral reports and hotplug; separate TV UI focus from remote session. Mouse pointer capture/relative axes and keyboard HID mapping; system reserved keys may remain local. Physical game compatibility needs smoke (8BitDo + EA FC).
- TV shell: launcher LEANBACK_LAUNCHER, touchscreen optional, D-pad navigation, focus indicators, fullscreen landscape, start/stop/transport/preset and diagnostics. No file manager/recording/complex UI in POC.
- Security: ADB target consent required; locally stored protected identity, no exported debug service, no arbitrary shell UI needed, no credentials in logs.

## Work plan and gates
1. Source-level dependency audit (license/provenance, USB backend, TLS, exact protocol, tests); select transport/library and document pins.
2. Isolated Android Gradle app and USB diagnostic APK: enumerate and request permission, claim ADB interface, authenticate, execute getprop/dumpsys on owned S23; record structured failures. Gate: physical Mi Box can claim interface and run commands without root or PC.
3. Reuse shared helper build, activate/verify/stop native DeX over USB and recover on detach; display 0 is failure for DeX.
4. Official pinned scrcpy streaming, H.264 video Surface and audio; add Wi-Fi TLS using same session contract.
5. UHID gamepad, mouse and keyboard; TV focus/navigation; reconnect/cleanup, profiles and telemetry.
6. Unit tests: ADB fragmented packet/streams/auth/detach, version-specific framing and controls (golden vectors), display ID parser ambiguity, session transitions/cancellation, input reports/neutral/hotplug, decoder queue bounds. Android build/lint/tests, artifact inspection; full CI after implementation block, targeted checks earlier for structural risks.
7. Physical matrix: USB and Wi-Fi, 720p60 and 1080p30/60, H.264 then H.265 where supported, 10+ reconnects, 30-minute play sessions, audio, gamepad axes/buttons in actual game, no stuck HID, native DeX clean stop. Compare median and p95 end-to-end latency with external high-speed camera, same TV Game Mode, same device/settings; client telemetry alone is not end-to-end latency. 60 FPS is a target, not a promise.

## Remaining risks
Mi Box model/SoC/firmware and USB access unknown; codec performance and Android TV input restrictions unmeasured. Samsung helper depends on vendor APIs and One UI version. Candidate implementations not yet source-audited; do not ship unverified binaries or assume version interchangeability. TV USB 2.0 has sufficient nominal bandwidth for compressed video but charging, controller hubs and sustained throughput must be tested.

## Primary references
- https://github.com/Genymobile/scrcpy/blob/v5.0.1/doc/develop.md
- https://github.com/Genymobile/scrcpy/blob/v5.0.1/app/src/hid/hid_gamepad.c
- https://developer.android.com/develop/connectivity/usb/host
- https://developer.android.com/about/versions/11/features
- https://developer.android.com/training/tv/get-started/create
- https://developer.android.com/training/tv/get-started/controllers
