package com.scrcpydex.tv.adb

import ernest.ascrcpy.adb.transport.AdbTransport

/** Transport that must upgrade through STLS before accepting ADB CNXN. */
internal interface TlsUpgradeTransport : AdbTransport {
    suspend fun upgrade()
}
