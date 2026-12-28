package app.luma.player

import kotlin.math.*

class AudioDspTest {
    private fun tone(frequency: Double,rate: Int=48000,channels: Int=1)=ShortArray(rate*channels) { i ->
        if(channels==2 && i%2==1) 0 else (sin(2*PI*frequency*(i/channels)/rate)*4000).toInt().toShort()
    }
    private fun rms(a: ShortArray): Double = sqrt(a.takeLast(a.size/3).sumOf { it.toDouble()*it }/(a.size/3))
    fun bypassPreservesEverySample() {
        val a=tone(1000.0); val original=a.copyOf()
        EqualizerDsp().process(a,a.size,48000,1)
        check(original.contentEquals(a))
    }
    fun flatPresetAppliesPreamp() {
        val a=tone(1000.0); val before=rms(a)
        EqualizerDsp().apply { settings=EqualizerDsp.Settings(true,-6f) }.process(a,a.size,48000,1)
        check(abs(10.0.pow(-6.0/20)-rms(a)/before)<.002)
    }
    fun allSixteenBandsAffectTheirOwnFrequency() {
        EqualizerDsp.FREQUENCIES.forEachIndexed { band,frequency ->
            val a=tone(frequency); val original=rms(a)
            val eq=EqualizerDsp().apply { settings=EqualizerDsp.Settings(true,0f,List(16){if(it==band) 6f else 0f}) }
            eq.process(a,a.size,48000,1)
            check(abs(10.0.pow(6.0/20)-rms(a)/original)<.08) { "Band $band ($frequency Hz)" }
        }
    }
    fun stereoFiltersDoNotLeakBetweenChannels() {
        val a=tone(1000.0,channels=2)
        EqualizerDsp().apply { settings=EqualizerDsp.Settings(true,0f,List(16){6f}) }.process(a,a.size,48000,2)
        check(a.indices.filter { it%2==1 }.all { a[it]==0.toShort() })
    }
    fun spectrumFindsOneKilohertz() {
        val fft=Spectrum(); val a=tone(1000.0)
        fft.feed(a,a.size,1,48000)
        val peak=fft.bars.indices.maxBy { fft.bars[it] }
        check(peak in 15..17) { "Peak band: $peak" }
        check(fft.bars[peak]>.3f)
        fft.clear(); check(fft.bars.all { it==0f })
    }
    companion object {
        @JvmStatic fun main(args: Array<String>) {
            val test=AudioDspTest()
            test.bypassPreservesEverySample(); test.flatPresetAppliesPreamp()
            test.allSixteenBandsAffectTheirOwnFrequency(); test.stereoFiltersDoNotLeakBetweenChannels()
            test.spectrumFindsOneKilohertz()
            println("PASS: bypass, preamp, all 16 bands, stereo isolation, FFT tone/clear")
            RegressionChecks.run()
        }
    }
}
