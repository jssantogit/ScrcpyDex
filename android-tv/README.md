# ScrcpyDeX TV — 0.3.1-alpha

Native Samsung DeX on Android TV using the existing DeX activator and official scrcpy 5.0.1. No PC/root is required by design; actual device compatibility remains unverified. USB is primary.

## Build
JDK 17, Gradle 9.1.0, SDK 36, AGP 9.0.1. From android-tv: `gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:auditRuntimeArtifacts`. CI verifies both packaged server assets and publishes APK, lint/tests and an inventory of resolved runtime artifact SHA-256 values.

## Connection
USB: enable USB debugging on the Galaxy, attach a data cable, authorize on the TV and phone, choose Testar USB or Iniciar DeX. Do not run another DeX host concurrently. On a confirmed streaming-session detach, the foreground TV app waits up to 30 seconds to reconnect to the same already-authorized USB descriptor identity (vendor/product/serial). Missing permission, ambiguous serial or different device requires manual selection.

Experimental Wi-Fi: use only a trusted private LAN. Enable Wireless debugging, enter the private IPv4 address, pairing port, six-digit code and distinct connection port. Alternatively select Já pareado with the current connection IP/port. The pairing code is never persisted. ADB STLS and TLS 1.3 are required, no public DNS, plain TCP, or 5555 fallback. The phone authenticates the paired client; as in AOSP ADB the client does not independently authenticate the phone certificate. No unattended wireless reconnection. Do not use untrusted/shared networks.

## Profiles
Default Alta qualidade: 1920x1080 / 60 fps / 24 Mbps. Desempenho: 1280x720 / 60 / 8 Mbps; Equilibrado: 1920x1080 / 60 / 16 Mbps; Ultra (experimental): 1920x1080 / 60 / 40 Mbps. Custom profile: 720p/1080p/1440p/2160p, 30/45/60 fps, 1–60 Mbps, H.264 or H.265. Presets use H.264. The selected virtual DeX display is explicitly resized and queried; zero is forbidden. Encoder/device may still limit the delivered resolution/FPS/bitrate. No physical performance claims.

## Input and playback
Fullscreen aspect-fit Surface, gamepad UHID, SDK keyboard and mouse, raw stereo PCM. Back opens the session menu with focusable Retomar and Encerrar DeX actions; Back from that menu resumes. Menu shows decoder name, decoded FPS, payload rates and estimated A/V timing where available. AudioTrack playback timestamps guide video presentation only within a 60 ms hold budget; stale/incompatible samples fall back to immediate rendering. This is not a measured A/V offset or end-to-end latency result.

## Recovery and validation
An exact owned activator PID/name is journaled by local hash of target serial. A fresh connection attempts targeted recovery, refuses foreign/unconfirmed displays, and avoids global kills. No device-independent recovery guarantee. See [final source audit and physical gates](../docs/ANDROID_TV_FINAL_AUDIT.md). No production/public release authorized.

## Visual identity
Native Android TV adaptation of desktop Avalonia ThemeColors and ThemeIcons: charcoal and orange, two-column device/controls layout, shared original logo and smartphone artwork staged from existing desktop assets, dedicated TV remote focus, themed settings/pairing dialogs and translucent in-session menu. The palette/icon parity and packaged artwork hashes are checked by CI. Native manual Wi-Fi pairing remains; desktop QR pairing, AcrylicBlur and exact desktop typography are not ported. No physical screenshot or visual smoke yet.
