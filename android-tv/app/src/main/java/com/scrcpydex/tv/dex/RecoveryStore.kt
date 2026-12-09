package com.scrcpydex.tv.dex

import android.content.Context
import android.content.SharedPreferences
import ernest.ascrcpy.adb.AdbClient
import java.security.MessageDigest
import kotlinx.coroutines.withTimeout

internal data class OwnedRecord(val name: String,val pid: Int) {
    init { require(OwnedProcess.validName(name) && pid > 1) }
    fun encode(): String = name + ":" + pid
    companion object {
        fun decode(value: String): OwnedRecord? {
            val parts = value.split(':')
            if (parts.size != 2) return null
            val pid = parts[1].toIntOrNull() ?: return null
            if (pid <= 1 || !OwnedProcess.validName(parts[0])) return null
            return OwnedRecord(parts[0],pid)
        }
    }
}

/** Store only an owned remote process name/PID, keyed by hash of the target's serial.
 * No display state, password, connection code, or raw serial is persisted.
 */
internal class RecoveryStore private constructor(private val prefs: SharedPreferences,private val key: String) {
    fun remember(record: OwnedRecord) {
        check(prefs.edit().putString(key,record.encode()).commit()) { "Unable to save recovery record" }
    }
    suspend fun recover(client: AdbClient) {
        val raw = prefs.getString(key,null) ?: return
        val record = OwnedRecord.decode(raw) ?: error("Invalid local session recovery record")
        withTimeout(6000) { finish(client,record) }
        // Allow Samsung's display teardown to settle before checking for an existing display.
        kotlinx.coroutines.delay(300)
    }
    suspend fun finish(client: AdbClient, record: OwnedRecord) {
        val output = client.shell(OwnedProcess.cleanup(record.name,record.pid)).text()
        check(OwnedProcess.cleaned(output)) { "Owned process teardown not confirmed" }
        if (prefs.getString(key,null) == record.encode())
            check(prefs.edit().remove(key).commit())
    }

    companion object {
        suspend fun forDevice(context: Context,client: AdbClient): RecoveryStore {
            val serial = client.shell("getprop ro.serialno").text().trim()
            check(serial.length in 1..128 && !serial.equals("unknown",true) && !serial.all { it == '0' } &&
                serial.all { it.isLetterOrDigit() || it in "._-" }) {
                "Unable to determine device identity for safe session recovery"
            }
            val hash = MessageDigest.getInstance("SHA-256").digest(serial.toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            return RecoveryStore(context.getSharedPreferences("owned_sessions",Context.MODE_PRIVATE),hash)
        }
    }
}
