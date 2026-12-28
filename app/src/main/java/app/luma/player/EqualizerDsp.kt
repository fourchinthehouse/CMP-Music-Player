package app.luma.player

import kotlin.math.*

/** Sixteen peaking biquads per channel; parameter ramps preserve state instead of resetting filters. */
class EqualizerDsp {
    data class Settings(val enabled: Boolean = false, val preamp: Float = 0f, val gains: List<Float> = List(16) { 0f }) {
        init {
            require(preamp.isFinite() && preamp in -24f..0f)
            require(gains.size == 16 && gains.all { it.isFinite() && it in -12f..12f })
        }
    }
    @Volatile private var published = Settings()
    var settings: Settings
        get() = published
        set(value) { published = value.copy(gains = java.util.Collections.unmodifiableList(value.gains.toList())) }
    @Volatile var headroomDb = 0f; private set
    private val workspace=DspBuffer()
    private var applied: Settings? = null
    private var rate = 0
    private var channels = 0
    private var filters = emptyArray<Array<Biquad>>()
    private var gain = 1.0
    private var targetGain = 1.0
    private var mix = 0.0
    private var targetMix = 0.0
    private var ramp = 0
    private var bypassed = true

    fun reset() { workspace.reset(); applied = null; filters = emptyArray(); rate = 0; bypassed = true }

    fun process(samples: ShortArray, count: Int, sampleRate: Int, channelCount: Int) {
        val data=workspace.read(samples,0,count)
        process(data,count,sampleRate,channelCount)
        workspace.write(samples,0,count,channelCount,linked=true,sampleRate=sampleRate)
    }

    internal fun process(samples: DoubleArray, count: Int, sampleRate: Int, channelCount: Int) {
        require(count in 0..samples.size && channelCount in 1..2 && count % channelCount == 0 && sampleRate > 0)
        val s = published
        val initialize = rate != sampleRate || channels != channelCount
        if (initialize) {
            rate = sampleRate; channels = channelCount
            filters = Array(channels) { Array(16) { Biquad() } }
            applied = null
        }
        if (applied != s) {
            if(applied?.gains!=s.gains) {
                for (channel in filters) for (band in channel.indices) {
                    // Skip bands above Nyquist so they do not accumulate at the same frequency.
                    val db = if (FREQUENCIES[band] < rate * .49) s.gains[band].toDouble() else 0.0
                    channel[band].set(FREQUENCIES[band].coerceAtMost(rate * .49), rate, db, initialize || bypassed)
                }
                headroomDb = responseHeadroom(filters[0], rate)
            }
            targetGain = 10.0.pow(s.preamp / 20.0)
            targetMix = if (s.enabled) 1.0 else 0.0
            ramp = maxOf(1, rate / 100) // 10 ms gain and bypass transition
            if (initialize || (applied == null && bypassed)) { gain = targetGain; mix = targetMix; ramp = 0 }
            applied = s
        }
        if (mix == 0.0 && targetMix == 0.0) { bypassed = true; return }
        if (bypassed) { filters.forEach { channel -> channel.forEach { it.clear() } }; bypassed = false }
        var offset = 0
        while (offset < count) {
            if (ramp > 0) {
                gain += (targetGain - gain) / ramp; mix += (targetMix - mix) / ramp; ramp--
                if (ramp == 0) { gain = targetGain; mix = targetMix }
            }
            for (ch in 0 until channels) {
                val dry = samples[offset + ch]
                var wet = dry * gain
                for (filter in filters[ch]) wet = filter.tick(wet)
                val output = dry + (wet - dry) * mix
                samples[offset + ch] = output
            }
            offset += channels
        }
    }

    private fun responseHeadroom(bands: Array<Biquad>, rate: Int): Float {
        var peak = 1.0
        val frequencies = DoubleArray(256) { 10.0 * (rate * .49 / 10).pow(it / 255.0) } + FREQUENCIES.filter { it < rate * .49 }
        for (f in frequencies) {
            val w = 2 * PI * f / rate; val c = cos(w); val c2 = cos(2 * w); val s=sin(w); val s2=sin(2*w)
            var magnitude = 1.0
            for (band in bands) magnitude *= band.targetMagnitudeSquared(c, c2, s, s2)
            peak = max(peak, magnitude)
        }
        return (10 * log10(peak)).toFloat()
    }

    private class Biquad {
        private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0
        private var a1 = 0.0; private var a2 = 0.0
        private var t0 = 1.0; private var t1 = 0.0; private var t2 = 0.0
        private var u1 = 0.0; private var u2 = 0.0
        private var remaining = 0
        private var z1 = 0.0; private var z2 = 0.0
        fun clear() { z1 = 0.0; z2 = 0.0 }
        fun set(frequency: Double, rate: Int, db: Double, immediate: Boolean) {
            val a = 10.0.pow(db / 40); val w = 2 * PI * frequency / rate
            val alpha = sin(w) / 4.8; val a0 = 1 + alpha / a
            t0 = (1 + alpha * a) / a0; t1 = -2 * cos(w) / a0; t2 = (1 - alpha * a) / a0
            u1 = -2 * cos(w) / a0; u2 = (1 - alpha / a) / a0
            remaining = if (immediate) 0 else maxOf(1, rate / 100)
            if (immediate) { b0 = t0; b1 = t1; b2 = t2; a1 = u1; a2 = u2 }
        }
        fun targetMagnitudeSquared(c: Double, c2: Double, s: Double, s2: Double): Double {
            // Evaluate complex polynomials before squaring. Expanding |H|² subtracts nearly
            // equal numbers at low frequencies/high sample rates and can invent huge boosts.
            val nr=t0+t1*c+t2*c2; val ni=t1*s+t2*s2
            val dr=1+u1*c+u2*c2; val di=u1*s+u2*s2
            return ((nr*nr+ni*ni)/(dr*dr+di*di).coerceAtLeast(1e-30)).coerceAtLeast(1e-30)
        }
        fun tick(x: Double): Double {
            if (remaining > 0) {
                b0 += (t0-b0)/remaining; b1 += (t1-b1)/remaining; b2 += (t2-b2)/remaining
                a1 += (u1-a1)/remaining; a2 += (u2-a2)/remaining; remaining--
            }
            val y = b0*x+z1
            z1 = b1*x-a1*y+z2; z2 = b2*x-a2*y
            if (abs(z1)<1e-24) z1=0.0
            if (abs(z2)<1e-24) z2=0.0
            return y
        }
    }
    companion object {
        val FREQUENCIES = doubleArrayOf(25.0,40.0,63.0,100.0,160.0,250.0,400.0,630.0,1000.0,1600.0,2500.0,4000.0,6300.0,10000.0,12500.0,16000.0)
        val PRESETS: Map<String,List<Float>> = linkedMapOf(
            "Ровный" to List(16){0f},
            // CMP tuning inspired by the XPLOD tonal character, not Sony's device-specific coefficients.
            "XPLOD · CMP" to listOf(4f,5f,6f,5f,3f,1f,0f,-1f,-2f,-1f,0f,2f,3f,4f,4f,3f),
            "Глубокий бас" to listOf(6f,6f,5f,4f,2f,1f,0f,0f,0f,0f,0f,0f,1f,1f,0f,0f),
            "Рок" to listOf(4f,4f,3f,2f,0f,-1f,-2f,-1f,0f,1f,2f,3f,4f,3f,2f,1f),
            "Вокал" to listOf(-3f,-3f,-2f,-1f,0f,1f,2f,3f,4f,3f,2f,1f,0f,-1f,-2f,-2f),
            "Электроника" to listOf(5f,4f,3f,1f,0f,-1f,-2f,-1f,0f,1f,2f,3f,4f,4f,3f,2f)
        )
    }
}
