package com.scrcpydex.tv.dex

internal object OwnedProcess {
    private val namePattern = Regex("scrcpydex\\.tv\\.[a-f0-9]{32}")
    private val pidPattern = Regex("^SCRCPYDEX_TV_PID=([0-9]+)$")
    fun pid(line: String): Int? = pidPattern.matchEntire(line.trim())?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 1 }
    fun launch(name: String, path: String): String {
        require(namePattern.matches(name) && path == DexActivation.PATH)
        return "echo SCRCPYDEX_TV_PID=$$; exec env CLASSPATH=" + path +
            " app_process /data/local/tmp --nice-name=" + name + " com.scrcpydex.server.Server activate"
    }
    fun stop(name: String, pid: Int): String {
        require(namePattern.matches(name) && pid > 1)
        // Only signal the PID if argv[0] is our unguessable session name.
        val cmd = "/proc/" + pid + "/cmdline"
        return "if [ \"$(tr '\\000' '\\n' < " + cmd + " 2>/dev/null | head -n 1)\" = '" +
            name + "' ]; then kill -TERM " + pid + "; fi"
    }
}
