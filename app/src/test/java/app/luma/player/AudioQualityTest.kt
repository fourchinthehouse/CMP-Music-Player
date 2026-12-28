package app.luma.player

object AudioQualityTest {
    fun run() {
        for((rate,quality) in listOf(32 to "LQ",127 to "LQ",128 to "MQ",255 to "MQ",256 to "HQ",320 to "HQ")) check(AudioQuality.classify(rate,"audio/mpeg")==quality)
        for(mime in listOf("audio/aac","audio/mp4a-latm","audio/opus")) {
            check(AudioQuality.classify(79,mime)=="LQ")
            check(AudioQuality.classify(80,mime)=="MQ")
            check(AudioQuality.classify(159,mime)=="MQ")
            check(AudioQuality.classify(160,mime)=="HQ")
        }
        check(AudioQuality.classify(95,"audio/vorbis")=="LQ")
        check(AudioQuality.classify(96,"audio/vorbis")=="MQ")
        check(AudioQuality.classify(192,"audio/vorbis")=="HQ")
        for(mime in listOf("audio/flac","audio/alac","audio/raw"," Audio/FLAC; rate=44100")) check(AudioQuality.classify(0,mime)=="HQ")
        check(AudioQuality.classify(0,"")==null && AudioQuality.classify(-5,"audio/mpeg")==null)
        check(AudioQuality.classify(96,"audio/wav")=="LQ") // A container alone is not proof of lossless PCM.
        check(AudioQuality.classify(Int.MAX_VALUE,"unknown")=="HQ")
        println("PASS quality: MP3/AAC/Opus/Vorbis boundaries, lossless, missing data and container ambiguity")
    }
}
