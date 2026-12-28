package app.luma.player

import kotlin.math.*

object XplodPresetTest {
    fun run() {
        val gains=EqualizerDsp.PRESETS.getValue("XPLOD · CMP")
        check(gains.size==16 && gains.all { it.isFinite() && it in -12f..12f })
        check(gains!=EqualizerDsp.PRESETS.getValue("Глубокий бас"))
        fun level(frequency: Double,rate: Int,channels: Int): Double {
            val frames=rate/2
            val samples=ShortArray(frames*channels) { i ->
                if(channels==2 && i%2==1) 0 else (sin(2*PI*frequency*(i/channels)/rate)*10000).roundToInt().toShort()
            }
            val dsp=EqualizerDsp().apply { settings=EqualizerDsp.Settings(true,0f,gains) }
            dsp.process(samples,samples.size,rate,channels)
            check(dsp.headroomDb.isFinite() && dsp.headroomDb>0f)
            if(channels==2) check(samples.indices.filter { it%2==1 }.all { samples[it]==0.toShort() })
            return sqrt((frames/4 until frames).sumOf { val v=samples[it*channels].toDouble(); v*v }/(frames-frames/4))
        }
        for(rate in listOf(32000,44100,48000,96000)) for(channels in 1..2) {
            val mid=level(1000.0,rate,channels)
            check(level(63.0,rate,channels)/mid>1.8) { "Bass contrast at $rate Hz/$channels channels" }
            check(level(10000.0,rate,channels)/mid>1.5) { "Treble contrast at $rate Hz/$channels channels" }
        }
        val original=ShortArray(8000) { ((it*7919)%60000-30000).toShort() }
        val bypass=original.copyOf()
        EqualizerDsp().apply { settings=EqualizerDsp.Settings(false,-6f,gains) }.process(bypass,bypass.size,8000,1)
        check(original.contentEquals(bypass))
        println("PASS XPLOD: distinct bounded 16-band tuning, bass/treble response at four rates in mono/stereo, isolated channels, exact disabled bypass")
    }
}
