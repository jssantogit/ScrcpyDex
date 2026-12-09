# Android TV development notices

- Ernest-su/adb v0.2.1, Apache-2.0: [source and license](https://github.com/Ernest-su/adb/tree/v0.2.1). Diagnostic dependency; full transitive inventory and integrity validation required before release.
- Genymobile scrcpy v5.0.1, Apache-2.0: [source and license](https://github.com/Genymobile/scrcpy/tree/v5.0.1). The protocol implementation is based on Streamer.java, DesktopConnection.java and ControlMessageReader.java; the gamepad descriptor and mapping are adapted from app/src/hid/hid_gamepad.c. Kotlin adaptation is marked in source. Preserve upstream attribution and include complete applicable notices in distribution. The repository root LICENSE is Apache-2.0.
- The shared scrcpydex-server.jar is copied from the existing repository server directory by the Android build. Its source remains in server/src and no separate implementation is introduced.

No public release is authorized by this milestone.
