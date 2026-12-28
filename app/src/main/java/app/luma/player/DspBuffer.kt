package app.luma.player

import kotlin.math.roundToInt

/** Reusable normalized PCM workspace. Quantize once after the complete processing chain. */
internal class DspBuffer {
    private var data=DoubleArray(0)
    private var limiterGain=1.0
    fun reset() { limiterGain=1.0 }

    fun read(samples: ShortArray,offset: Int,count: Int): DoubleArray {
        require(offset>=0 && count>=0 && offset<=samples.size-count)
        if(data.size<count) data=DoubleArray(count)
        for(i in 0 until count) data[i]=samples[offset+i]/32768.0
        return data
    }

    fun write(samples: ShortArray,offset: Int,count: Int,channels: Int,linked: Boolean=false,sampleRate: Int=48000) {
        val recovery=1.0/(sampleRate.coerceAtLeast(1)*.05)
        for(frame in 0 until count step channels) {
            var peak=1.0
            if(linked) for(channel in 0 until channels) {
                val value=data[frame+channel]
                peak=maxOf(peak,if(value>=0) value*32768.0/32767.0 else -value)
            }
            // Instant linked attack catches actual overflows; a finite 50 ms release
            // avoids sample-by-sample saturation and returns exactly to unity.
            if(linked) {
                val target=if(peak>1.0) .98/peak else 1.0
                limiterGain=if(target<limiterGain) target else minOf(target,limiterGain+recovery)
            }
            for(channel in 0 until channels) {
                val i=frame+channel
                samples[offset+i]=(data[i]*(if(linked) limiterGain else 1.0)*32768.0).coerceIn(-32768.0,32767.0).roundToInt().toShort()
            }
        }
    }
}
