package com.scrcpydex.tv.protocol

import java.util.Locale

internal data class StreamProfile(
    val maxSize: Int = 1920,
    val fps: Int = 60,
    val bitrate: Int = 24_000_000,
    val codec: VideoCodec = VideoCodec.H264,
    val audio: Boolean = false,
    val control: Boolean = false
) {
    init {
        require(maxSize in 640..3840 && fps in 15..60 && bitrate in 1_000_000..60_000_000)
    }
}

internal object ServerCommand {
    const val PATH = "/data/local/tmp/scrcpydex-tv-scrcpy-server.jar"
    fun displaySize(displayId: Int, profile: StreamProfile): String {
        require(displayId > 0)
        // Only the newly activated DeX display is resized. Never alter display zero.
        return "wm size " + profile.maxSize + "x" + (profile.maxSize*9/16) + " -d " + displayId
    }
    fun socket(scid: Int): String {
        require(scid in 1..Int.MAX_VALUE)
        return "localabstract:scrcpy_" + String.format(Locale.ROOT, "%08x", scid)
    }
    fun launch(scid: Int, displayId: Int, profile: StreamProfile): String {
        require(scid > 0 && displayId > 0)
        val id = String.format(Locale.ROOT, "%08x", scid)
        return listOf("CLASSPATH=" + PATH, "app_process", "/", "com.genymobile.scrcpy.Server",
            StreamProtocol.VERSION, "scid=" + id, "tunnel_forward=true", "video=true",
            "audio=" + profile.audio, "control=" + profile.control, "display_id=" + displayId,
            "video_codec=" + profile.codec.option, "max_size=" + profile.maxSize,
            "max_fps=" + profile.fps, "video_bit_rate=" + profile.bitrate,
            "audio_codec=raw", "send_device_meta=true", "send_dummy_byte=true",
            "send_stream_meta=true", "send_frame_meta=true", "clipboard_autosync=false").joinToString(" ")
    }
}
