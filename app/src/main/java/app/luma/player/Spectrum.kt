package app.luma.player

import kotlin.math.*
import java.util.concurrent.atomic.AtomicBoolean

/** Hann-windowed radix-2 FFT of the actual post-EQ PCM, without microphone permission. */
class Spectrum(private val alignToPlayback: Boolean=false) {
    private val resetRequested = AtomicBoolean()
    @Volatile var enabled = true
        set(value) { if (field != value) requestClear(); field = value }
    @Volatile var bars = FloatArray(32)
    private val real = DoubleArray(1024)
    private val imag = DoubleArray(1024)
    private val right = DoubleArray(1024)
    private val window = DoubleArray(1024) { .5 - .5*cos(2*PI*it/1023) }
    private var cursor = 0
    private var sampleRate = 0
    private var fedFrames=0L
    private val lowBins=IntArray(32)
    private val highBins=IntArray(32)
    private var binRate=0
    private data class Frame(val position: Long,val levels: FloatArray)
    private val pending=java.util.ArrayDeque<Frame>()
    fun requestClear() { resetRequested.set(true); bars=FloatArray(32) }
    fun clear() { cursor=0; fedFrames=0; pending.clear(); bars=FloatArray(32) }
    fun advance(playbackFrames: Long) {
        if(resetRequested.getAndSet(false)) clear()
        if(!enabled) return
        while(true) {
            val frame=pending.peekFirst() ?: break
            if(frame.position>playbackFrames) break
            bars=pending.removeFirst().levels
        }
    }
    fun feed(pcm: ShortArray, count: Int, channels: Int, rate: Int) {
        feed(pcm,0,count,channels,rate)
    }
    fun feed(pcm: ShortArray, offset: Int, count: Int, channels: Int, rate: Int,firstFrame: Long=-1) {
        require(channels in 1..2 && rate>0 && offset>=0 && count>=0 && offset+count<=pcm.size && count%channels==0)
        if(!enabled) return
        if(resetRequested.getAndSet(false) || sampleRate!=rate) { clear(); sampleRate=rate }
        val startFrame=if(firstFrame>=0) firstFrame else fedFrames
        var i=offset
        while(i<offset+count) {
            real[cursor] = pcm[i]/32768.0*window[cursor]; imag[cursor]=0.0
            right[cursor] = if(channels==2) pcm[i+1]/32768.0*window[cursor] else 0.0
            cursor++
            if(cursor==1024) {
                // Choose the stronger channel per window, so right-only and antiphase audio remain visible.
                if(channels==2 && right.sumOf { it*it }>real.sumOf { it*it }) right.copyInto(real)
                val levels=transform(rate)
                if(alignToPlayback) {
                    pending.addLast(Frame(startFrame+(i-offset)/channels+1-512,levels))
                    if(pending.size>64) pending.removeFirst()
                } else bars=levels
                cursor=0
            }
            i+=channels
        }
        fedFrames=startFrame+count/channels
    }
    private fun transform(rate: Int): FloatArray {
        if(binRate!=rate) {
            binRate=rate
            val ratio=minOf(20000.0,rate/2.0)/50.0
            for(band in 0..31) {
                lowBins[band]=(50.0*ratio.pow(band/32.0)*1024/rate).toInt().coerceIn(1,511)
                highBins[band]=(50.0*ratio.pow((band+1)/32.0)*1024/rate).toInt().coerceIn(lowBins[band]+1,512)
            }
        }
        var j=0
        for(i in 1 until 1024) {
            var bit=512
            while(j and bit != 0) { j=j xor bit; bit=bit shr 1 }
            j=j xor bit
            if(i<j) { val r=real[i]; real[i]=real[j]; real[j]=r; val im=imag[i]; imag[i]=imag[j]; imag[j]=im }
        }
        var len=2
        while(len<=1024) {
            val angle=-2*PI/len; val cr=cos(angle); val ci=sin(angle)
            var start=0
            while(start<1024) {
                var wr=1.0; var wi=0.0
                for(k in 0 until len/2) {
                    val a=start+k; val b=a+len/2
                    val tr=real[b]*wr-imag[b]*wi; val ti=real[b]*wi+imag[b]*wr
                    real[b]=real[a]-tr; imag[b]=imag[a]-ti; real[a]+=tr; imag[a]+=ti
                    val nr=wr*cr-wi*ci; wi=wr*ci+wi*cr; wr=nr
                }
                start+=len
            }
            len*=2
        }
        return FloatArray(32) { band ->
            val low=lowBins[band]
            val high=highBins[band]
            var peak=0.0
            for(k in low until high) peak=max(peak,real[k]*real[k]+imag[k]*imag[k])
            peak=sqrt(peak)/256
            ((20*log10(max(peak,1e-5))+65)/65).coerceIn(0.0,1.0).toFloat()
        }
    }
}
