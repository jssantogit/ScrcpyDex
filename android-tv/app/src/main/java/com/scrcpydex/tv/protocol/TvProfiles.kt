package com.scrcpydex.tv.protocol

internal object TvProfiles {
    const val DEFAULT_INDEX = 2
    const val CUSTOM_INDEX = 4
    val resolutions = listOf(1280,1920,2560,3840)
    val frameRates = listOf(30,45,60)
    val profiles = listOf(
        StreamProfile(1280,60,8_000_000,audio=true,control=true),
        StreamProfile(1920,60,16_000_000,audio=true,control=true),
        StreamProfile(1920,60,24_000_000,audio=true,control=true),
        StreamProfile(1920,60,40_000_000,audio=true,control=true)
    )
    private val names = listOf("Desempenho","Equilibrado","Alta qualidade","Ultra (experimental)")
    val labels = profiles.mapIndexed { i,p -> names[i] + " · " + describe(p) } + "Personalizado…"
    fun describe(p: StreamProfile): String =
        (p.maxSize*9/16).toString() + "p · " + p.fps + " FPS · " + p.bitrate/1_000_000 + " Mbps · " + p.codec.option.uppercase()
}
