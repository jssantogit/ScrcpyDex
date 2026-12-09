# ScrcpyDeX TV — experimental USB alpha

The first Android TV client integrates a USB ADB diagnostic and an experimental native DeX session (existing shared Samsung helper, official scrcpy 5.0.1, H.264 Surface decoding, raw PCM audio, Android gamepad UHID). The UI remains a diagnostic shell, not the final TV interface. No physical compatibility, latency or performance has been established.

Build: JDK 17, Gradle 9.1.0, Android SDK 36, AGP 9.0.1. From android-tv run `gradle :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. The build includes the existing helper and downloads scrcpy-server-v5.0.1 from Genymobile; size and SHA-256 are checked against upstream build documentation. The client checks the local and remote server hashes before launch. The APK is not a public release.

USB: enable USB debugging on the Galaxy, connect a data cable to the Mi Box, authorize both devices, and select either Testar USB or Iniciar DeX. Close any existing DeX session before starting. The activity closes its owned connection on stop, surface destruction or detach; actual remote cleanup must be verified. Gamepads are forwarded only after video renders, not while navigating the local menus; removal/focus loss sends neutral and destroy reports. Rumble and LEDs are not forwarded.

ADB: the adapted USB client retains the public interfaces and persistent RSA key provider from [Ernest-su/adb v0.2.1](https://github.com/Ernest-su/adb/tree/v0.2.1). Local adaptations add per-stream receive credit on consumption, bounded queues and payload sizes, explicit EOF vs failures, cancellation-aware idle reads and a fresh client per session. Android bulkTransfer cannot distinguish all timeout and error states; physical tests must validate partial reads, idle, reconnect, detach and throughput. Wi-Fi TLS still requires a hardened transport and verified peer trust; do not claim Wi-Fi support yet.

Remaining: robust remote teardown and stale-session recovery; decoder fallback/geometry, performance metrics and audio sync; keyboard/mouse, TV fullscreen/menu UX, authenticated Wi-Fi; comprehensive tests, dependency audit, physical validation. See ../docs/ANDROID_TV_ARCHITECTURE.md.
