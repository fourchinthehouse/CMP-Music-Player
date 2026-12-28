package app.luma.player

/** A format-aware bitrate class, not a measurement of the recording or source fidelity. */
object AudioQuality {
    private val lossless=setOf("audio/flac","audio/x-flac","audio/alac","audio/x-alac","audio/raw")
    private val efficient=setOf("audio/mp4a-latm","audio/aac","audio/aacp","audio/opus")
    fun classify(kbps: Int,mime: String): String? {
        val type=mime.substringBefore(';').trim().lowercase(java.util.Locale.ROOT)
        if(type in lossless) return "HQ"
        if(kbps<=0) return null
        val (high,medium)=when {
            type in efficient -> 160 to 80
            type=="audio/vorbis" -> 192 to 96
            else -> 256 to 128
        }
        return when { kbps>=high -> "HQ"; kbps>=medium -> "MQ"; else -> "LQ" }
    }
}
