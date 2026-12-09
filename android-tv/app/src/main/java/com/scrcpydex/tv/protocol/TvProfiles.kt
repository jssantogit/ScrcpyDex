package com.scrcpydex.tv.protocol

internal object TvProfiles {
    val labels = listOf("Equilibrado · até 1080p / 60 fps","Desempenho · até 720p / 60 fps","Qualidade · até 1080p / 30 fps")
    val profiles = listOf(
        StreamProfile(1920,60,8_000_000,audio=true,control=true),
        StreamProfile(1280,60,6_000_000,audio=true,control=true),
        StreamProfile(1920,30,12_000_000,audio=true,control=true)
    )
}
