# ScrcpyDeX TV — USB diagnostic milestone

Experimental Android TV diagnostic only. No DeX activation, video, audio, Wi-Fi UI or input forwarding yet.

Build: JDK 17, Gradle 9.1.0, Android SDK 36, AGP 9.0.1. From android-tv run `gradle :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. Target API 33 for Android TV 13; minimum API 26. Install the resulting debug APK by sideloading, enable USB debugging on the Galaxy, connect a data cable to the Mi Box, select the device, approve USB and RSA authorization, and confirm the reported model/Android/ABI. No root. Unplug and repeat; report authorization failures, missing ADB interface, or any freeze.

Transport candidate: [Ernest-su/adb v0.2.1](https://github.com/Ernest-su/adb/tree/v0.2.1), Apache-2.0, artifact from JitPack. Source audited at tag: AdbClient, DefaultAdbClient, transport/UsbAdbTransport, build.gradle.kts and demo permission path. Supports ADB USB interface ff/42/01, USB bulk read/write, RSA auth, shell, sync and multiplexing. Unbounded stream queues with eager ACK, fixed 10s read timeout treated as EOF even during idle/auth, and legacy shell read error swallowed as EOF make it unsuitable for production streaming without remediation. Diagnostic limits response size, fixed read-only commands and closes client after each probe. No arbitrary shell or network listener. Upstream and transitive licenses/provenance must be verified before release; source and binary integrity/pin audit remains outstanding. Consider a hardened fork with consumer-driven ACK and bounded per-stream memory, explicit read failures and timeout/idle handling; validate throughput and detach/reconnect before choosing. The Gradle dependency resolution and APK are not yet proven.

See ../docs/ANDROID_TV_ARCHITECTURE.md for broader plan.
