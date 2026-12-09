# Android TV third-party development notices

- [Ernest-su/adb v0.2.1](https://github.com/Ernest-su/adb/tree/v0.2.1), Apache-2.0: interfaces, persistent key identity and SPAKE2 pairing; local USB/TLS/multiplexer adaptations with attribution.
- [Genymobile scrcpy v5.0.1](https://github.com/Genymobile/scrcpy/tree/v5.0.1), Apache-2.0: official pinned server, protocol and gamepad-report adaptations.
- [Conscrypt 2.5.2](https://github.com/google/conscrypt), Apache-2.0: TLS provider.
- [Bouncy Castle 1.82](https://www.bouncycastle.org/), Bouncy Castle license (MIT-style): certificate construction.
- [kotlinx.coroutines 1.10.2](https://github.com/Kotlin/kotlinx.coroutines), Apache-2.0: coroutine runtime.
- [spake2-java 1.1.1](https://github.com/Flyfish233/spake2-java) and AndroidX/Kotlin runtime are transitive dependencies of the ADB module; resolved versions/artifacts are recorded by CI. Verify all license/NOTICE terms against the resolved inventory before distribution.
- The shared scrcpydex-server.jar is copied unchanged from the repository server directory. Source stays in server/src.

The repository root LICENSE is Apache-2.0. This is an initial direct dependency/source inventory, not a completed legal clearance or independently verified supply-chain lock. Include applicable full licenses and notices, obtain independently trusted dependency verification metadata, and check vulnerabilities before public release.
