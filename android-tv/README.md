# ScrcpyDeX TV — experimental Android TV alpha

Native Samsung DeX on Android TV via ADB, using the shared DeX activator and the official scrcpy 5.0.1 server. No PC/root required by the design; physical compatibility is still unverified. USB is the primary transport.

## Build
JDK 17, Gradle 9.1.0, SDK 36, AGP 9.0.1. From android-tv: `gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. The build verifies the official scrcpy server size and SHA-256; the client checks the local and remote hashes before launch.

## USB
Enable USB debugging, attach a data cable, authorize on the TV and Galaxy, and choose Testar USB or Iniciar DeX. Close other DeX sessions first.

## Experimental Wi-Fi
Use only a trusted private LAN. On the Galaxy enable Wireless debugging; enter the private IPv4 address, temporary pairing port, six-digit code and separate connection port in the TV dialog. Pairing uses the upstream ADB SPAKE2 implementation and the existing RSA identity. The session requires STLS and TLS 1.3 and uses the same bounded multiplexer as USB. No legacy TCP/5555 fallback, public address or automatic discovery. As in the AOSP host protocol, the phone verifies the paired client key; the client does not independently authenticate the phone certificate. Do not use an untrusted or shared network. Pairing is requested for each new wireless session; no pairing code is persisted. See https://android.googlesource.com/platform/packages/modules/adb/+/HEAD/docs/dev/adb_wifi.md and https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/android14-release/transport.cpp.

## Video and input
Fullscreen aspect-fit Surface, three initial profiles (1920/60/8 Mbps; 1280/60/6 Mbps; 1920/30/12 Mbps), raw stereo PCM audio, gamepad UHID, SDK keyboard and mouse input. Back opens the session menu, Enter resumes, Back again ends. The menu displays decoder output FPS and payload rates, not measured end-to-end latency. A first-frame deadline detects startup stalls without treating an idle static display as failure.

## Recovery
The app journals the exact owned activator name/PID keyed by a local hash of the target serial, and only signals a matching process. A new session on that device attempts recovery of the saved process before activation. If a foreign or unconfirmed display remains, it refuses to start; it does not issue a global disconnect or kill. Physical verification of shell teardown, cable detach and reconnect remains necessary. Automatic transport reconnection, measured A/V synchronization and physical latency benchmarks are not implemented.

See ../docs/ANDROID_TV_ARCHITECTURE.md and THIRD_PARTY_NOTICES.md. Experimental only; no release readiness implied.
